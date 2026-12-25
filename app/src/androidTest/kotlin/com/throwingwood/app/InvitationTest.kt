package com.throwingwood.app

import androidx.activity.compose.setContent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.throwingwood.engine.*
import com.throwingwood.pitch.*
import kotlinx.coroutines.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeNotNull
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread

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

    /** Shown once it is laid out: a slow emulator can be asked before. */
    private fun shown(text:String)=rule.waitUntil(10000) { rule.onNodeWithText(text,ignoreCase=true).isDisplayed() }

    @Test fun itOffersToSignInAndIsThereAfterwards() = with { g->
        show(g,invite)
        shown("Power Kubb · Beta")
        rule.onAllNodesWithText("Join",ignoreCase=true).assertCountEquals(0)
        rule.onNodeWithText("Sign in",ignoreCase=true).performClick()
        rule.runOnIdle { assertEquals(Page.ACCOUNT,g.page) }
        // what the sign-in card does once the api has answered
        rule.runOnUiThread {
            g.account=obj("id" to "test-account","card" to obj("name" to "Giddy Ginkgo"))
            g.back()
        }
        shown("Join")
        shown("Watch")
    }

    /** The sign-in email is written in the language the app is in (API.md "account/start"). */
    @Test fun theSignInEmailIsAskedForInTheAppsLanguage() = with { g->
        // the debug build's api, unless this device's port is taken by a real local one
        val server=runCatching { ServerSocket(8798,8,InetAddress.getByName("127.0.0.1")) }.getOrNull()
        assumeNotNull(server)
        val asked=java.util.concurrent.LinkedBlockingQueue<JSONObject>()
        server!!.use {
            thread(isDaemon=true) {
                while(true) runCatching {
                    server.accept().use { s->
                        val input=s.getInputStream().bufferedReader()
                        val path=input.readLine().split(' ')[1]
                        var length=0
                        while(true) {
                            val line=input.readLine()
                            if(line.isNullOrEmpty())break
                            if(line.startsWith("content-length:",ignoreCase=true))length=line.substringAfter(':').trim().toInt()
                        }
                        val body=CharArray(length)
                        var n=0
                        while(n<length)n+=input.read(body,n,length-n).also { check(it>0) }
                        if(path=="/api/account/start")asked.add(JSONObject(String(body)))
                        s.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: 2\r\nConnection: close\r\n\r\n{}".encodeToByteArray())
                    }
                }.onFailure { if(server.isClosed)return@thread }
            }
            rule.runOnUiThread {
                g.language.deviceChanged(listOf("sv"))
                g.push(Page.ACCOUNT)
                rule.activity.setContent { Wood(g) }
            }
            // outside the app's own words the card is in English: the request alone follows the language
            rule.waitUntil(10000) { rule.onNode(hasSetTextAction()).isDisplayed() }
            rule.onNode(hasSetTextAction()).performTextInput("player@example.com")
            // the keyboard's last key does what the button does
            rule.onNode(hasSetTextAction()).performImeAction()
            val sent=asked.poll(10,java.util.concurrent.TimeUnit.SECONDS)
            assertEquals("sv",sent?.str("language"))
        }
    }

    @Test fun foundByItsTagItSaysAnInvitationIsNeeded() = with { g->
        show(g,JSONObject(invite.toString()).put("code",JSONObject.NULL).put("tag","PLAY2345"))
        shown("Power Kubb · Beta")
        shown("An invitation is needed to join this pitch.")
        rule.onAllNodesWithText("Join",ignoreCase=true).assertCountEquals(0)
    }
}
