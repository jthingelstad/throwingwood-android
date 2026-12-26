package com.throwingwood.pitch

/**
 * What a player is told about the engines this build carries (docs/ENGINES.md), in one
 * place; the ones contract/words.json carries are checked against it (WordsContractTest).
 */
object EngineWords {
    /** A replay or a kept solo match made on an engine this build does not carry: the web's
     *  `OLD_REPLAY` (src/replay/player.js), word for word. */
    const val OLD_REPLAY = "This match was made on an older version of the game and can no longer be replayed."
    /** The same for a kept match still in play. */
    const val OLD_SAVE = "This match was made on an older version of the game and can no longer be continued."
    /** A pitch's match on an engine this build does not carry: the web's contract word
     *  `update.olderMatch` for an app that cannot watch it (WordsContractTest). Never played here. */
    const val OLD_MATCH = "This match is on an older version of Throwing Wood, which this app no longer plays. " +
        "You can play the next one once everyone has updated."
    /** The players share no engine: START is refused. */
    const val NO_SHARED_ENGINE = "Everyone needs the current game."
}

/**
 * A setting of the newest engine's card the pitch's engine lacks (the web's `newerRows`,
 * src/ui/lobby.js): its key, its label ([LobbyWords.ROWS] where the lobby names it, else the
 * engine's), and whether the host turned it on (the newest's `optionsOf` holds a value other
 * than its default). Shown as [LobbyWords.NEWER_VALUE] with [LobbyWords.newerNote], never
 * dropped; [LobbyWords.newerOff] names the ones that are on.
 */
data class NewerRow(val key: String, val label: String, val on: Boolean)
