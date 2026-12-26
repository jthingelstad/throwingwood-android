package com.throwingwood.renderer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Baseball's scoreboard on a phone on its side (the web's layout.test.mjs says the same). */
class BoardFitTest {
    private fun fit(w: Float, h: Float, under: Float, line: Double?, density: Float = 1f) =
        boardFit(w, h, 0f, w, density, under, line)

    @Test fun farLineStandsUnderTheBoard() {
        for ((w, h) in listOf(844f to 390f, 932f to 430f, 667f to 375f)) {
            val f = fit(w, h, 132f, 40.0)
            assertNotNull("$w x $h", f)
            assertTrue("$w x $h", f!!.oy + 40 * f.k >= 132 + 18)
            // the frame keeps its foot and its middle
            assertEquals(h.toDouble(), f.oy + 240 * f.k, 1e-6)
            assertEquals(w / 2.0, f.ox + 200 * f.k, 1e-6)
        }
        // an inkast's aim has the line higher still
        val inkast = fit(844f, 390f, 116f, 14.0)!!
        assertTrue(inkast.oy + 14 * inkast.k >= 116 + 14)
    }

    @Test fun nothingHiddenNothingMoves() {
        assertNull("clear already", fit(844f, 390f, 60f, 96.0))
        assertNull("no board", fit(844f, 390f, 0f, 40.0))
        assertNull("upright", fit(390f, 844f, 132f, 40.0))
        assertNull("a tall wide window", fit(1280f, 768f, 132f, 40.0))
        assertNull("no aim yet", fit(844f, 390f, 132f, null))
        assertNotNull("in dp, not px", fit(2424f, 1080f, 300f, 40.0, 2.625f))
    }
}
