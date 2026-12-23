package com.throwingwood.app

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.throwingwood.engine.*
import com.throwingwood.pitch.KubbMode
import com.throwingwood.renderer.Session
import org.json.JSONObject

@Composable internal fun BaseballSetup(g:Game) {
    val stage=checkNotNull(g.localGames)
    val tx=LocalPhrases.current
    Line {
        Heading(g.title(KubbMode.BASEBALL),30,Modifier.weight(1f))
        Quiet(tx("Back"),id="baseball-back"){g.back()}
    }
    if(g.friends && g.signed && (g.baseballAccess || g.lastBaseballCode()!=null))
        Act(tx("Play a friend"),id="baseball-friend"){g.push(Page.BASEBALL_PITCH)}
    if(stage.hasBaseball) {
        Copy(tx("Your Baseball game is saved on this device."))
        return
    }
    Copy(tx("Away bats in the top of each inning, home in the bottom."))
    Label(tx("Ballpark"))
    Label(tx("Innings"))
    Segments((6..9).map {it.toString()},stage.innings.toString(),Modifier.fillMaxWidth()){stage.innings=it.toInt()}
    Label(tx("Play a bot"))
    Segments(ranks,stage.bot,Modifier.fillMaxWidth()){stage.bot=it}
    ThrowRow(g.backyard.level) { g.backyard=g.backyard.copy(level=it);g.persist() }
    Copy(tx("The closest throw to the king gets to choose who bats first."),color=Muted,size=14)
    Copy(tx("Six to nine innings. Every base kubb is a run."),color=Muted,size=14)
    Copy(tx("The last inning never runs dry: batons keep coming until three strikes."),color=Muted,size=14)
}

@Composable internal fun BaseballGuide() {
    val tx=LocalPhrases.current
    Heading(tx("How Baseball Kubb plays"),23)
    Copy(tx("The closest throw to the king gets to choose who bats first."))
    Copy(tx("Six to nine innings. Every base kubb is a run."))
    Title(tx("King: a run and a reset"))
    Copy(tx("Once your targets are down, even on a rebound: a run, a king, the pitch stands again and your half goes on."))
    Copy(tx("Too soon, and the other side gets the run and the king. The pitch stands again and your half is over."))
    Copy(tx("The last inning never runs dry: batons keep coming until three strikes."))
}

@Composable internal fun BaseballAction(g:Game) {
    val stage=checkNotNull(g.localGames)
    val tx=LocalPhrases.current
    Act(if(stage.hasBaseball)tx("Resume") else tx("Play"),id="baseball-play",color=Gold){
        g.startBaseball(stage.hasBaseball)
    }
}

@Composable internal fun BaseballChoice(s:Session,first:Modifier=Modifier) {
    val tx=LocalPhrases.current
    fun choose(bat:String) {
        if(s.local && !s.busy && s.kind=="variant" && s.need.child("variant").str("phase")=="choose")
            s.act(obj("type" to "variant","act" to "choose","bat" to bat))
    }
    Act(tx("Bat first"),id="bat-first",mod=first,color=Gold){choose("first")}
    Act(tx("Bat last"),id="bat-last",mod=Modifier){choose("last")}
}

/** What a Baseball throw did, in the web's words (src/modes/baseball/words.js `flash`), from the
 * [mode]'s events. The engine's short text is Kubb's: it ends the game on an early king and
 * cuts the lines only Baseball has. Null when Kubb's words are right, as for a field kubb. */
fun baseballCall(mode:JSONObject,tx:Phrases,m:Messages):String? {
    val events=mode.items("events")
    fun event(kind:String)=events.firstOrNull {it.str("kind")==kind}
    if(event("half")?.str("why")=="walkoff")return tx("Walk-off!")
    if(event("early")!=null)return tx("Early king")
    if(event("king")!=null)return tx("King!")
    event("run")?.let {
        val n=it.optInt("count",1)
        return if(n==1 && tx.language=="en")tx("Run!") else m("baseball.runs","count" to n)+"!"
    }
    events.firstOrNull {it.str("kind")=="throwoff" && it.has("result")}?.let {
        return if(it.str("result")=="hit")tx("Hit!") else tx("Miss")
    }
    event("strike")?.let {return tx("Strike {0}",it.optInt("n"))}
    event("returned")?.let {return tx(if(it.str("why")=="order")"No run" else "Too soon")}
    return null
}

/** Names supplied by other players must pass through verbatim. */
internal fun Game.baseballName(side:String,tx:Phrases):String {
    val room=pitch ?: return if(side=="A")tx("You") else tx.bot(localGames?.bot ?: session.computer ?: "beginner")
    if(room.playingSide==side)return tx("You")
    return room.match.child("players").items(side).singleOrNull()?.str("name")?.takeIf {it.isNotBlank()}
        ?: session.need.child("teams").str(side,tx("Team {0}",side))
}

@NonSkippableComposable
@Composable internal fun BaseballScore(g:Game) {
    g.revision
    val s=g.session
    val mode=s.need.child("variant")
    val tx=LocalPhrases.current
    val lines=mode.child("line")
    Column(Modifier.fillMaxWidth().semantics(mergeDescendants=true) {},verticalArrangement=Arrangement.spacedBy(2.dp)) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            Text(g.baseballName("A",tx),Modifier.weight(1f),fontFamily=Head,fontSize=19.sp,maxLines=1,overflow=TextOverflow.Ellipsis,color=Ink)
            Title("${lines.child("A").optInt("R")}  –  ${lines.child("B").optInt("R")}",24)
            Text(g.baseballName("B",tx),Modifier.weight(1f),fontFamily=Head,fontSize=19.sp,maxLines=1,overflow=TextOverflow.Ellipsis,color=Ink,
                textAlign=androidx.compose.ui.text.style.TextAlign.End)
        }
        val inning=tx.inning(mode.optInt("inning",1))
        val half=if(mode.str("half")=="top")tx("Top") else tx("Bottom")
        val detail=when(mode.str("phase")) {
            "lag" -> tx("Throw for first")
            "choose" -> if(!s.local)tx("Waiting for the other side") else tx("Choose the batting order")
            "throwoff" -> tx("Throw-off")
            else -> "$half $inning / ${mode.optInt("innings",6)}   ·   ${tx("Strikes")} ${mode.optInt("strikes")}/3"
        }
        Copy(detail,size=14)
    }
}

@Composable internal fun BaseballFinal(g:Game) {
    g.revision
    val v=g.session.need.child("variant")
    val line=v.child("line")
    val tx=LocalPhrases.current
    val m=messages()
    Title(g.title(KubbMode.BASEBALL),22)
    if(g.session.kind=="over")Heading(m("baseball.final","a" to line.child("A").optInt("R"),"b" to line.child("B").optInt("R")),27)
    for(side in listOf("A","B")) {
        val team=line.child(side)
        val name=g.baseballName(side,tx)
        val values=team.optJSONArray("innings")
        Line {
            Strong(name,Modifier.weight(1f))
            if(values!=null) Copy((0 until values.length()).joinToString("  "){if(values.isNull(it))"–" else values.optInt(it).toString()})
        }
    }
}

/** Launch a new game only after the live field shot lands, or Skip. The first hit
 * and the live repeat use independent practice fields. No match action is consumed. */
@Composable internal fun LessonActions(g:Game) {
    val stage=g.localGames ?: return
    val s=g.session
    val m=messages()
    g.revision
    val lesson=stage.lesson ?: return
    val result=s.lessonResult
    LaunchedEffect(s.matchKey(),result,s.busy,g.page) {
        if(result!=null && !s.busy && g.page==Page.BOARD) {
            // A deferred invitation owns its busy flag until the POST ends.
            g.runTask(show=!stage.hosting) {
                if(lesson==LocalGames.Lesson.GUIDED) stage.field(g,LocalGames.Lesson.LIVE)
                else if(result) stage.finishLesson(g)
            }
        }
    }
    if(s.ready && s.stroke.phase==com.throwingwood.renderer.TimedThrow.Phase.THROW) {
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            if(lesson==LocalGames.Lesson.LIVE)
                Act(m("timedHand.again"),"hand-again",Modifier){stage.field(g,LocalGames.Lesson.GUIDED)}
            Act(m("timedHand.skip"),"hand-skip",Modifier){stage.finishLesson(g,skip=true)}
        }
    }
}
