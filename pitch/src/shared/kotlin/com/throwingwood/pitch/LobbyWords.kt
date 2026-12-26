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
    const val READY="READY"
    const val PLAY="PLAY"
    const val BACK="Back"
    const val MENU="Pitch menu"
    const val HOUSE="House"
    const val PIN="PIN"
    val MODES=mapOf("invite" to "Invite only","open" to "Open pitch","nearby" to "Nearby")
    const val QUICK_NOTE="Sign in to make a pitch that lasts."
    // the seats
    const val FILL="Tap to fill"
    const val YOU="you"
    const val HOST="host"
    const val GUEST="guest"
    const val BOT="bot"
    const val AWAY="away"
    const val IS_READY="ready"
    // the seats' cards
    const val FILL_TITLE="Fill this seat"
    const val TELL_TAG="Or tell them the tag"
    const val OR_BOT="Or add a bot"
    const val SIT_HERE="SIT HERE"
    const val PROFILE="VIEW PROFILE"
    const val REMOVE="REMOVE FROM PITCH"
    const val REMOVE_BOT="REMOVE BOT"
    const val LEVEL="Level"
    const val DONE="DONE"
    const val YOUR_THROW="Your throw"
    const val NEW_NAME="NEW NAME"
    const val SIT_OUT="SIT OUT"
    const val NO_PROFILE="No profile yet."
    /** How each bot level plays, in a bot's card. */
    val BOT_PLAYS=mapOf("beginner" to "Tosses its kubbs and misses plenty.",
        "club" to "Hits its share and drops its kubbs in loose groups.","pro" to "Rarely misses. Drops tight groups.")
    // the pitch menu
    const val SHARE="Share"
    const val OPTIONS="Options"
    const val EDIT="EDIT"
    const val VIEW="VIEW"
    const val CHANGE="CHANGE"
    const val PIN_LINE="Set when the pitch was made"
    const val PIN_ON="ON"
    const val SHUFFLE="Shuffle teams"
    const val SHUFFLED="Teams shuffled."
    const val NO_SHUFFLE="Could not shuffle. Try again."
    const val SHUFFLE_GO="SHUFFLE"
    const val CARD="This pitch"
    const val CARD_LINE="Follow, players, games"
    // the options card
    const val OPTIONS_SUB="For the next game only"
    const val EMPTY_SIDE="An empty side plays as"
    const val KID="Kid match"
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
    val NOTES=mapOf(
        "opening" to mapOf("2-4-6" to "The first team throws 2 batons, the next 4, then 6 each.","six" to "Every turn is 6 batons, the first one too."),
        "togo" to mapOf("on" to "A throw at the king picks who goes first.","off" to "Team A throws first."),
        "stacking" to mapOf("on" to STACKING_NOTE,"off" to STACKING_NOTE))
    /** A setting's words where they are not its value's own (the web's `lobby.values`). */
    val VALUES=mapOf("opening" to mapOf("2-4-6" to "2-4-6","six" to "6 batons"),"raising" to mapOf("hand" to "By hand","auto" to "Auto"))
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
