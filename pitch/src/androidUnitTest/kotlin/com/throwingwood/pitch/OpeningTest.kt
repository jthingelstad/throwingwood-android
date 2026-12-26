package com.throwingwood.pitch

import com.throwingwood.engine.*
import org.junit.Assert.*
import org.junit.Test

class OpeningTest {
    @Test fun onlyAskForAMissingSealAfterBothPlayersAreBound() {
        val committed=obj("A" to true)
        val need=obj("kind" to "togo","blind" to obj("committed" to committed))
        assertFalse(needsReveal(need,"A"))
        committed.put("B",true)
        assertTrue(needsReveal(need,"A"))
        need.put("thrown",obj("B" to true))
        assertTrue(needsReveal(need,"A"))
        assertFalse(needsReveal(need,"B"))
        need.put("resignPending","A")
        assertFalse(needsReveal(need,"A"))
    }
}
