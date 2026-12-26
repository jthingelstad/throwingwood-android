package com.throwingwood.app

import android.app.Application
import androidx.test.platform.app.InstrumentationRegistry
import com.throwingwood.engine.*
import com.throwingwood.pitch.*
import kotlinx.coroutines.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread

/** Opened with no signal, a signed-in player's account comes back when the signal does. */
class OfflineLaunchTest {
    private val app=InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application

    /** The debug build's api address, answering every request with one account. */
    private fun api()=server(8798,"""{"account":{"id":"test-account","card":{"name":"Giddy Ginkgo"}}}""")
    private fun server(port:Int,body:String)=ServerSocket(port,20,InetAddress.getByName("127.0.0.1")).also { socket->
        thread(isDaemon=true) {
            while(!socket.isClosed) runCatching {
                socket.accept().use { s->
                    val lines=s.getInputStream().bufferedReader()
                    while(!lines.readLine().isNullOrEmpty()) Unit
                    s.getOutputStream().write(("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\n"+
                        "Content-Length: ${body.length}\r\nConnection: close\r\n\r\n$body").encodeToByteArray())
                }
            }
        }
    }

    @Test fun theAccountComesBackWithTheSignal() = runBlocking(Dispatchers.Main) {
        val vault=Vault(app)
        val before=vault.read("account")
        val owner=vault.read("owner")
        val player=vault.read("player")
        val settings=File(File(app.noBackupFilesDir,"art").apply { mkdirs() },"versions.json".encodeToByteArray().sha())
        val kept=settings.takeIf { it.exists() }?.readBytes()
        val scope=CoroutineScope(Dispatchers.Main+SupervisorJob())
        var server:ServerSocket?=null
        var game:Game?=null
        try {
            vault.put("account","tw_session=test");vault.put("owner",null);vault.put("player",null)
            settings.writeText("""{"schema":1,"social":{"accounts":true}}""")
            val g=Game(app,scope).also { game=it }
            withTimeout(20000) { while(!g.enabled("accounts")) delay(50) }
            delay(1500)
            assertTrue("still signed in on the phone",g.api.signedIn)
            assertFalse("never heard, so nobody to show",g.signed)
            server=withContext(Dispatchers.IO) { api() }
            g.findAccount()
            withTimeout(20000) { while(!g.signed) delay(50) }
            assertEquals("Giddy Ginkgo",g.name)
            assertEquals("kept for the next launch","test-account",vault.read("owner"))
            // no signal again: still them, and the account asked for when it is back
            g.close();server?.close();server=null
            val next=Game(app,scope).also { game=it }
            assertTrue("no signal, still signed in",next.signed)
            assertFalse("the account has not answered yet",next.accountHeard)
            assertEquals("Giddy Ginkgo",next.name)
            withTimeout(20000) { while(!next.enabled("accounts")) delay(50) }
            server=withContext(Dispatchers.IO) { api() }
            withTimeout(20000) { while(!next.accountHeard) { next.findAccount();delay(200) } }
        } finally {
            game?.close()
            scope.cancel()
            server?.close()
            vault.put("account",before);vault.put("owner",owner);vault.put("player",player)
            // the vault writes in the background, and the test's process ends right after this
            app.getSharedPreferences("vault",0).edit().commit()
            if(kept!=null) settings.writeBytes(kept) else settings.delete()
        }
    }

    /** The very first launch, with no signal: Sign in comes by itself once there is one. */
    @Test fun theSettingsAreAskedForAgain() = runBlocking(Dispatchers.Main) {
        val vault=Vault(app)
        val before=vault.read("account")
        val name="versions.json".encodeToByteArray().sha()
        val files=listOf(name,"$name.etag").map { File(File(app.noBackupFilesDir,"art").apply { mkdirs() },it) }
        val kept=files.map { f->f.takeIf { it.exists() }?.readBytes() }
        val scope=CoroutineScope(Dispatchers.Main+SupervisorJob())
        var site:ServerSocket?=null
        var game:Game?=null
        try {
            vault.put("account",null)
            files.forEach { it.delete() }
            val g=Game(app,scope).also { game=it;it.askAgain=200 }
            withTimeout(20000) { while(!g.loaded) delay(50) }
            delay(1500)
            assertFalse("no signal, no settings",g.enabled("accounts"))
            site=withContext(Dispatchers.IO) { server(4322,"""{"schema":1,"social":{"accounts":true}}""") }
            withTimeout(20000) { while(!g.enabled("accounts")) delay(50) }
        } finally {
            game?.close()
            scope.cancel()
            site?.close()
            vault.put("account",before)
            app.getSharedPreferences("vault",0).edit().commit()
            files.zip(kept).forEach { (f,b)-> if(b!=null) f.writeBytes(b) else f.delete() }
        }
    }

    /** The next launch, with no signal at all: the games of the player who is signed in. */
    @Test fun withNoSignalTheGamesAreStillTheirs() = runBlocking(Dispatchers.Main) {
        val vault=Vault(app)
        val before=listOf("account","owner","player").associateWith(vault::read)
        val files=app.noBackupFilesDir
        val scope=CoroutineScope(Dispatchers.Main+SupervisorJob())
        val taught=com.throwingwood.pitch.Checkpoints(files,"hand-taught")
        val old=files.listFiles().orEmpty().map { it.name }.toSet()
        var game:Game?=null
        suspend fun until(what:String,done:()->Boolean) {
            withTimeoutOrNull(20000) { while(!done()) { game!!.session.tick(.05);delay(10) };true }
                ?: fail("$what: ${game!!.page} ${game!!.session.kind} ${game!!.error}")
        }
        suspend fun launch()=Game(app,scope).also { game=it;withTimeout(20000) { while(!it.loaded) delay(50) } }
        try {
            vault.put("account","tw_session=test");vault.put("owner","offline-test")
            taught.save(com.throwingwood.engine.obj("handTaught" to true))
            val g=launch()
            assertFalse(g.signed)
            assertEquals("offline-test",g.accountId)
            g.play(false)
            until("a match opens") { !g.busy && g.page==Page.BOARD }
            assertEquals("offline-test",g.session.track.getString("owner"))
            assertTrue(g.saveExists)
            g.close()
            val again=launch()
            assertTrue("Resume is offered",again.saveExists)
            val at=g.session.track.getString("hash")
            again.play()
            until("the match resumes") { again.page==Page.BOARD }
            assertEquals(at,again.session.track.getString("hash"))
            // finished here, the result waits for this account and goes when it is heard
            val over=org.json.JSONObject(again.session.track.toString()).put("done",true)
            again.session.save!!(over)
            assertEquals("offline-test",ResultQueue(files,"result-").read(over.getString("uuid"))!!.getString("owner"))
            again.close()
            vault.put("account",null)
            val guest=launch()
            assertEquals("signed out: not another player's games","",guest.accountId)
        } finally {
            game?.close()
            scope.cancel()
            before.forEach { (k,v)-> vault.put(k,v) }
            app.getSharedPreferences("vault",0).edit().commit()
            files.listFiles().orEmpty().filter { it.isFile && it.name !in old }.forEach { it.delete() }
        }
    }

    /** Signed out, no signal and the api never heard from: every mode starts a game. Then an answer
     *  that names a mode this app does not know still pauses the one it does. */
    @Test fun aFirstRunOffersEveryModeAndAPauseIsKept() = runBlocking(Dispatchers.Main) {
        val vault=Vault(app)
        val before=listOf("account","owner","player").associateWith(vault::read)
        val files=app.noBackupFilesDir
        val scope=CoroutineScope(Dispatchers.Main+SupervisorJob())
        val names=setOf("public-modes-4","hand-taught","power-4","speed-4","baseball-4","many-4")
        val old=files.listFiles().orEmpty().filter { it.isFile }.associate { it.name to it.readBytes() }
        var game:Game?=null
        suspend fun launch()=Game(app,scope).also { game=it;withTimeout(20000) { while(!it.loaded) delay(50) } }
        suspend fun start(g:Game,mode:KubbMode) {
            g.startMode(mode)
            withTimeoutOrNull(20000) { while(g.busy || g.page!=Page.BOARD && g.error.isBlank()) delay(20) }
        }
        try {
            vault.put("account",null);vault.put("owner",null)
            names.forEach { Checkpoints(files,it).clear() }
            Checkpoints(files,"hand-taught").save(obj("handTaught" to true))
            val g=launch()
            g.refreshModes()
            assertFalse(g.signed)
            for(mode in KubbMode.entries.drop(1)) {
                assertTrue(mode.name,g.modeAccess(mode))
                start(g,mode)
                assertEquals(mode.name,"",g.error)
                assertEquals(mode.name,Page.BOARD,g.page)
                assertEquals(mode.id,g.session.variant.str("id"))
                g.home()
            }
            g.close()
            assertTrue(PublicModes(files).update(JSONObject("""{"engine":"4.1","public":["croquet"],"disabled":["croquet","power"],"beta":["croquet"]}""")))
            val again=launch()
            for(mode in KubbMode.entries)assertEquals(mode.name,mode!=KubbMode.POWER,again.modeAccess(mode))
            start(again,KubbMode.POWER)
            assertEquals(ModePitch.PAUSED,again.error)
        } finally {
            game?.close()
            scope.cancel()
            before.forEach { (k,v)-> vault.put(k,v) }
            app.getSharedPreferences("vault",0).edit().commit()
            files.listFiles().orEmpty().filter { it.isFile && it.name !in old }.forEach { it.delete() }
            names.forEach { n-> old[n]?.let { File(files,n).writeBytes(it) } }
        }
    }

    @Test fun theAlertChannelIsNamedInTheAppsLanguage() = runBlocking(Dispatchers.Main) {
        val manager=app.getSystemService(android.app.NotificationManager::class.java)
        val vault=Vault(app)
        val before=vault.read("account")
        val kept=app.getSharedPreferences("alerts",0).getString("language",null)
        val scope=CoroutineScope(Dispatchers.Main+SupervisorJob())
        var game:Game?=null
        fun name()=manager.getNotificationChannel("pitch")?.name?.toString()
        try {
            vault.put("account",null)
            app.nameChannel()
            val g=Game(app,scope).also { game=it }
            withTimeout(20000) { while(!g.loaded) delay(50) }
            val guest=g.language.guest
            for(tag in listOf("sv","es","de","en")) {
                g.language.choose(tag) {}
                androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
                withTimeout(10000) { while(name()!=Phrases(tag)("Pitches you follow") || g.language.saving) delay(20) }
                assertEquals("a push that starts no game says it too",tag,app.alertWords().language)
            }
            g.language.choose(guest) {}
        } finally {
            game?.close()
            scope.cancel()
            vault.put("account",before)
            app.getSharedPreferences("alerts",0).edit().putString("language",kept).commit()
            app.nameChannel()
        }
    }
}
