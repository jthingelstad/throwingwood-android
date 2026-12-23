package com.throwingwood.app

import androidx.compose.runtime.*
import com.throwingwood.engine.*
import com.throwingwood.pitch.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Only a validated public response can grant offline play. Never serialize
 * account.modes here, including on sign out or after an unsuccessful fetch. */
class PublicModes(root:File) {
    private val file=Checkpoints(root,"public-modes-4")
    private var config by mutableStateOf(if(file.exists)runCatching {parse(file.read())}.getOrNull() else null)
    private data class Config(val public:Set<String>,val disabled:Set<String>,val beta:Set<String>)
    /** The policy outlives this build: a mode it names that this app does not know is
     * left out, and a changed label or a new field changes nothing else. Only an answer
     * for another engine, or without readable lists, is refused. The last good one stays. */
    private fun parse(data:JSONObject):Config? {
        val known=KubbMode.entries.mapNotNull {it.variant}.toSet()
        fun list(key:String):Set<String>? {
            val a=data.optJSONArray(key) ?: return null
            return (0 until a.length()).map {a.opt(it) as? String ?: return null}.filter {it in known}.toSet()
        }
        if(data.opt("engine")!="4.1")return null
        return Config(list("public") ?: return null,list("disabled") ?: return null,list("beta").orEmpty())
    }
    fun update(data:JSONObject):Boolean {
        val next=parse(data) ?: return false
        config=next
        file.save(obj("engine" to "4.1","public" to JSONArray(next.public.toList()),
            "disabled" to JSONArray(next.disabled.toList()),"beta" to JSONArray(next.beta.toList())))
        return true
    }
    fun allows(mode:KubbMode,privateAccess:Boolean=false):Boolean {
        if(mode==KubbMode.KUBB)return true
        val current=config ?: return privateAccess
        return mode.id !in current.disabled && (privateAccess || mode.id in current.public)
    }
    fun disabled(mode:KubbMode)=config?.disabled?.contains(mode.id)==true
    fun beta(mode:KubbMode)=config?.beta?.contains(mode.id)==true
}

/** Anonymous installation milestones. No names, outcomes per player or input traces. */
class HandProgress(root:File,private val eligible:()->Boolean={true},private val count:(Counts.Event)->Unit) {
    private val file=Checkpoints(root,"hand-progress")
    private val state=if(file.exists)runCatching {file.read()}.getOrNull() ?: obj() else obj()
    var returning by mutableStateOf(state.optBoolean("returning"))
        private set
    fun recognize(prior:Boolean) {
        // Examine pre-4.x evidence only on migration. A restart before the first
        // completed game must not turn a new 4.x installation into an upgrade.
        if(state.has("returning"))return
        returning=prior
        file.save(state.put("returning",prior))
    }
    private fun first(key:String,event:Counts.Event) {
        if(!eligible() || state.optBoolean(key))return
        file.save(state.put(key,true))
        count(event)
    }
    fun finish(hand:Boolean) {
        if(!eligible())return
        if(!returning) {returning=true;file.save(state.put("returning",true))}
        if(hand)first("finished",Counts.Event.HAND_GAME_FINISHED)
    }
    fun decision(skip:Boolean)=first("taught",if(skip)Counts.Event.LESSON_SKIP else Counts.Event.LESSON_DONE)
    fun released(hit:Boolean) {
        if(!eligible() || state.optBoolean("hit"))return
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

internal fun GameCore.mayStart(mode:KubbMode)=localGames?.public?.allows(mode,modeAccess(mode))==true
