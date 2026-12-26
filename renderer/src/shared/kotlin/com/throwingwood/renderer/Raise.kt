package com.throwingwood.renderer

import com.throwingwood.engine.*
import org.json.JSONObject
import kotlin.math.*

private const val HALF_SIDE=.035
private const val HALF_LEN=.075

/** The kubb of a raise that is picked, first in the need as if the engine had named it (engine 1.4's any order). */
internal fun raiseNeed(need:JSONObject,id:String?):JSONObject {
    if(need.str("kind")!="raise" || id==null || id==need.str("kubb"))return need
    val e=need.items("lying").firstOrNull {it.str("id")==id} ?: return need
    val out=JSONObject(need.toString())
    for(k in listOf("pose","mode","choices","ends","default"))out.put(k,e.opt(k))
    out.put("kubb",id)
    val others=org.json.JSONArray(need.items("others").filter {it.str("id")!=id})
    if(need.has("pose"))others.put(obj("id" to need.str("kubb"),"pose" to JSONObject(need.child("pose").toString()).put("standing",false)))
    return out.put("others",others)
}

/** A pose { x, y, standing, angle } as a piece to draw: lying, its length points along the angle. */
internal fun poseItem(id:String,kind:String,pose:JSONObject):JSONObject {
    val king=kind=="king"
    val a=pose.num("angle")
    val lies=!pose.optBoolean("standing",true)
    val q=if(lies)Turn.z(a-PI/2)*Turn.x(-PI/2) else Turn.z(a)
    return obj("id" to id,"kind" to kind,"x" to pose.num("x"),"y" to pose.num("y"),
        "z" to if(lies)(if(king).045 else HALF_SIDE) else if(king).15 else HALF_LEN,
        "toppled" to lies,"team" to when {
            Regex("a\\d.*").matches(id) -> "A"
            Regex("b\\d.*").matches(id) -> "B"
            else -> null
        }).turned(q)
}
internal class Turn(val w:Double,val x:Double,val y:Double,val z:Double) {
    operator fun times(b:Turn)=Turn(w*b.w-x*b.x-y*b.y-z*b.z,w*b.x+x*b.w+y*b.z-z*b.y,w*b.y-x*b.z+y*b.w+z*b.x,w*b.z+x*b.y-y*b.x+z*b.w)
    companion object {
        fun z(a:Double)=Turn(cos(a/2),0.0,0.0,sin(a/2))
        fun x(a:Double)=Turn(cos(a/2),sin(a/2),0.0,0.0)
        fun of(o:JSONObject)=Turn(o.num("qw",1.0),o.num("qx"),o.num("qy"),o.num("qz"))
    }
}
private fun JSONObject.turned(q:Turn)=put("qw",q.w).put("qx",q.x).put("qy",q.y).put("qz",q.z)

/** The lying kubb's length, a unit vector from its middle toward end [i]. */
private fun axisTo(need:JSONObject,i:Int):V {
    val at=V(need.child("pose"))
    need.items("ends").getOrNull(i)?.optJSONObject("pose")?.let {
        val d=V(it.num("x")-at.x,it.num("y")-at.y)
        if(d.dot(d)>1e-12)return d.unit()
    }
    val a=need.child("pose").num("angle")
    return V(cos(a),sin(a))*(if(i==1)-1.0 else 1.0)
}
/** The kubb tipped [t] of the way up onto end [i], as a hand lifts it: it turns on that end's bottom edge. */
internal fun tilted(need:JSONObject,i:Int,t:Double):JSONObject {
    val lying=poseItem(need.str("kubb"),"kubb",need.child("pose"))
    if(t<=0)return lying
    val u=axisTo(need,i)
    val th=t*PI/2
    val s=sin(th/2)
    val a=-HALF_LEN*cos(th)+HALF_SIDE*sin(th)
    return lying.turned(Turn(cos(th/2),-u.y*s,u.x*s,0.0)*Turn.of(lying))
        .put("x",need.child("pose").num("x")+u.x*(HALF_LEN+a)).put("y",need.child("pose").num("y")+u.y*(HALF_LEN+a))
        .put("z",HALF_LEN*sin(th)+HALF_SIDE*cos(th)).put("toppled",false)
}
private fun around(need:JSONObject)=need.items("others").map {poseItem(it.str("id"),"kubb",it.child("pose"))}+
    listOfNotNull(need.optJSONObject("king")?.let {poseItem("king","king",it)})
private fun ease(u:Double)=u.coerceIn(0.0,1.0).let {it*it*(3-2*it)}

/** Where a kubb would stand, outlined on the ground: lit, or crossed out where the rules refuse it. */
internal class Footprint(val at:V,val angle:Double,val chosen:Boolean,val allowed:Boolean)
/** The raise as it is drawn in place of the pitch. [need]: whose two ends are numbered, or null while it is only watched. */
/** A penalty kubb being placed is one too. */
internal class RaiseScene(val camera:JSONObject,val items:List<JSONObject>,val prints:List<Footprint>,
    val frame:String,val need:JSONObject?=null,val lit:Int?=null,val close:List<V>?=null,
    /** Circles a penalty kubb must stay out of. */
    val out:List<JSONObject> = emptyList())

/**
 * Standing fallen kubbs up: the web's raise-touch.js, lift.js and auto-raise.js. The kubb itself is the
 * control: a tap nearer an end stands it there, a drag tips it up. Every raise the player does not make
 * by hand is watched being made. Nothing here changes the match; [act] sends what the engine applies.
 */
class Raise(private val s:Session,private val act:(JSONObject,Boolean)->Boolean) {
    private var picked:String?=null
    private var memo:Triple<JSONObject,String?,JSONObject>?=null
    /** The need for the kubb picked. */
    val need:JSONObject get() {
        val n=s.need
        memo?.let {if(it.first===n && it.second==picked)return it.third}
        return raiseNeed(n,picked).also {memo=Triple(n,picked,it)}
    }
    private val stakes get()=s.state.items("items").filter {it.str("kind")=="stake"}
    val mine get()=s.kind=="raise" && s.local && !s.busy
    /** AUTO ALL and REST OF GAME: the engine's choice for the rest of this turn, or of the match. */
    var turn=false
        private set
    var game=false
        private set
    /** Seen from where the thrower will stand. */
    val across get()=s.engine.across
    private var skipped=false
    private var waited:Pair<String,Double>?=null
    private var lastTurn=-1
    private var drag:Pair<Int,Double>?=null
    private var hint:Pair<Int,Long>?=null

    internal fun clear() {picked=null;turn=false;game=false;skipped=false;waited=null;lastTurn=-1;drag=null;hint=null;clips=emptyList();s.engine.across=false}
    /** The match stands as [n] says now. */
    internal fun entered(n:JSONObject) {
        drag=null
        if(n.str("kind")=="raise") {
            if(n.items("lying").none {it.str("id")==picked})picked=null
        } else {
            picked=null;turn=false;skipped=false;waited=null;hint=null
            if(n.str("kind")=="over")game=false
            s.engine.across=false
        }
    }

    // ---------- by hand ----------

    /** Stands the picked kubb on end [i] of the need's two, or on the engine's choice. */
    fun stand(i:Int?):Boolean {
        if(!mine)return false
        val n=need
        val a=obj("type" to "raise","kubb" to n.str("kubb"),"at" to stamp())
        if(i!=null) {
            val end=n.items("ends").getOrNull(i)?.takeIf {it.optBoolean("ok",true)} ?: return false
            a.put("which",end.optInt("which"))
        }
        drag=null
        if(act(a,i==null))return true
        // a team-mate raised that kubb first: the raise as it now stands
        if(s.refusal in listOf("not lying","not raising")) {picked=null;s.refresh()}
        return false
    }
    fun auto()=stand(null)
    fun rest() {turn=true;s.changed()}
    fun always(on:Boolean) {game=on;if(!on)turn=false;waited=null;s.changed()}
    fun next() {
        val lying=need.items("lying").map {it.str("id")}
        if(lying.size>1) {picked=lying[(lying.indexOf(need.str("kubb"))+1)%lying.size];s.changed()}
    }
    fun turnView() {s.engine.across=!s.engine.across;hint=null;s.refresh()}

    private fun tap(i:Int) {
        val ends=need.items("ends")
        if(ends.getOrNull(i)?.optBoolean("ok",true)==true) {stand(i);return}
        light(ends)
    }
    private fun light(ends:List<JSONObject>) {
        val other=ends.indexOfFirst {it.optBoolean("ok",true)}
        if(other>=0) {hint=other to FrameClock.millis()+1000;s.changed()}
    }

    private class Shape(val outline:List<V>,val caps:List<V>)
    private fun shape(cam:Camera,n:JSONObject):Shape? {
        if(n.items("ends").size!=2)return null
        val box=Solid(poseItem(n.str("kubb"),"kubb",n.child("pose")),BOX).outline.map(cam::screen)
        if(box.any {it.z<.05})return null
        val flat=box.map {V(it.x,it.y)}
        val at=V(n.child("pose").num("x"),n.child("pose").num("y"),HALF_SIDE)
        return Shape(hull(flat).map(flat::get),listOf(0,1).map {cam.screen(at+axisTo(n,it)*HALF_LEN)})
    }
    /** How far a point is outside the outline, px: 0 inside. */
    private fun outside(v:List<V>,x:Double,y:Double):Double {
        var plus=false;var minus=false
        var best=Double.MAX_VALUE
        for(i in v.indices) {
            val a=v[i];val e=v[(i+1)%v.size]-a
            val side=e.x*(y-a.y)-e.y*(x-a.x)
            if(side>0)plus=true else if(side<0)minus=true
            val t=(((x-a.x)*e.x+(y-a.y)*e.y)/(e.x*e.x+e.y*e.y).coerceAtLeast(1e-9)).coerceIn(0.0,1.0)
            best=min(best,hypot(x-(a.x+t*e.x),y-(a.y+t*e.y)))
        }
        return if(plus && minus)best else 0.0
    }
    private fun nearer(g:Shape,x:Double,y:Double):Int {
        val (a,b)=g.caps
        val e=b-a
        return if(((x-a.x)*e.x+(y-a.y)*e.y)/(e.x*e.x+e.y*e.y).coerceAtLeast(1e-9)<.5)0 else 1
    }
    private fun numbered(labels:List<V?>,x:Double,y:Double,reach:Double)=labels.withIndex()
        .mapNotNull {(i,v)->v?.let {i to hypot(it.x-x,it.y-y)}}.filter {it.second<=reach}.minByOrNull {it.second}?.first

    private var from:V?=null
    private var held:Shape?=null
    private var moved=false
    /** A press on the drawing, px. False when this is no moment for one. */
    fun down(pitch:PitchCanvas,x:Float,y:Float,density:Float):Boolean {
        if(lifting) {skip();return true}
        if(!mine || turn || game)return false
        val cam=pitch.seen ?: return false
        val px=x.toDouble();val py=y.toDouble();val slop=24.0*density
        var g=shape(cam,need)
        fun on(it:Shape?)=it!=null && outside(it.outline,px,py)<=slop
        if(!on(g) && numbered(labels(cam,need,density),px,py,(LABEL+2.0)*density)==null) {
            val other=need.items("lying").map {it.str("id")}.firstOrNull {it!=need.str("kubb") && on(shape(cam,raiseNeed(s.need,it)))}
            if(other!=null) {picked=other;g=shape(cam,need);s.changed()}
        }
        from=V(px,py);held=g.takeIf(::on);moved=false
        return true
    }
    fun move(x:Float,y:Float,density:Float) {
        val a=from ?: return
        val d=V(x-a.x,y-a.y)
        if(!moved && hypot(d.x,d.y)<8*density)return
        moved=true
        val g=held ?: return
        if(!mine)return
        val e=g.caps[1]-g.caps[0]
        val len=hypot(e.x,e.y).coerceAtLeast(1.0)
        val along=(d.x*e.x+d.y*e.y)/len
        val i=if(along<0)0 else 1
        if(need.items("ends")[i].optBoolean("ok",true))drag=i to min(1.0,abs(along)/max(90.0*density,len*1.1))
        else {drag=null;light(need.items("ends"))}
        s.changed()
    }
    fun up(pitch:PitchCanvas,x:Float,y:Float,density:Float,cancelled:Boolean=false) {
        val began=from!=null
        val tip=drag
        from=null;drag=null
        if(!began || cancelled || !mine) {if(tip!=null)s.changed();return}
        if(moved) {if(tip!=null && tip.second>=.5)tap(tip.first) else s.changed();return}
        pick(pitch,x.toDouble(),y.toDouble(),density)?.let(::tap)
    }
    private fun pick(pitch:PitchCanvas,x:Double,y:Double,density:Float):Int? {
        val cam=pitch.seen ?: return null
        val n=need
        val names=labels(cam,n,density)
        numbered(names,x,y,(LABEL+2.0)*density)?.let {return it}
        val g=shape(cam,n)
        val off=if(g==null)Double.MAX_VALUE else outside(g.outline,x,y)
        if(g!=null && off<=0)return nearer(g,x,y)
        numbered(names,x,y,40.0*density)?.let {return it}
        if(g!=null && off<=24*density)return nearer(g,x,y)
        val at=cam.ground(x.toFloat(),y.toFloat()) ?: return null
        return n.items("ends").withIndex().map {(i,e)->i to hypot(e.child("pose").num("x")-at.x,e.child("pose").num("y")-at.y)}
            .filter {it.second<.45}.minByOrNull {it.second}?.first
    }

    // ---------- watched ----------

    private class Clip(val camera:JSONObject?,val pose:JSONObject,val frame:String,val prints:List<Footprint>,val items:(Double)->List<JSONObject>)
    private var clips=emptyList<Clip>()
    private var lead=0.0
    private var beat=.5
    private var at=0.0
    val lifting get()=clips.isNotEmpty()

    private fun start(list:List<Clip>,of:Int,wait:Double) {
        clips=list;lead=wait;at=0.0
        beat=((4-.4)/max(1,of)).coerceIn(.18,.5)
    }
    /** [action] stands a kubb of [before]: seen, unless it is made by hand here or this turn's are skipped. */
    internal fun watch(before:JSONObject,action:JSONObject) {
        if(skipped || before.str("kind")!="raise")return
        val n=raiseNeed(before,action.str("kubb").ifEmpty {null})
        val choices=n.items("choices")
        val c=(if(action.has("which"))choices.firstOrNull {it.optInt("which")==action.optInt("which")} else null)
            ?: choices.getOrNull(action.optInt("choice",n.optInt("default",1))-1) ?: choices.firstOrNull() ?: return
        val final=c.optJSONObject("pose") ?: return
        val ends=n.items("ends")
        val two=ends.size==2
        val i=if(two)ends.indexOfFirst {it.optInt("which")==c.optInt("which")}.coerceAtLeast(0) else 0
        val tip=if(two)n else JSONObject(n.toString()).put("ends",org.json.JSONArray(listOf(obj("pose" to final))))
        val rest=stakes+around(n)
        start(listOf(Clip(n.optJSONObject("camera"),n.child("pose"),n.str("frame","A"),if(two)prints(n,i) else emptyList()) {u->
            rest+lifted(tip,i,final,u,null)
        }),before.optInt("of",1),0.0)
    }
    /** The kubbs the engine raised and placed itself before this throw, each round it as it was. */
    internal fun settled(need:JSONObject) {
        if(skipped)return
        val list=need.child("setup").child("settled").items("list").filter {
            it.str("kind")=="raise" && it.has("lying") && it.has("standing") || it.str("kind")=="punish" && it.has("pose")}
        fun frame(e:JSONObject)=e.str("frame",e.str("side","A")).let {if(it=="world")"A" else it}
        fun final(e:JSONObject)=e.optJSONObject("standing") ?: e.child("pose")
        start(list.mapIndexed {k,e->
            val n=obj("kind" to "raise","kubb" to e.str("id"),"pose" to JSONObject((e.optJSONObject("lying") ?: e.child("pose")).toString()).put("standing",false))
            val rest=stakes+e.items("others").filter {it.str("id")!=e.str("id")}.map {o->
                val it=poseItem(o.str("id"),"kubb",o.child("pose"))
                val sat=list.take(k).lastOrNull {d->d.str("id")==o.str("id") && frame(d)==frame(e)}
                if(sat==null || it.optBoolean("toppled"))it else seated(it,sat,1.0)
            }+listOfNotNull(e.optJSONObject("king")?.let {poseItem("king","king",it)})
            Clip(null,n.child("pose"),frame(e),emptyList()) {u->rest+lifted(n,if(e.optInt("which")==2)1 else 0,final(e),u,e)}
        },list.size,.4)
    }
    /** A kubb at [u] of its clip: lying, tipped, then standing, leaning into its seat in the turf. */
    private fun lifted(n:JSONObject,i:Int,final:JSONObject,u:Double,entry:JSONObject?):JSONObject {
        val standing=poseItem(n.str("kubb"),"kubb",JSONObject(final.toString()).put("standing",true))
        fun sat(it:JSONObject,k:Double)=if(entry==null)it else seated(it,entry,k)
        if(s.reduced)return if(u<.5)tilted(n,i,0.0) else sat(standing,1.0)
        if(u>=1)return sat(standing,1.0)
        if(u<.7)return tilted(n,i,ease(u/.7))
        val top=tilted(n,i,1.0)
        val k=ease((u-.7)/.15)
        val x=top.num("x")+(standing.num("x")-top.num("x"))*k
        val y=top.num("y")+(standing.num("y")-top.num("y"))*k
        return sat(standing,k).put("x",x).put("y",y)
    }
    private fun seated(it:JSONObject,entry:JSONObject,k:Double):JSONObject {
        val out=JSONObject(it.toString())
        entry.optDouble("restZ").takeIf {z->!z.isNaN()}?.let {z->out.put("z",it.num("z")+(z-it.num("z"))*k)}
        val b=Turn.of(entry.optJSONObject("seat") ?: return out)
        val a=Turn.of(it)
        val way=if(a.w*b.w+a.x*b.x+a.y*b.y+a.z*b.z<0)-k else k
        fun mix(p:Double,q:Double)=p*(1-k)+q*way
        val w=mix(a.w,b.w);val x=mix(a.x,b.x);val y=mix(a.y,b.y);val z=mix(a.z,b.z)
        val l=sqrt(w*w+x*x+y*y+z*z).coerceAtLeast(1e-9)
        return out.turned(Turn(w/l,x/l,y/l,z/l))
    }
    /** To its end, and the rest of this turn's at once. */
    fun skip() {
        if(!lifting)return
        skipped=true
        finish()
    }
    internal fun finish() {if(lifting) {clips=emptyList();s.changed()}}
    internal fun tick(seconds:Double) {
        if(lifting) {
            var step=seconds
            if(lead>0) {val used=min(lead,step);lead-=used;step-=used}
            at+=step
            while(at>=beat) {
                at-=beat
                clips=clips.drop(1)
                if(clips.isEmpty()) {s.changed();return}
            }
            return
        }
        hint?.let {if(FrameClock.millis()>it.second) {hint=null;s.changed()}}
        if(!mine || !turn && !game)return
        val n=s.need
        val key="${n.optInt("turn")}:${n.str("kubb")}:${n.optInt("n")}"
        if(waited?.first!=key) {
            waited=key to if(skipped || lastTurn==n.optInt("turn"))0.0 else .4
            if(waited!!.second>0)return
        }
        val left=waited!!.second-seconds
        waited=key to left
        if(left>0)return
        waited=key to Double.MAX_VALUE
        lastTurn=n.optInt("turn")
        // the engine would not raise it: back to the player
        if(!stand(null)) {turn=false;game=false;s.changed()}
    }
    internal val moving get()=lifting || hint!=null || mine && (turn || game)

    private fun prints(n:JSONObject,lit:Int?)=n.items("ends").mapIndexed {i,e->
        Footprint(V(e.child("pose").num("x"),e.child("pose").num("y")),e.child("pose").num("angle"),i==lit,e.optBoolean("ok",true))}
    /** What stands in place of the pitch now, or null. */
    internal val scene:RaiseScene? get() {
        clips.firstOrNull()?.let {return RaiseScene(it.camera ?: across(it.pose),it.items(if(lead>0)0.0 else at/beat),it.prints,it.frame)}
        if(s.busy)return null
        if(s.kind=="punish")return placing(s.need)
        if(s.kind!="raise")return null
        val n=need
        val lit=drag?.let {if(it.second>=.5)it.first else null} ?: hint?.first
        val camera=n.optJSONObject("camera") ?: across(n.child("pose"))
        val kubb=drag?.let {tilted(n,it.first,it.second)} ?: poseItem(n.str("kubb"),"kubb",n.child("pose"))
        return RaiseScene(camera,stakes+around(n)+kubb,prints(n,lit),n.str("frame","A"),n,lit,
            if(across && camera.str("kind")=="end")n.items("lying").map {V(it.child("pose").num("x"),it.child("pose").num("y"))} else null)
    }

    private fun placing(n:JSONObject):RaiseScene {
        val at=s.cursor ?: n.child("cursor")
        val king=n.items("keepOut").firstOrNull {it.str("kind")=="king"}?.let {obj("x" to it.num("x"),"y" to it.num("y"))}
        return RaiseScene(if(placesFar(n))placeFarCamera else placeCamera,stakes+around(JSONObject(n.toString()).put("king",king))+poseItem(n.str("kubb"),"kubb",obj("x" to at.num("x"),"y" to at.num("y"))),
            listOf(Footprint(V(at.num("x"),at.num("y")),0.0,true,s.blocked.isEmpty())),n.str("frame","A"),out=n.items("keepOut"))
    }

    internal companion object {
        /** A number's circle, dp. */
        const val LABEL=17f
        private val BOX=Profile(obj("h" to 2*HALF_LEN,"w" to 2*HALF_SIDE))
        /** Across the lying kubb from the raiser's side, so an end shows each way (the web's raiseCamera). */
        fun across(p:JSONObject):JSONObject {
            val a=p.num("angle")
            var n=V(-sin(a),cos(a))
            if(n.y>.05 || abs(n.y)<=.05 && n.x*p.num("x")>0)n*=-1.0
            val at=V(p.num("x"),p.num("y"))
            return PitchView.look(at+n*2.3+V(0.0,0.0,2.1),at+n*.24,520.0,200.0,120.0)
        }
        /** Where the ends' numbers stand: just past each footprint, clear of it however small it is drawn. */
        internal fun labels(cam:Camera,n:JSONObject,density:Float):List<V?> = n.items("ends").map {e->
            val at=V(e.child("pose").num("x"),e.child("pose").num("y"))
            val from=V(n.child("pose").num("x"),n.child("pose").num("y"))
            val p=cam.screen(at)
            val q=cam.screen(at+(at-from).unit()*HALF_SIDE)
            if(p.z<.05 || q.z<.05)null else {
                val out=V(q.x-p.x,q.y-p.y).unit()*((LABEL+4.0)*density)
                V(q.x+out.x,q.y+out.y)
            }
        }
        /** The engine's camera for the group, or the close one where it has none (a tall screen's 1.8 times nearer). */
        fun fit(scene:RaiseScene,w:Float,h:Float,cam:(Fit)->Camera):Fit {
            val points=scene.close?.map {cam(Fit(1.0,0.0,0.0)).screen(it)}?.filter {it.z>=.05}
            if(!points.isNullOrEmpty()) {
                val l=points.minOf {it.x};val r=points.maxOf {it.x}
                val t=points.minOf {it.y};val b=points.maxOf {it.y}
                val k=minOf(5*min(w/400.0,h/240.0),w*.8/(r-l+32),h*.4/(b-t+24))
                return Fit(k,w/2.0-k*(l+r)/2,h*.45-k*(t+b)/2)
            }
            if(scene.camera.has("kind") || h<=1.05*w)return frameFit(w,h)
            val k=w/400.0*1.8
            return Fit(k,w/2.0-200*k,h*.42-120*k)
        }
    }
}
