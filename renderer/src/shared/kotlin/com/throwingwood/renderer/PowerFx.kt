package com.throwingwood.renderer

import com.throwingwood.renderer.graphics.*
import com.throwingwood.engine.*
import org.json.JSONObject
import kotlin.math.*

private const val INK=0x16130f
private const val PAPER=0xfbf6ea
private const val SMOKE=0xd9d3c7
private const val SHIELD=0x7fd0ee
private const val GOLD=0xf2b705
private const val SCORCH=150.0
private const val FALL=.26
private val FIRE=intArrayOf(0xfbf6ea,0xffd23f,0xff8a1f,0xe5482d)
private val LIFE=mapOf("blast" to 1.25,"broke" to .8,"stood" to 1.1,"landed" to .9)

private fun unit(v:Double)=v.coerceIn(0.0,1.0)
private fun out(u:Double)=1-(1-unit(u)).pow(3)
private fun back(u:Double):Double {val v=unit(u)-1;return 1+2.7*v*v*v+1.7*v*v}

/** What Power Kubb's moves look like on the pitch, the web's modes/power/fx.js: from the view's
 *  `effects` and `events` and the pieces as they are shown, never from a guess about the state. The
 *  session feeds it each view and each throw; [PitchCanvas] draws it. */
class PowerFx internal constructor() {
    internal val art=PowerArt(this)
    var reduced=false
    /** A throw is shown, and no view has come since. */
    var thrown=false
        private set
    var armed=""
        private set
    internal var effects=emptyList<JSONObject>()
    internal var boulder=JSONObject()
    internal class Rock(val e:JSONObject,val up:Boolean,var since:Double=-1e9)
    internal var rock:Rock?=null
    private var opened=false
    internal class Spot(val at:V,val born:Double)
    internal class Flight(val move:String) {val trail=ArrayDeque<Spot>()}
    internal var flight:Flight?=null
    internal class Moment(val kind:String,val e:JSONObject,val born:Double)
    internal var moments=emptyList<Moment>()
    private var cues=emptyList<JSONObject>()
    /** What this throw's recording already showed in the air. */
    private val cued=mutableSetOf<String>()
    private var turned=false
    internal var items=emptyList<JSONObject>()
    internal fun clock()=System.nanoTime()*1e-9

    /** While a move is aimed: the kubbs to pick from ([list]), or the ground it may stand on. */
    class Targets(val list:List<JSONObject>?,val area:Area?) {
        var kubb:String?=null
        var at:V2?=null
    }
    class V2(val x:Double,val y:Double)
    /** Where a boulder may stand, in the shown frame: a box less a circle round each thing in [keep]. */
    class Area(val x0:Double,val x1:Double,val y0:Double,val y1:Double,val r:Double,val keep:List<Triple<Double,Double,Double>>) {
        fun allows(at:V2)=at.x in x0..x1 && at.y in y0..y1 && keep.none {(x,y,r)->hypot(at.x-x,at.y-y)<r}
    }
    var targets:Targets?=null

    /** A place the engine gives, in the match's own frame, then as the pitch is shown now. */
    private fun world(p:JSONObject,frame:String)=if(frame=="B" && p.has("x") && !p.isNull("x"))
        JSONObject(p.toString()).put("x",-p.num("x")).put("y",8-p.num("y")) else p
    internal fun turn(x:Double,y:Double)=if(turned)V(-x,8-y) else V(x,y)
    /** A place of a view in [frame] as it is shown. */
    fun shown(p:JSONObject,frame:String)=world(p,frame).let {turn(it.num("x"),it.num("y"))}.let {V2(it.x,it.y)}
    /** The other way: a spot of the shown pitch in the view's [frame]. */
    fun asked(at:V2,frame:String):V2 {
        val v=turn(at.x,at.y)
        return if(frame=="B")V2(-v.x,8-v.y) else V2(v.x,v.y)
    }

    internal fun clear() {
        effects=emptyList();armed="";rock=null;opened=false;flight=null;moments=emptyList()
        cues=emptyList();cued.clear();thrown=false;targets=null
    }
    internal fun sync(view:JSONObject,turn:Int) {
        val frame=view.str("frame","A")
        effects=view.items("effects").map {world(it,frame)}
        boulder=view.child("boulder")
        armed=view.str("armed")
        thrown=false
        // a bought boulder is listed at once and stands from the other side's next turn: until then
        // its place is only marked, and it drops in when that turn comes
        val e=effects.firstOrNull {it.str("move")=="boulder" && it.has("x")}
        val was=rock
        val up=e!=null && turn>=e.optInt("starts")
        rock=e?.let {Rock(it,up)}
        if(e!=null && up && opened) {
            if(was!=null && was.up && was.e.str("id")==e.str("id"))rock!!.since=was.since
            else {rock!!.since=clock();add("landed",e)}
        }
        opened=true
    }
    private fun add(kind:String,e:JSONObject) {moments=moments+Moment(kind,e,clock())}
    /** What the last action caused, when the throw behind it has been shown. */
    internal fun caused(view:JSONObject) {
        val frame=view.str("frame","A")
        val events=view.items("events")
        val buys=events.any {it.str("kind")=="buy"}
        for(e in events)when {
            e.str("kind")=="blast" && "blast" !in cued -> blast(world(e,frame))
            e.str("kind")!="effect" -> Unit
            buys && e.str("move")=="heal" -> add("stood",world(e,frame))
            !buys && e.str("move")=="shield" && "broke" !in cued -> add("broke",world(e,frame))
        }
        cued.clear()
    }
    private fun blast(e:JSONObject) {add("blast",e);flight=null}
    /** A throw's recording, while [armed] is still the move its baton carries. */
    internal fun watch(recording:JSONObject) {
        val result=recording.child("result")
        val flying=thrown
        cued.clear()
        cues=listOf("blast" to "blast","shieldHit" to "broke").mapNotNull {(k,kind)->
            result.optJSONObject(k)?.let {JSONObject(it.toString()).put("cue",kind)}
        }
        if(!flying)release()
    }
    /** The baton is away: it carries the armed move from here, also while the throw is still being worked out. */
    private fun release() {thrown=true;flight=armed.takeIf {it.isNotEmpty()}?.let(::Flight)}
    internal fun observe(frame:JSONObject) {
        turned=frame.str("view")=="B"
        val t=frame.num("t")
        if(!thrown && thrownPiece(frame)!=null)release()
        for(q in cues)if(t>=q.num("t")) {
            val at=turn(q.num("x"),q.num("y"))
            val e=JSONObject(q.toString()).put("x",at.x).put("y",at.y)
            if(q.str("cue")=="blast")blast(e) else {
                add("broke",e.put("kubb",q.str("id")))
                effects=effects.filter {it.str("move")!="shield" || it.str("kubb")!=q.str("id")}
            }
            cued+=q.str("cue")
        }
        cues=cues.filter {t<it.num("t")}
        val f=flight ?: return
        val it=thrownPiece(frame) ?: return
        val at=V(it)
        val last=f.trail.lastOrNull()?.at
        if(last==null || (at-last).let {d->d.dot(d)}>.0144)f.trail.add(Spot(at,clock()))
        while(f.trail.size>40)f.trail.removeFirst()
    }
    internal fun thrownPiece(frame:JSONObject):JSONObject? {
        val ids=frame.optJSONArray("projectileIds") ?: return null
        val id=(0 until ids.length()).map(ids::getString)
        return frame.items("items").firstOrNull {it.str("id") in id}
    }
    internal fun landed() {flight=null}

    internal val half get()=boulder.num("hx",(rock?.e?.num("r",.354) ?: .354)/sqrt(2.0))
    internal val high get()=boulder.num("hz",.22)
    /** A boulder that stands is a piece like any other: it hides what is behind it. */
    internal fun pieces(frame:JSONObject,shown:List<JSONObject>):List<JSONObject> {
        turned=frame.str("view")=="B"
        items=shown
        val r=rock?.takeIf {it.up} ?: return shown
        val at=turn(r.e.num("x"),r.e.num("y"))
        val u=unit((clock()-r.since)/FALL)
        return shown+obj("id" to "boulder","kind" to "rock","x" to at.x,"y" to at.y,
            "z" to high+(if(reduced)0.0 else 2.4*(1-u*u)),"qw" to 0,"qz" to 1)
    }
    /** The boulder's box: [last] while it is the same size. */
    internal fun shape(last:Profile?=null)=last?.takeIf {it.h==2*high && it.r==half} ?: Profile(obj("h" to 2*high,"w" to 2*half))

    internal fun place(e:JSONObject):V? {
        val id=e.str("kubb")
        if(id.isNotEmpty())items.firstOrNull {it.str("id")==id}?.let {return V(it.num("x"),it.num("y"))}
        return if(e.has("x") && !e.isNull("x"))turn(e.num("x"),e.num("y")) else null
    }

    /** For the little map: the boulder and whether it stands yet, and each shield, as they are shown. */
    class Mark(val x:Double,val y:Double,val shield:Boolean,val up:Boolean,val half:Double)
    fun marks():List<Mark> = listOfNotNull(rock?.let {r->turn(r.e.num("x"),r.e.num("y")).let {Mark(it.x,it.y,false,r.up,half)}})+
        effects.filter {it.str("move")=="shield"}.mapNotNull {e->place(e)?.let {Mark(it.x,it.y,true,true,.2)}}
}

/** [fx], drawn. */
internal class PowerArt(private val fx:PowerFx):Painter() {
    private fun circle(x:Double,y:Double,r:Double,n:Int=28)=(0 until n).map {V(x+cos(it*2*PI/n)*r,y+sin(it*2*PI/n)*r)}
    private fun ring(rgb:Int,points:List<V>,w:Float,a:Double=1.0) {
        val seen=cam.clip(points)
        if(seen.size<3)return
        path.rewind();trace(seen);edge(rgb,w*dp);p.alpha=(255*a).toInt().coerceIn(0,255);c.drawPath(path,p)
    }
    /** Under the pieces: the scorched ground, the shields' discs, a boulder's mark and the targets. */
    internal fun under(o:Painter) {
        on(o)
        val now=fx.clock()
        for(m in fx.moments)if(m.kind=="blast") {
            val u=(now-m.born)/SCORCH
            if(u>=1)continue
            val at=fx.place(m.e) ?: continue
            face(0x1d1517,circle(at.x,at.y,m.e.num("r",.5)*.92,17),.42*(1-u.pow(3))*unit((now-m.born)*8))
        }
        for(e in fx.effects)if(e.str("move")=="shield") {
            val at=fx.place(e) ?: continue
            face(SHIELD,circle(at.x,at.y,.2),.55)
            ring(INK,circle(at.x,at.y,.2),1.6f)
        }
        fx.rock?.takeIf {!it.up}?.let(::ghost)
        aimed(now)
    }
    /** Where a boulder will come down: its square on the floor, crossed. */
    private fun ghost(r:PowerFx.Rock) {
        val at=fx.turn(r.e.num("x"),r.e.num("y"))
        val a=fx.half
        val square=listOf(at+V(-a,-a),at+V(a,-a),at+V(a,a),at+V(-a,a))
        face(0x1d1517,square,.4)
        for((rgb,w) in listOf(INK to 6f,PAPER to 2.8f)) {
            ring(rgb,square,w)
            for(s in listOf(-1,1))beam(rgb,at+V(-a*.55,-a*.55*s),at+V(a*.55,a*.55*s),w)
        }
    }
    private fun aimed(now:Double) {
        val aim=fx.targets ?: return
        aim.area?.let {a->
            c.save()
            val whole=cam.clip(listOf(V(a.x0,a.y0),V(a.x1,a.y0),V(a.x1,a.y1),V(a.x0,a.y1)))
            for((x,y,r) in a.keep) {
                path.rewind();path.fillType=FillType.EVEN_ODD
                path.addRect(0f,0f,cam.w,cam.h,Direction.CW)
                trace(cam.clip(circle(x,y,r)));c.clipPath(path)
            }
            path.fillType=FillType.WINDING
            path.rewind();trace(whole);fill(PAPER,.24);c.drawPath(path,p)
            c.restore()
            aim.at?.let {at->
                val spot=circle(at.x,at.y,a.r)
                val ok=a.allows(at)
                face(if(ok)GOLD else FIRE[3],spot,if(ok).55 else .5)
                ring(INK,spot,2.4f)
            }
        }
        val pulse=if(fx.reduced).5 else .5+.5*sin(now*5)
        for(t in aim.list.orEmpty()) {
            val on=aim.kubb==t.str("kubb")
            val round=circle(t.num("x"),t.num("y"),if(on).34 else .24+.05*pulse)
            ring(INK,round,7f);ring(if(on)GOLD else PAPER,round,3.4f)
        }
    }

    /** Over the pieces. */
    internal fun over(o:Painter,frame:JSONObject) {
        on(o)
        val now=fx.clock()
        p.strokeCap=Cap.ROUND
        if(fx.armed=="lowg" || fx.flight?.move=="lowg")motes(now)
        for(e in fx.effects) {
            if(e.str("move")=="shield")fx.place(e)?.let {shield(it,now)}
            if(e.str("move")=="bandit" && e.has("x"))fx.place(e)?.let {at->
                path.rewind()
                val a=cam.screen(at+V(-.15,0.0,.02));val b=cam.screen(at+V(.15,0.0,.02))
                if(a.z<.05 || b.z<.05)return@let
                edge(PAPER,3*dp);p.pathEffect=DashPathEffect(floatArrayOf(5*dp,4*dp),0f)
                c.drawLine(a.x.toFloat(),a.y.toFloat(),b.x.toFloat(),b.y.toFloat(),p)
                p.pathEffect=null
            }
        }
        flight(now,frame)
        fx.moments=fx.moments.filter {now-it.born<if(it.kind=="blast")SCORCH else LIFE.getValue(it.kind)}
        for(m in fx.moments) {
            val u=(now-m.born)/LIFE.getValue(m.kind)
            if(u>=1)continue
            val at=fx.place(m.e) ?: continue
            when(m.kind) {
                "blast"->blast(u,at,m.e.num("r",.5))
                "broke"->broke(u,at)
                "stood"->stood(u,at)
                "landed"->dust(u,at,m.e.num("r",.2))
            }
        }
        p.strokeCap=Cap.BUTT;p.alpha=255
    }
    /** Low gravity: grit lifts off the floor. */
    private fun motes(now:Double) {
        for(i in 0 until 46) {
            val u=if(fx.reduced)woodHash(i) else (now*(.1+.1*woodHash(i*3))+woodHash(i))%1
            val s=cam.screen(V((woodHash(i*5+1)-.5)*6.4,woodHash(i*7+2)*9,u*1.7))
            if(s.z<.05)continue
            val r=max(1.1*dp,.035*cam.focal/s.z)*sin(u*PI)
            dot(INK,s.x,s.y,r+.5*dp);dot(PAPER,s.x,s.y,r)
        }
    }
    private fun crest(x:Double,y:Double,w:Double,h:Double) {
        path.rewind()
        path.moveTo(x.toFloat(),(y-h).toFloat())
        path.lineTo((x+w).toFloat(),(y-h*.72).toFloat())
        path.quadTo((x+w).toFloat(),(y+h*.55).toFloat(),x.toFloat(),(y+h).toFloat())
        path.quadTo((x-w).toFloat(),(y+h*.55).toFloat(),(x-w).toFloat(),(y-h*.72).toFloat())
        path.finishContour()
    }
    private fun shield(at:V,now:Double) {
        val s=cam.screen(at+V(0.0,0.0,.1))
        if(s.z<.05)return
        val k=cam.focal/s.z
        val w=max(.15*k,7.0*dp);val h=max(.2*k,9.0*dp)
        crest(s.x,s.y,w,h)
        fill(SHIELD,.42);c.drawPath(path,p)
        edge(INK,4.6f*dp);c.drawPath(path,p)
        edge(SHIELD,2.2f*dp);c.drawPath(path,p)
        // a glint crosses it now and then
        val g=if(fx.reduced)-1.0 else ((now*.45+at.x*.13).mod(1.0))*3-1
        if(g>-1 && g<1) {
            c.save()
            crest(s.x,s.y,w*.86,h*.86);c.clipPath(path)
            edge(PAPER,(w*.3).toFloat());p.alpha=217
            c.drawLine((s.x+g*w*1.6-w*.5).toFloat(),(s.y+h).toFloat(),(s.x+g*w*1.6+w*.5).toFloat(),(s.y-h).toFloat(),p)
            c.restore()
        }
    }
    private fun star(x:Double,y:Double,r:Double,points:Int,seed:Int,inner:Double) {
        path.rewind()
        for(i in 0 until points*2) {
            val a=i*PI/points-PI/2
            val l=(if(i%2==1)inner else .85+.3*woodHash(seed+i))*r
            val px=(x+cos(a)*l).toFloat();val py=(y+sin(a)*l*.88).toFloat()
            if(i==0)path.moveTo(px,py) else path.lineTo(px,py)
        }
        path.finishContour()
    }
    /** The powered baton in the air: a bomb's red band, fuse and smoke, a bonus baton's gold, the
     *  floating one's trail. */
    private fun flight(now:Double,frame:JSONObject) {
        val f=fx.flight ?: return
        val it=fx.thrownPiece(frame) ?: return
        if(f.move=="bomb") {
            f.trail.forEachIndexed {i,t->
                val age=now-t.born
                if(age>.75 || i%2==1)return@forEachIndexed
                val s=cam.screen(t.at+V(0.0,0.0,age*.25))
                if(s.z>.05)dot(SMOKE,s.x,s.y,(.03+age*.11)*cam.focal/s.z,.8*(1-age/.75))
            }
        } else {
            // one ribbon (the web's `ribbon`): neighbours share their edge, so nothing is painted twice
            val wide=if(f.move=="giant").1 else .05
            val at=f.trail.map {cam.screen(it.at)}
            var nx=0.0;var ny=1.0
            val edges=at.mapIndexed {i,s->
                if(s.z<=.05)return@mapIndexed null
                val a=at.getOrNull(i-1)?.takeIf {it.z>.05} ?: s
                val b=at.getOrNull(i+1)?.takeIf {it.z>.05} ?: s
                val long=hypot(b.x-a.x,b.y-a.y)
                if(long>.01) {nx=(a.y-b.y)/long;ny=(b.x-a.x)/long}
                val half=wide*cam.focal/s.z/2
                doubleArrayOf(s.x+nx*half,s.y+ny*half,s.x-nx*half,s.y-ny*half)
            }
            p.style=Style.FILL;p.color=if(f.move=="lowg")PAPER else GOLD
            for(i in 1 until edges.size) {
                val a=edges[i-1] ?: continue
                val b=edges[i] ?: continue
                val age=now-f.trail[i].born
                if(age>=.45)continue
                p.alpha=(255*.6*(1-age/.45)).toInt()
                path.rewind()
                path.moveTo(a[0].toFloat(),a[1].toFloat());path.lineTo(b[0].toFloat(),b[1].toFloat())
                path.lineTo(b[2].toFloat(),b[3].toFloat());path.lineTo(a[2].toFloat(),a[3].toFloat())
                path.finishContour()
                c.drawPath(path,p)
            }
            p.alpha=255
        }
        if(f.move!="bomb" && f.move!="bonus")return
        val body=Solid(it,fx.shape())
        val a=cam.screen(body.at(0.0,0.0,-.105));val b=cam.screen(body.at(0.0,0.0,.105))
        if(a.z<.05 || b.z<.05)return
        edge(if(f.move=="bomb")FIRE[3] else GOLD,max(3.0*dp,.046*cam.focal/a.z).toFloat())
        p.strokeCap=Cap.BUTT
        c.drawLine(a.x.toFloat(),a.y.toFloat(),b.x.toFloat(),b.y.toFloat(),p)
        val tip=cam.screen(body.at(0.0,0.0,.2))
        if(f.move!="bomb" || tip.z<.05)return
        val flick=(now*24).toLong().toInt()
        star(tip.x,tip.y,max(5.0*dp,.07*cam.focal/tip.z)*(.8+.4*woodHash(flick)),5,flick,.4)
        edge(INK,1.2f*dp);c.drawPath(path,p);fill(FIRE[1]);c.drawPath(path,p)
    }
    /** A flash, a ragged ball of fire over a ring that runs out to the blast's true edge, then smoke. */
    private fun blast(u:Double,at:V,r:Double) {
        val s=cam.screen(at+V(0.0,0.0,.12))
        if(s.z<.05)return
        val R=max(r*cam.focal/s.z*1.05,26.0*dp)
        val seed=(at.x*91+at.y*37).roundToInt()
        if(u<.4)ring(PAPER,circle(at.x,at.y,r*out(u/.25)),3f,1-u/.4)
        for(i in 0 until 11) {
            val t=unit((u-.12-.02*i)/.8)
            if(t<=0 || t>=1)continue
            val a=i*2*PI/11+woodHash(seed+i)
            val far=R*(.35+.6*out(t))
            val size=max(0.0,R*(.2+.2*woodHash(seed+i*3))*sin(PI*min(1.0,t*.72+.28)))
            val x=s.x+cos(a)*far;val y=s.y+sin(a)*far*.45-R*.9*t
            val alpha=unit((1-t)*2.2)
            dot(INK,x,y,size+.9*dp,alpha);dot(SMOKE,x,y,size,alpha)
        }
        if(u<.42) {
            val g=back(u/.2)*(1-unit((u-.26)/.16))
            for(i in 0..3) {
                star(s.x,s.y-R*.25,max(0.0,R*g*(1.12-i*.27)),11-i,seed+i*40,.62)
                if(i==0) {edge(INK,6*dp);c.drawPath(path,p)}
                fill(FIRE[3-i]);c.drawPath(path,p)
            }
        }
        if(fx.reduced || u>.75)return
        val t=u/.75
        path.rewind()
        for(i in 0 until 12) {
            val a=woodHash(seed+i*9)*2*PI
            val far=r*(.5+2.2*woodHash(seed+i*5))*out(t)
            val q=cam.screen(at+V(cos(a)*far,sin(a)*far,max(0.0,(2.4+1.6*woodHash(seed+i))*t*(1-t))))
            if(q.z<.05)continue
            val k=max(1.6*dp,.035*cam.focal/q.z)
            path.moveTo((q.x+k).toFloat(),q.y.toFloat());path.lineTo(q.x.toFloat(),(q.y+k).toFloat())
            path.lineTo((q.x-k).toFloat(),(q.y+k*.2).toFloat());path.lineTo((q.x-k*.2).toFloat(),(q.y-k).toFloat())
            path.finishContour()
        }
        edge(INK,1.4f*dp);c.drawPath(path,p);fill(0x8d8390);c.drawPath(path,p)
    }
    /** A shield's end: it flies apart. */
    private fun broke(u:Double,at:V) {
        val q=cam.screen(at+V(0.0,0.0,.12))
        if(q.z<.05)return
        val s=max(cam.focal/q.z,55.0*dp)
        path.rewind()
        for(i in 0 until 10) {
            val th=i*PI/5+woodHash(i)*.4
            val d=s*(.12+.55*out(u)*(.6+.6*woodHash(i*3)))
            val x=q.x+cos(th)*d;val y=q.y+sin(th)*d*.9+s*.35*u*u
            for(k in 0..2) {
                val b=th+u*5+k*2*PI/3
                val px=(x+cos(b)*s*.075).toFloat();val py=(y+sin(b)*s*.075*(if(k==0)1.3 else .7)).toFloat()
                if(k==0)path.moveTo(px,py) else path.lineTo(px,py)
            }
            path.finishContour()
        }
        edge(INK,1.8f*dp);p.alpha=(255*(1-u*u)).toInt();c.drawPath(path,p)
        fill(SHIELD,1-u*u);c.drawPath(path,p)
    }
    /** A kubb stood back up: a ring under it and crosses that rise. */
    private fun stood(u:Double,at:V) {
        val q=cam.screen(at)
        if(q.z<.05)return
        val s=max(cam.focal/q.z,70.0*dp)
        ring(PAPER,circle(at.x,at.y,.15+.35*out(u)),4f,1-u)
        path.rewind()
        for(i in 0 until 5) {
            val x=q.x+(i-2)*s*.11;val y=q.y-s*(.1+(.35+.3*woodHash(i+4))*out(u));val r=s*.042;val w=r*.36
            path.addRect((x-w).toFloat(),(y-r).toFloat(),(x+w).toFloat(),(y+r).toFloat(),Direction.CW)
            path.addRect((x-r).toFloat(),(y-w).toFloat(),(x+r).toFloat(),(y+w).toFloat(),Direction.CW)
        }
        val a=unit((1-u)*2)
        edge(INK,2.2f*dp);p.alpha=(255*a).toInt();c.drawPath(path,p);fill(FIRE[3],a);c.drawPath(path,p)
    }
    /** A boulder come down: dust runs out from under it. */
    private fun dust(life:Double,at:V,r:Double) {
        val drop=if(fx.reduced)0.0 else FALL/LIFE.getValue("landed")
        if(life<drop)return
        val u=(life-drop)/(1-drop)
        val q=cam.screen(at)
        if(q.z<.05)return
        val s=cam.focal/q.z
        val a=unit((1-u)*1.6)
        for(i in 0 until 9) {
            val th=i*2*PI/9
            val x=q.x+cos(th)*s*r*(1+1.3*out(u));val y=q.y+sin(th)*s*r*.45*(1+out(u))-s*.06*u
            val size=s*r*.42*(1-u*.6)
            dot(INK,x,y,size+.7*dp,a);dot(SMOKE,x,y,size,a)
        }
    }
}
