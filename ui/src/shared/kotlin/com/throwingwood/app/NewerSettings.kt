package com.throwingwood.app

import com.throwingwood.engine.*
import com.throwingwood.pitch.Pitch

/** An invitation fixes the mode before the first lobby document arrives.
 * Ordinary Kubb lets the host change the scene in the lobby. */
internal fun Pitch.sceneOf(fallback:String="day")=
    if(modePitch) mode.scene else doc.child("settings").str("scene",fallback)

/**
 * Under the seats while a setting the newest engine has is on and the next game's engine lacks it (the web's
 * lobby `newerRows`, docs/ENGINES.md): on a pitch that plays 3.2 because a seated player carries only 3.2,
 * Kubb Stacking is off. Jamie, 2026-12-20: "Better to let people know a feature is off and why." The options
 * card shows such a row as "Not on this pitch". Null when the next game plays the newest.
 */
internal fun newerOffWords(r:Pitch,tx:Phrases):String? {
    val labels=r.newerRows(r.sceneOf()).filter { it.on }.map {tx(it.label)}
    if(labels.isEmpty())return null
    val names=if(labels.size==1)labels.first() else tx("{0} and {1}",labels.dropLast(1).joinToString(", "),labels.last())
    return tx(if(labels.size==1)"{0} is off for this game: not every player has the newest Throwing Wood."
        else "{0} are off for this game: not every player has the newest Throwing Wood.",names)
}
