package com.throwingwood.app

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import com.throwingwood.engine.*
import com.throwingwood.pitch.*
import org.json.JSONObject
import java.time.*
import java.time.format.DateTimeFormatter

/** Your games, from their newest page. */
fun Game.openGames()=runTask {
    games=api.send("account/games")
    push(Page.GAMES)
}
/** Every game this player played or watched, newest first. */
@Composable internal fun YourGames(g:Game,wide:Boolean,modifier:Modifier=Modifier) {
    val tx=LocalPhrases.current
    TabPage(g,tx(GameLog.TITLE),wide,modifier,back=true) {
        Column(Modifier.widthIn(max=640.dp).fillMaxWidth(),Arrangement.spacedBy(10.dp)) {
            val rows=g.games.items("games")
            if(rows.isEmpty())Copy(tx(GameLog.EMPTY),color=Muted)
            for(game in rows) {
                val tag=game.str("tag",game.str("gtag"))
                Row(Modifier.fillMaxWidth().heightIn(min=66.dp).press(tag.isNotEmpty() && !g.busy,"your-game") {g.openGame(tag)}
                    .outline(LocalSkin.current.field,10,2).semantics(mergeDescendants=true) {}.padding(10.dp,8.dp),Arrangement.spacedBy(12.dp),Alignment.CenterVertically) {
                    SceneArt(game.str("scene",game.child("pitch").str("scene","day")).let {id->if(g.scenes.any {it.str("id")==id})id else "day"},Modifier.size(72.dp,44.dp))
                    Column(Modifier.weight(1f)) {
                        // "Won with Kai · vs Jo, Noor", "Watched · Ana vs Lukas" (no win or loss), then where
                        Heading(GameLog.pitchTitle(game) {tx(it)},19)
                        Copy(listOf(GameLog.rowWords(game) {tx(it)},playedOn(game,tx)).filter {it.isNotEmpty()}.joinToString(" · "),color=Muted,size=14)
                    }
                    if(tag.isNotEmpty())Drawing(listOf("M9 18l6-6-6-6"),20.dp)
                }
            }
            val next=g.games.str("next")
            if(next.isNotEmpty())Act(tx("More games"),"more-games",enabled=!g.busy) {g.runTask {
                val more=g.api.send("account/games?cursor="+java.net.URLEncoder.encode(next,"UTF-8"))
                g.games=more.put("games",org.json.JSONArray(rows+more.items("games")))
            }}
        }
    }
}
private fun playedOn(game:JSONObject,tx:Phrases):String {
    val at=if(game.isNull("at") || !game.has("at"))game.optLong("started") else game.optLong("at")
    if(at<=0)return ""
    return DateTimeFormatter.ofPattern(if(tx.language=="en")"MMM d" else "d MMM",tx.locale)
        .format(Instant.ofEpochMilli(if(at>100_000_000_000)at else at*1000).atZone(ZoneId.systemDefault()))
}
