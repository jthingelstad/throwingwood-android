package com.throwingwood.pitch

import org.json.JSONArray
import org.json.JSONObject

/**
 * Readers for api answers whose shape needs more than a field read, held to the web's
 * recorded exchanges (contract/api-exchanges.json, desktop ApiExchangesTest).
 */
object ApiReaders {
    /**
     * A tag lookup's player's earned badges (API.md "tag", `player.badges`, `{ id: [count,
     * level] }`; `earned`, `{ id: ms }`): each with its level, level 0 (not yet earned)
     * left out, newest first, as the web's tag page shows them.
     */
    fun earnedBadges(player: JSONObject): List<Pair<String, Int>> {
        val badges = player.optJSONObject("badges") ?: return emptyList()
        val earned = player.optJSONObject("earned")
        return badges.keys().asSequence().mapNotNull { id ->
            val level = (badges.opt(id) as? JSONArray)?.opt(1) as? Number ?: return@mapNotNull null
            (id to level.toInt()).takeIf { it.second > 0 }
        }.sortedWith(compareByDescending<Pair<String, Int>> { earned?.optLong(it.first) ?: 0L }.thenBy { it.first })
            .toList()
    }
}
