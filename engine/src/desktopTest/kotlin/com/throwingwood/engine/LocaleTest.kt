package com.throwingwood.engine

import org.junit.Assert.assertEquals
import org.junit.Test

class LocaleTest {
    @Test fun snapshotKeysAndDecimalsUseTheReferenceLocale() = Engine().use {
        val json=it.trusted("return tw.web.json.encode({raised=0, raiseTotal=2, x=1.25})")
        assertEquals("""{"raiseTotal":2,"raised":0,"x":1.25}""", json)
    }
}
