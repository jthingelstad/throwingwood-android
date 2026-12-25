package com.throwingwood.renderer

import com.throwingwood.engine.*
import org.json.JSONObject
import kotlin.math.*

// A race read from the engine's view of it, with no words: the web's modes/speed many-view.js and
// verdict.js. The rules, and who won, are the engine's.

/** The rivals' colours, in lane order; the player's own lane is gold. */
private val RIVALS=intArrayOf(0x3b82f6,0xf08a24,0x8b5cf6,0x12a5a0,0xe64f9c,0x8a5a3c,0x64748b)
fun JSONObject.lane(id:String)=child("lanes").child(id)
fun JSONObject.laneIds()=child("lanes").keys().asSequence().sorted().toList()
val JSONObject.isIn get()=length()>0 && isNull("out") && isNull("time")
val JSONObject.isMany get()=has("many") && !isNull("many")
val JSONObject.cracksOut get()=child("many").optInt("cracksOut",3)
val JSONObject.fieldMax get()=child("many").optInt("fieldMax",5)
fun JSONObject.splits()=optJSONArray("splits")?.let {a->List(a.length()) {a.optLong(it)}}.orEmpty()
fun JSONObject.at(key:String)=if(isNull(key))null else optLong(key)

private val NUMERALS=listOf("II","III","IV","V","VI","VII","VIII")
/** Names told apart as the lobby does it: the second "Lucky Larch" is "Lucky Larch II". Done twice it changes nothing. */
fun apart(names:List<String>):List<String> {
    val seen=mutableMapOf<String,Int>()
    return names.map {name->
        val k=if(name.isBlank())1 else seen.merge(name,1,Int::plus)!!
        name+if(k<2)"" else " "+(NUMERALS.getOrNull(k-2) ?: "$k")
    }
}

/** What a lane's next baton brings: kubbs that land, or crack its field, and those that wait or are in the air. */
class NextBaton(val lands:Int,val crack:Boolean,val wait:Int,val air:Int)
class Landing(val blocked:Int,val cracked:Int,val kept:List<String>,val stood:List<String>,
    /** The kubbs that stood there still, as the lane had them. */
    val field:List<JSONObject>)
/** What the views say, with no words. */
object Races {
    fun progress(lane:JSONObject,kubbs:Int)=max(lane.splits().size,kubbs-lane.optInt("left",kubbs))
    fun down(lane:JSONObject)=(5-lane.optInt("left",5)).coerceIn(0,5)
    /** [me]: the lane this device races in, or null for a watcher, for whom the eighth lane is the gold one. */
    fun colour(v:JSONObject,id:String,me:String?)=if(id==me)0xffd23f else RIVALS.getOrElse(max(0,v.laneIds().filter {it!=me}.indexOf(id))) {0xffd23f}
    /** Two people with one name in Kubb 99, told apart in the order of their lanes in the view itself. */
    fun tellApart(v:JSONObject):JSONObject {
        if(!v.isMany)return v
        val people=v.laneIds().map(v::lane).filter {!it.optBoolean("cpu") && it.str("name").isNotEmpty()}
        apart(people.map {it.str("name")}).forEachIndexed {i,name->people[i].put("name",name)}
        return v
    }
    /** A rival in a letter or two: a computer's number, a person's initials. */
    fun tag(lane:JSONObject,id:String):String {
        val name=lane.str("name").trim()
        if(lane.optBoolean("cpu"))return name.takeLastWhile(Char::isDigit).ifEmpty {"1"}
        val nth=NUMERALS.indexOf(name.substringAfterLast(' ',""))
        if(nth>=0)return name.substring(0,name.offsetByCodePoints(0,1)).uppercase()+(nth+2)
        return name.split(Regex("\\s+")).joinToString("") {it.take(it.codePoints().findFirst().let {c->if(c.isPresent)Character.charCount(c.asInt) else 0})}.take(2).uppercase().ifEmpty {id}
    }
    fun stillIn(v:JSONObject)=v.laneIds().count {v.lane(it).isIn}
    fun next(v:JSONObject,lane:JSONObject,t:Long):NextBaton {
        var due=0;var air=0
        if(lane.isIn)for(w in lane.items("waiting"))if(w.optLong("at")>t)air+=w.optInt("n") else due+=w.optInt("n")
        val n=min(due,v.child("many").optInt("landMax",2))
        val room=max(0,v.fieldMax-lane.items("field").size)
        val crack=n>room && t>=v.child("many").optLong("graceUntil")
        return NextBaton(if(crack)n else min(n,room),crack,due-n,air)
    }
    /** Who sent the kubbs waiting for a lane, one a kubb, in the order they land. */
    fun waiting(lane:JSONObject)=lane.items("waiting").flatMap {w->List(w.optInt("n")) {w.str("from")}}
    /** 2 when what lands next would put the lane out, 1 with one crack left, else 0. */
    fun danger(v:JSONObject,id:String,t:Long):Int {
        val lane=v.lane(id)
        return if(!lane.isIn || v.cracksOut-lane.optInt("cracks")>1)0 else if(next(v,lane,t).crack)2 else 1
    }
    /** The rivals, the one in most trouble first; those out last, the latest first. */
    fun byTrouble(v:JSONObject,me:String)=v.laneIds().filter {it!=me}.sortedWith(
        compareByDescending<String> {v.lane(it).isIn}
            .thenByDescending {if(v.lane(it).isIn)0 else v.lane(it).optLong("outAt")}
            .thenByDescending {if(v.lane(it).isIn)v.lane(it).optInt("cracks") else 0}
            .thenByDescending {if(v.lane(it).isIn)v.lane(it).items("field").size+v.lane(it).optInt("incoming") else 0}
            .thenBy {it})
    fun lastHit(v:JSONObject,id:String)=v.child("many").items("attacks").lastOrNull {it.str("from")==id}
    /** The rivals whose kubbs are in the air at [id]. */
    fun attackers(v:JSONObject,id:String,t:Long)=if(!v.lane(id).isIn)emptySet() else
        v.child("many").items("attacks").filter {it.str("to")==id && it.optLong("at")>t}.mapTo(mutableSetOf()) {it.str("from")}
    fun lastFrom(v:JSONObject,id:String):String {
        v.lane(id).str("by").ifEmpty {null}?.let {return it}
        v.items("events").lastOrNull {it.str("kind")=="crack" && it.str("lane")==id}?.str("by")?.ifEmpty {null}?.let {return it}
        val list=v.child("many").items("attacks").filter {it.str("to")==id}.sortedWith(compareBy({it.optLong("at")},{it.str("from")}))
            .flatMap {a->List(a.optInt("n")) {a.str("from")}}
        return list.getOrNull(list.size-v.lane(id).optInt("incoming")-1).orEmpty()
    }
    /** What became of the kubbs sent to [me] with the baton it threw between two views. */
    fun landing(was:JSONObject,v:JSONObject,me:String):Landing? {
        val a=was.lane(me);val b=v.lane(me)
        if(!was.isMany || !v.isMany || b.optInt("batons")!=a.optInt("batons")+1 || b.str("out")=="early")return null
        val max=v.fieldMax
        val cleared=b.optInt("clears")>a.optInt("clears")
        val last=b.child("last")
        val hit=last.optJSONArray("field")?.let {f->List(f.length()) {f.opt(it).toString()}}.orEmpty().toSet()
        val field=if(cleared)emptyList() else a.items("field").filter {it.opt("id").toString() !in hit}
        val kept=field.map {it.str("from")}
        val cracked=max(0,b.optInt("cracks")-max(0,a.optInt("cracks")-if(cleared)1 else 0))
        val now=b.items("field").size
        val out=!b.isNull("out")
        val landed=(if(out)cracked-1 else cracked)*max+cracked+now-kept.size
        fun sent(view:JSONObject)=view.child("many").items("attacks").filter {it.str("to")==me}
        val list=sent(v).flatMap {x->List(x.optInt("n")) {x.str("from")}}
        val first=sent(was).sumOf {it.optInt("n")}-a.optInt("incoming")
        val took=if(out)null else list.size-b.optInt("incoming")-first
        val downed=cleared || last.optInt("took")>0
        val lost=!cleared && now>=max && last.optLong("t")<v.child("many").optLong("graceUntil")
        val blocked=if(took==null || !downed)0 else
            max(0,if(lost)min(took,last.optInt("took")*v.child("many").optInt("pressure",1)) else took-landed)
        val own=list.drop(max(0,first+blocked))
        return Landing(blocked,cracked,kept,own.take(max(0,if(cracked>0)max-kept.size else landed)),field)
    }
    /** The lanes in finishing order. */
    fun order(v:JSONObject):List<String> {
        val all=v.laneIds()
        val given=v.optJSONArray("order")?.let {a->List(a.length()) {a.optString(it)}}.orEmpty().filter {it in all}.distinct()
        if(given.size==all.size)return given
        return all.sortedByDescending {id->
            val l=v.lane(id)
            when {
                v.str("winner")==id -> Double.MAX_VALUE
                !l.isNull("place") -> 1e13-l.optInt("place")
                !l.isNull("out") -> l.optDouble("outAt",0.0)
                else -> 1e12-l.optInt("cracks")
            }
        }
    }
    /** The two rivals on the pitches beside yours, left and right: the nearest lanes still in, counting round.
     *  [was]: the pair before, where a rival stays while it is in. */
    fun beside(v:JSONObject,me:String,was:List<String?> = emptyList()):List<String?> {
        val all=v.laneIds();val at=all.indexOf(me);val n=all.size
        fun live(id:String)=v.lane(id).isIn
        val pair=arrayOf(was.getOrNull(0)?.takeIf(::live),was.getOrNull(1)?.takeIf(::live))
        for((i,step) in listOf(1 to 1,0 to -1))if(pair[i]==null)
            pair[i]=(1 until n).map {all[(at+step*it).mod(n)]}.firstOrNull {live(it) && it !in pair}
        return List(2) {pair[it] ?: was.getOrNull(it)}
    }
    fun place(v:JSONObject,id:String)=v.lane(id).optInt("place",stillIn(v)+1)
    /** A race between people, where only the server can say whether the connection alone decided it. */
    fun people(v:JSONObject)=v.laneIds().count {!v.lane(it).optBoolean("cpu")}>1
    fun mayBeTooClose(v:JSONObject):Boolean {
        val lanes=v.laneIds().map(v::lane)
        return people(v) && when {
            v.isMany || v.str("how")=="out" -> lanes.all {!it.isNull("out")}
            v.str("how")=="time" -> lanes.all {it.isNull("out")}
            else -> lanes.all {!it.isNull("time")}
        }
    }
}
