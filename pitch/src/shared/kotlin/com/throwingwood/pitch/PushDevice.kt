package com.throwingwood.pitch

import org.json.JSONObject

/**
 * This phone's registration for notifications (API.md "Watch a pitch" and "Your turn"): the
 * token kept once the player allowed them, and whether the api knows this app takes the turn
 * notices of every mode. A phone registered by 3.x never said so, and the api skips it.
 */
class PushDevice(private val vault:Credentials,private val send:suspend (path:String,method:String,body:JSONObject)->Unit) {
    val token get()=vault.read(TOKEN)
    private fun body(token:String)=JSONObject().put("platform",ApiNames.ANDROID_DEVICE).put("token",token)
    private suspend fun tell(token:String)=send(PATH,"PUT",body(token).put("modeTurns",true))

    suspend fun register(token:String) {
        tell(token)
        vault.put(TOKEN,token);vault.put(TURNS,token)
    }
    /** Once after an update from a version that did not say it. Tried again until it is heard. */
    suspend fun renew(allowed:Boolean) {
        val now=token ?: return
        if(!allowed || vault.read(TURNS)==now)return
        tell(now)
        // turned off or replaced while this was on its way: that stands
        if(token==now)vault.put(TURNS,now)
    }
    suspend fun replace(next:String) {
        val old=token ?: return
        if(old==next)return
        tell(next)
        if(token==old) { vault.put(TOKEN,next);vault.put(TURNS,next) }
        send(PATH,"DELETE",body(old))
    }
    suspend fun remove() {
        val old=token ?: return
        send(PATH,"DELETE",body(old))
        vault.put(TOKEN,null);vault.put(TURNS,null)
    }
    /** Notices reach this phone: a token kept, and the system's permission still given. */
    fun on(allowed:Boolean)=allowed && token!=null
    /** "Your turn" is on: the account's switch, and this phone can get them. */
    fun turnsOn(account:Boolean,allowed:Boolean)=account && on(allowed)

    private companion object {
        const val PATH="account/device"
        const val TOKEN="push"
        const val TURNS="push-turns"
    }
}
