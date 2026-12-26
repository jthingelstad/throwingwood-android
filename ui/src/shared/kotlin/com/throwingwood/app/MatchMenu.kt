package com.throwingwood.app

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.throwingwood.engine.*
import com.throwingwood.input.*
import com.throwingwood.pitch.*
import com.throwingwood.renderer.*
import org.json.JSONObject

/** The menu over the pitch (the web's src/ui/menu.js): the way back first, then its rows, Raising for a
 *  match raised by hand, RESIGN and HOME, and the versions small at the foot. */
@NonSkippableComposable
@Composable internal fun MatchMenu(g:Game) {
    val tx=LocalPhrases.current
    val s=g.session;g.revision
    val practice=s.mode==Session.Mode.PRACTICE
    val online=s.mode==Session.Mode.ONLINE
    val match=!practice && s.mode!=Session.Mode.REPLAY
    val over=s.kind=="over"
    val plays=s.mode==Session.Mode.BACKYARD || online && g.pitch?.playingSide!=null
    Heading(tx("Menu"))
    BigGo(tx("Back to the pitch"),"back-to-the-pitch",back=true) {g.back()}
    Column(Modifier.fillMaxWidth(),Arrangement.spacedBy(10.dp)) {
        MenuRow(tx("Settings"),id="settings") {g.push(Page.SETTINGS)}
        if(match && s.gameMode==KubbMode.KUBB)MenuRow(tx("Score sheet"),id="score-sheet") {g.openSheet()}
        MenuRow(tx("How to throw"),id="how-to-throw") {g.push(Page.GUIDE)}
        if(match && s.gameMode!=KubbMode.KUBB)MenuRow(tx("How it plays"),id="how-it-plays") {g.push(Page.RULES)}
        MenuMore(g)
        // a controller's sticks and D-pad are busy in play: what else needs a pointer is here
        if(g.controls.source.glyphs!=null) {
            if(s.power && s.ready && s.stroke.phase==TimedThrow.Phase.THROW)MenuRow(tx("Power moves")) {g.back();g.meterAsked=true}
            if(g.showEmotes && !s.lesson)MenuRow(tx("Emotes")) {g.back();g.push(Page.PICK)}
        }
        // A controller's confirm press is THROW on the field. Offer Skip
        // from the menu, where focus and confirm select a button.
        if(s.lesson && !s.busy)MenuRow(messages()("timedHand.skip"),"skip-lesson") {
            g.back()
            g.runTask { g.localGames?.finishLesson(g,skip=true) }
        }
    }
    val byHand=remember(s.openedAt,s.track) {runCatching {JSONObject(s.track.str("start")).child("opts").str("raising")!="auto"}.getOrDefault(true)}
    if(match && !over && plays && !s.racing && s.mode!=Session.Mode.WATCH && byHand)Line {
        Label(tx("Raising"),Modifier.weight(1f))
        Segments(listOf("hand","auto"),if(s.raise.game)"auto" else "hand",Modifier.widthIn(max=220.dp).width(IntrinsicSize.Max),fitted=true,
            words={if(it=="hand")"By hand" else "Automatic"}) {s.raise.always(it=="auto")}
    }
    if(practice && !s.lesson) {
        var level by remember {mutableStateOf(s.stroke.level)}
        if(s.ready)ThrowRow(level) {
            s.aim("setLevel",obj("level" to it))
            s.stroke.level=it;level=it
        }
        Label(tx("Scene"))
        ScenePlate(g,s.scene) {g.chooseScene {g.practice(it)}}
    }
    Row(Modifier.fillMaxWidth().padding(horizontal=8.dp),Arrangement.SpaceBetween,Alignment.CenterVertically) {
        if(practice && !s.lesson)Quiet(tx("Reset"),id="reset") {g.practice(s.scene)}
        else if(!over && !s.lesson && plays && (!online || g.pitch?.canWrite==true))s.need.str("resignPending").isEmpty().let {may->
            Quiet(tx(if(may)"RESIGN" else "RESIGNING..."),id="resign",enabled=may) {g.push(Page.RESIGN)}}
        else Spacer(Modifier)
        Quiet(if(online && g.pitch?.observer==true)tx("Leave pitch") else tx("Home"),id="home") {g.home()}
    }
    Box(Modifier.fillMaxWidth(),Alignment.Center) {Copy("$gameVersion (${s.engine.version})",color=Muted,size=14)}
}
/** RESIGN asks first, in the menu's place: no, or Back, changes nothing. */
@Composable internal fun ResignCard(g:Game) {
    val tx=LocalPhrases.current
    fun pitch() {while(g.page==Page.RESIGN || g.page==Page.MENU)g.back()}
    Heading(tx("Resign this game?"))
    Copy(tx("This cannot be undone."))
    BigGo(tx("KEEP PLAYING"),"resign-no") {pitch()}
    Box(Modifier.fillMaxWidth().padding(end=8.dp),Alignment.CenterEnd) {
        Quiet(tx("Resign"),id="resign-yes") {
            pitch()
            // (a shared pitch's game may have ended while this asked)
            if(g.session.kind!="over") {resigned(g);g.resign()}
        }
    }
}
@Composable internal fun VersionLine(g:Game)=Copy("Throwing Wood $gameVersion (${g.engine.version})",color=Muted,size=14)
