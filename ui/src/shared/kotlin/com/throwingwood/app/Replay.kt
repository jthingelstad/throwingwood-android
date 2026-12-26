package com.throwingwood.app

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import com.throwingwood.engine.*
import com.throwingwood.renderer.Session
import kotlinx.coroutines.delay
import org.json.JSONObject

/** From this width the score sheet is open beside the pitch (the web's replayTune.sheetWide). */
private val SHEET_WIDE=900.dp
/** After the last action, before the end card. */
private const val OVER=600L

/** The bot's level in the replay on the board, as the web's botLevelOf reads its start: the side
 *  named "Computer", or the options' `computer`. Null when no bot played. */
internal fun Game.replayBot():String?=runCatching {
    val start=session.track.optJSONObject("start") ?: JSONObject(session.track.str("start"))
    val o=start.optJSONObject("opts") ?: start
    listOf("A","B").firstNotNullOfOrNull {side->
        o.child("teams").child(side).takeIf {it.str("name")=="Computer"}?.let {t->
            // the bot a pitch lets in for an empty side has no level of its own there
            t.items("players").firstOrNull()?.str("level")?.ifBlank {null} ?: o.str("computer").ifBlank {"club"}
        }
    } ?: o.str("computer").ifBlank {null}
}.getOrNull()

private fun Game.replayOver()=session.replayDone && !session.busy && !session.raise.lifting

/** A finished match played again (the web's src/replay/player.js): the watcher's camera, the bar with
 *  its turn, its throws and its pace, and the score sheet beside the pitch where there is room. */
@NonSkippableComposable @Composable internal fun ReplayView(g:Game,modifier:Modifier) {
    g.revision
    val tx=LocalPhrases.current
    val s=g.session
    val density=LocalDensity.current
    var moved by remember {mutableStateOf(s.free.moved)}
    var foot by remember {mutableStateOf(0.dp)}
    BoxWithConstraints(modifier.fillMaxSize()) {
        g.revision
        val roomy=maxWidth>=SHEET_WIDE
        val tall=maxWidth<560.dp
        var sheet by remember(roomy) {mutableStateOf(roomy)}
        WatchCamera(g,foot) {moved=it}
        if(g.replayOver())return@BoxWithConstraints
        if(sheet && roomy)ReplaySheet(s,Modifier.align(Alignment.TopEnd).padding(top=54.dp).width(300.dp)
            .heightIn(max=(maxHeight-54.dp-foot-24.dp).coerceAtLeast(120.dp)))
        Column(Modifier.align(Alignment.BottomCenter),Arrangement.spacedBy(10.dp)) {
            CameraHint(g,moved,Modifier.padding(start=if(s.power)100.dp else 0.dp)) {moved=false} // beside Power's meters
            Column(Modifier.onSizeChanged {foot=with(density) {it.height.toDp()};g.replayFoot=foot}.then(if(tall)Modifier.fillMaxWidth() else Modifier.widthIn(max=1000.dp)).plateShadow(6,5).outline(Paper,6)
                .pointerInput(Unit) {detectTapGestures {}}.padding(10.dp,8.dp),Arrangement.spacedBy(8.dp)) {
                val at=s.replayed
                val all=at.optInt("throws")
                Row(horizontalArrangement=Arrangement.spacedBy(10.dp),verticalAlignment=Alignment.CenterVertically) {
                    Title(tx("REPLAY"),18)
                    Strong(tx("TURN {0}  ·  THROW {1} OF {2}",at.optInt("turn"),if(all==0)0 else at.optInt("thrown").coerceIn(1,all),all),size=14)
                }
                if(at.optBoolean("differs"))Copy(tx("This replay may differ from the match as played."),size=14)
                FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    val own=Modifier.width(IntrinsicSize.Max)
                    Act(tx("BACK"),"replay-back",own) {s.replayBack()}
                    Act(tx(if(s.paused)"PLAY" else "PAUSE"),"replay-play",own) {s.replayPause()}
                    Act(tx("NEXT THROW"),"replay-next",own) {s.replayNext()}
                    Row(horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                        for(x in listOf(1,2,4))Act("${x}x","speed-$x",own.semantics {selected=s.speed==x;contentDescription=tx("Speed {0} times",x)},
                            if(s.speed==x)Ink else Paper) {s.speed=x;s.changed()}
                    }
                    Act(tx(if(watchesThrower)"WIDE VIEW" else "THROWER'S VIEW"),"replay-view",own) {switchView()}
                    Act(tx("SHEET"),"replay-sheet",own) {if(roomy)sheet=!sheet else g.openSheet()}
                    ReplayLeave(g,own)
                }
            }
        }
    }
}
@Composable private fun ReplayLeave(g:Game,modifier:Modifier) {
    val tx=LocalPhrases.current
    if(g.replayReturn)Act(tx("BACK TO THE PITCH"),"replay-close",modifier) {g.runTask {g.finishReplay()}}
    else Act(tx("HOME"),"home",modifier) {g.home()}
}
@NonSkippableComposable @Composable private fun ReplaySheet(s:Session,modifier:Modifier) {
    val tx=LocalPhrases.current
    val lines=remember(s.replayed.optInt("i"),s.openedAt) {s.engine.call("sheet").str("text").trimEnd()}
    val scroll=rememberScrollState()
    LaunchedEffect(lines,scroll.maxValue) {scroll.scrollTo(scroll.maxValue)}
    Column(modifier.plateShadow(6,5).outline(Paper,6).padding(10.dp,8.dp),Arrangement.spacedBy(6.dp)) {
        Strong(tx("SCORE SHEET"),Modifier.semantics {heading()},14,Muted)
        SelectionContainer(Modifier.weight(1f,false).verticalScroll(scroll)) {
            Text(lines,fontFamily=FontFamily.Monospace,fontSize=14.sp,lineHeight=20.sp,color=Ink)
        }
    }
}

/** How the match ended, once its last action has played. */
@NonSkippableComposable @Composable internal fun ReplayEnd(g:Game) {
    g.revision
    val s=g.session
    if(s.mode!=Session.Mode.REPLAY || !g.replayOver() || g.onScreen!=Page.BOARD)return
    val tx=LocalPhrases.current
    var shown by remember(s.openedAt) {mutableStateOf(false)}
    LaunchedEffect(s.openedAt) {delay(OVER);s.replayEnds();shown=true}
    if(!shown)return
    val need=s.need
    val won=need.child("winner")
    val names=need.child("teams")
    val bot=g.replayBot()
    fun name(side:String)=shownSide(names.str(side),bot,tx)
    Box(Modifier.fillMaxSize().pointerInput(Unit) {detectTapGestures {}}.safeDrawingPadding().padding(14.dp),Alignment.Center) {
        Column(Modifier.widthIn(max=440.dp).fillMaxWidth().appear().plateShadow(14,5).outline(Paper,14)
            .verticalScroll(rememberScrollState()).padding(17.dp),Arrangement.spacedBy(12.dp)) {
            val middle=Modifier.fillMaxWidth().wrapContentWidth()
            PopTitle((if(s.winner.isEmpty())tx("Game over") else tx("{0} wins",name(s.winner))).uppercase(),40,
                Modifier.fillMaxWidth(),TextAlign.Center)
            Copy(endSentence(need,tx,null) {name(it)},middle)
            val stats=buildList {
                won.optInt("turns").let {if(it>0)add("$it ${tx(if(it==1)"turn" else "turns")}")}
                won.optDouble("minutes",0.0).let {if(it>=1 && it<=24*60)add("${it.toInt()} min")}
                if(won.optInt("thrown")>0)add(tx("baton hits {0}%",Math.round(100.0*won.optInt("hits")/won.optInt("thrown"))))
            }
            if(stats.isNotEmpty())Copy(stats.joinToString(" · "),middle,Muted)
            if(s.replayed.optBoolean("differs"))Copy(tx("This replay may differ from the match as played."),middle)
            BigGo(tx("REPLAY AGAIN"),"play-again") {s.open(Session.Mode.REPLAY,s.track);g.revision++}
            Line {
                Act(tx("SCORE SHEET"),"sheet",Modifier.weight(1f)) {g.openSheet()}
                if(g.replayReturn)ReplayLeave(g,Modifier.weight(1f))
            }
            Act(tx("Home"),"home",Modifier.fillMaxWidth()) {g.home()}
        }
    }
}
