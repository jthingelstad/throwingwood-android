package com.throwingwood.app

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import com.throwingwood.engine.*
import com.throwingwood.pitch.*

/** Play a friend in a mode: its pitch is made at once, signed in or not, and the lobby has the link and
 *  the options (the web's `?make=1`). */
internal fun Game.modeFriend(home:HomeMode) {
    val open=home.games.filter(::modeAccess)
    if(open.size>1)friendGames(home,open) else modeFriend(open.firstOrNull() ?: home.games.first())
}
/** A mode of several games asks which (the web's gamesCard with no levels: there is no computer to pick one for). */
private fun Game.friendGames(home:HomeMode,open:List<KubbMode>)=show(phrases("Pick a game")) {
    val tx=LocalPhrases.current
    Text(home.title.uppercase(),fontFamily=Body,fontWeight=FontWeight.ExtraBold,fontSize=14.sp,letterSpacing=1.12.sp,color=Muted)
    Heading(tx("Pick a game"),28,Modifier.semantics {heading()})
    open.forEachIndexed {i,which->
        Column(Modifier.fillMaxWidth().border(2.dp,Ink.copy(alpha=.2f),RoundedCornerShape(12.dp)).padding(10.dp),Arrangement.spacedBy(6.dp)) {
            Act(title(which),"friend-${which.name.lowercase()}",color=if(i==0)Gold else Paper,enabled=!busy) {over=null;modeFriend(which)}
            Copy(tx(which.line))
        }
    }
    Quiet(tx("HOME"),"friend-home") {over=null}
}
/** Speed Kubb's two games, each in a line. */
internal val KubbMode.line get()=if(this==KubbMode.MANY)"Last one standing of eight" else "First to clear five and the king"
private fun Game.modeFriend(mode:KubbMode) {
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
