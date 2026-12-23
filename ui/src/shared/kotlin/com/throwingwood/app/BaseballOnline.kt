package com.throwingwood.app

import com.throwingwood.engine.*
import com.throwingwood.pitch.*
import com.throwingwood.renderer.Session
import org.json.JSONObject

/** A link resolves against the API before the WebSocket is opened. The server
 * checks the signed card again on every join, including observers. */
suspend fun Game.pitchRecord(code:String):JSONObject {
    require(Transport.validCode(code))
    val record=if(localGames==null)api.send("pitch/$code") else api.send("pitch/$code?variant=any")
    return record.getJSONObject("pitch").also {require(it.str("code")==code)}
}

sealed interface SharedLink {
    data class Record(val data:JSONObject):SharedLink
    data class Replay(val data:JSONObject):SharedLink
}

/** A sealed solo game has a replay and no pitch record. Only a bare code may
 * mean a replay, and only a missing record permits that second lookup. */
suspend fun Game.stagedLink(code:String,requiresBaseball:Boolean):SharedLink {
    check(localGames!=null && api.endpoints.local)
    return try {
        SharedLink.Record(pitchRecord(code))
    } catch(e:Refusal) {
        if(e.status!=404 || requiresBaseball)throw e
        val response=api.replay(code)
        if(!response.optBoolean("sealed"))throw e
        SharedLink.Replay(response.child("replay"))
    }
}

suspend fun Game.createBaseballPitch(innings:Int) {
    onlineRefusal()?.let {error=it;return}
    if(!baseballAccess || !signed || !api.endpoints.local) {error=BaseballPitch.ACCESS;return}
    val owner=accountId
    val from=page
    require(innings in 6..9)
    val record=api.send("pitches","POST",obj("mode" to "invite","variant" to BaseballPitch.MODE)).getJSONObject("pitch")
    if(owner!=accountId || from!=page)return
    enterBaseball(record,make=true,innings=innings)
}

fun Game.enterBaseball(record:JSONObject,watch:Boolean=false,pin:String="",make:Boolean=false,innings:Int=6) {
    val code=record.str("code")
    if(!Transport.validCode(code) || !BaseballPitch.validRecord(record)) {error=BaseballPitch.UPDATE;return}
    // Only the pitch server knows the original seats, including another device's.
    // A seat may finish a game after access changes. New seats, starts and
    // observers always require the flag.
    if(!signed || localGames==null || !api.endpoints.local ||
        !baseballAccess && (watch || make || record.str("state")!="playing" && !record.optBoolean("played") &&
            api.vault.read("baseball.$accountId.pitch.$code.player.key")==null)) {
        error=BaseballPitch.ACCESS;return
    }
    join(code,watch,pin,make,BaseballPitch(accountId,innings))
}

suspend fun Game.openInvitation(code:String,watch:Boolean=false,pin:String="",requireBaseball:Boolean=false) {
    if(localGames==null) {
        if(requireBaseball)error=BaseballPitch.UPDATE else join(code,watch,pin)
        return
    }
    val owner=accountId
    val from=page
    val record=pitchRecord(code)
    if(accountId!=owner || from!=page)return
    if(!record.isNull("variant") || requireBaseball)enterBaseball(record,watch,pin)
    else join(code,watch,pin)
}

fun Game.baseballAgain() {
    val r=pitch ?: return
    if(!r.modePitch || !r.canWrite || r.playingSide==null || session.mode!=Session.Mode.ONLINE ||
        session.kind!="over" || !baseballAccess)return
    r.edit("backToLobby",obj("n" to r.n,"win" to session.need.child("winner").str("winner"),"again" to true))
}

/** Treat a pasted link as a code, never as an endpoint or an instruction to connect. */
fun invitationCode(input:String):String? {
    val text=input.trim()
    val id=if("/p/" in text) {
        val suffix=text.substringAfter("/p/")
        val query=suffix.substringAfter("?","").substringBefore("#")
        if(query.split("&").any {it.startsWith("variant=") && it!="variant=baseball"})return null
        suffix.substringBefore("?").substringBefore("#")
    } else text
    return id.lowercase().takeIf {Transport.validCode(it)}
}

internal fun Game.baseballLink(code:String)=api.endpoints.site+"/p/$code?variant=baseball"
internal fun Game.baseballInvite(code:String)=
    Messages(language.effective)("sharePitch.modeMessage","name" to "Baseball Kubb")+"\n"+baseballLink(code)

internal fun Game.lastBaseballCode()=api.vault.read("baseball.$accountId.last")?.takeIf {Transport.validCode(it)}
