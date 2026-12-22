package com.throwingwood.pitch

import com.throwingwood.engine.*
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test

class AccountWordsTest {
    private fun words(status: Int, vararg fields: Pair<String, Any?>) = AccountWords.of(Refusal(status, obj(*fields)))

    @Test fun `a wrong code is said as the web says it`() {
        assertEquals("That code is not right. Check the mail and try again.",
            words(400, "error" to "bad-code", "message" to "That code is not right."))
        assertEquals("Too many tries. Wait a few minutes and try again.", words(429, "error" to "slow-down"))
    }

    @Test fun `a refused name keeps the names offered in its place`() {
        assertEquals("That name cannot be used. Shuffle for another. Brisk Alder, Kind Oak",
            words(400, "error" to "bad-name", "suggestions" to JSONArray(listOf("Brisk Alder", "Kind Oak"))))
    }

    @Test fun `another refusal is left to the screen`() {
        assertNull(words(401, "error" to "signed-out"))
        assertNull(words(404, "error" to "not-found"))
    }
}
