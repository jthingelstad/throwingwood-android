package com.throwingwood.pitch

import com.throwingwood.engine.*
import org.json.JSONArray
import org.json.JSONObject

/**
 * The badge levels one finished match earned, worked out here from the engine's facts with no
 * wait for the api (the web's src/net/badges.js `badgeMoment`): the api counts a match only
 * once it has checked it, often after the end card is up. Only the badges a match's own facts
 * add up; the ones counted across matches are the api's and show in the badge book.
 */
object BadgeGains {
    data class Gain(val id:String,val name:String,val level:String)
    /** How many of a badge, and its level 0 to 3. */
    data class Had(val count:Int,val level:Int)
    class Result(val gains:List<Gain>,val after:Map<String,Had>)

    private val LEVELS=listOf("beginner","club","pro")
    private val FAMILIES=setOf("throws","matches")
    /** The most wins in a row over every match: one match cannot tell. */
    private val NOT_ADDED=setOf("winStreak")
    private fun JSONObject.list(key:String)=optJSONArray(key).let { a-> (0 until (a?.length() ?: 0)).mapNotNull { a?.optJSONObject(it) } }

    /** What the api's `account/badges` says the player has. */
    fun known(answer:JSONObject)=answer.list("badges").associate { b->
        val level=b.str("level")
        b.str("id") to Had(b.optInt("count"),if(level=="one")1 else LEVELS.indexOf(level)+1)
    }
    /** The more of the two: the api's list may be older than a match just counted here. */
    fun more(a:Map<String,Had>,b:Map<String,Had>)=(a.keys+b.keys).associateWith { id->
        Had(maxOf(a[id]?.count ?: 0,b[id]?.count ?: 0),maxOf(a[id]?.level ?: 0,b[id]?.level ?: 0))
    }
    /**
     * [match] is a replay's inputs ({ start | setup, h0, log }) and [engine] one no board uses:
     * the match is played again on it. The seat is [side] and [seat] (from 1), or with no side
     * the one person on this device. Null when the match has no facts.
     */
    fun of(engine:Lua,match:JSONObject,where:String,date:String,known:Map<String,Had>,side:String?=null,seat:Int=0):Result? {
        val facts=engine.call("badges.facts",JSONObject(match.toString()).put("where",where).put("date",date))
        if(!facts.optBoolean("ok"))return null
        val mine=facts.list("seats").firstOrNull {
            !it.optBoolean("bot") && !it.optBoolean("kid") && (side==null || it.str("side")==side && it.optInt("seat")==seat)
        } ?: return null
        val counted=engine.call("badges.count",obj("matches" to JSONArray(listOf(mine)))).list("badges").associateBy { it.str("id") }
        val after=known.toMutableMap()
        val gains=mutableListOf<Gain>()
        for(badge in engine.call("badges.list",obj()).list("badges")) {
            val id=badge.str("id")
            val n=counted[id]?.optInt("count") ?: 0
            if(badge.str("family") !in FAMILIES || id in NOT_ADDED || n<=0)continue
            val had=known[id] ?: Had(0,0)
            val count=had.count+n
            val reached=LEVELS.indexOfLast { val at=badge.child("levels").optInt(it);at>0 && count>=at }+1
            val level=maxOf(had.level,reached)
            after[id]=Had(count,level)
            if(level>had.level)gains+=Gain(id,badge.str("name"),LEVELS[level-1])
        }
        return Result(gains,after)
    }
}
