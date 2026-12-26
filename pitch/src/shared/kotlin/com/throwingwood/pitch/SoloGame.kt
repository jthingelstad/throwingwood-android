package com.throwingwood.pitch

import org.json.JSONArray
import org.json.JSONObject

/**
 * A finished Backyard match's `g` for `POST /api/game`, as the api reads it (the web's
 * src/net/record.js `matchRecord`, the iPhone's `FinishedSoloMatch.game`).
 *
 * `final` is the match's last snapshot, exactly as the engine wrote it: with it the api
 * pays the match at once and plays it again after (the web's backend/api/API.md "Badges",
 * "Paid at once, checked after"). It is sent only when the track's snapshot is the one
 * after the last action (its hash is that action's) and the message still fits the api's
 * limit with it; otherwise it is left out and the api plays the match again first, as
 * before. The new field never costs a match its upload.
 */
object SoloGame {
    /** The api's limit on a recorded match's message (backend/api/checks.mjs LIMITS.gameBytes). */
    const val GAME_BYTES = 256 * 1024

    fun message(track: JSONObject, engine: String, client:String="android"): JSONObject {
        val log = track.optJSONArray("log") ?: JSONArray()
        val actions = JSONArray()
        val hashes = JSONArray()
        for (i in 0 until log.length()) {
            val step = log.getJSONObject(i)
            actions.put(step.getJSONObject("a"))
            hashes.put(step.optString("h"))
        }
        val g = JSONObject()
            .put("mode", "solo").put("client", client).put("engine", engine)
            .put("start", track.optString("start")).put("actions", actions).put("hashes", hashes)
        val final = lastSnapshot(track, log)
        if (final != null) {
            g.put("final", final)
            if (!fits(g)) g.remove("final")
        }
        return g
    }

    /** Whether the api takes a message of this size. */
    fun fits(g: JSONObject) = asciiBytes(g.toString()) + 64 <= GAME_BYTES

    /** The track's snapshot when it is the one after the last action, else null. */
    private fun lastSnapshot(track: JSONObject, log: JSONArray): String? {
        if (log.length() == 0 || track.isNull("snap")) return null
        val snap = track.optString("snap")
        val last = log.getJSONObject(log.length() - 1).optString("h")
        return snap.takeIf { it.isNotEmpty() && last.isNotEmpty() && track.optString("hash") == last }
    }

    /** The message's size as the api counts it, ASCII JSON: every character past "~" escaped. */
    private fun asciiBytes(text: String) = text.sumOf { if (it.code > 0x7e) 6 else 1 }
}
