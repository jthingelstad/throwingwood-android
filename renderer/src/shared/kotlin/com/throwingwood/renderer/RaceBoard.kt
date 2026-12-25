package com.throwingwood.renderer

import com.throwingwood.engine.*
import org.json.JSONObject
import kotlin.math.*

/** What a race shows on the pitches, the web's modes/speed field.js, rivals.js and race.js: Kubb 99's sent
 *  kubbs on yours, in their senders' colours, with the cracks they made; and each rival's pieces on the
 *  pitch beside it, its throws as they were made. The rules are the engine's: this counts nothing.
 *  [ask]: a lane's last throw, so many seconds after its release. */
class RaceBoard(private val ask:(String,Double)->JSONObject) {
    /** A kubb sent here: how much of its fall is done, its sender's number and colour. */
    class Sent(val at:JSONObject,val fall:Double,val tag:String,val colour:Int)
    class Ring(val x:Double,val y:Double,val colour:Int,val age:Double)
    private class Crack(val at:Long,val batons:Int,val before:Int,val field:List<JSONObject>,val fresh:Int)
    private class Flight(val t:Long,val late:Double,val before:List<JSONObject>,val owners:Map<String,String>) {var s=0.0}
    private class Rival {
        var lane=JSONObject()
        var to=emptyList<JSONObject>()
        var from:List<JSONObject>?=null
        var since=0L
        var flight:Flight?=null
        var shown:List<JSONObject>?=null
        var drawn=-1_000_000L
        val owners=mutableMapOf<String,String>()
    }
    private var view=JSONObject()
    private var told=JSONObject()
    /** The lane on this page's own pitch: the one played here, or the one watched. */
    private var me="A"
    /** The lane this device races in, or null for somebody watching; and whether another's is shown now. */
    private var own:String?="A"
    private var watch=false
    private var clock=0L
    private var now=0L
    private var reduced=false
    private var lanes=JSONObject()
    private val rivals=mutableMapOf<String,Rival>()
    private var pair=listOf<String?>()
    private var pairOut=-1L
    private val senders=mutableMapOf<String,String>()
    private val landed=mutableMapOf<String,Long>()
    private var crack:Crack?=null
    private var crackedAt=-1_000_000L

    val many get()=view.isMany
    /** The numbers over the sent kubbs, as [pieces] last gave them. */
    var sent=listOf<Sent>()
        private set
    /** The cracks on your pitch, of the ones it has. */
    var cracks=0
        private set
    /** 1 as the field cracks, falling to 0. */
    val flash get()=max(0.0,1-(now-crackedAt)/FLASH)
    /** How many more kubbs your field takes. */
    val left get()=view.fieldMax-(showing()?.field?.size ?: told.lane(me).items("field").size)

    /** The race at [clock] ms since GO: [state]'s other lanes hold their pieces. */
    fun frame(v:JSONObject,state:JSONObject,lane:String,clock:Long,still:Boolean,own:String?=lane,main:String=lane,watch:Boolean=false) {
        if(me!=lane && v.isMany) {
            // another lane is watched: nothing of the last one's stands here
            pair=emptyList();pairOut=-1;told=JSONObject();crack=null;senders.clear();landed.clear()
            cracks=v.lane(lane).optInt("cracks");crackedAt=-1_000_000L
        }
        this.own=own;this.watch=watch
        view=v;me=lane;this.clock=clock;reduced=still
        now=FrameClock.millis()
        val others=state.child("lanes")
        if(state.optJSONObject("lanes")!==lanes) {
            lanes=others
            for(id in v.laneIds())if(id==main) {if(watch)take(id,v.lane(id),state.items("items"))} else if(others.has(id))take(id,v.lane(id),others.child(id).items("items"))
        }
        if(!v.isMany)return
        // the pitches beside yours: one who goes out stays a moment, then the next one in takes it
        val live=pair.all {it==null || v.lane(it).isIn}
        if(live)pairOut=-1
        else if(pairOut<0)pairOut=now
        if(pair.isEmpty() || !live && now-pairOut>=OUT_STAYS) {pair=Races.beside(v,me,pair);pairOut=-1}
        see()
    }
    /** Who plays on the pitch [n] to your right (-1: to your left), or null. 0 is the one watched, or null for your own. */
    fun rival(n:Int)=if(!many)view.laneIds().firstOrNull {it!=me}.takeIf {n==1} else if(n==0)me.takeIf {watch} else if(abs(n)==1)pair.getOrNull(if(n==1)1 else 0) else null
    internal fun sentColour(kubb:String)=senders[kubb]?.let(::colour)
    fun colour(id:String)=Races.colour(view,id,if(view.isMany)own else me)

    // ---------- your own field

    private fun see() {
        val mine=view.lane(me)
        val old=told.lane(me)
        for(k in mine.items("field"))if(k.str("from").isNotEmpty())senders[k.opt("id").toString()]=k.str("from")
        // your baton changes the race at its release: what it did is told once its wood has done it
        val held=told.length()>0 && view.str("phase")!="over" && mine.isNull("out") && mine.optInt("batons")>old.optInt("batons") && mine.optLong("known")>clock
        if(!held && told!==view) {
            if(told.length()>0 && old.optInt("batons")!=mine.optInt("batons")) {
                crack=null
                val l=Races.landing(told,view,me)
                if(!watch && l!=null && l.cracked>0 && mine.isNull("out")) {
                    val land=view.items("events").firstOrNull {it.str("kind")=="land" && it.str("lane")==me}?.items("kubbs").orEmpty()
                    crack=Crack(now,mine.optInt("batons"),old.optInt("cracks"),l.field+l.stood.mapIndexed {i,from->
                        JSONObject((land.getOrNull(i) ?: JSONObject()).toString()).put("from",from)},l.field.size)
                }
            }
            told=view
        }
        val n=if(showing().let {it!=null && now-it.at<CRACKS})crack!!.before else told.lane(me).optInt("cracks")
        if(n>cracks && told.lane(me).optInt("batons")>0)crackedAt=now
        cracks=n
    }
    /** The field as it was over full, until it is swept. */
    private fun showing():Crack? {
        if(crack!=null && (now-crack!!.at>=SWEPT || view.lane(me).optInt("batons")!=crack!!.batons))crack=null
        return crack
    }
    /** What a kubb of the field is doing now: 0 not here yet, 1 down, between: falling. */
    private fun fall(k:JSONObject):Double {
        val key="${k.opt("id")}@${k.optLong("at")}"
        val at=landed[key] ?: run {
            // (nor one that lands after a crack, until the crack has been seen)
            if(clock<k.optLong("at") || showing()!=null)return 0.0
            // one that landed long since is simply there
            (if(clock-k.optLong("at")>1500)-1_000_000L else now).also {landed[key]=it}
        }
        return ((now-at)/DROP).coerceIn(.001,1.0)
    }
    private fun painted(it:JSONObject,colour:Int,up:Double=0.0):JSONObject {
        val o=JSONObject()
        for(k in it.keys())o.put(k,it.get(k))
        return o.put("z",it.num("z",.075)+up).put("wood",woodOf(colour)).put("fill",colour)
    }
    private fun height(fall:Double)=if(reduced)0.0 else FROM*(1-fall*fall)
    /** The pieces as Kubb 99 shows them: a sent kubb in its sender's colour, in the air until it lands. */
    fun pieces(items:List<JSONObject>):List<JSONObject> {
        if(!many)return items
        val field=view.lane(me).items("field")
        // a lane that is watched: its throws are flown as those on the pitches beside it
        if(watch) {
            val flown=stand(me) ?: items
            sent=flown.filter {!it.optBoolean("toppled") && it.has("fill")}.mapNotNull {k->
                val from=field.find {it.opt("id").toString()==k.opt("id").toString()}?.str("from")?.ifEmpty {null} ?: return@mapNotNull null
                Sent(k,1.0,Races.tag(view.lane(from),from),colour(from))
            }
            return flown
        }
        val tags=mutableListOf<Sent>()
        val out=mutableListOf<JSONObject>()
        for(it in items) {
            val from=if(it.str("kind")=="kubb")senders[it.opt("id").toString()] else null
            if(from==null) {out+=it;continue}
            val colour=colour(from)
            val k=if(it.optBoolean("toppled"))null else field.find {f->f.opt("id").toString()==it.opt("id").toString() && hypot(f.num("x")-it.num("x"),f.num("y")-it.num("y"))<.02}
            val e=if(k==null)1.0 else fall(k)
            if(e==0.0)continue
            val p=painted(it,colour,if(e<1)height(e) else 0.0)
            if(k!=null)tags+=Sent(p,e,Races.tag(view.lane(from),from),colour)
            out+=p
        }
        showing()?.let {c->
            c.field.forEachIndexed {i,k->
                if(k.has("x")) {
                    val e=if(i>=c.fresh)((now-c.at)/DROP).coerceIn(.001,1.0) else 1.0
                    val from=k.str("from")
                    val p=painted(obj("id" to "cracked-${k.opt("id")}","kind" to "kubb","team" to "A","x" to k.num("x"),"y" to k.num("y"),"z" to .075),colour(from),height(e))
                    tags+=Sent(p,e,Races.tag(view.lane(from),from),colour(from))
                    out+=p
                }
            }
        }
        sent=tags
        return out
    }
    /** A ring round each kubb that has just come down. */
    fun rings()=view.lane(me).items("field").mapNotNull {k->
        val since=now-(landed["${k.opt("id")}@${k.optLong("at")}"] ?: return@mapNotNull null)-DROP
        if(since<0 || since>RING)null else Ring(k.num("x"),k.num("y"),colour(k.str("from")),since/RING)
    }

    // ---------- the rivals'

    private fun take(id:String,lane:JSONObject,items:List<JSONObject>) {
        val p=rivals[id]
        if(p==null) {
            rivals[id]=Rival().also {it.lane=lane;it.to=items;owners(it,lane)}
            return
        }
        val was=p.lane;val before=p.to
        val owned=p.owners.toMap()
        p.lane=lane;p.to=items;owners(p,lane)
        val thrown=lane.child("last").optLong("t",-1)
        val fresh=thrown!=was.child("last").optLong("t",-1)
        if(!fresh && (p.flight!=null || before.size==items.size && before.indices.all {alike(before[it],items[it])}))return
        // (a lane not on the screen has nothing to ease from)
        p.from=if(reduced || now-p.drawn>250)null else p.shown
        p.since=now
        p.flight=null
        if(!fresh || thrown<0)return
        val late=max(0.0,(clock-thrown)/1000.0)
        if(late<=TOO_LATE)p.flight=Flight(thrown,if(late>LATE)late else 0.0,before,owned)
    }
    private fun owners(p:Rival,lane:JSONObject) {for(k in lane.items("field"))p.owners[k.opt("id").toString()]=k.str("from")}
    private fun alike(a:JSONObject,b:JSONObject)=a.opt("id")==b.opt("id") && POSE.all {abs(a.num(it,if(it=="qw")1.0 else 0.0)-b.num(it,if(it=="qw")1.0 else 0.0))<1e-6}

    /** The pieces on the pitch [n] now; null where nobody plays. */
    fun beside(n:Int)=rival(n)?.let(::stand)
    private fun stand(id:String):List<JSONObject>? {
        val p=rivals[id] ?: return null
        val flown=p.flight?.let {fly(id,p,it)}
        val ms=flown?.second ?: clock
        val whose=if(flown!=null)p.flight?.owners ?: p.owners else p.owners
        val thrown=p.lane.child("last").optLong("t",-1)
        val down=p.lane.items("field").filter {thrown>=0 && it.optLong("at")>=thrown}.associate {it.opt("id").toString() to it.optLong("at")}
        // a kubb landing now is no piece of the throw before it, though it has its id
        fun here(it:JSONObject)=down[it.opt("id").toString()]?.let {at->ms>=at} ?: false
        var list=(flown?.first ?: p.to).filter {!here(it) && (flown!=null || it.opt("id").toString() !in down)}
        val u=min(1.0,(now-p.since)/1000.0/EASE)
        list=eased(p.from,list,u*u*(3-2*u)).map {whose[it.opt("id").toString()]?.let {o->painted(it,colour(o))} ?: it}
        for(it in p.to)if(here(it)) {
            val e=min(1.0,(ms-down.getValue(it.opt("id").toString()))/DROP)
            list=list+painted(it,colour(p.owners[it.opt("id").toString()].orEmpty()),height(e))
        }
        p.shown=list
        p.drawn=now
        return list
    }
    /** The throw in the air, as it is by the race's clock, and that moment; null once it is over. */
    private fun fly(id:String,p:Rival,f:Flight):Pair<List<JSONObject>,Long>? {
        fun over():Pair<List<JSONObject>,Long>? {
            p.flight=null
            p.from=if(reduced)null else p.shown
            p.since=now
            return null
        }
        // with less motion nothing flies: the wood lies there once the throw is known
        if(reduced)return if(p.lane.optLong("known")>clock)f.before to clock else over()
        if(view.str("phase")=="over")return over()
        val c=(clock-f.t)/1000.0
        val s=max(f.s,if(f.late>0)min(c,(c-f.late)*CATCH_UP) else c)
        val r=ask(id,s)
        if(!r.has("items"))return if(r.optBoolean("pending"))(p.shown ?: f.before) to f.t else over()
        if(r.optBoolean("done"))return over()
        if(s-f.s>SKIP) {p.from=p.shown;p.since=now}
        f.s=s
        return r.items("items") to f.t+(s*1000).toLong()
    }
    /** Each of [to] eased from its own place in [from]: every baton has the one id, so one is told by where it lies. */
    private fun eased(from:List<JSONObject>?,to:List<JSONObject>,e:Double):List<JSONObject> {
        if(from==null || e>=1)return to
        val keyed=from.filter {it.str("kind")!="baton"}.associateBy {it.opt("id")}
        val batons=from.filterTo(mutableListOf()) {it.str("kind")=="baton"}
        return to.map {b->
            val a=if(b.str("kind")!="baton")keyed[b.opt("id")] else
                batons.firstOrNull {hypot(hypot(it.num("x")-b.num("x"),it.num("y")-b.num("y")),it.num("z")-b.num("z"))<.5}?.also {batons-=it}
            if(a==null)b else between(a,b,e)
        }
    }
    private fun between(a:JSONObject,b:JSONObject,e:Double):JSONObject {
        fun pose(o:JSONObject)=POSE.map {o.num(it,if(it=="qw")1.0 else 0.0)}
        val p=pose(a);val q=pose(b)
        val turn=if((3..6).sumOf {p[it]*q[it]}<0)-1 else 1
        val m=q.mapIndexed {i,v->(if(i<3)p[i] else p[i]*turn)*(1-e)+v*e}
        val n=sqrt((3..6).sumOf {m[it]*m[it]}).let {if(it==0.0)1.0 else it}
        val o=JSONObject()
        for(k in b.keys())o.put(k,b.get(k))
        POSE.forEachIndexed {i,k->o.put(k,if(i<3)m[i] else m[i]/n)}
        return o
    }

    internal companion object {
        const val DROP=420.0
        const val FROM=2.4
        const val RING=650.0
        const val FLASH=700.0
        const val CRACKS=450L
        const val SWEPT=850L
        const val OUT_STAYS=3000L
        const val EASE=.35
        const val LATE=.1
        const val CATCH_UP=1.6
        const val TOO_LATE=2.0
        const val SKIP=.3
        private val POSE=listOf("x","y","z","qw","qx","qy","qz")
        /** The cracks across the field, one for each taken (m, the thrower's view). */
        val MARKS=listOf(
            listOf(jag(-2.5,5.2,-1.9,5.5,-1.5,5.1,-.8,5.6,-.3,5.3,.3,5.9),jag(-.8,5.6,-.9,6.1,-.5,6.4)),
            listOf(jag(2.5,6.9,1.9,6.5,1.4,6.9,.8,6.3,.2,6.7,-.6,6.3),jag(1.4,6.9,1.2,7.4,1.6,7.8)),
            listOf(jag(-2.5,7.4,-1.7,7.0,-1.1,7.5,-.2,7.1,.6,7.6),jag(2.5,4.9,1.7,5.3,1.1,4.8,.5,5.2)),
        ).map {it.flatten()}
        private fun jag(vararg p:Double)=List(p.size/2) {V(p[2*it],p[2*it+1])}.zipWithNext()
        private val woods=mutableMapOf<Int,JSONObject>()
        /** A whole kubb painted in a colour: the wood's tones. */
        fun woodOf(colour:Int)=woods.getOrPut(colour) {
            fun mix(to:Int,t:Double)=listOf(16,8,0).fold(0) {rgb,s->rgb or (((colour shr s and 255)+((to shr s and 255)-(colour shr s and 255))*t).roundToInt() shl s)}
            val ink=0x16130f;val deep=mix(ink,.35);val pale=mix(0xffffff,.35)
            obj("top" to pale,"light" to colour,"shade" to deep,"end" to pale,"endShade" to deep,
                "grain" to mix(ink,.2),"grainShade" to mix(ink,.5),"ring" to deep,"bevel" to mix(0xffffff,.5))
        }
        /** A pitch nobody plays on, set up and still. */
        val STILL=(-2..2).flatMap {x->listOf(obj("id" to "b$x","kind" to "kubb","team" to "B","x" to x.toDouble(),"y" to 8.0,"z" to .075),
            obj("id" to "a$x","kind" to "kubb","team" to "A","x" to x.toDouble(),"y" to 0.0,"z" to .075))}+obj("id" to "king","kind" to "king","x" to 0.0,"y" to 4.0,"z" to .15)
        val STAKES=listOf(0.0,4.0,8.0).flatMap {y->listOf(-2.5,2.5).map {obj("id" to "s$it$y","kind" to "stake","x" to it,"y" to y,"z" to .075)}}
    }
}
