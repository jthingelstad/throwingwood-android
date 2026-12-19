package com.throwingwood.renderer

object FrameClock {
    fun millis() = System.nanoTime() / 1_000_000
}
