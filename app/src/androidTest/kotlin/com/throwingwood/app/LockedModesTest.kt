package com.throwingwood.app

import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.throwingwood.engine.*
import com.throwingwood.pitch.*
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** The picker of a player who has finished nothing: what a tap does to a locked mode and what a
 * screen reader hears of it, until a game of Kubb is finished. */
class LockedModesTest {
    @get:Rule val rule=createAndroidComposeRule<MainActivity>()

    @Test fun aLockedModeSaysWhyAndStartsNothing() {
        val app=rule.activity.application
        val vault=Vault(app)
        val before=listOf("account","owner").associateWith(vault::read)
        val files=app.noBackupFilesDir
        val old=files.listFiles().orEmpty().filter { it.isFile }.associate { it.name to it.readBytes() }
        val scope=CoroutineScope(Dispatchers.Main+SupervisorJob())
        var game:Game?=null
        try {
            before.keys.forEach { vault.put(it,null) }
            old.keys.forEach { java.io.File(files,it).delete() }
            // a new player, whatever this device's own settings remember of its throws
            Checkpoints(files,"hand-progress").save(obj("returning" to false))
            Checkpoints(files,"hand-taught").save(obj("handTaught" to true))
            rule.runOnUiThread { game=Game(app,scope) }
            val g=game!!
            rule.waitUntil(20000) { g.loaded }
            rule.runOnUiThread {
                g.push(Page.MODES)
                rule.activity.setContent { Wood(g) }
            }
            val locked=hasContentDescription("Finish a game of Kubb to open this mode.",substring=true)
            for(name in listOf("Baseball Kubb","Power Kubb","Speed Kubb")) {
                // one item: the name, that it is locked, and why; no picture or text of its own beside it
                val card=rule.onNode(hasContentDescription("$name. Locked. Finish a game of Kubb to open this mode.",substring=true))
                card.onChildren().assertCountEquals(0)
                rule.onAllNodesWithText(name,ignoreCase=true).assertCountEquals(0)
                card.performScrollTo().assertIsDisplayed().assertIsNotEnabled()
                    .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role,Role.Button)).assert(isFocusable())
                card.performTouchInput { click() }
                rule.waitForIdle()
                assertEquals(name,Page.MODES,g.page)
            }
            rule.runOnUiThread {
                g.backyard=g.backyard.copy(togo=false)
                g.home();g.play(false)
            }
            rule.waitUntil(20000) { g.page==Page.BOARD && !g.busy }
            rule.runOnUiThread { g.session.act(obj("type" to "resign","side" to "A")) }
            rule.waitUntil(20000) { rule.runOnUiThread { g.session.tick(5.0) };g.page==Page.END }
            rule.runOnUiThread { g.home();g.push(Page.MODES) }
            rule.waitUntil(10000) { rule.onAllNodesWithContentDescription("Baseball Kubb.",substring=true).fetchSemanticsNodes().isNotEmpty() }
            rule.onAllNodes(locked).assertCountEquals(0)
            // open: the picker picks it, a swipe on Home goes on, and PLAY opens its setup
            rule.onNode(hasContentDescription("Baseball Kubb.",substring=true) and isEnabled()).performScrollTo().performClick()
            rule.waitUntil(10000) { g.page==Page.PLAY && g.homeMode==HomeMode.BASEBALL }
            rule.onNodeWithContentDescription("Baseball Kubb. Show all modes").performTouchInput { swipeLeft() }
            rule.waitUntil(10000) { g.homeMode==HomeMode.POWER }
            rule.onNodeWithContentDescription("Previous mode: Baseball Kubb").performClick()
            rule.waitUntil(10000) { g.homeMode==HomeMode.BASEBALL }
            rule.onNodeWithText("PLAY BALL").performScrollTo().performClick()
            rule.waitUntil(10000) { g.page==Page.BASEBALL }
        } finally {
            rule.runOnUiThread { game?.close();scope.cancel() }
            before.forEach { (k,v)-> vault.put(k,v) }
            app.getSharedPreferences("vault",0).edit().commit()
            files.listFiles().orEmpty().filter { it.isFile }.forEach { it.delete() }
            old.forEach { (name,bytes)-> java.io.File(files,name).writeBytes(bytes) }
        }
    }
}
