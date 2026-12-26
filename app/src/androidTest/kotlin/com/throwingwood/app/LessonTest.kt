package com.throwingwood.app

import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.throwingwood.engine.*
import com.throwingwood.pitch.*
import com.throwingwood.renderer.TimedThrow
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File

/** The throw lesson, left from the menu: a skip, not a lesson done. */
class LessonTest {
    @get:Rule val rule=createAndroidComposeRule<MainActivity>()

    @Test fun skippingFromTheMenuCountsAsASkip() {
        val app=rule.activity.application
        val vault=Vault(app)
        val before=vault.read("account")
        val files=listOf("hand-taught","hand-progress").map { File(app.noBackupFilesDir,it) }
        val kept=files.map { it.takeIf(File::exists)?.readBytes() }
        val old=app.noBackupFilesDir.listFiles().orEmpty().map { it.name }.toSet()
        val crumbs=Crumbs.shared
        val scope=CoroutineScope(Dispatchers.Main+SupervisorJob())
        var game:Game?=null
        fun counted()=Crumbs.shared.read().objects().filter { it.str("k")=="count" }.map { it.str("n") }
        try {
            vault.put("account",null)
            files.forEach { it.delete() }
            rule.runOnUiThread { game=Game(app,scope) }
            val g=game!!
            rule.waitUntil(20000) { g.loaded }
            rule.runOnUiThread { g.play(false) }
            rule.waitUntil(20000) { g.session.lesson && !g.busy && g.page==Page.BOARD }
            // the open pitch is the button, as on the web
            rule.runOnUiThread { rule.activity.setContent { CompositionLocalProvider(LocalGame provides g) { Board(g) } } }
            rule.waitForIdle()
            assertEquals(TimedThrow.Phase.THROW,g.session.stroke.phase)
            rule.onRoot().performTouchInput { click(androidx.compose.ui.geometry.Offset(width*.3f,height*.35f)) }
            rule.waitUntil(5000) { g.session.stroke.phase!=TimedThrow.Phase.THROW }
            // the web's lesson: its line, Skip beside the swing, and no numbered steps
            val m=Messages("en")
            rule.onNodeWithText("Practice · "+m("timedHand.guided").uppercase()).assertIsDisplayed()
            rule.onNodeWithText(m("timedHand.skip")).assertIsDisplayed()
            rule.onAllNodesWithText("2").assertCountEquals(0)
            rule.runOnUiThread { g.session.stroke.cancel() }
            rule.runOnUiThread {
                rule.activity.setContent { CompositionLocalProvider(LocalGame provides g) { ThrowHand(g.session,Modifier.size(300.dp)) { 0.0 } } }
            }
            // a screen reader hears the three presses, not the 3.x ring's
            rule.waitUntil(10000) { rule.onNodeWithContentDescription("Throwing hand. Press THROW",substring=true).isDisplayed() }
            Crumbs.shared=Crumbs()
            rule.runOnUiThread {
                g.push(Page.MENU)
                rule.activity.setContent { CompositionLocalProvider(LocalGame provides g) { if(g.page==Page.MENU)PaperScreen(g) } }
            }
            val skip=Messages("en")("timedHand.skip")
            rule.waitUntil(10000) { rule.onNodeWithText(skip,ignoreCase=true).isDisplayed() }
            rule.onNodeWithText(skip,ignoreCase=true).performClick()
            rule.waitUntil(20000) { !g.session.lesson && files[0].exists() }
            assertTrue(counted().toString(),"hand_lesson_skip" in counted())
            assertFalse(counted().toString(),"hand_lesson_done" in counted())
        } finally {
            Crumbs.shared=crumbs
            rule.runOnUiThread { game?.close();scope.cancel() }
            vault.put("account",before)
            app.getSharedPreferences("vault",0).edit().commit()
            app.noBackupFilesDir.listFiles().orEmpty().filter { it.isFile && it.name !in old }.forEach { it.delete() }
            files.zip(kept).forEach { (f,b)-> if(b!=null)f.writeBytes(b) else f.delete() }
        }
    }
}
