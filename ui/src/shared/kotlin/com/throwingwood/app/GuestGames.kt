package com.throwingwood.app

import androidx.compose.runtime.*
import com.throwingwood.engine.*
import com.throwingwood.pitch.*
import com.throwingwood.renderer.*
import java.io.File
import java.time.*
import org.json.JSONArray
import org.json.JSONObject

/** A guest's games of today, on this device alone: what Your games lists for somebody who is not signed in
 *  (the web's src/net/guest-games.ts). The games themselves wait in the result queue and the seats' claims;
 *  these are only their rows, gone when someone signs in and the api's list takes over. */
class GuestGames(root:File,private val now:()->Long=System::currentTimeMillis) {
    private val file=Checkpoints(root,"guest-games")
    private var kept by mutableStateOf(runCatching {file.read().items("games")}.getOrDefault(emptyList()))
    private fun day(at:Long)=Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalDate()

    /** Today's, newest first. */
    fun today():List<JSONObject> = kept.filter {day(it.optLong("at"))==day(now())}
    /** [game] is over: once in the list, however often its end is seen. */
    fun keep(game:JSONObject) {
        if(!game.has("at"))game.put("at",now())
        fun same(g:JSONObject)=if(game.has("code"))g.str("code")==game.str("code") && g.optInt("n")==game.optInt("n")
            else g.str("uuid")==game.str("uuid") && !g.has("code")
        if(kept.any(::same))return
        put((listOf(game)+today()).take(MOST))
    }
    fun clear() { if(kept.isNotEmpty())put(emptyList()) }
    private fun put(games:List<JSONObject>) {
        kept=games
        // a full disk loses the row, never the game
        runCatching {if(games.isEmpty())file.clear() else file.save(obj("games" to JSONArray(games)))}
    }
    companion object { const val MOST=8 }
}

/** Nobody is signed in here, nor only still to be heard from. */
internal val GameCore.guestHere get()=!signed && (!hasApi || !api.signedIn)

/** A guest's match on a pitch is over: its row for Your games. A game mode's is in its own Games. */
internal fun Game.keepGuestPitch(r:Pitch) {
    val mine=r.playingSide ?: return
    if(!guestHere || r.modePitch || r.n<1)return
    val people=r.match.child("players")
    val winner=session.need.child("winner").str("winner")
    fun names(side:String)=JSONArray(people.items(side).filter {it.str("id")!=r.you}.map {p->
        if(p.optBoolean("cpu"))phrases.bot(p.str("level","club")) else p.str("name").ifBlank {phrases("Guest")}
    }.ifEmpty {
        // the bot that took a side nobody sat on is in the match's `cpu` alone
        if(r.match.str("cpu")==side)listOf(phrases.bot(r.computerLevel ?: "club")) else emptyList()
    })
    val record=detail.takeIf {it.str("code")==r.code} ?: obj()
    guestGames?.keep(obj("kind" to "pitch","code" to r.code,"n" to r.n,
        "vs" to names(if(mine=="A")"B" else "A"),"with" to names(mine),
        "pitch" to obj("name" to if(record.optBoolean("quick"))"" else record.str("name"),"tag" to record.str("tag"),
            "scene" to r.sceneOf(record.str("scene","day")))).also {if(winner=="A" || winner=="B")it.put("won",winner==mine)})
}
