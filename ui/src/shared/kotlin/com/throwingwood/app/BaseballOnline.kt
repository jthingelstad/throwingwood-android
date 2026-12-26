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

/** What a tag names. A build with modes knows every one, and a mode's pitch answers only to that. */
suspend fun Game.tagRecord(tag:String)=api.send("tag/$tag"+if(localGames==null)"" else "?variant=any")

sealed interface SharedLink {
    data class Record(val data:JSONObject):SharedLink
    data class Replay(val data:JSONObject):SharedLink
}

/** A sealed solo game has a replay and no pitch record. Only a bare code may
 * mean a replay, and only a missing record permits that second lookup. */
suspend fun Game.stagedLink(code:String,requiresBaseball:Boolean):SharedLink {
    check(localGames!=null)
    return try {
        SharedLink.Record(pitchRecord(code))
    } catch(e:Refusal) {
        if(e.status!=404 || requiresBaseball)throw e
        val response=api.replay(code)
        if(!response.optBoolean("sealed"))throw e
        SharedLink.Replay(response.child("replay"))
    }
}

suspend fun Game.createBaseballPitch(innings:Int)=createPitch(KubbMode.BASEBALL,innings)

suspend fun Game.createPitch(mode:KubbMode,innings:Int=6) {
    onlineRefusal()?.let {error=it;return}
    if(!modeAccess(mode)) {error=ModePitch.PAUSED;return}
    val owner=accountId
    val from=page
    require(innings in 6..9)
    // one that lasts for an account, a Quick Pitch for a guest
    val body=if(signed)obj("mode" to "invite") else obj("quick" to true)
    if(mode==KubbMode.KUBB)body.put("scene","day").put("name",JSONObject.NULL) else body.put("variant",mode.id)
    mode.named?.let {body.put("game",it)}
    val record=try {api.send("pitches","POST",body).getJSONObject("pitch")} catch(e:Refusal) {
        // paused since this app last asked
        if(e.message!="variant")throw e
        if(from==page)error=ModePitch.PAUSED
        return
    }
    if(owner!=accountId || from!=page)return
    enterBaseball(record,make=true,innings=innings,mode=mode)
}

fun Game.enterBaseball(record:JSONObject,watch:Boolean=false,pin:String="",make:Boolean=false,innings:Int=6,mode:KubbMode=KubbMode.BASEBALL) {
    val code=record.str("code")
    if(!Transport.validCode(code) || if(mode==KubbMode.KUBB)!record.isNull("variant") else !mode.validRecord(record)) {error=ModePitch.UPDATE;return}
    // A paused mode makes no pitch. Going back to one is for the pitch server to answer: it
    // alone knows the seats of a match that began before the pause, another device's too.
    if(localGames==null || make && !modeAccess(mode)) {error=ModePitch.PAUSED;return}
    detail=record
    join(code,watch,pin,make,ModePitch(accountId,mode,innings,localGames?.computers.orEmpty()))
}

suspend fun Game.openInvitation(code:String,watch:Boolean=false,pin:String="",requireBaseball:Boolean=false,requireMode:KubbMode?=if(requireBaseball)KubbMode.BASEBALL else null) {
    if(localGames==null) {
        if(requireMode!=null)error=ModePitch.UPDATE else join(code,watch,pin)
        return
    }
    val known=accountKnown()
    if(!known && requireMode!=null) {error=GameCore.NO_CONNECTION;return}
    val owner=accountId
    val from=page
    val record=pitchRecord(code)
    if(accountId!=owner || from!=page)return
    val mode=KubbMode.of(record.str("variant","kubb"),record.str("game"))
    if(mode==null || requireMode!=null && mode!=requireMode)error=ModePitch.UPDATE
    else if(mode==KubbMode.KUBB && requireMode==null)join(code,watch,pin)
    else enterBaseball(record,watch,pin,mode=mode)
}

/** PLAY AGAIN is everybody's but an observer's, as on the web: who waits for a side may ask too. */
fun Game.baseballAgain() {
    val r=pitch ?: return
    if(r.invite==null || !r.canWrite || r.observer || session.mode!=Session.Mode.ONLINE ||
        session.kind!="over" || !modeAccess(r.mode))return
    // Kubb 99's next race waits in the lobby for its host's START
    if(r.many) {if(r.mine)r.edit("backToLobby",obj("n" to r.n,"win" to session.winner));return}
    r.edit("backToLobby",obj("n" to r.n,"win" to session.winner,"again" to true))
}

/** Treat a pasted link as a code, never as an endpoint or an instruction to connect. */
fun invitationCode(input:String):String? {
    val text=input.trim()
    val id=if("/p/" in text) {
        val suffix=text.substringAfter("/p/")
        val query=suffix.substringAfter("?","").substringBefore("#")
        if(query.split("&").any {it.startsWith("variant=") && it !in listOf("variant=baseball","variant=power","variant=speed") ||
                it.startsWith("game=") && it !in listOf("game=kingrace","game=many")})return null
        suffix.substringBefore("?").substringBefore("#")
    } else text
    return id.lowercase().takeIf {Transport.validCode(it)}
}

internal fun Game.baseballLink(code:String):String {
    val mode=pitch?.mode ?: KubbMode.BASEBALL
    val base=if(api.endpoints.local)api.endpoints.site else "https://play.throwingwood.com"
    if(mode==KubbMode.KUBB)return "$base/p/$code"
    return "$base/p/$code?variant=${mode.id}"+mode.game?.let {"&game=$it"}.orEmpty()
}
fun Game.baseballInvite(code:String)=
    Messages(language.effective)("sharePitch.modeMessage","name" to title(pitch?.mode ?: KubbMode.BASEBALL))+"\n"+baseballLink(code)

internal fun Game.lastMode(mode:KubbMode)=if(!signed)null else
    api.vault.read(lastKey(mode))?.takeIf {Transport.validCode(it)}
/** Where the last pitch of each mode is kept; Kubb 99 has its own beside King Race's. */
internal fun GameCore.lastKey(mode:KubbMode)="${mode.id}."+mode.named?.let {"$it."}.orEmpty()+"$accountId.last"
internal fun Game.lastBaseballCode()=lastMode(KubbMode.BASEBALL)
