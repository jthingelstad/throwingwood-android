package com.throwingwood.pitch

/**
 * The pitch lobby's words on Android and the desktop, the web's `contract/words.json`
 * `lobby` and `sides` (vendored by scripts/vendor.py, held by WordsContractTest). The
 * follow and watch words are PitchSocial's; the account-in-use words are Pitch.kt's ACTIVE_*.
 */
object LobbyWords {
    const val SIT="Tap to sit"
    const val TAP_SEAT="Tap a seat to play"
    /** Over the seats, only for somebody without one: [seated] is everyone on a team. */
    fun tapSeat(you:String,seated:List<String>)=TAP_SEAT.takeIf { you !in seated }
    const val HOST_STARTS="The host starts the game"
    const val QUICK="Quick Pitch"
    const val QUICK_LINE="today only"
    const val CHANGE_SCENE="Change scene"
    const val SIDES="Sides"
    const val GAME="This game"
    const val US="Us"
    const val THEM="Them"
    /** The option rows, by the web's key. */
    val ROWS=mapOf("opening" to "First turns","raising" to "Raising","wind" to "Wind","togo" to "Throw for first",
        "stacking" to "Kubb Stacking")
    /** The options' order on the lobby's card (the web's LOBBY_ORDER, src/ui/lobby.js). */
    val ORDER=listOf("opening","raising","wind","togo","stacking","computer")
    /** Kubb Stacking's note (engine 3.3.0), Jamie's words for the setting (Jamie, 2026-12-20);
     *  the web's lobby notes say it for on and off alike. */
    const val STACKING_NOTE="When thrown kubbs touch in the opposing half, stand them together as a stack where they landed, making them easier to knock down."
    /** A row's note by its value (the web's `lobby.notes`), where this app shows one. */
    val NOTES=mapOf("stacking" to mapOf("on" to STACKING_NOTE,"off" to STACKING_NOTE))
    /** The game line's word for a setting that is on (the web's `lobby.line`): named only when on. */
    val LINE_ON=mapOf("togo" to "throw for first","stacking" to "kubb stacking")
    /** A setting of the newest engine the pitch's engine lacks (Pitch.newerRows): its value. */
    const val NEWER_VALUE="Not on this pitch"
    /** ... and why, with the newest major.minor. */
    fun newerNote(version:String)="Needs every player on version $version."
    /** Under the seats while such a setting is on: no names, nobody at fault. */
    fun newerOff(names:List<String>)=
        "${andList(names)} ${if(names.size>1)"are" else "is"} off for this game: not every player has the newest Throwing Wood."
    private fun andList(xs:List<String>)=if(xs.size<2) xs.firstOrNull().orEmpty() else xs.dropLast(1).joinToString(", ")+" and "+xs.last()
}
