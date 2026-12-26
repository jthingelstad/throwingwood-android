package com.throwingwood.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.throwingwood.engine.*
import com.throwingwood.pitch.KubbMode
import com.throwingwood.renderer.*
import org.json.JSONObject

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

/** Names supplied by other players must pass through verbatim. */
internal fun Game.baseballName(side:String,tx:Phrases):String {
    val room=pitch ?: return if(side=="A")tx("You") else tx.bot(localGames?.bot ?: session.computer ?: "beginner")
    if(room.playingSide==side)return tx("You")
    return room.match.child("players").items(side).singleOrNull()?.str("name")?.takeIf {it.isNotBlank()}
        ?: session.need.child("teams").str(side,tx("Team {0}",side))
}

/** The side that puts a kubb down, by its own name: "You" takes another verb. */
internal fun Game.placerName(side:String,tx:Phrases):String {
    val shown=baseballName(side,tx)
    return if(shown!=tx("You"))shown else session.need.child("teams").str(side).ifBlank {shown}
}

/** Under the board while the other side acts: what a mode waits for. */
fun waitingWord(g:Game,tx:Phrases):String {
    val hand=Placement.of(g.session.need) ?: return tx("Waiting for the other side")
    return tx("{0} PLACES A KUBB",g.placerName(hand.side,tx).uppercase())
}

/** Beside the red kubb: what the batter must know before the throw, or null (the web's
 *  modes/baseball/words.js `firstLine`). Kubbs being thrown in have no order. */
fun firstLine(s:Session,tx:Phrases):String? {
    val n=mustFallFirst(s.need).size
    if(!s.baseball || s.busy || n==0 || s.kind!="throw" || s.need.child("setup").str("projectile")!="baton")return null
    return tx(if(n==1)"Hit the red kubb first" else "Hit the red kubbs first")
}

/** Launch a new game only after the live field shot lands, or Skip. The first hit
 * and the live repeat use independent practice fields. No match action is consumed. */
/** The lesson's way out, small at the bottom left as the web's; a second miss offers the guided throw again. */
@Composable internal fun LessonActions(g:Game,wide:Boolean,modifier:Modifier=Modifier) {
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
    val swinging=s.stroke.phase!=com.throwingwood.renderer.TimedThrow.Phase.THROW
    var swung by remember(lesson) {mutableStateOf(false)}
    var misses by remember(lesson) {mutableIntStateOf(0)}
    LaunchedEffect(swinging,lesson) {
        if(swung && !swinging && s.stroke.hand.miss!=null)misses++
        swung=swinging
    }
    if(!s.ready)return
    val small:@Composable (String,String,()->Unit)->Unit={words,id,tap->
        Box(Modifier.heightIn(min=44.dp).press(id=id,onClick=tap).outline(Paper,22,2).padding(14.dp,6.dp),Alignment.Center) {Strong(words,size=15)}
    }
    val both:@Composable ()->Unit={
        if(lesson==LocalGames.Lesson.LIVE && misses>=2)
            small(m("timedHand.again"),"hand-again") {stage.field(g,LocalGames.Lesson.GUIDED)}
        small(m("timedHand.skip"),"hand-skip") {stage.finishLesson(g,skip=true)}
    }
    if(wide)Row(modifier,Arrangement.spacedBy(6.dp)) {both()} else Column(modifier,Arrangement.spacedBy(6.dp)) {both()}
}
