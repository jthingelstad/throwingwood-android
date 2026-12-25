package com.throwingwood.app

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import com.throwingwood.engine.*
import com.throwingwood.pitch.*

/** Play a friend in a mode: its pitch is made at once, signed in or not, and the lobby has the link and
 *  the options (the web's `?make=1`). */
internal fun Game.modeFriend(home:HomeMode) {
    val mode=home.games.first()
    val stage=localGames ?: return
    stage.selection=mode
    if(modeAccess(mode))return beforeHosting(mode) {runTask {createPitch(mode,stage.innings)}}
    val why=ModePitch.PAUSED
    show(phrases(why)) {
        val tx=LocalPhrases.current
        Heading(tx(why),28,Modifier.padding(end=30.dp).semantics {heading()})
        FlowRow(horizontalArrangement=Arrangement.spacedBy(18.dp),verticalArrangement=Arrangement.spacedBy(10.dp),itemVerticalAlignment=Alignment.CenterVertically) {
            Quiet(tx("HOME"),"friend-home") {over=null}
        }
    }
}

/** The lobby's line while Play again waits for somebody who has gone. */
@Composable internal fun AgainWaits(r:Pitch) {
    r.waitingFor?.let { Copy(LocalPhrases.current("Waiting for {0}. The next match starts when they are back.",it)) }
}
