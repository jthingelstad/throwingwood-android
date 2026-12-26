package com.throwingwood.app

import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.throwingwood.engine.*
import com.throwingwood.pitch.*
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** Settings' About: the version, and the web's credits. */
class AboutTest {
    @get:Rule val rule=createAndroidComposeRule<MainActivity>()
    private val credit="Baseball Kubb was created by Andy Terveer."
    private fun count(text:String)=rule.onAllNodesWithText(text,ignoreCase=true).fetchSemanticsNodes().size
    private fun shown(text:String)=rule.waitUntil(10000) { count(text)>0 }

    @Test fun itOpensFromSettingsAndCreditsBaseball() {
        val app=rule.activity.application
        val vault=Vault(app)
        val before=vault.read("account")
        val taught=Checkpoints(app.noBackupFilesDir,"hand-taught")
        val knew=taught.exists
        val scope=CoroutineScope(Dispatchers.Main+SupervisorJob())
        var game:Game?=null
        try {
            vault.put("account",null)
            rule.runOnUiThread { game=Game(app,scope) }
            val g=game!!
            rule.waitUntil(20000) { g.loaded }
            rule.runOnUiThread {
                g.push(Page.SETTINGS)
                rule.activity.setContent { CompositionLocalProvider(LocalGame provides g) { if(g.page==Page.SETTINGS)Wood(g) else if(g.page in cards)PaperScreen(g) } }
            }
            shown("About")
            assertEquals("the version moved to About",0,rule.onAllNodesWithText("Engine ",substring=true).fetchSemanticsNodes().size)
            rule.onNodeWithText("About").performScrollTo().performClick()
            rule.waitUntil(10000) { g.page==Page.ABOUT }
            rule.waitUntil(10000) {rule.onAllNodesWithText(credit,substring=true).fetchSemanticsNodes().isNotEmpty()}
            rule.onNodeWithText("Throwing Wood 4",substring=true).assertExists()
            rule.onNodeWithText("Tom Keekley",substring=true).assertExists()
            rule.onNodeWithText("Engine ",substring=true).assertExists()

            rule.onNodeWithText("Back",ignoreCase=true).performClick()
            rule.waitUntil(10000) { g.page==Page.SETTINGS }

            // the start screen leaves the credit to About
            rule.runOnUiThread {
                g.account=obj("id" to "test-account")
                g.pick(HomeMode.BASEBALL);g.playHome(HomeMode.BASEBALL)
            }
            // a device that was played on has a game kept here
            rule.waitUntil(10000) { count("Set up your game")+count("Your game is waiting")>0 }
            assertEquals(0,count(credit))

            // and so do Baseball's own rules
            taught.save(obj("handTaught" to true))
            rule.runOnUiThread { g.startMode(KubbMode.BASEBALL) }
            rule.waitUntil(20000) { !g.busy && g.page==Page.BOARD }
            rule.runOnUiThread { g.push(Page.GUIDE) }
            shown("How Baseball Kubb plays")
            assertEquals(0,count(credit))
        } finally {
            Checkpoints(app.noBackupFilesDir,"baseball-4").clear()
            if(!knew)taught.clear()
            rule.runOnUiThread { game?.close();scope.cancel() }
            vault.put("account",before)
            app.getSharedPreferences("vault",0).edit().commit()
        }
    }
    private val cards=setOf(Page.ABOUT,Page.BASEBALL,Page.GUIDE)
}
