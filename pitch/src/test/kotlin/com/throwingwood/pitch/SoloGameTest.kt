package com.throwingwood.pitch

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A finished Backyard match's `g` (SoloGame), as the api reads it (backend/api/API.md "game"). */
class SoloGameTest {
    private fun track(actions: Int = 3, pad: Int = 10, snap: String? = "{\"save\":{\"over\":true}}",
                      hash: String = "0000000${actions - 1}"): JSONObject {
        val log = JSONArray()
        for (i in 0 until actions)
            log.put(JSONObject().put("a", JSONObject().put("type", "throw").put("pad", "p".repeat(pad)))
                .put("h", "0000000$i"))
        return JSONObject().put("engine", "3.2.0").put("start", "{\"first\":1}").put("log", log)
            .put("done", true).put("winner", "A").also { t ->
                if (snap != null) t.put("snap", snap).put("hash", hash)
            }
    }

    @Test fun aFinishedMatchSendsItsLastSnapshotAsFinal() {
        val g = SoloGame.message(track(), "3.2.0")
        assertEquals("solo", g.getString("mode"))
        assertEquals("android", g.getString("client"))
        assertEquals("3.2.0", g.getString("engine"))
        assertEquals("{\"first\":1}", g.getString("start"))
        assertEquals(3, g.getJSONArray("actions").length())
        assertEquals("throw", g.getJSONArray("actions").getJSONObject(0).getString("type"))
        assertEquals(listOf("00000000", "00000001", "00000002"),
            List(3) { g.getJSONArray("hashes").getString(it) })
        assertEquals("{\"save\":{\"over\":true}}", g.getString("final"))
    }

    @Test fun noFinalWhenTheSnapshotIsNotTheOneAfterTheLastAction() {
        // a track saved before its last action caught up, or a track with no snapshot
        assertFalse(SoloGame.message(track(hash = "ffffffff"), "3.2.0").has("final"))
        assertFalse(SoloGame.message(track(snap = null), "3.2.0").has("final"))
        assertFalse(SoloGame.message(track(snap = ""), "3.2.0").has("final"))
        assertFalse(SoloGame.message(track(actions = 0, hash = ""), "3.2.0").has("final"))
        // the rest of the message is the same, so the api plays the match again first
        assertEquals(3, SoloGame.message(track(hash = "ffffffff"), "3.2.0").getJSONArray("actions").length())
    }

    @Test fun aMessagePastTheApisLimitLeavesOutFinal() {
        val big = "f".repeat(SoloGame.GAME_BYTES)
        val g = SoloGame.message(track(snap = big), "3.2.0")
        assertFalse(g.has("final"))
        assertEquals(3, g.getJSONArray("actions").length())
        // a long match whose snapshot still fits keeps it
        val long = SoloGame.message(track(actions = 9, pad = 20_000), "3.2.0")
        assertTrue(long.has("final"))
        assertTrue(long.toString().length + 64 <= SoloGame.GAME_BYTES)
    }
}
