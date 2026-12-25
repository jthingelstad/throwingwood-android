package com.throwingwood.renderer

import com.throwingwood.engine.*
import org.json.JSONObject

/** Recording.words puts the reason for a miss first. Display only what
 * the engine scored. In a throw for first each side sees its own grades. [mode] is the
 * game mode's state the throw left, with what it caused there; null in Kubb. */
data class Verdict(val flag:String,val off:List<String>,val on:List<String>,val mode:JSONObject?=null,
    /** How far from its target it came to rest, the engine's words. */
    val rest:String="") {
    companion object {
        fun from(result:JSONObject,fallback:String,viewer:String?=null):Verdict? {
            val own=if(result.optBoolean("togo"))viewer?.let(result::child) else result
            val v=own?.child("verdicts") ?: obj()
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
            return if(flag.isBlank() && on.isEmpty() && off.isEmpty())null else Verdict(flag,off,on,rest=if(result.optBoolean("togo"))own?.str("rest").orEmpty() else result.str("restText"))
        }
    }
}
