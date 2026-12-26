package com.throwingwood.pitch

import com.throwingwood.engine.*
import org.json.JSONObject

/** The pitch directory's rows (the web's src/net/pitch-list.js), checked against social-contract.json. */
object PitchList {
    /** A next page after [previous]: a pitch already listed stays where it was (the web's appendRows). */
    fun append(previous:List<JSONObject>,incoming:List<JSONObject>):List<JSONObject> {
        val seen=previous.map { it.str("code") }.toMutableSet()
        return previous+incoming.filter { seen.add(it.str("code")) }
    }

    /** The list names one copy of each house, the one a newcomer should open: any copy is the house's twelve
     *  letters, and two more past the first (the web's sameHouse). */
    fun sameHouse(listed:String,code:String)=listed==code || (code.length==12 || code.length==14) && listed.take(12)==code.take(12)

    /** The word a row says when it opens the pitch's card: the contract's `pitchCard.open`. */
    const val OPEN="OPEN"

    /**
     * A row's live action, as the web's rowAction: JOIN a house or a pitch with players and a
     * free seat, WATCH a full one playing, else OPEN (a full idle house too, as on the web).
     * One of the iPhone's: a pitch with a PIN opens its card first.
     */
    fun action(p:JSONObject):String {
        if (p.optBoolean("pin")) return OPEN
        val house=p.optBoolean("house")
        val free=if(p.isNull("free")) null else p.optInt("free")
        return when {
            (house || p.optInt("players")>0) && (free?.let { it>0 } ?: house) -> "JOIN"
            free==0 && p.str("state") in listOf("playing","match") -> "WATCH"
            else -> OPEN
        }
    }
}
