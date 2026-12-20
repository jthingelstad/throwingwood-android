package com.throwingwood.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Lua raises errors by longjmp. On Windows a bad jump stops the JVM, so
 * raise one inside pcall and one out to the host, then keep using the engine. */
class ErrorTest {
    @Test fun luaErrorsReturnToTheCallerAndTheEngineKeepsWorking() = Engine().use {
        assertEquals("caught", it.trusted("return select(2, pcall(error, 'caught', 0))"))
        try {
            it.trusted("error('raised to the host', 0)")
            fail("the Lua error did not reach the host")
        } catch (e: IllegalStateException) {
            assertTrue(e.message!!, "raised to the host" in e.message!!)
        }
        assertEquals("3", it.trusted("return tostring(1 + 2)"))
    }
}
