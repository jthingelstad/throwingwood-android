package com.throwingwood.app

import androidx.activity.compose.setContent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.throwingwood.engine.*
import com.throwingwood.pitch.*
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File

/** A mode's invitation, opened by a player who is not signed in. */
class InvitationTest {
    @get:Rule val rule=createAndroidComposeRule<MainActivity>()
    private val invite=obj("variant" to "power","code" to "abcdefgh","mode" to "invite","scene" to "forge","name" to "Quiet Forge")

    /** A game of its own with accounts on; nothing answers at the debug build's api. */
    private fun with(test:(Game)->Unit) {
        val app=rule.activity.application
        val vault=Vault(app)
        val before=vault.read("account")
        val settings=File(File(app.noBackupFilesDir,"art").apply { mkdirs() },"versions.json".encodeToByteArray().sha())
        val kept=settings.takeIf { it.exists() }?.readBytes()
        val scope=CoroutineScope(Dispatchers.Main+SupervisorJob())
        var game:Game?=null
        try {
            vault.put("account",null)
            settings.writeText("""{"schema":1,"social":{"accounts":true}}""")
            rule.runOnUiThread { game=Game(app,scope) }
            rule.waitUntil(20000) { game!!.enabled("accounts") }
            test(game!!)
        } finally {
            rule.runOnUiThread { game?.close();scope.cancel() }
            vault.put("account",before)
            app.getSharedPreferences("vault",0).edit().commit()
            if(kept!=null)settings.writeBytes(kept) else settings.delete()
        }
    }
    private fun show(g:Game,p:JSONObject) = rule.runOnUiThread {
        g.detail=p
        g.tab(Page.PLAY);g.push(Page.PITCH)
        rule.activity.setContent { if(g.page==Page.PITCH)PitchPage(g,g.detail) }
    }

    @Test fun itOffersToSignInAndIsThereAfterwards() = with { g->
        show(g,invite)
        rule.onNodeWithText("Power Kubb · Beta").assertIsDisplayed()
        rule.onAllNodesWithText("Join",ignoreCase=true).assertCountEquals(0)
        rule.onNodeWithText("Sign in",ignoreCase=true).performClick()
        rule.runOnIdle { assertEquals(Page.ACCOUNT,g.page) }
        // what the sign-in card does once the api has answered
        rule.runOnUiThread {
            g.account=obj("id" to "test-account","card" to obj("name" to "Giddy Ginkgo"),"modes" to JSONArray(listOf("power")))
            g.back()
        }
        rule.onNodeWithText("Join",ignoreCase=true).assertIsDisplayed()
        rule.onNodeWithText("Watch",ignoreCase=true).assertIsDisplayed()
    }

    @Test fun foundByItsTagItSaysAnInvitationIsNeeded() = with { g->
        show(g,JSONObject(invite.toString()).put("code",JSONObject.NULL).put("tag","PLAY2345"))
        rule.onNodeWithText("Power Kubb · Beta").assertIsDisplayed()
        rule.onNodeWithText("An invitation is needed to join this pitch.").assertIsDisplayed()
        rule.onAllNodesWithText("Join",ignoreCase=true).assertCountEquals(0)
    }
}
