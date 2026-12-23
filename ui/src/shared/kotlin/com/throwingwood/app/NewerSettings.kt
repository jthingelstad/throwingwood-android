package com.throwingwood.app

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import com.throwingwood.engine.*
import com.throwingwood.pitch.LobbyWords
import com.throwingwood.pitch.Pitch

/** An invitation fixes the mode before the first lobby document arrives.
 * Ordinary Kubb lets the host change the scene in the lobby. */
internal fun Pitch.sceneOf(fallback:String="day")=
    if(modePitch) mode.scene else doc.child("settings").str("scene",fallback)

/**
 * The settings the newest engine has and the next game's engine lacks (the web's lobby
 * `newerRows`, docs/ENGINES.md): on a pitch that plays 3.2 because a seated player carries
 * only 3.2, Kubb Stacking reads "Not on this pitch" with "Needs every player on version
 * 3.3.". Jamie, 2026-12-20: "Better to let people know a feature is off and why." Shown to
 * everyone, host or not; nothing when the next game plays the newest.
 */
@Composable fun NewerSettings(r:Pitch) {
    val tx=LocalPhrases.current
    val scene=r.sceneOf()
    val rows=r.newerRows(scene)
    if(rows.isEmpty()) return
    CardBox {
        for(row in rows) {
            Line {
                Copy(tx(row.label),Modifier.weight(1f))
                Strong(tx(LobbyWords.NEWER_VALUE),color=Muted)
            }
            Copy(tx("Needs every player on version {0}.",r.newestVersion),color=Muted,size=13)
        }
    }
}

/** The line under the seats while a newer setting is on and this game cannot play it. */
@Composable fun NewerOff(r:Pitch) {
    val tx=LocalPhrases.current
    val labels=r.newerRows(r.sceneOf()).filter { it.on }.map {tx(it.label)}
    if(labels.isEmpty())return
    val names=if(labels.size==1)labels.first() else tx("{0} and {1}",labels.dropLast(1).joinToString(", "),labels.last())
    Copy(tx(if(labels.size==1)"{0} is off for this game: not every player has the newest Throwing Wood."
        else "{0} are off for this game: not every player has the newest Throwing Wood.",names),color=Muted)
}
