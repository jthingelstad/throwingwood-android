package com.throwingwood.app

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import com.throwingwood.engine.*
import com.throwingwood.pitch.*
import org.json.JSONObject
import java.time.*
import java.time.format.DateTimeFormatter

/** Your games, from their newest page; a guest's are on this device. */
fun Game.openGames() {
    if(guestHere)push(Page.GAMES)
    else runTask {
        games=api.send("account/games")
        push(Page.GAMES)
    }
}
/** Every game this player played or watched, newest first. */
@Composable internal fun YourGames(g:Game,wide:Boolean,modifier:Modifier=Modifier) {
    val tx=LocalPhrases.current
    // signed in from this page: the account's own list
    LaunchedEffect(g.signed) {if(g.signed && !g.games.has("games"))g.runTask {g.games=g.api.send("account/games")}}
    TabPage(g,tx(GameLog.TITLE),wide,modifier,back=true) {
        Column(Modifier.widthIn(max=640.dp).fillMaxWidth(),Arrangement.spacedBy(10.dp)) {
            if(g.guestHere) {GuestLog(g);return@Column}
            val rows=g.games.items("games")
            if(rows.isEmpty())NoGames(g)
            for(game in rows) {
                val tag=game.str("tag",game.str("gtag"))
                PlayedRow(g,game,if(tag.isEmpty())null else ({g.openGame(tag)}))
            }
            val next=g.games.str("next")
            if(next.isNotEmpty())Act(tx("More games"),"more-games",enabled=!g.busy) {g.runTask {
                val more=g.api.send("account/games?cursor="+java.net.URLEncoder.encode(next,"UTF-8"))
                g.games=more.put("games",org.json.JSONArray(rows+more.items("games")))
            }}
        }
    }
}
/** "Won with Kai · vs Jo, Noor", "Watched · Ana vs Lukas" (no win or loss), then where and the day. */
@Composable private fun PlayedRow(g:Game,game:JSONObject,open:(()->Unit)?) {
    val tx=LocalPhrases.current
    Row((if(open!=null)Modifier.press(!g.busy,"your-game",open) else Modifier).fillMaxWidth().heightIn(min=66.dp)
        .outline(LocalSkin.current.field,10,2).semantics(mergeDescendants=true) {}.padding(10.dp,8.dp),Arrangement.spacedBy(12.dp),Alignment.CenterVertically) {
        SceneArt(game.str("scene",game.child("pitch").str("scene","day")).let {id->if(g.scenes.any {it.str("id")==id})id else "day"},Modifier.size(72.dp,44.dp))
        Column(Modifier.weight(1f)) {
            Heading(GameLog.pitchTitle(game) {tx(it)},19)
            Copy(listOf(GameLog.rowWords(game) {tx(it)},playedOn(game,tx)).filter {it.isNotEmpty()}.joinToString(" · "),color=Muted,size=14)
        }
        if(open!=null)Drawing(listOf("M9 18l6-6-6-6"),20.dp)
    }
}
/** No games yet: one line and the Backyard with PLAY, so the empty page still has a game on it. */
@Composable private fun NoGames(g:Game) {
    val tx=LocalPhrases.current
    Copy(tx(GameLog.EMPTY),color=Muted)
    PitchRow(g.backyard.scene,tx("Backyard"),g.sceneName(g.backyard.scene)+tx(" · you vs ")+tx.bot(g.backyard.b.first()),tx("PLAY"),false) {g.play()}
}
/** Nobody signed in: this device's games of today, and the way to keep them. */
@Composable private fun GuestLog(g:Game) {
    val tx=LocalPhrases.current
    val rows=g.guestGames?.today().orEmpty()
    if(rows.isEmpty())NoGames(g)
    for(game in rows) {
        val code=game.str("code")
        // a pitch's opens its replay; one played here is on no server yet
        PlayedRow(g,game,if(code.isEmpty())null else ({g.runTask {
            g.playTagged(g.api.replay(code,game.getInt("n"),"any").child("replay"))
        }}))
    }
    if(g.asksGuest())Column(Modifier.fillMaxWidth().boxed(Color(0xffecd09d)).padding(16.dp),Arrangement.spacedBy(8.dp)) {
        Strong(tx("Sign in to keep your games."))
        if(rows.isNotEmpty())Copy(if(rows.size==1)tx("Today's game comes with you.")
            else tx("Today's {0} come with you.",tx(numbers.getOrNull(rows.size) ?: rows.size.toString())))
        Act(tx("Sign in"),"games-signin",Modifier) {g.push(Page.ACCOUNT)}
    }
}
private val numbers=listOf("none","one","two","three","four","five","six","seven","eight")
private fun playedOn(game:JSONObject,tx:Phrases):String {
    val at=if(game.isNull("at") || !game.has("at"))game.optLong("started") else game.optLong("at")
    if(at<=0)return ""
    return DateTimeFormatter.ofPattern(if(tx.language=="en")"MMM d" else "d MMM",tx.locale)
        .format(Instant.ofEpochMilli(if(at>100_000_000_000)at else at*1000).atZone(ZoneId.systemDefault()))
}
