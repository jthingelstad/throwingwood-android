package com.throwingwood.app

import com.throwingwood.engine.*
import org.json.JSONArray
import org.json.JSONObject

enum class Page { PLAY, PITCHES, LOCKER, BADGES, YOU, SETTINGS, SETUP, SCENES, BOARD, END, MENU,
    GUIDE, SHEET, FEEDBACK, NOTICES, ACCOUNT, EDIT, MAKE, PITCH, LOBBY, GAMES, LOOKUP, SHOP, EMOTE, PICK, ALERTS, DISPLAY }
fun JSONArray.strings() = List(length()) { getString(it) }
fun JSONObject.strings(key: String) = optJSONArray(key)?.strings().orEmpty()
fun JSONObject.label() = str("name").ifBlank { str("tag").ifBlank { if (optBoolean("quick")) com.throwingwood.pitch.LobbyWords.QUICK else str("code","Pitch") } }
fun String.title() = replace('-',' ').replaceFirstChar { it.uppercase() }

/**
 * A side's name as a screen shows it (the web's src/ui/bot-words.js): the match names a side the
 * computer plays "Computer", and players read its level's bot, "Club Bot". Every other name, and a
 * side whose [level] is not known, is itself.
 */
fun shownSide(name: String, level: String?) =
    if (name=="Computer" && level in listOf("beginner","club","pro")) level!!.title()+" Bot" else name

/** The level of the side the computer plays on this pitch: the lobby's choice, Club when it made none. */
internal val com.throwingwood.pitch.Pitch.computerLevel get() = doc.child("settings").str("computer","club")

/** EndWords on iPhone. The early king and resignation phrases belong to the losing side. */
fun endSentence(need: JSONObject, name: (String) -> String): String {
    val result = need.child("winner")
    val winner = result.str("winner")
    val how = need.str("how")
    if (winner !in listOf("A","B")) return how
    val loser = if (winner=="A") "B" else "A"
    val turn = result.optInt("turns",need.optInt("turn"))
    val tail = if (turn>0) " on turn $turn." else "."
    val phrase = listOf(" toppled the king with a kubb"," hit the king too soon",
        " resigned"," toppled the king").firstOrNull { how.endsWith(it) }
        ?: return if (how.isEmpty()) "" else how+tail
    val win = phrase==" toppled the king"
    val text = name(if (win) winner else loser)+phrase+tail
    val left = need.child("standing").optInt(winner)
    return if (win && left>0) text+" "+name(loser)+" had $left "+(if(left==1)"kubb" else "kubbs")+" left."
        else text
}
