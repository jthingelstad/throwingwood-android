package com.throwingwood.app

import android.net.Uri
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.throwingwood.engine.*
import com.throwingwood.pitch.*
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Assume.assumeNotNull
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread

/** Where a link, a page or a refusal leads: the pitch already open, an account not heard yet, the
 *  guide of the game being played. */
class WayOnTest {
    @get:Rule val rule=createAndroidComposeRule<MainActivity>()
    private val code="abcdefgh"

    /** A game of its own with accounts on, signed in here or not; nothing answers at the debug
     *  build's api until [api] does. */
    private fun with(signedIn:Boolean,test:(Game)->Unit) {
        val app=rule.activity.application
        val vault=Vault(app)
        val before=listOf("account","owner").associateWith(vault::read)
        val files=app.noBackupFilesDir
        val settings=File(File(files,"art").apply { mkdirs() },"versions.json".encodeToByteArray().sha())
        val old=files.listFiles().orEmpty().filter { it.isFile }.associate { it.name to it.readBytes() }
        val kept=settings.takeIf { it.exists() }?.readBytes()
        val scope=CoroutineScope(Dispatchers.Main+SupervisorJob())
        var game:Game?=null
        try {
            vault.put("account",if(signedIn)"tw_session=test" else null);vault.put("owner",null)
            Checkpoints(files,"hand-taught").save(obj("handTaught" to true))
            settings.writeText("""{"schema":1,"social":{"accounts":true,"pitches":true}}""")
            rule.runOnUiThread { game=Game(app,scope) }
            rule.waitUntil(20000) { game!!.loaded && game!!.enabled("accounts") }
            test(game!!)
        } finally {
            rule.runOnUiThread { game?.close();scope.cancel() }
            before.forEach { (k,v)-> vault.put(k,v) }
            app.getSharedPreferences("vault",0).edit().commit()
            files.listFiles().orEmpty().filter { it.isFile && it.name !in old }.forEach { it.delete() }
            old.forEach { (name,bytes)-> File(files,name).writeBytes(bytes) }
            if(kept!=null)settings.writeBytes(kept) else settings.delete()
        }
    }

    /** The debug build's api, knowing one account and one Power Kubb pitch; null where the port is taken. */
    private fun api()=runCatching { ServerSocket(8798,20,InetAddress.getByName("127.0.0.1")) }.getOrNull()?.also { socket->
        thread(isDaemon=true) {
            while(!socket.isClosed) runCatching {
                socket.accept().use { s->
                    val lines=s.getInputStream().bufferedReader()
                    val path=lines.readLine().split(' ')[1].substringBefore('?')
                    while(!lines.readLine().isNullOrEmpty()) Unit
                    val body=when(path) {
                        "/api/account" -> """{"account":{"id":"test-account","card":{"name":"Giddy Ginkgo"}}}"""
                        "/api/pitch/$code" -> """{"pitch":{"code":"$code","variant":"power","mode":"invite","scene":"forge","name":"Quiet Forge"}}"""
                        else -> null
                    }
                    val said=body ?: """{"error":"not-found"}"""
                    s.getOutputStream().write(("HTTP/1.1 ${if(body==null)"404 Not Found" else "200 OK"}\r\nContent-Type: application/json\r\n"+
                        "Content-Length: ${said.length}\r\nConnection: close\r\n\r\n$said").encodeToByteArray())
                }
            }
        }
    }
    private fun notice(id:String,more:String="")=Uri.parse("https://play.throwingwood.com/p/$id?from=push$more")

    @Test fun aNoticeForTheOpenPitchGoesToIt() = with(false) { g->
        rule.runOnUiThread {
            g.join(code)
            g.push(Page.SETTINGS)
            g.link(notice(code))
            assertEquals("nothing to leave: it is this pitch","",g.pendingPitch)
            assertEquals(Page.LOBBY,g.page)
            g.link(notice("mnpqrstu"))
            assertTrue("another pitch is asked about first","mnpqrstu" in g.pendingPitch)
            assertEquals(Page.LOBBY,g.page)
        }
    }

    @Test fun aLinkWaitsForTheAccount() = with(true) { g->
        rule.runOnUiThread { assertFalse(g.signed);g.link(notice(code,"&variant=power")) }
        val server=api()
        assumeNotNull(server)
        server!!.use {
            rule.runOnUiThread { g.findAccount() }
            rule.waitUntil(20000) { g.pitch!=null || g.error.isNotEmpty() || g.page==Page.PITCH }
            rule.runOnUiThread {
                assertEquals("",g.error)
                assertEquals(KubbMode.POWER,g.pitch?.mode)
                assertEquals("test-account",g.pitch?.invite?.account)
            }
        }
    }

    /** Signed in with no signal is not signed out: the link says so, and nothing asks them to sign in. */
    @Test fun withNoSignalASignedInPlayerIsNotAskedToSignIn() = with(true) { g->
        rule.runOnUiThread { g.link(notice(code,"&variant=power")) }
        rule.waitUntil(20000) { g.error.isNotEmpty() || g.page==Page.PITCH }
        rule.runOnUiThread {
            assertEquals("Can't connect. Check your connection and try again.",g.error)
            assertNotEquals("the card that offers to sign in",Page.PITCH,g.page)
        }
    }

    /** From the board's menu the guide is the game's; from the home's Settings it is Kubb's again. */
    @Test fun theGuideIsForTheGameBeingPlayed() = with(false) { g->
        fun count(text:String,n:Int)=rule.onAllNodesWithText(text,ignoreCase=true).assertCountEquals(n)
        val kubb="Knock down the king last"
        val power="Every baton earns power. Kubbs earn more."
        rule.runOnUiThread { g.startMode(KubbMode.POWER) }
        rule.waitUntil(20000) { g.page==Page.BOARD && !g.busy || g.error.isNotEmpty() }
        rule.runOnUiThread {
            assertEquals("",g.error)
            g.push(Page.MENU);g.push(Page.GUIDE)
            rule.activity.setContent { if(g.page==Page.GUIDE)GamePages(g) }
        }
        count(power,1);count(kubb,0);count("Go to practice",1)
        rule.runOnUiThread { g.home();g.push(Page.SETTINGS);g.push(Page.GUIDE) }
        count(kubb,1);count(power,0)
        rule.runOnUiThread { g.practice() }
        rule.waitUntil(20000) { g.page==Page.BOARD && !g.busy || g.error.isNotEmpty() }
        rule.runOnUiThread { g.push(Page.MENU);g.push(Page.GUIDE) }
        count(kubb,1);count("Go to practice",0)
        rule.runOnUiThread { g.home();g.push(Page.SETTINGS);g.push(Page.GUIDE) }
        count("Go to practice",1)
    }

    /** A PIN that has not let this player in: nothing to tap that the api would refuse. */
    @Test fun aPitchWithAPinIsPlayedBeforeItIsFollowed() = with(false) { g->
        val pitch=obj("code" to code,"name" to "Quiet Quince","mode" to "open","scene" to "day","pin" to true,"playersHidden" to true)
        rule.runOnUiThread {
            g.account=obj("id" to "test-account","card" to obj("name" to "Giddy Ginkgo"))
            g.detail=pitch
            rule.activity.setContent { CompositionLocalProvider(LocalGame provides g) { PitchPage(g,g.detail) } }
        }
        rule.onNodeWithText(PitchSocial.FOLLOW_PIN).assertExists()
        rule.onAllNodesWithText("Follow",ignoreCase=true).assertCountEquals(0)
        rule.runOnUiThread { g.detail=org.json.JSONObject(pitch.toString()).put("playersHidden",false) }
        rule.onNodeWithText("Follow",ignoreCase=true).assertExists()
        rule.onAllNodesWithText(PitchSocial.FOLLOW_PIN).assertCountEquals(0)
    }

    /** Every reason the api gives (API.md "share") has words, in every language the app has. */
    @Test fun aMatchNotSharedSaysWhy() {
        for((why,said) in listOf("unavailable" to "Matches cannot be shared right now.",
            "engine" to "This match was played on another version of the game, so it cannot be shared.",
            "busy" to "Sharing is busy right now. Try again later.","name" to "Pick a name for your side.",
            "too-long" to "This match is too long to share.",
            "does-not-replay" to "This match did not pass the check, so it cannot be shared.",
            "new-reason" to "This match could not be shared.","" to "This match could not be shared.")) {
            assertEquals(why,said,shareRefused(why))
            for(tag in listOf("sv","de","es"))assertNotEquals("$tag $why",said,Phrases(tag)(said))
        }
    }
}
