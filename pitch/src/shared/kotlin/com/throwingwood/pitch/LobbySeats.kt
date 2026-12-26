package com.throwingwood.pitch

import org.json.JSONObject
import kotlin.random.Random

/** Who sits where in a Kubb lobby, as the web lays it out (its src/ui/lobby-words.js `seatPlan`). */
object LobbySeats {
    val SIDES=listOf(1,2,3,6)
    const val TEAM_MAX=6
    /** How many seats a side shows: the host's Sides, the document's own `sides`. */
    fun sidesOf(doc:JSONObject)=doc.optInt("sides",1).takeIf {it in SIDES} ?: 1

    /** [seats] is each side's players in throwing order, then null for each open seat; [open] the seats PLAY
     *  waits for (on a side somebody sits on); [empty] the sides nobody sits on, which a bot plays. */
    class Plan(val seats:Map<String,List<String?>>,val open:Int,val empty:List<String>)
    /** [unseated]: this player has no seat yet, and is given one to tap on any side with room. */
    fun plan(ids:Map<String,List<String>>,sides:Int,unseated:Boolean):Plan {
        var open=0
        val empty=mutableListOf<String>()
        val seats=listOf("A","B").associateWith {side->
            val here=ids[side].orEmpty()
            var free=maxOf(0,minOf(TEAM_MAX,sides)-here.size)
            if(here.isEmpty())empty+=side else open+=free
            if(unseated && free==0 && here.size<TEAM_MAX)free=1
            here+List(free) {null}
        }
        return Plan(seats,open,empty)
    }
    /** The same people and bots dealt again, each side keeping its size. */
    fun shuffled(ids:Map<String,List<String>>,random:Random=Random):Map<String,List<String>> {
        val all=(ids["A"].orEmpty()+ids["B"].orEmpty()).shuffled(random)
        val n=ids["A"].orEmpty().size
        return mapOf("A" to all.take(n),"B" to all.drop(n))
    }
}
