package com.throwingwood.desktop

import com.throwingwood.engine.*
import com.throwingwood.pitch.LobbyWords
import com.throwingwood.renderer.*
import org.json.JSONArray
import org.json.JSONObject
import kotlin.test.*

/**
 * Kubb Stacking (engine 3.3.0, Jamie 2026-12-20): a match option, off by default, on the
 * solo card and a pitch's lobby, with Jamie's words as its note. The web's
 * tests/ui/stacking-row.test.mjs and tests/net/stacking-older.test.mjs, against the engines
 * this build carries: the newest offers the row after Throw for first and 3.2 has none, the
 * card starts Off, the words, a pitch keeps it at the document's top level (where a 3.2
 * write keeps it), and a match started with it on is a stacking match.
 */
class StackingTest {
    private val jamie = "When thrown kubbs touch in the opposing half, stand them together as a stack " +
        "where they landed, making them easier to knock down."

    private fun Engine.pitch(method: String, args: JSONObject) = call("pitch.$method", args).opt("value")
    private fun Engine.rows() = (pitch("optionRows", obj("scene" to "day", "pitch" to true)) as JSONObject)
        .getJSONArray("rows").let { a -> List(a.length()) { a.getJSONArray(it).getString(0) } }

    @Test fun theNewestCardHasItAfterThrowForFirstAnd32HasNone() = EngineCatalog().use { catalog ->
        assertEquals(listOf("4.1", "3.3", "3.2"), catalog.carries)
        val keys = catalog.engine().rows()
        assertEquals(keys.indexOf("togo") + 1, keys.indexOf("stacking"))
        assertFalse("stacking" in catalog.engine("3.2").rows())
    }

    @Test fun offByDefault() {
        assertFalse(Backyard().stacking)
        assertFalse(Backyard().options("Mighty Maple", 5).has("stacking"))
        assertTrue(Backyard(stacking = true).options("Mighty Maple", 5).getBoolean("stacking"))
    }

    @Test fun theWords() {
        assertEquals("Kubb Stacking", LobbyWords.ROWS["stacking"])
        assertEquals(jamie, LobbyWords.STACKING_NOTE)
        assertEquals(mapOf("on" to jamie, "off" to jamie), LobbyWords.NOTES["stacking"])
        assertEquals("kubb stacking", LobbyWords.LINE_ON["stacking"])
        assertEquals(listOf("opening", "raising", "wind", "togo", "stacking", "computer"), LobbyWords.ORDER)
    }

    @Test fun aPitchKeepsItAtTheTopWhereA32WriteKeepsIt() = EngineCatalog().use { catalog ->
        val newest = catalog.engine()
        val doc = JSONObject().put("v", 1).put("teams", obj("A" to JSONArray(listOf("a")), "B" to JSONArray(listOf("b"))))
        val on = newest.pitch("setOptions", obj("doc" to doc, "options" to obj("stacking" to "on"))) as JSONObject
        assertEquals("on", on.str("stacking"))
        assertFalse(on.child("settings").has("stacking"))
        assertEquals("on", (newest.pitch("optionsOf", obj("doc" to on)) as JSONObject).str("stacking"))
        assertEquals("off", (newest.pitch("optionsOf", obj("doc" to doc)) as JSONObject).str("stacking"))
        // the host changes another option while the pitch plays 3.2: 3.2 writes the document
        val after = catalog.engine("3.2").pitch("setOptions", obj("doc" to on, "options" to obj("togo" to "off"))) as JSONObject
        assertEquals("on", after.str("stacking"))
        assertEquals("on", (newest.pitch("optionsOf", obj("doc" to after)) as JSONObject).str("stacking"))
    }

    @Test fun aMatchStartedWithItOnIsAStackingMatch() = EngineCatalog().use { catalog ->
        fun snapshot(b: Backyard) = Engine().use { e ->
            e.call("new", b.options("Mighty Maple", 5))
            e.call("snapshotWithHash").str("snap")
        }
        assertTrue("\"stacking\":true" in snapshot(Backyard(togo = false, stacking = true)))
        assertFalse("stacking" in snapshot(Backyard(togo = false)))
        assertEquals(catalog.engine().version, Engine().use { it.version })
    }
}
