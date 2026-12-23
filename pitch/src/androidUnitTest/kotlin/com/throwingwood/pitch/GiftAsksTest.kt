package com.throwingwood.pitch

import org.junit.Assert.*
import org.junit.Test

class GiftAsksTest {
    private var time=0L
    private val asks=GiftAsks { time }

    @Test fun anAccountIsAskedForAgainAfterFiveMinutes() {
        assertTrue(asks.begin("a"));asks.end("a",true)
        time+=GiftAsks.AGAIN_MS-1
        assertFalse(asks.begin("a"))
        time+=1
        assertTrue(asks.begin("a"))
    }
    @Test fun eachAccountHasItsOwnFiveMinutes() {
        assertTrue(asks.begin("a"));asks.end("a",true)
        assertTrue(asks.begin("b"));asks.end("b",true)
        assertFalse(asks.begin("b"))
    }
    @Test fun aFailedAskLetsTheNextReturnAsk() {
        assertTrue(asks.begin("a"));asks.end("a",false)
        assertTrue(asks.begin("a"))
    }
    @Test fun oneAskAtATimeAndNoneSignedOut() {
        assertTrue(asks.begin("a"))
        time+=GiftAsks.AGAIN_MS
        assertFalse(asks.begin("a"))
        assertFalse(asks.begin(""))
    }
    @Test fun aLateFailureForOneAccountLeavesTheNextAlone() {
        assertTrue(asks.begin("a"))
        assertTrue(asks.begin("b"));asks.end("b",true)
        asks.end("a",false)
        assertFalse(asks.begin("b"))
    }
    @Test fun signingOutForgets() {
        assertTrue(asks.begin("a"));asks.end("a",true)
        asks.forget()
        assertTrue(asks.begin("a"))
    }
}
