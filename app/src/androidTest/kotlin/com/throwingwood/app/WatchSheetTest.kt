package com.throwingwood.app

import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.throwingwood.engine.*
import com.throwingwood.renderer.Session
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class WatchSheetTest {
    @get:Rule val rule=createAndroidComposeRule<MainActivity>()

    /** The card after two bots' match opens that match's sheet, not the one looked at before. */
    @Test fun theWatchedMatchsOwnSheetOpens() {
        val scope=CoroutineScope(Dispatchers.Main+SupervisorJob())
        var game:Game?=null
        try {
            rule.runOnUiThread { game=Game(rule.activity.application,scope) }
            val g=game!!
            rule.waitUntil(20000) { g.loaded }
            rule.runOnUiThread { g.watchBots() }
            rule.waitUntil(20000) { g.session.mode==Session.Mode.WATCH && !g.busy && g.page==Page.BOARD }
            rule.runOnUiThread {
                g.sheet=obj("text" to "another match")
                rule.activity.setContent { CompositionLocalProvider(LocalGame provides g) { if(g.page!=Page.SHEET)EndCard(g) } }
            }
            rule.onNodeWithText("SCORE SHEET").performScrollTo().performClick()
            rule.waitUntil(10000) { g.page==Page.SHEET }
            assertTrue(g.sheet.str("text"),"North" in g.sheet.str("text"))
        } finally { rule.runOnUiThread { game?.close();scope.cancel() } }
    }
}
