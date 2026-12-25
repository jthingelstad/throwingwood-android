package com.throwingwood.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import com.throwingwood.engine.*
import com.throwingwood.renderer.*
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** What a game's tag says (the web's src/ui/tag-page.js): who won, which game it was, and who played. */
object TaggedGameWords {
    private fun level(game:JSONObject)=game.child("result").child("computer").str("level","beginner")
    fun seat(seat:JSONObject,game:JSONObject,tx:Phrases)=
        if(seat.optBoolean("bot"))tx.botName(seat.str("name"),level(game)) else seat.str("name").ifEmpty {tx("Guest")}
    /** A team's name; a computer's own in the reader's language. */
    private fun team(name:String,game:JSONObject,tx:Phrases)=
        if(Regex("(Beginner|Club|Pro) Bot( [1-9][0-9]?)?").matches(name))tx.botName(name,level(game)) else name
    fun result(game:JSONObject,tx:Phrases):String {
        val side=game.child("result").str("winner")
        if(side!="A" && side!="B")return tx("Match over")
        val name=game.child("result").child("teams").str(side)
        if(name.isNotEmpty())return tx("{0} won",team(name,game,tx))
        val seats=game.items("players").filter {it.str("side")==side}
        return tx("{0} won",if(seats.size==1)seat(seats[0],game,tx) else tx("Team {0}",side))
    }
    fun line(game:JSONObject,tx:Phrases,zone:ZoneId=ZoneId.systemDefault()):String {
        val n=game.optInt("n")
        val turns=game.child("result").optInt("turn")
        val at=game.optLong("at")
        return listOfNotNull(if(n>0)tx("Game {0}",tx.count(n)) else tx("A game"),
            if(turns==1)tx("1 turn") else if(turns>1)tx("{0} turns",tx.count(turns)) else null,
            if(at>0)DateTimeFormatter.ofPattern(if(tx.language=="de" || tx.language=="da")"d. MMM yyyy" else "d MMM yyyy",tx.locale)
                .format(Instant.ofEpochMilli(at).atZone(zone)) else null).joinToString(" · ")
    }
    /** Under a player: the team, or the side where the team is only their own name. */
    fun side(seat:JSONObject,game:JSONObject,tx:Phrases):String? {
        val side=seat.str("side").takeIf {it=="A" || it=="B"} ?: return null
        val name=game.child("result").child("teams").str(side)
        val shown=team(name,game,tx)
        return if(name.isNotEmpty() && shown!=seat(seat,game,tx))shown else tx("Team {0}",side)
    }
}

internal const val NO_REPLAY_HERE="This replay could not be played here."
/** A game found by its tag, over this page: who won, who played, where, and its replay. */
internal fun Game.openTaggedGame(found:JSONObject)=sheet(phrases("GAME")) {TaggedGame(this@openTaggedGame,found)}
@Composable private fun ColumnScope.TaggedGame(g:Game,found:JSONObject) {
    val tx=LocalPhrases.current
    val game=found.child("game")
    val pitch=game.child("pitch")
    val replay=found.child("replay")
    val plays=replay.has("start") || replay.has("setup")
    Column(Modifier.fillMaxWidth().background(WoodFill).padding(18.dp,10.dp,18.dp,12.dp),Arrangement.spacedBy(10.dp)) {
        Bar(tx("GAME"),tx("DONE"),"game-done") {g.back()}
        Heading(TaggedGameWords.result(game,tx),34,Modifier.semantics {heading()})
        Copy(TaggedGameWords.line(game,tx),color=Muted,size=14)
        TagLine(game.str("tag").ifEmpty {found.str("tag")},true)
    }
    Column(Modifier.weight(1f,false).verticalScroll(rememberScrollState()).padding(bottom=16.dp),Arrangement.spacedBy(4.dp)) {
        Part(tx("PLAYERS"),first=true) {
            Rows(game.items("players")) {p->
                val tag=if(p.optBoolean("bot"))"" else p.str("tag")
                PersonRow(TaggedGameWords.seat(p,game,tx),p.str("king"),TaggedGameWords.side(p,game,tx),
                    open=if(tag.isEmpty())null else {{g.openPlayer(tag)}})
            }
        }
        Part(tx("PLAYED ON")) {
            if(pitch.length()==0)Copy(tx("A shared match, on no pitch"),color=Muted)
            else {
                Strong(pitch.label(tx),size=16)
                pitch.str("tag").takeIf {it.isNotEmpty()}?.let {TagLine(it)}
            }
        }
        Column(Modifier.fillMaxWidth().padding(18.dp,8.dp),Arrangement.spacedBy(10.dp)) {
            if(plays)Act(tx("WATCH"),"watch-replay",Modifier.fillMaxWidth(),Gold) {g.back();g.playTagged(replay.put("names","check"))}
            else Copy(tx("This match is no longer available for replay."),color=Muted)
        }
    }
}
