package com.throwingwood.app

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import com.throwingwood.engine.*
import com.throwingwood.pitch.Counts
import com.throwingwood.renderer.Session
import com.throwingwood.renderer.stamp
import kotlinx.coroutines.delay
import kotlin.random.Random

/** The winner card stays up this long before the bots' next match (the web's watchTune.nextMs). */
private const val NEXT=20_000L
/** Which side throws first: the other one each match. */
private var first="A"

internal fun botsMatch(level:String,opening:String,wind:String,scene:String,first:String)=obj("mode" to "match",
    "seed" to Random.nextInt(Int.MAX_VALUE),"scene" to scene,"cpu" to "both","computer" to level,"first" to first,
    "opening" to opening,"raising" to "auto","wind" to wind,"maxTurns" to 60,"start" to stamp(),
    "teams" to obj("A" to botSide("North",level),"B" to botSide("South",level)))
private fun botSide(name:String,level:String)=obj("name" to name,
    "players" to org.json.JSONArray(listOf(obj("name" to name,"level" to level))))

/** Watch bots (the web's ?watch=1): two of the Backyard's bot play each other in its scene, match
 *  after match, until someone stops them. Nothing is kept, paid or counted as a game. */
fun Game.watchBots() {
    home()
    openLocal {
        stopped=false
        val b=backyard
        session.open(Session.Mode.WATCH,botsMatch(b.b.first(),b.opening,b.wind,b.scene,first))
        first=if(first=="A")"B" else "A"
        counts.add(Counts.Event.START_WATCH)
        page=Page.BOARD
    }
}

/** STOP THE BOTS: this match was the last until someone asks for the next. */
private var stopped by mutableStateOf(false)
private var thrower by mutableStateOf(false)
/** WIDE VIEW or THROWER'S VIEW. An upright phone is too narrow for the wide one: it keeps the
 *  thrower's, and has no button, as on the web. */
@Composable internal fun WatchView(g:Game,wide:Boolean,modifier:Modifier) {
    val tx=LocalPhrases.current
    val s=g.session
    LaunchedEffect(s.openedAt,wide,thrower) {
        s.look(if(wide && !thrower)obj("left" to 12,"top" to 42,"right" to 388,"bottom" to 222) else null)
    }
    if(wide)Act(tx(if(thrower)"WIDE VIEW" else "THROWER’S VIEW"),"view",modifier) {thrower=!thrower}
}

@Composable internal fun BotsEnd(g:Game,modifier:Modifier) {
    g.revision
    val tx=LocalPhrases.current
    val s=g.session
    val need=s.need
    val names=need.child("teams")
    val won=need.child("winner")
    LaunchedEffect(stopped) { if(!stopped) { delay(NEXT);g.watchBots() } }
    Box(Modifier.fillMaxSize().then(modifier).padding(14.dp),Alignment.Center) {
        Column(Modifier.widthIn(max=440.dp).fillMaxWidth().appear().plateShadow(14,5).outline(Paper,14)
            .verticalScroll(rememberScrollState()).padding(17.dp),Arrangement.spacedBy(12.dp)) {
            PopTitle((if(s.winner.isEmpty())tx("Game over") else tx("{0} wins",tx(names.str(s.winner)))).uppercase(),40,
                Modifier.fillMaxWidth(),TextAlign.Center)
            Copy(endSentence(need,tx,null) {tx(names.str(it))},Modifier.fillMaxWidth().wrapContentWidth())
            if(won.optInt("thrown")>0)Copy(tx("baton hits {0}%",Math.round(100.0*won.optInt("hits")/won.optInt("thrown"))),
                Modifier.fillMaxWidth().wrapContentWidth())
            if(!stopped)Copy(tx("The next match starts in {0} seconds.",NEXT/1000),Modifier.fillMaxWidth().wrapContentWidth())
            Act(tx("NEXT MATCH"),"next-match",Modifier.fillMaxWidth(),Gold) {g.watchBots()}
            Line {
                Act(tx("SCORE SHEET"),"sheet",Modifier.weight(1f)) {g.push(Page.SHEET)}
                if(!stopped)Act(tx("STOP THE BOTS"),"stop",Modifier.weight(1f)) {stopped=true}
            }
            Act(tx("Home"),"home",Modifier.fillMaxWidth()) {g.home()}
        }
    }
}
