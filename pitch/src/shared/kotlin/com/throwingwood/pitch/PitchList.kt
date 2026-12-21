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

    /**
     * A row's live action, as the web's rowAction: JOIN a house or a pitch with players and a
     * free seat, WATCH a full one playing, else OPEN its card. Two of the iPhone's: a pitch
     * with a PIN opens its card first, and a house always has a door.
     */
    fun action(p:JSONObject):String {
        if (p.optBoolean("pin")) return "OPEN"
        val house=p.optBoolean("house")
        val free=if(p.isNull("free")) null else p.optInt("free")
        return when {
            (house || p.optInt("players")>0) && (free?.let { it>0 } ?: house) -> "JOIN"
            free==0 && p.str("state") in listOf("playing","match") -> "WATCH"
            house -> "JOIN"
            else -> "OPEN"
        }
    }
}
