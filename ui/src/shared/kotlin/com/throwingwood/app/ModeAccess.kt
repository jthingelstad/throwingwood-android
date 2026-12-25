package com.throwingwood.app

import androidx.compose.runtime.*
import com.throwingwood.engine.*
import com.throwingwood.pitch.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Every player has every mode this app carries, signed in or not, online or offline, less
 * those the last good `GET /modes` paused (`disabled`), kept on the device. No answer, an old
 * server's or an error hides nothing. An account's own list is never asked: it is for
 * clients from before 4.0 (API.md "Modes"). */
class PublicModes(root:File) {
    private val file=Checkpoints(root,"public-modes-4")
    private var config by mutableStateOf(if(file.exists)runCatching {parse(file.read())}.getOrNull() else null)
    private data class Config(val disabled:Set<String>,val beta:Set<String>)
    /** The policy outlives this build: a mode it names that this app does not know is
     * left out, and a changed label or a new field changes nothing else. Only an answer
     * for another engine, or without a readable list of the paused, is refused. The last good one stays. */
    private fun parse(data:JSONObject):Config? {
        val known=KubbMode.entries.mapNotNull {it.variant}.toSet()
        fun list(key:String):Set<String>? {
            val a=data.optJSONArray(key) ?: return null
            return (0 until a.length()).map {a.opt(it) as? String ?: return null}.filter {it in known}.toSet()
        }
        if(data.opt("engine")!="4.1")return null
        return Config(list("disabled") ?: return null,list("beta").orEmpty())
    }
    fun update(data:JSONObject):Boolean {
        val next=parse(data) ?: return false
        config=next
        file.save(obj("engine" to "4.1",
            "disabled" to JSONArray(next.disabled.toList()),"beta" to JSONArray(next.beta.toList())))
        return true
    }
    fun disabled(mode:KubbMode)=config?.disabled?.contains(mode.id)==true
    fun beta(mode:KubbMode)=config?.beta?.contains(mode.id)==true
}

/** Anonymous installation milestones. No names, outcomes per player or input traces.
 * [returning] is whether Home offers the modes: a brand-new player sees them locked (the web's
 * docs/MODES.md "Who may open one") until a match finished here, a throw from before 4.0 or a
 * game on the account they sign in to. A throw or the lesson alone does not count; it did in
 * early 4.0 builds, and whoever those opened the modes for keeps them. */
class HandProgress(root:File,private val eligible:()->Boolean={true},private val count:(Counts.Event)->Unit) {
    private val file=Checkpoints(root,"hand-progress")
    private val state=if(file.exists)runCatching {file.read()}.getOrNull() ?: obj() else obj()
    var returning by mutableStateOf(state.optBoolean("returning"))
        private set
    /** Nothing has been thrown here: a pitch they come to says hello first (the web's firstVisit). */
    val newcomer get()=!returning && !state.has("released") && !state.optBoolean("hit")
    fun recognize(prior:Boolean) {
        // Examine pre-4.x evidence only on migration. A restart before the first
        // throw must not turn a new 4.x installation into an upgrade.
        if(state.has("returning"))return
        returning=prior
        file.save(state.put("returning",prior))
    }
    /** They have played, here or on another device. */
    fun played() {
        if(!returning) {returning=true;file.save(state.put("returning",true))}
    }
    private fun first(key:String,event:Counts.Event) {
        if(!eligible() || state.optBoolean(key))return
        file.save(state.put(key,true))
        count(event)
    }
    fun finish(hand:Boolean) {
        if(!eligible())return
        played()
        if(hand)first("finished",Counts.Event.HAND_GAME_FINISHED)
    }
    fun decision(skip:Boolean) {
        first("taught",if(skip)Counts.Event.LESSON_SKIP else Counts.Event.LESSON_DONE)
    }
    fun released(hit:Boolean) {
        if(!eligible())return
        if(state.optBoolean("hit"))return
        val n=state.optInt("released")+1
        if(n>12)return
        state.put("released",n)
        if(n==1)count(Counts.Event.HAND_STARTED)
        if(!hit)file.save(state) else first("hit",when(n) {
            1 -> Counts.Event.HIT_1
            in 2..3 -> Counts.Event.HIT_3
            in 4..6 -> Counts.Event.HIT_6
            else -> Counts.Event.HIT_12
        })
    }
}

/** Whether a new game of [mode] may start here. A paused one may only be resumed. */
internal fun GameCore.mayStart(mode:KubbMode)=localGames?.public?.disabled(mode)==false
