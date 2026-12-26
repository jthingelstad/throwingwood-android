package com.throwingwood.app

import com.throwingwood.engine.*
import com.throwingwood.renderer.*
import org.json.JSONObject
import kotlin.math.*

// Speed Kubb read for the screen, from the engine's view of a race: the web's src/modes/speed
// words.js, many-view.js, many-tips.js, verdict.js and the words of its end pages. The rules, and who
// won, are the engine's.

/** Later than any race. */
internal const val EVER=Long.MAX_VALUE

data class Callout(val text:String,val kind:String,val rank:Double,val after:Long=0,val crack:Boolean=false,val t:Long=0)

/** One callout at a time: each stays a moment, the next by rank; what is not worth the wait is dropped. */
class Callouts {
    private val queue=mutableListOf<Callout>()
    private var now:Callout?=null
    private var shown=0L
    fun push(list:List<Callout>,t:Long) {
        queue+=list.map {it.copy(t=t+it.after)}
        queue.sortWith(compareByDescending<Callout> {it.rank}.thenBy {it.t})
        while(queue.size>3)queue.removeAt(queue.lastIndex)
    }
    fun at(t:Long):Callout? {
        val age=if(now==null)EVER else t-shown
        queue.removeAll {t-it.t>if(it.rank>=3)4000 else 2500}
        val next=queue.firstOrNull {it.t<=t}
        val wait=if(next!=null && next.rank>=3 && next.rank>(now?.rank ?: 0.0))400L else 1300L
        if(next!=null && age>=wait) {queue-=next;now=next;shown=t}
        else if(age>=2600)now=null
        return now
    }
}

/** Kubb 99 taught as it is played: a few words the first time each thing matters, once each on a device. */
class RaceTips(kept:List<String>,private val keep:(List<String>)->Unit) {
    private val seen=kept.toMutableSet()
    private var tip:String?=null
    private var up=0L
    private var last=-1L
    /** [free]: nothing else stands there, and the race runs. */
    fun at(v:JSONObject,me:String?,due:Long,now:Long,free:Boolean,tx:Phrases):String {
        val dt=if(last<0)0 else min(100,now-last)
        last=now
        if(!v.isMany || me==null || !v.lane(me).isIn || !free)return ""
        up+=dt
        tip?.let {if(up>=2000 && seen.add(it))keep(seen.toList())}
        if(tip!=null && up>=5000)tip=null
        if(tip==null || tip in seen) {
            val lane=v.lane(me)
            val next=ALL.find {id->id !in seen && when(id) {
                "crack" -> lane.optInt("cracks")>0 || lane.items("field").size>=v.fieldMax-1 || Races.next(v,lane,due).crack
                "coming" -> lane.optInt("incoming")>0
                "send" -> Races.lastHit(v,me)!=null
                else -> true
            }}
            if(next!=null && next!=tip) {tip=next;up=0}
        }
        return when(tip) {
            "crack" -> tx("One kubb too many cracks your pitch. {0} cracks and you are out.",v.cracksOut)
            "coming" -> tx("Kubbs are coming to you. They land as you throw.")
            "send" -> tx("Each kubb you knock down goes to a rival.")
            "aim" -> tx("Last one standing wins.")
            else -> ""
        }
    }
    private companion object {val ALL=listOf("crack","coming","send","aim")}
}

/** Every word a race says. [name]: a lane's, for King Race. */
class RaceWords(internal val tx:Phrases,internal val name:(String)->String) {
    class Standing(val lead:Int,val words:String)
    class Head(val won:Boolean,val title:String,val why:String)

    /** A race time as a stopwatch reads it, cut and never rounded up: 42.3, 1:07.9. */
    fun clock(ms:Long?,digits:Int=1):String {
        if(ms==null)return "–"
        val t=max(0,ms)
        val m=t/60000
        val s=t/1000%60
        val part=(t%1000).toString().padStart(3,'0').take(digits)
        return (if(m>0)"$m:${s.toString().padStart(2,'0')}" else "$s")+if(digits>0)(if(tx.language=="en")"." else ",")+part else ""
    }
    fun finish(ms:Long?)=clock(ms,2)
    /** A finished time beside another: thousandths where the two would read the same. */
    fun finish(ms:Long?,other:Long?)=clock(ms,if(ms!=null && other!=null && finish(ms)==finish(other))3 else 2)

    /** Who is ahead, from [me]'s side: more down is, and level on kubbs whoever got there sooner. */
    fun standing(me:JSONObject,them:JSONObject,kubbs:Int):Standing {
        val a=Races.progress(me,kubbs);val b=Races.progress(them,kubbs)
        if(a!=b) {
            val n=abs(a-b)
            val what=if(n==1)tx("1 kubb") else tx("{0} kubbs",n)
            return if(a>b)Standing(1,tx("{0} ahead",what)) else Standing(-1,tx("{0} behind",what))
        }
        val x=me.splits().getOrNull(a-1);val y=them.splits().getOrNull(a-1)
        val ms=if(x!=null && y!=null)x-y else 0
        if(abs(ms)<100)return Standing(0,tx("level (race)"))
        val gap=tx.decimal(abs(ms)/1000.0,1)
        return if(ms<0)Standing(1,tx("{0} s ahead",gap)) else Standing(-1,tx("{0} s behind",gap))
    }
    /** A lane said whole, for a screen reader. */
    fun lane(label:String,l:JSONObject):String {
        val b=l.optInt("batons")
        val more=when {
            !l.isNull("time") -> tx(", king down")
            !l.isNull("out") -> ", "+tx("Out").lowercase(tx.locale)
            l.optBoolean("kingOpen") -> tx(", king open")
            else -> ""
        }
        val down=min(5,Races.progress(l,5))
        return if(b==1)tx("{0}: {1} of 5 kubbs down, 1 baton{2}",label,down,more) else tx("{0}: {1} of 5 kubbs down, {2} batons{3}",label,down,b,more)
    }

    // ---------- King Race's end

    fun headline(v:JSONObject,side:String,winner:String,player:String?):Head {
        val how=v.str("how")
        val won=winner.isNotEmpty() && winner==side
        val other=v.laneIds().firstOrNull {it!=side} ?: "B"
        val title=if(winner.isEmpty())tx("Dead heat") else if(winner==player)tx("You win") else tx("{0} wins",name(winner))
        if(how=="dead heat")return Head(won,title,tx("Level to the last thousandth"))
        if(how=="time")return Head(won,title,tx("Most kubbs down at {0}",clock(v.optLong("limit",300000),0)))
        if(how in listOf("last","out","early")) {
            val mine=v.lane(side).str("out");val theirs=v.lane(other).str("out")
            if(player!=null && !won && (mine=="early" || how=="early"))
                return Head(false,tx("Early king"),tx("The king fell before your {0} kubbs",v.optInt("kubbs",5)))
            if(won && (theirs=="early" || how=="early"))return Head(true,title,tx("{0} toppled the king early",name(other)))
            if(won && theirs=="left")return Head(true,title,tx("{0} left the race",name(other)))
            if(player!=null && !won && mine=="left")return Head(false,title,tx("You left the race"))
        }
        return Head(won,title,"")
    }
    /** The big number and the line under it: the player's time, or the winner's and how far they got. */
    fun time(v:JSONObject,side:String,winner:String,player:String?):Pair<String,String> {
        val other=v.laneIds().firstOrNull {it!=side} ?: "B"
        val me=v.lane(side);val them=v.lane(other)
        if(!me.isNull("time"))return finish(me.at("time"),them.at("time")) to ""
        if(!me.isNull("out"))return tx("Out") to ""
        if(v.str("how")=="time")return clock(v.optLong("limit",300000),0) to ""
        if(winner==side || them.isNull("time"))return "" to ""
        val kubbs=v.optInt("kubbs",5)
        val n=Races.progress(me,kubbs)
        val got=if(n>=kubbs)tx("Your king was open") else tx("You had {0} of {1} kubbs down",n,kubbs)
        return finish(them.at("time")) to if(player==null)"" else tx("{0}'s time. {1}.",name(other),got)
    }
    /** A lane's time at each kubb and the king, and whether it was there first. */
    fun splits(me:JSONObject,them:JSONObject)=List(6) {i->
        fun at(l:JSONObject)=l.splits().getOrNull(i) ?: if(i==5)l.at("time") else null
        val t=at(me);val o=at(them)
        finish(t,o) to (t!=null && (o==null || t<o))
    }
    fun tooClose(v:JSONObject,row:JSONObject?,side:String):Head {
        val n=v.laneIds().size
        val place=if(v.isMany)v.lane(side).optInt("place") else 0
        return Head(false,tx("Too close to call"),listOfNotNull(
            tx("Closer than the connection can tell apart, so nobody wins."),
            tx("You came {0} of {1}.",place(place),n).takeIf {place>2},
            tx(if(n==2)"You are both paid for playing." else "Everyone is paid for playing.").takeIf {(row?.optInt("chips") ?: 0)>0}).joinToString(" "))
    }

    // ---------- Kubb 99

    fun ordinal(n:Int)=tx.finish(n)
    /** A place in a sentence: some languages say the bare number there. */
    fun place(n:Int)=if(tx.language in listOf("de","da"))"$n" else ordinal(n)
    /** "Bot 4", or a person's name. */
    fun short(v:JSONObject,id:String,me:String?=null):String {
        val l=v.lane(id)
        return if(id==me)tx("You") else if(l.optBoolean("cpu"))tx("Bot {0}",Races.tag(l,id)) else l.str("name").ifEmpty {tx("Lane {0}",id)}
    }
    fun manyLane(label:String,l:JSONObject,of:Int):String {
        if(!l.isNull("out"))return tx("{0}: out",label)
        val field=l.items("field").size;val inc=l.optInt("incoming")
        return listOfNotNull(tx("{0}: {1} of 5 kubbs down",label,Races.down(l)),tx("{0} in the field",field).takeIf {field>0},
            tx("{0} of {1} cracks",l.optInt("cracks"),of),tx("{0} coming",inc).takeIf {inc>0}).joinToString(", ")
    }
    /** What the next baton brings, and a small line for the rest of what was sent. */
    fun coming(v:JSONObject,l:JSONObject,t:Long):Pair<String,String> {
        val n=Races.next(v,l,t)
        val more=listOfNotNull(tx("{0} wait",n.wait).takeIf {n.wait>0},tx("{0} in air",n.air).takeIf {n.air>0}).joinToString(", ")
        return when {
            n.crack -> tx("Next throw: crack") to more
            n.lands>0 -> tx("Next throw: {0} land{1}",n.lands,if(n.lands>1)"" else "s") to more
            n.air>0 -> tx("{0} in the air",n.air) to ""
            else -> "" to ""
        }
    }
    /** "x2", and in its last ten seconds when it next rises. */
    fun pressure(v:JSONObject,t:Long):Pair<String,String> {
        val m=v.child("many")
        val p=m.optInt("pressure",1)
        val left=(m.at("pressureNext") ?: 0)-t
        return "x$p" to if(left in 1..10000)tx("x{0} in {1} s",p+1,(left+999)/1000) else ""
    }
    private fun multi(n:Int)=if(n==2)tx("Double!") else if(n==3)tx("Triple!") else tx("{0} with one baton!",n)
    private fun upper(t:String)=t.replaceFirstChar {it.uppercase(tx.locale)}
    /** What happened between two views, what matters most first. [own]: the lane played here, or null for a watcher,
     *  who hears of everybody's cracks. */
    fun callouts(was:JSONObject,v:JSONObject,own:String?):List<Callout> {
        val me=own ?: "-"
        if(!was.isMany || !v.isMany || v.lane(me).optInt("batons")<was.lane(me).optInt("batons"))return emptyList()
        val out=mutableListOf<Callout>()
        fun add(rank:Double,kind:String,text:String) {out+=Callout(text,kind,rank)}
        val land=Races.landing(was,v,me)
        val last=v.lane(me).child("last")
        val took=last.optInt("took")
        val many=took>=2 && last.optLong("t",-1)!=was.lane(me).child("last").optLong("t",-1)
        val first=tx("Field kubbs first")
        for(id in v.laneIds()) {
            val a=was.lane(id);val b=v.lane(id)
            val cracked=b.optInt("cracks")>a.optInt("cracks")
            val gone=!b.isNull("out") && a.isNull("out")
            val by=if(cracked || gone)Races.lastFrom(v,id) else ""
            if(id==me) {
                if(gone)continue // (the end says it)
                val clear=b.optInt("clears")>a.optInt("clears")
                val blocked=land?.blocked ?: 0
                val did=listOfNotNull(tx("Cleared").takeIf {clear},tx("crack healed").takeIf {clear && a.optInt("cracks")>b.optInt("cracks")},
                    multi(took).takeIf {many && !clear && !cracked},tx("blocked {0}",blocked).takeIf {blocked>0})
                if(cracked || (land?.cracked ?: 0)>0)out+=Callout(tx("{0} · {1} left",if(did.isNotEmpty())tx("{0}, then cracked",upper(did.joinToString(", ")))
                    else tx("Field full: cracked"),v.cracksOut-b.optInt("cracks")),"bad",4.0,crack=true)
                else if(blocked>0)add(3.5,if(clear)"clear" else "block",
                    if(many && !clear)tx("{0} Blocked {1}",did[0],blocked) else upper(did.joinToString(", "))+"!")
                else if(clear)add(3.0,"clear",upper(did.joinToString(", ")))
                if((last.optJSONArray("early")?.length() ?: 0)>0 && last.optLong("t")!=a.child("last").optLong("t",-1))add(2.0,"bad",first)
            } else if(gone) {
                val mine=b.str("out")=="cracked" && by==me
                add(if(mine)3.0 else 2.0,if(mine)"good" else "out",if(mine)tx("You put {0} out",short(v,id)) else tx("{0} is out",short(v,id)))
            } else if(cracked && by==me)add(2.0,"good",tx("You cracked {0}",short(v,id)))
            else if(cracked && by.isNotEmpty() && !v.lane(me).isIn)add(2.0,"out",tx("{0} cracked {1}",short(v,by),short(v,id)))
        }
        if((land?.blocked ?: 0)>0)out.removeAll {it.text==first}
        else if(many && out.none {it.rank>=3 || it.kind=="good"}) {
            out.removeAll {it.text==first}
            add(2.5,"multi",multi(took))
        }
        fun attack(a:JSONObject)="${a.str("from")}>${a.str("to")}@${a.optLong("at")}"
        val seen=was.child("many").items("attacks").mapTo(mutableSetOf(),::attack)
        for(a in v.child("many").items("attacks").filter {attack(it) !in seen})
            if(a.str("from")==me && !many)add(1.0,"good",tx("Sent {0} to {1}",a.optInt("n"),short(v,a.str("to"))))
            else if(a.str("to")==me && v.lane(me).isIn)add(2.0,"bad",tx("{0} sent you {1}",short(v,a.str("from")),a.optInt("n")))
        if(Races.stillIn(v)==2 && Races.stillIn(was)>2 && v.lane(me).isIn)
            add(3.0,"clear",tx("Only {0} left",short(v,v.laneIds().first {it!=me && v.lane(it).isIn})))
        return out.sortedByDescending {it.rank}
    }
    fun manyHead(v:JSONObject,side:String,winner:String):Head {
        val order=Races.order(v)
        // somebody who only watched has no place in it
        if(side.isEmpty())return if(winner.isEmpty())Head(false,tx("Dead heat"),"")
            else Head(false,tx("{0} wins",short(v,winner)),tx(if(v.str("how")=="time")"Ahead when time ran out" else "The last one in"))
        val place=v.lane(side).optInt("place",order.indexOf(side)+1)
        val came=tx("You came {0} of {1}",place(place),order.size)
        return when(winner) {
            side -> Head(true,tx("You win"),tx(if(v.str("how")=="time")"Ahead when time ran out" else "The last one in"))
            "" -> Head(false,tx("Dead heat"),came)
            else -> Head(false,tx("{0} wins",short(v,winner)),came)
        }
    }
    /** The player is out and the others race on: the place is final. */
    fun outHead(v:JSONObject,side:String)=Head(false,tx("You're out"),tx("You came {0} of {1}",place(Races.place(v,side)),v.laneIds().size))
    /** Why a lane went out, where it was not its cracks. */
    fun out(l:JSONObject)=when(l.str("out")) {"early"->tx("Early king");"left"->tx("Left (race)");else->null}
}
