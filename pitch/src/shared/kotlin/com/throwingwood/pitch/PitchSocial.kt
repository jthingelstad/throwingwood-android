package com.throwingwood.pitch

import org.json.JSONArray
import org.json.JSONObject

/**
 * Who watches a pitch and how the lobby shows each seat (web 3.2.22 and 3.2.24, PROTOCOL.md
 * section 12 item 20 and "Watch a pitch"; the playtest of 2026-12-19). The words are the
 * web's `contract/words.json` `lobby`.
 */
object PitchSocial {
    const val WATCHING="Watching"
    const val WATCH_YOU="You"
    const val THROW_LOCKED="Locked until this game ends."
    const val FOLLOW="FOLLOW"
    const val FOLLOWING="FOLLOWING"
    const val FOLLOW_ON="Following. You'll get a notification when a player comes."
    const val FOLLOW_DENIED="Following. Notifications are off for Throwing Wood in Settings."
    const val FOLLOW_QUIET="Following. Find it under Following on Pitches."
    const val UNFOLLOWED="Not following this pitch."
    const val FOLLOW_TOO_MANY="You follow 50 pitches, the most there can be. Unfollow one first."
    const val FOLLOW_FAILED="Couldn't do that. Try again."
    const val FOLLOW_PIN="This pitch has a PIN. Play here first, then follow it."
    const val FOLLOW_OFF="The host took you off this pitch, so you can't follow it."
    const val PLAYED_HIDDEN="This pitch has a PIN. Play here to see who else does."
    /** What a refused follow says, by the api's `error`; any other failure is [FOLLOW_FAILED]. */
    fun followRefused(error:String?)=when(error) {
        "too-many" -> FOLLOW_TOO_MANY
        "pin" -> FOLLOW_PIN
        "taken-off" -> FOLLOW_OFF
        else -> FOLLOW_FAILED
    }
    /** Follow on the pitch's card (the web's `followBand`): signed in, on another person's open pitch. */
    fun cardFollowShown(signed:Boolean,record:JSONObject)=signed && !record.optBoolean("mine") &&
        !record.optBoolean("quick") && (record.isNull("faded") || record.opt("faded")==false)
    /** The line under Follow, and whether there is a button: a PIN that has not let this player in says why instead. */
    fun followNote(follows:Boolean,hidden:Boolean)=when {
        follows -> "Find it under Following." to true
        hidden -> FOLLOW_PIN to false
        else -> "Find it under Following on Pitches." to true
    }
    /** The watchers' row shows this many faces, then how many more. */
    const val FACES=4
    /** The picker's page: the quick eight's size. */
    const val PAGE=Tunes.EMOTE_PAGE

    /**
     * The screen side a watcher's emote comes in from, the same for the same member on every
     * screen (the web's crowdSide): n = 0, then n = (n * 31 + c) mod 2^32 for each UTF-16
     * unit c of the member id; odd is left.
     */
    fun crowdSide(id:String):String {
        var n=0L
        for (c in id) n=(n*31+c.code) and 0xFFFFFFFFL
        return if (n%2==1L) "left" else "right"
    }

    /** A seat's throw on its own line (`lobby.throwLine`), Standard when `me.throw` is absent. */
    fun throwLine(level:String?)=when(level) {
        "easy" -> "Easy throw"
        "hard" -> "Hard throw"
        else -> "Standard throw"
    }

    /** A place on one line, its empty parts left out (the web's placeText): "Göteborg, Sweden". */
    fun place(vararg parts:String)=parts.filter { it.isNotBlank() }.joinToString(", ")

    /**
     * The picker's pages (the web's pickerPages): the quick eight first, then every other
     * emote owned, in the catalog's order, eight to a page. Any owned emote may be sent: the
     * pitch checks the card's `e`, never the favorites.
     */
    fun pickerPages(catalog:List<String>,quick:List<String>,owned:Set<String>):List<List<String>> {
        val rest=catalog.filter { it in owned && it !in quick }
        return listOf(quick)+rest.chunked(PAGE)
    }

    /** A room's display, an Apple TV showing the pitch: on it as a member, and nobody who watches (`me.screen`). */
    fun isScreen(member:JSONObject)=member.optJSONObject("me")?.optBoolean("screen")==true

    /**
     * The connected observers, in the members' order (the newest last): what the watchers'
     * row shows over a match. Each is `{ id, name, card, you }`.
     */
    fun watchers(members:JSONArray,you:String):List<JSONObject> =
        (0 until members.length()).mapNotNull { members.optJSONObject(it) }.filter {
            it.optString("role")=="observer" && it.optBoolean("connected",true) && !isScreen(it)
        }.map {
            val me=it.optJSONObject("me") ?: JSONObject()
            val id=it.optString("id")
            JSONObject().put("id",id).put("you",id==you)
                .put("name",if (id==you) WATCH_YOU else me.optString("name").ifBlank { "Guest" })
                .put("card",me.optJSONObject("card") ?: JSONObject())
        }

    /**
     * FOLLOW in the lobby's head: signed in, the pitch's record is this pitch and not the
     * player's own, not a Quick Pitch, not a house pitch, not faded.
     */
    fun followShown(signed:Boolean,record:JSONObject?,code:String)=
        followAtEnd(signed,record,code) && record?.optBoolean("mine")!=true

    /** Whether a Kubb game's end card offers FOLLOW, as the web's does: on the player's own pitch too. */
    fun followAtEnd(signed:Boolean,record:JSONObject?,code:String):Boolean {
        if (!signed || record==null || record.optString("code")!=code) return false
        val faded=record.opt("faded")
        return !record.optBoolean("quick") && !record.optBoolean("house") &&
            (faded==null || faded==JSONObject.NULL || faded==false)
    }

    /** A follow's answer: the line the lobby says once the pitch is followed. */
    fun followSaid(push:Boolean?)=when(push) {
        true -> FOLLOW_ON
        false -> FOLLOW_DENIED
        null -> FOLLOW_QUIET
    }

    /** A pitch push's link: its lobby, as a player (`/p/<code>?from=push`). */
    fun pushLink(code:String)="https://play.throwingwood.com/p/$code?from=push"
}
