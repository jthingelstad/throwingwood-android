package com.throwingwood.app

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import com.throwingwood.engine.*
import com.throwingwood.pitch.*

/** Play a friend in a mode: its pitch is made at once, and the lobby has the link and the options (the web's
 *  `?make=1`). It takes an account, which its card says. */
internal fun Game.modeFriend(home:HomeMode) {
    val mode=home.games.first()
    val stage=localGames ?: return
    stage.selection=mode
    val why=if(!signed)ModePitch.SIGN_IN else if(!modeAccess(mode))ModePitch.PAUSED
        else return beforeHosting(mode) {runTask {createPitch(mode,stage.innings)}}
    show(phrases(why)) {
        val tx=LocalPhrases.current
        Heading(tx(why),28,Modifier.padding(end=30.dp).semantics {heading()})
        FlowRow(horizontalArrangement=Arrangement.spacedBy(18.dp),verticalArrangement=Arrangement.spacedBy(10.dp),itemVerticalAlignment=Alignment.CenterVertically) {
            if(!signed && accounts && enabled("accounts"))LobbyButton(tx("Sign in"),"friend-sign-in") {over=null;push(Page.ACCOUNT)}
            Quiet(tx("HOME"),"friend-home") {over=null}
        }
    }
}

/** The lobby's line while Play again waits for somebody who has gone. */
@Composable internal fun AgainWaits(r:Pitch) {
    r.waitingFor?.let { Copy(LocalPhrases.current("Waiting for {0}. The next match starts when they are back.",it)) }
}
/** How many are on the pitch now, not away. */
internal val Pitch.here get()=members.objects().count { it.optBoolean("connected") }
