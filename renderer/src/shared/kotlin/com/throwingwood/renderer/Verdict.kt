package com.throwingwood.renderer

import com.throwingwood.engine.*
import org.json.JSONObject

/** Recording.words puts the reason for a miss first. Display only what
 * the engine scored. In a throw for first each side sees its own grades. [mode] is the
 * game mode's state the throw left, with what it caused there; null in Kubb. */
data class Verdict(val flag:String,val off:List<String>,val on:List<String>,val mode:JSONObject?=null,
    /** How far from its target it came to rest, the engine's words. */
    val rest:String="",
    /** The throw for first: who goes first, or why it is thrown again, and how near each baton came. */
    val opening:JSONObject?=null) {
    companion object {
        /** [own]: this player threw it. How it was thrown is said to nobody else. */
        fun from(result:JSONObject,fallback:String,viewer:String?=null,own:Boolean=true):Verdict? {
            val togo=result.optBoolean("togo")
            val mine=if(togo)viewer?.let(result::child) else result.takeIf {own}
            val v=mine?.child("verdicts") ?: obj()
            val off=mutableListOf<String>()
            val on=mutableListOf<String>()
            fun grade(key:String,good:String,label:String=good) {
                val word=v.str(key)
                if(word==good)on.add(label) else if(word.isNotBlank())off.add(word)
            }
            grade("power","ON","POWER ON")
            if(v.str("release")=="ON TIME")grade("release","ON TIME") else grade("release","ON","ARC ON")
            grade("steady","STEADY")
            grade("side","STRAIGHT")
            val flag=result.str("flag").ifBlank {result.child("ruling").str("short",fallback)}
            val opening=result.takeIf {togo && it.has("how")}
            return if(flag.isBlank() && on.isEmpty() && off.isEmpty() && opening==null)null
                else Verdict(flag,off,on,rest=if(togo)mine?.str("rest").orEmpty() else result.str("restText"),opening=opening)
        }
    }
}
