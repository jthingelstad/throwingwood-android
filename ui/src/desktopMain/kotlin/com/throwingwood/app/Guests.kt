package com.throwingwood.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.throwingwood.engine.*
import com.throwingwood.pitch.KubbMode
import com.throwingwood.pitch.LobbyWords
import com.throwingwood.pitch.ModePitch
import com.throwingwood.pitch.Transport
import com.throwingwood.pitch.ACTIVE_LINE
import com.throwingwood.pitch.ACTIVE_USE_HERE
import com.throwingwood.renderer.stamp

@Suppress("DEPRECATION")
/** The lobby: a Kubb pitch's fills the window, another mode's is a card in front of its scenery. A computer has no share sheet, so the link is copied. */
@Composable internal fun Lobby(g:Game) {
    g.revision
    val r=g.pitch ?: return
    val clipboard=LocalClipboardManager.current
    WithOver(g) {
        CardBackdrop(g,"day")
        if(r.modePitch)ModeLobby(g,r) {clipboard.setText(androidx.compose.ui.text.AnnotatedString(g.baseballLink(r.code)));true}
        else KubbLobby(g,r,LobbyDoor({
            clipboard.setText(androidx.compose.ui.text.AnnotatedString(g.baseballLink(r.code)))
            g.toast="Copied the link."
        },{g.openPlayer(it)}))
    }
}

/** This computer is not asked where it is: near means near the player card's city. */
internal const val LOCATES=false
/** A computer has a keyboard: the PIN gate's pad is only for a controller. */
internal const val PIN_PAD=false
@Composable internal fun Nearby(g:Game,failed:(String)->Unit={g.error=it},got:(org.json.JSONObject)->Unit) {
    if(!g.card.has("city") || g.card.isNull("city"))Copy(LocalPhrases.current("No location yet. Try setting your city on your player card."))
}
/** A computer has no share sheet, so the link is copied; it is told of no friend coming, so a follow asks for nothing. */
@Suppress("DEPRECATION")
@Composable internal fun pitchDesk(g:Game):PitchDesk {
    val clipboard=LocalClipboardManager.current
    return PitchDesk({clipboard.setText(androidx.compose.ui.text.AnnotatedString(it));true})
}
/** A game found by its tag: its replay. */
internal fun Game.openTaggedGame(found:org.json.JSONObject) {
    val replay=found.child("replay")
    if(replay.has("start") || replay.has("setup"))attempt {replayLocal(replay.put("names","check"))} else error="Check the tag."
}
