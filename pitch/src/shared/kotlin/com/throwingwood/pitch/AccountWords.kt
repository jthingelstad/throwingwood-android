package com.throwingwood.pitch

import com.throwingwood.engine.*

/**
 * The api's account refusals in the game's words, as the web says them (its src/net/account.js
 * `ACCOUNT_WORDS`). A signed-out answer (401) is not here: each screen says what to do then.
 */
object AccountWords {
    val WORDS=mapOf(
        "bad-email" to "That does not look like an email address.",
        "turnstile" to "The check did not go through. Try again.",
        "slow-down" to "Too many tries. Wait a few minutes and try again.",
        "expired" to "That code or link has run out. Send a new one, or start again on the TV.",
        "bad-code" to "That code is not right. Check the mail and try again.",
        "bad-name" to "That name cannot be used. Shuffle for another.",
        "bad-king" to "Pick one of the kings.",
        "bad-city" to "Pick a city from the list.",
        "accounts-off" to "Accounts are not open yet.",
    )
    /** What [refusal] says to the player, with any names the api suggests; null for any other refusal. */
    fun of(refusal: Refusal, label:(String)->String={it}): String? = WORDS[refusal.payload.str("error")]?.let { words ->
        listOf(label(words),refusal.payload.optJSONArray("suggestions")?.join(", ")?.replace("\"","").orEmpty()).filter(String::isNotEmpty).joinToString(" ")
    }
}
