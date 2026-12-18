package com.throwingwood.app

import com.throwingwood.renderer.Session

/** SKIP, then the frames it takes: the computer's turn now runs a slice a frame. */
fun Session.skipTurn() {
    skip()
    repeat(100_000) { if (!busy) return; tick(.1) }
    error("the skipped turn never finished")
}
