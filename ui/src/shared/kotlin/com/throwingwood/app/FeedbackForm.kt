package com.throwingwood.app

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import com.throwingwood.engine.*
import com.throwingwood.pitch.Counts.Event
import com.throwingwood.pitch.KubbMode
import com.throwingwood.pitch.feedback
import com.throwingwood.renderer.*

/** What a player wants to tell us, with the game it was in. */
@Composable internal fun FeedbackForm(g:Game) {
    val tx=LocalPhrases.current
    var msg by remember {mutableStateOf("")}
    Column(verticalArrangement=gap) {
        Copy(tx("A problem, an idea, something you liked or did not. Anything."))
        Field(tx("What would you like to tell us?"),msg,5){msg=it.take(1000)}
        Copy(tx("Please leave out personal details."))
        Act(tx("Send"),id="send",color=Gold,enabled=msg.isNotBlank() && !g.busy) {
            val mode=if(g.pitch!=null)"pitch" else if(g.session.mode==Session.Mode.PRACTICE)"practice" else "solo"
            val played=g.pitch?.mode ?: if(g.overBoard)g.session.gameMode else KubbMode.KUBB
            g.runTask {
                g.api.send("report","POST",feedback(msg,mode,played,g.engine.version,g.api.client,g.language.effective))
                g.counts.add(Event.SENT);g.back();g.toast=tx("Thanks for the feedback!")
            }
        }
    }
}
