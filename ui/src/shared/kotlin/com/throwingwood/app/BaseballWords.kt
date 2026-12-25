package com.throwingwood.app

import com.throwingwood.engine.*
import com.throwingwood.renderer.*
import org.json.JSONObject

/** Every word Baseball Kubb says, from the engine's view of it, the need and the two sides' names: the web's
 *  src/modes/baseball/words.js. */
class BaseballWords(private val tx:Phrases,private val m:Messages,private val name:(String)->String) {
    class Flash(val word:String,val sub:String,val tone:String,val ms:Int)
    class Mark(val mark:String,val tone:String,val text:String)
    class Card(val eyebrow:String?,val title:String,val rows:List<Mark>,val go:String,val long:Boolean)
    class Finish(val won:String,val title:String,val line:String)

    private fun half(v:JSONObject)=tx.half(tx(if(v.str("half")=="bottom")"Bottom" else "Top"),v.optInt("inning",1))
    /** "Bottom of the 5th", in a sentence of its own. */
    private fun halfOf(v:JSONObject)=tx("{0} of the {1}",tx(if(v.str("half")=="bottom")"Bottom" else "Top"),tx.place(v.optInt("inning",1)))
    private fun count(n:Int)=if(n in counts.indices)tx(counts[n]) else "$n"
    private fun many(n:Int,one:String)=count(n)+" "+tx(if(n==1)one else one+"s")
    private fun cap(t:String)=t.replaceFirstChar {it.uppercase(tx.locale)}

    /** The line under the score: the half and who does what. */
    fun status(v:JSONObject,need:JSONObject?):String {
        when(v.str("phase")) {
            "lag" -> return tx("The lag · closest to the king wins it")
            "choose" -> return tx("{0} won the lag",name(v.str("chooser","A")))
            "over" -> return tx("Final")
        }
        val bat=batting(v)
        val up=name(bat)
        if(v.str("phase")=="throwoff")return tx("Throw-off, round {0} · {1}",v.child("throwoff").optInt("round",1),up)
        val half=half(v)
        val side=need?.str("side").orEmpty().ifEmpty {other(bat)}
        if(need?.str("kind")=="raise")return tx("{0} · {1} raises",half,name(side))
        if(v.str("phase")=="place")return tx("{0} · {1} places a kubb",half,name(v.child("place").str("side",bat)))
        if(need?.str("kind")=="punish")return tx("{0} · {1} places a kubb",half,name(side))
        val s=need?.child("setup") ?: obj()
        return when {
            s.str("kind")=="toss" -> if(s.optInt("of")>0)tx("{0} · {1} inkasts, {2} of {3}",half,up,s.optInt("n"),s.optInt("of"))
                else tx("{0} · {1} inkasts",half,up)
            s.optBoolean("kingShot") -> tx("{0} · {1}, at the king",half,up)
            v.optInt("strikes")==2 -> tx("{0} · {1}, one strike to go",half,up)
            else -> tx("{0} · {1} at bat",half,up)
        }
    }
    /** The lag, once its winner has chosen: who won it and what they took. */
    fun lag(chooser:String,v:JSONObject)=if(chooser.isEmpty())tx("{0} bats first",name(v.str("away")))
        else tx("{0} won the lag and bats {1}",name(chooser),tx(if(chooser==v.str("away"))"first" else "last"))

    /** One event of a throw said big over the pitch, or null for one that is not. */
    fun flash(e:JSONObject,v:JSONObject):Flash? {
        val events=v.items("events")
        val half=events.firstOrNull {it.str("kind")=="half"}
        val side=e.str("side")
        return when(e.str("kind")) {
            "run" -> {
                val n=e.optInt("count",1)
                val inning=half?.optInt("runs") ?: v.child("line").child(side).optJSONArray("innings")?.let {a->
                    (a.length()-1 downTo 0).firstOrNull {!a.isNull(it)}?.let(a::optInt)} ?: 0
                Flash(if(n==1 && tx.language=="en")tx("Run!") else m("baseball.runs","count" to n)+"!",
                    if(inning>n)tx("+{0} · {1} this inning",n,inning) else "${name(side)} +$n","good",if(n>1)1500 else 1200)
            }
            "king" -> Flash(tx("King!"),tx(if(e.optBoolean("rebound"))"On the rebound · +1 run · +1 king" else "+1 run · +1 king"),
                "good",if(e.optBoolean("rebound"))2000 else 1700)
            "early" -> Flash(tx("Early king"),tx("{0} gets a run and a king",name(e.str("to").ifEmpty {other(side)})),"bad",2400)
            "strike" -> {
                val why=when(e.str("why")) {
                    "king" -> tx("Missed the king")
                    "illegal" -> tx("Not a legal throw")
                    "base" -> tx("Clear the field kubbs first. The base stands again")
                    else -> null
                }
                val n=e.optInt("n")
                // the last baton of a half: the half's own word says so
                Flash(tx("Strike {0}",n),why ?: if(n>=3)tx("Side retired") else if(half!=null)"" else if(n==2)tx("One more ends the half") else tx("Two left"),
                    "bad",if(why!=null)1900 else 1100)
            }
            "returned" -> {
                val order=e.str("why")=="order"
                // with a strike, the strike says it, unless this one has its own reason
                if(!order && events.any {it.str("kind")=="strike"})null
                else if(order)Flash(tx("No run"),tx("The baton hit the base before the last field kubb. It stands again"),"note",2400)
                else Flash(tx("Too soon"),tx("Clear the field kubbs first. The base stands again"),"note",1900)
            }
            "refill" -> Flash(tx("Six more"),tx("The last inning never runs dry"),"note",1300)
            "half" -> if(e.str("why")=="walkoff")Flash(tx("Walk-off!"),tx("{0} wins it in the last inning",name(side)),"good",2200) else null
            "throwoff" -> when {
                e.str("result").isNotEmpty() -> {
                    val hit=e.str("result")=="hit"
                    val says=if(side==v.str("away"))tx(if(hit)"{0} needs one to stay in it" else "{0} can win it with a hit",name(home(v)))
                        else tx(if(events.any {it.str("kind")=="final"})"That settles it" else "Still tied")
                    Flash(tx(if(hit)"Hit!" else "Miss"),says,if(hit)"good" else "bad",1600)
                }
                e.optInt("round")>1 -> Flash(tx("Round {0}",e.optInt("round")),tx("All square. One baton each again"),"note",1500)
                else -> null
            }
            else -> null
        }
    }

    /** The card when a half is over and the game goes on. [v] is already the next half's. */
    fun between(e:JSONObject,v:JSONObject,need:JSONObject):Card? {
        val events=v.items("events")
        if(events.any {it.str("kind")=="final"})return null
        val tied=events.any {it.str("kind")=="throwoff"}
        val n=innings(v)
        val early=events.firstOrNull {it.str("kind")=="early"}
        // field kubbs left standing: the side that defended places them next, then throws
        val left=if(v.str("phase")=="place")v.child("place").optInt("left") else 0
        val bottom=e.str("side")!=v.str("away")
        val inning=if(bottom && !tied)v.optInt("inning")-1 else v.optInt("inning")
        val who=name(e.str("side"))
        val next=name(batting(v))
        val setup=need.child("setup")
        val inkast=if(setup.str("kind")=="toss")setup.optInt("of") else 0
        val runs=e.optInt("runs")
        val rows=mutableListOf(Mark("$runs",if(runs>0)"run" else "wood",
            if(runs>0)tx("{0} for {1} this half.",cap(many(runs,"run")),who) else tx("No runs for {0} this half.",who)))
        if(early!=null)rows+=Mark("K","run",tx("The king fell before its time: {0} gets a run and a king, and the pitch stands again.",
            name(early.str("to").ifEmpty {other(early.str("side"))})))
        if(tied) {
            rows+=Mark("1","next",tx("Runs and kings are level. One baton each at the other baseline, {0} first. A hit beats a miss.",name(v.str("away"))))
            return Card(tx("Tied after {0}",count(n)),tx("Throw-off"),rows,tx("Throw-off"),true)
        }
        rows+=if(left>0)Mark("$left","next",if(left==1)tx("One field kubb was left standing. {0} places it on the baseline, then bats.",next)
                else tx("{0} field kubbs were left standing. {1} places them on the baseline, then bats.",cap(count(left)),next))
            else if(inkast>0)Mark("$inkast","next",tx("{0} inkasts {1}, then bats.",next,many(inkast,"kubb")))
            else Mark("0","next",tx("Nothing to inkast. {0} bats right away.",next))
        if(v.optBoolean("unlimited") && !bottom==(v.str("half")=="bottom") && v.optInt("inning")==n)rows+=Mark("$n","note",
            if(v.str("half")=="top")tx("The last inning never runs dry: batons keep coming until three strikes.") else needs(v))
        return Card(if(early!=null)tx("Early king") else when(e.str("why")) {
                "strikes" -> tx("Three strikes")
                "batons" -> tx("Six batons thrown")
                "king" -> tx("The king fell too soon")
                "early" -> tx("Early king")
                else -> null
            },tx("{0} of the {1}",tx(if(bottom)"End" else "Middle"),tx.place(inning)),rows,halfOf(v),
            // a half with nothing to read is over sooner
            runs>0 || left>0 || early!=null || v.optInt("inning")==n)
    }
    /** What home needs in the bottom of the last inning. */
    private fun needs(v:JSONObject):String {
        val h=home(v)
        val behind=v.child("line").child(v.str("away")).optInt("R")-v.child("line").child(h).optInt("R")
        return if(behind>0)tx("{0} needs {1} to tie and {2} to win. No limit on batons.",name(h),count(behind),count(behind+1))
            else tx("Tied. The next run wins it for {0}. No limit on batons.",name(h))
    }

    /** Who won the game and how, for the final's page. */
    fun finish(v:JSONObject,winner:String,me:String?):Finish {
        val final=v.items("events").firstOrNull {it.str("kind")=="final"}
        val line=v.child("line")
        fun of(side:String,key:String)=line.child(side).optInt(key)
        val won=final?.str("winner").orEmpty().ifEmpty {winner}.ifEmpty {if(of("A","R")>=of("B","R"))"A" else "B"}
        val lost=other(won)
        val r=of(won,"R");val l=of(lost,"R")
        val n=innings(v)
        val who=if(won==me)tx("You win") else tx("{0} wins",name(won))
        val title=tx("{0} {1} to {2}",who,r,l)
        return when(v.str("how").ifEmpty {final?.str("how").orEmpty()}) {
            "resigned" -> Finish(won,who,tx("{0} resigned in the {1}.",if(lost==me)tx("You") else name(lost),tx.place(v.optInt("inning",1))))
            "throwoff" -> Finish(won,tx("{0} the throw-off",who),tx("Tied {0} to {1} after {2}, and level on kings. Settled in round {3}.",
                r,l,count(n),v.child("throwoff").optInt("round",1)))
            "kings" -> Finish(won,tx("{0} on kings",who),tx("Tied {0} to {1} after {2}. {3} to {4} settles it.",
                r,l,count(n),cap(many(of(won,"K"),"king")),count(of(lost,"K"))))
            "walkoff" -> Finish(won,title,tx("A walk-off in the bottom of the {0}.",tx.place(n)))
            else -> Finish(won,title,if(v.str("half")=="top")tx("Home led after the top of the {0}, so the bottom was not needed.",tx.place(n))
                else tx("{0} full innings.",cap(count(n))))
        }
    }

    companion object {
        private val counts=listOf("no","one","two","three","four","five","six","seven","eight","nine","ten")
        fun other(side:String)=if(side=="A")"B" else "A"
        fun home(v:JSONObject)=other(v.str("away","A"))
        fun innings(v:JSONObject)=v.optInt("innings").takeIf {it>0} ?: 6
        /** The side at bat: away in the top, home in the bottom, and in a throw-off away until it has thrown. */
        fun batting(v:JSONObject)=if(v.str("phase")=="throwoff" && v.has("throwoff"))
                if(v.child("throwoff").str(v.str("away")).isEmpty())v.str("away") else home(v)
            else if(v.str("half")=="bottom")home(v) else v.str("away","A")
    }
}
