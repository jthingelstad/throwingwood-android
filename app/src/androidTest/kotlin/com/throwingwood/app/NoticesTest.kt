package com.throwingwood.app

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test

/** Settings' Open-source licenses page reads the notices every variant carries. */
class NoticesTest {
    private val app=InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun theAppCarriesItsNotices() {
        val text=app.assets.open("third-party-notices.txt").use { it.readBytes().decodeToString() }
        val titles=noticeParagraphs(text).mapNotNull(::noticeTitle)
        assertEquals(listOf("Libraries","Bundled sources and fonts","Texts the libraries carry"),titles)
    }
}
