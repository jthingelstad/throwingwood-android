package com.throwingwood.app

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import com.throwingwood.engine.*
import com.throwingwood.pitch.LobbyWords
import com.throwingwood.pitch.Pitch

/** The pitch's scene as the lobby reads it (the document's `settings.scene`), the day when none. */
internal fun Pitch.sceneOf()=doc.child("settings").str("scene","day")

/**
 * The settings the newest engine has and the next game's engine lacks (the web's lobby
 * `newerRows`, docs/ENGINES.md): on a pitch that plays 3.2 because a seated player carries
 * only 3.2, Kubb Stacking reads "Not on this pitch" with "Needs every player on version
 * 3.3.". Jamie, 2026-12-20: "Better to let people know a feature is off and why." Shown to
 * everyone, host or not; nothing when the next game plays the newest.
 */
@Composable fun NewerSettings(r:Pitch) {
    val scene=r.sceneOf()
    val rows=r.newerRows(scene)
    if(rows.isEmpty()) return
    CardBox {
        for(row in rows) {
            Line {
                Copy(row.label,Modifier.weight(1f))
                Strong(LobbyWords.NEWER_VALUE,color=Muted)
            }
            Copy(r.newerNote(),color=Muted,size=13)
        }
    }
}

/** The line under the seats while a newer setting is on and this game cannot play it. */
@Composable fun NewerOff(r:Pitch) {
    val line=r.newerOff(r.sceneOf()) ?: return
    Copy(line,color=Muted)
}
