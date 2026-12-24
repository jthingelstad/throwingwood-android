package com.throwingwood.app

import com.throwingwood.engine.*
import org.json.JSONArray
import org.json.JSONObject

enum class Page { PLAY, PITCHES, LOCKER, BADGES, YOU, SETTINGS, SETUP, MODES, MOVES, BASEBALL, BASEBALL_PITCH, LEVELS, HOW, MODE_GAMES, SCENES, BOARD, END, MENU,
    GUIDE, SHEET, FEEDBACK, TRANSLATION, NOTICES, ABOUT, ACCOUNT, EDIT, MAKE, PITCH, LOBBY, GAMES, LOOKUP, SHOP, EMOTE, PICK, ALERTS, DISPLAY }
fun JSONArray.strings() = List(length()) { getString(it) }
fun JSONObject.strings(key: String) = optJSONArray(key)?.strings().orEmpty()
fun JSONObject.label(tx:Phrases=Phrases("en")) = str("name").ifBlank { str("tag").ifBlank { if (optBoolean("quick")) tx(com.throwingwood.pitch.LobbyWords.QUICK) else str("code",tx("Pitch")) } }
fun String.title() = replace('-',' ').replaceFirstChar { it.uppercase() }

/**
 * A side's name as a screen shows it (the web's src/ui/bot-words.js): the match names a side the
 * computer plays "Computer", and players read its level's bot, "Club Bot". Every other name, and a
 * side whose [level] is not known, is itself.
 */
fun shownSide(name: String, level: String?, tx:Phrases=Phrases("en")) =
    if (name=="Computer" && level in listOf("beginner","club","pro")) tx.bot(level!!) else name

/** The level of the side the computer plays on this pitch: the lobby's choice, Club when it made none. */
internal val com.throwingwood.pitch.Pitch.computerLevel get() = doc.child("settings").str("computer","club")

/** EndWords on iPhone. The early king and resignation phrases belong to the losing side. */
fun endSentence(need: JSONObject, tx:Phrases=Phrases("en"), me:String?=null, name: (String) -> String): String {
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
    // Pick grammatical person from the side, never by inspecting a player's name.
    val actor=if(win) winner else loser
    val text=if(actor==me) tx("You"+phrase+if(turn>0)" on turn {0}." else ".",turn)
        else tx("{0}"+phrase+if(turn>0)" on turn {1}." else ".",name(actor),turn)
    val left=need.child("standing").optInt(winner)
    if(!win || left<1)return text
    val remaining=if(loser==me) tx(if(left==1)"You had 1 kubb left." else "You had {0} kubbs left.",left)
        else tx(if(left==1)"{0} had 1 kubb left." else "{0} had {1} kubbs left.",name(loser),left)
    return "$text $remaining"
}
