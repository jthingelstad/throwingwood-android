package com.throwingwood.pitch

/**
 * The pitch lobby's words on Android and the desktop, the web's `contract/words.json`
 * `lobby` and `sides` (vendored by scripts/vendor.py, held by WordsContractTest). The
 * follow and watch words are PitchSocial's; the account-in-use words are Pitch.kt's ACTIVE_*.
 */
object LobbyWords {
    const val SIT="Tap to sit"
    const val TAP_SEAT="Tap a seat to play"
    const val HOST_STARTS="The host starts the game"
    const val QUICK="Quick Pitch"
    const val QUICK_LINE="today only"
    const val CHANGE_SCENE="Change scene"
    const val SIDES="Sides"
    const val GAME="This game"
    const val US="Us"
    const val THEM="Them"
    /** The option rows, by the web's key. */
    val ROWS=mapOf("opening" to "First turns","raising" to "Raising","wind" to "Wind","togo" to "Throw for first")
    /** A setting of the newest engine the pitch's engine lacks (Pitch.newerRows): its value. */
    const val NEWER_VALUE="Not on this pitch"
    /** ... and why, with the newest major.minor. */
    fun newerNote(version:String)="Needs every player on version $version."
    /** Under the seats while such a setting is on: no names, nobody at fault. */
    fun newerOff(names:List<String>)=
        "${andList(names)} ${if(names.size>1)"are" else "is"} off for this game: not every player has the newest Throwing Wood."
    private fun andList(xs:List<String>)=if(xs.size<2) xs.firstOrNull().orEmpty() else xs.dropLast(1).joinToString(", ")+" and "+xs.last()
}
