package com.throwingwood.desktop

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import com.google.zxing.*
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.throwingwood.app.*
import com.throwingwood.engine.*
import com.throwingwood.input.*
import com.throwingwood.pitch.*
import kotlinx.coroutines.*
import okhttp3.mockwebserver.*
import org.json.JSONObject
import java.io.File
import java.net.InetAddress
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
import javax.imageio.ImageIO
import kotlin.test.*

@OptIn(ExperimentalComposeUiApi::class)
class SteamWindowTest {
    private val code="STEAM-ABCD-2345"
    private val tag="#K7QM3RXT"
    private val account=obj("id" to "original","tag" to tag,"card" to obj("name" to "Tall Pine"))
    private val tickets=AtomicInteger()
    private val first=SteamUser("first","Violet Oak") {
        SteamTickets.Ticket(tickets.incrementAndGet().toString().repeat(32)) {}
    }
    @Volatile private var approved=false
    @Volatile private var linked=false
    @Volatile private var started=false
    @Volatile private var polled=false
    @Volatile private var cancelled=false
    @Volatile private var offline=false

    private inner class Site:okhttp3.mockwebserver.Dispatcher() {
        override fun dispatch(request:RecordedRequest):MockResponse {
            val reply=MockResponse()
            if(offline)return reply.setSocketPolicy(SocketPolicy.DISCONNECT_AT_START)
            val data=when(request.path) {
                "/versions.json" -> obj("schema" to 1,"social" to obj("steamPair" to true,"badges" to true))
                "/api/account/steam" -> if(!linked) {
                    reply.setResponseCode(409)
                    obj("error" to "steam-unlinked")
                } else {
                    reply.addHeader("Set-Cookie","tw_session=first; Path=/; HttpOnly")
                    obj("account" to account)
                }
                "/api/account/steam/pair/start" -> {
                    started=true
                    obj("code" to code,"poll" to "x".repeat(43),"every" to 5,"expires" to System.currentTimeMillis()+600000)
                }
                "/api/account/steam/pair/poll" -> {
                    polled=true
                    if(approved) obj("name" to "Tall Pine","tag" to tag) else obj("waiting" to true)
                }
                "/api/account/steam/pair/finish" -> {
                    linked=approved && JSONObject(request.body.readUtf8()).str("confirm")==tag
                    obj("linked" to linked)
                }
                "/api/account/steam/pair/cancel" -> {
                    cancelled=true
                    obj("cancelled" to true)
                }
                "/api/account" -> if(request.getHeader("Cookie")=="tw_session=first") obj("account" to account)
                    else return reply.setResponseCode(401).setBody("""{"error":"signed-out"}""")
                "/api/account/chips?variant=any" -> obj("balance" to 37)
                else -> return reply.setResponseCode(404)
            }
            return reply.setBody(data.toString())
        }
    }

    private fun local(test:suspend (File,Endpoints)->Unit) {
        val dir=Files.createTempDirectory("steam-scope").toFile()
        val server=MockWebServer().apply { dispatcher=Site();start(InetAddress.getByName("127.0.0.1"),0) }
        val url="http://127.0.0.1:${server.port}"
        try {
            runBlocking { withContext(Dispatchers.Main) { test(dir,Endpoints(url,url.replace("http","ws"),url,true)) } }
        } finally { server.shutdown(); dir.deleteRecursively() }
    }
    private suspend fun until(ready:()->Boolean)=withTimeout(10000) { while(!ready())delay(20) }

    @Test fun switchUserAndEnvironmentNeverImportPreviousState()=local { root,endpoints ->
        Vault(File(root,"guests")).put("account","tw_session=unscoped")
        SteamPlayers(root,endpoints).use { players ->
            players.select(first)
            val a=assertNotNull(players.game)
            assertFalse(a.api.signedIn)
            linked=true
            a.setAccount(a.login!!.signIn())
            until { a.chips.optInt("balance")==37 }
            a.api.vault.put("pitch","private")
            val art=a.art
            players.select(SteamUser("second","Violet Oak",first.tickets))
            val b=assertNotNull(players.game)
            assertFalse(a.signed || a.api.signedIn || b.signed || b.api.signedIn)
            assertTrue(b.chips.length()==0 && a.chips.length()==0 && b.badges.length()==0)
            assertNull(b.api.vault.read("pitch"))
            assertNotEquals(art,b.art)
            assertEquals(Page.PLAY,b.page)
            assertFailsWith<CancellationException> { a.login!!.player() }
            players.select(null)
            assertNull(players.game)
            players.select(first)
            val returned=assertNotNull(players.game)
            until { returned.chips.optInt("balance")==37 }
            assertEquals("original",returned.player?.str("id"))
            assertEquals("private",returned.api.vault.read("pitch"))
        }
        SteamPlayers(root,endpoints.copy(socket="ws://127.0.0.1:1")).use { other ->
            other.select(first)
            assertFalse(other.game!!.api.signedIn)
        }
    }

    /** Cancelled with no signal, nothing was linked and nothing can be: this computer has dropped the request. */
    @Test fun aCancelledLinkIsCancelledWithNoSignal()=local { root,endpoints ->
        Game(root,endpoints,true,first).use { g ->
            val pair=assertNotNull(g.login).startPair()
            offline=true
            assertFalse(cancelled)
            pair.drop()
            assertFalse(cancelled,"nothing answered")
            offline=false
            assertFailsWith<Refusal>("the request is over here") { pair.poll() }
        }
    }

    @Test fun controllerChecksTheDisplayedPlayerBeforeLinking()=local { root,endpoints ->
        Game(root,endpoints,true,first).use { g ->
            until { g.enabled("steamPair") }
            g.controls.source=Source.XBOX
            g.push(Page.ACCOUNT)
            val scene=ImageComposeScene(880,600,Density(1f)) { DesktopUI(g) }
            var time=System.nanoTime()
            fun draw(name:String?=null) {
                repeat(5) { i ->
                    time+=50000000
                    scene.render(time).use { image ->
                        if(i==4 && name!=null) File("build/review/steam/$name.png").apply {
                            parentFile.mkdirs()
                            writeBytes(image.encodeToData()!!.bytes)
                        }
                    }
                }
            }
            fun tap(button:Control,direction:Direction=Direction.FORWARD) {
                g.press(Press(button,Source.XBOX,time/1e9,direction))
                draw()
            }
            try {
                draw("signin")
                if(g.controls.select==null)tap(Control.DPAD)
                assertNotNull(g.controls.select)
                tap(Control.SOUTH)
                until { draw(); started && !g.authenticating }
                draw("qr")
                val image=ImageIO.read(File("build/review/steam/qr.png"))
                val source=RGBLuminanceSource(image.width,image.height,image.getRGB(0,0,image.width,image.height,null,0,image.width))
                val scanned=QRCodeReader().decode(BinaryBitmap(HybridBinarizer(source)),mapOf(DecodeHintType.TRY_HARDER to true))
                assertEquals("https://play.throwingwood.com/steam/#$code",scanned.text)
                assertFalse(linked || g.signed)
                approved=true
                until { draw(); polled }
                delay(150)
                draw("approval")
                assertFalse(linked || g.signed)
                if(g.controls.select==null)tap(Control.DPAD)
                tap(Control.DPAD,Direction.RIGHT)
                tap(Control.SOUTH)
                until { draw(); g.signed && !g.authenticating }
                assertTrue(linked && !cancelled)
                assertEquals("original",g.player?.str("id"))
                assertEquals(4,tickets.get())
            } finally { scene.close() }
        }
    }
}
