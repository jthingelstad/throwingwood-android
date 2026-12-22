package com.throwingwood.app

import android.app.Application
import androidx.test.platform.app.InstrumentationRegistry
import com.throwingwood.pitch.Vault
import com.throwingwood.pitch.sha
import kotlinx.coroutines.*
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
    private fun api()=ServerSocket(8798,20,InetAddress.getByName("127.0.0.1")).also { socket->
        thread(isDaemon=true) {
            while(!socket.isClosed) runCatching {
                socket.accept().use { s->
                    val lines=s.getInputStream().bufferedReader()
                    while(!lines.readLine().isNullOrEmpty()) Unit
                    val body="""{"account":{"id":"test-account","card":{"name":"Giddy Ginkgo"}}}"""
                    s.getOutputStream().write(("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\n"+
                        "Content-Length: ${body.length}\r\nConnection: close\r\n\r\n$body").encodeToByteArray())
                }
            }
        }
    }

    @Test fun theAccountComesBackWithTheSignal() = runBlocking(Dispatchers.Main) {
        val vault=Vault(app)
        val before=vault.read("account")
        val settings=File(File(app.noBackupFilesDir,"art").apply { mkdirs() },"versions.json".encodeToByteArray().sha())
        val kept=settings.takeIf { it.exists() }?.readBytes()
        val scope=CoroutineScope(Dispatchers.Main+SupervisorJob())
        var server:ServerSocket?=null
        var game:Game?=null
        try {
            vault.put("account","tw_session=test")
            settings.writeText("""{"schema":1,"social":{"accounts":true}}""")
            val g=Game(app,scope).also { game=it }
            withTimeout(20000) { while(!g.enabled("accounts")) delay(50) }
            delay(1500)
            assertTrue("still signed in on the phone",g.api.signedIn)
            assertFalse("no signal, no account",g.signed)
            server=withContext(Dispatchers.IO) { api() }
            g.findAccount()
            withTimeout(20000) { while(!g.signed) delay(50) }
            assertEquals("Giddy Ginkgo",g.name)
        } finally {
            game?.close()
            scope.cancel()
            server?.close()
            vault.put("account",before)
            // the vault writes in the background, and the test's process ends right after this
            app.getSharedPreferences("vault",0).edit().commit()
            if(kept!=null) settings.writeBytes(kept) else settings.delete()
        }
    }
}
