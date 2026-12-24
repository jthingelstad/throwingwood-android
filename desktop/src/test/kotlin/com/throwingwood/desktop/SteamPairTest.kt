package com.throwingwood.desktop

import com.google.zxing.BinaryBitmap
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.throwingwood.app.*
import com.throwingwood.engine.*
import com.throwingwood.pitch.*
import kotlinx.coroutines.*
import okhttp3.mockwebserver.*
import org.json.JSONObject
import java.net.InetAddress
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import kotlin.test.*

class SteamPairTest {
    private val server=MockWebServer()
    private val code="STEAM-K7QM-3RXT"
    private val poll="x".repeat(43)
    private val tag="#ABCDEFGH"
    private var issued=0
    private var closed=0
    private val provider=SteamTickets { audience ->
        assertEquals("throwingwood",audience)
        SteamTickets.Ticket((++issued).toString().repeat(32)) { closed++ }
    }
    private val login=MockResponse().setBody("""{"account":{"id":"original","tag":"#ABCDEFGH"},"made":false}""")
        .addHeader("Set-Cookie","tw_session=ok; Path=/; HttpOnly")
    private val store=object:Credentials {
        val values=mutableMapOf<String,String?>()
        override fun read(key:String)=values[key]
        override fun put(key:String,value:String?) { values[key]=value }
    }
    private fun local(test:suspend (Transport,SteamAccount)->Unit) {
        server.start(InetAddress.getByName("127.0.0.1"),0)
        val url="http://127.0.0.1:${server.port}"
        val api=Transport(Endpoints(url,url.replace("http","ws"),url,true),store,"test",client="desktop")
        try { runBlocking { test(api,SteamAccount(api,provider)) } }
        finally { api.retire(); server.shutdown() }
    }
    private fun post(path:String):JSONObject {
        val request=assertNotNull(server.takeRequest(2,TimeUnit.SECONDS))
        assertEquals("/api/account/$path",request.path)
        assertEquals("POST",request.method)
        assertNull(request.getHeader("Cookie"))
        assertNull(request.getHeader("Origin"))
        return JSONObject(request.body.readUtf8())
    }
    private suspend fun start(account:SteamAccount, end:Long=System.currentTimeMillis()+600000):SteamPair {
        server.enqueue(MockResponse().setResponseCode(201).setBody(obj(
            "code" to code,"expires" to end,"every" to 5,"poll" to poll).toString()))
        val pairing=account.startPair()
        assertEquals(issued.toString().repeat(32),post("steam/pair/start").getString("ticket"))
        assertEquals(issued,closed)
        return pairing
    }
    private suspend fun approve(pair:SteamPair) {
        server.enqueue(MockResponse().setBody("""{"name":"Tall Pine","tag":"#ABCDEFGH"}"""))
        assertEquals(tag,pair.poll()?.tag)
        assertEquals(poll,post("steam/pair/poll").str("poll"))
    }

    @Test fun qrContainsOnlyTheCodeAndLostFinishRecoversThePlayer()=local { api,account ->
        val pair=start(account)
        val qr=steamQr(pair)
        val size=qr.size*5
        val pixels=IntArray(size*size) { if(qr[it/size/5][it%size/5])0 else 0xffffff }
        val text=QRCodeReader().decode(BinaryBitmap(HybridBinarizer(RGBLuminanceSource(size,size,pixels))),mapOf(com.google.zxing.DecodeHintType.PURE_BARCODE to true)).text
        assertEquals("https://play.throwingwood.com/steam/#$code",text)
        assertEquals(5000L,pair.interval)
        server.enqueue(MockResponse().setBody("""{"waiting":true}"""))
        assertNull(pair.poll())
        assertEquals(code,post("steam/pair/poll").str("code"))
        assertFailsWith<IllegalStateException> { pair.finish(tag) }
        approve(pair)
        assertFalse(api.signedIn)
        assertFailsWith<IllegalStateException> { pair.finish("#ZBCDEFGH") }
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST))
        server.enqueue(login)
        assertEquals("original",pair.finish(tag).str("id"))
        val finish=post("steam/pair/finish")
        assertEquals(tag,finish.str("confirm"))
        assertEquals(poll,finish.str("poll"))
        assertEquals("2".repeat(32),finish.str("ticket"))
        assertEquals("3".repeat(32),post("steam").str("ticket"))
        assertEquals(3,closed)
        assertEquals(mapOf<String,String?>("account" to "tw_session=ok","owner" to "original"),store.values)
    }

    @Test fun wrongPlayerCannotInstallACookieOrRevealAProfile()=local { api,account ->
        val pair=start(account)
        approve(pair)
        server.enqueue(MockResponse().setBody("""{"linked":true}"""))
        server.enqueue(login.setBody("""{"account":{"id":"other","tag":"#ZZZZZZZZ"}}"""))
        assertEquals("account-changed",assertFailsWith<Refusal> { pair.finish(tag) }.message)
        assertEquals(3,closed)
        assertFalse(api.signedIn)
        assertTrue(store.values.isEmpty())
    }

    @Test fun expiryCancelAndWithdrawalLeaveNoSession()=local { api,account ->
        val expired=start(account,1)
        assertEquals("pair-expired",assertFailsWith<Refusal> { expired.poll() }.message)
        val pair=start(account)
        server.enqueue(MockResponse().setBody("""{"cancelled":true}"""))
        pair.cancel()
        assertEquals(poll,post("steam/pair/cancel").str("poll"))
        assertFailsWith<Refusal> { pair.poll() }
        val withdrawn=start(account)
        approve(withdrawn)
        server.enqueue(MockResponse().setResponseCode(409).setBody("""{"error":"pair-expired"}"""))
        assertEquals("pair-expired",assertFailsWith<Refusal> { withdrawn.finish(tag) }.message)
        post("steam/pair/finish")
        assertEquals(issued,closed)
        assertFalse(api.signedIn)
        assertEquals(6,server.requestCount)
    }

    @Test fun unknownEmailRequiresAnExplicitChoice()=local { api,account ->
        val email="new"+"@example.invalid"
        server.enqueue(MockResponse().setBody("{}"))
        account.start(email,"en")
        assertEquals("existing",post("start").str("intent"))
        server.enqueue(MockResponse().setResponseCode(409).setBody("""{"error":"no-player","proof":"one-use"}"""))
        val choice=assertFailsWith<SteamAccount.NewPlayer> { account.verify(email,"123456") }
        assertEquals("existing",post("verify").str("intent"))
        assertFalse(api.signedIn)
        server.enqueue(login)
        account.create(choice)
        assertEquals("one-use",post("create").str("proof"))
        assertTrue(api.signedIn)
    }

    @Test fun aRetiredTransportRejectsEvenADelayedSignIn()=local { api,account ->
        supervisorScope {
            server.enqueue(login.setBodyDelay(300,TimeUnit.MILLISECONDS))
            val old=async { runCatching { account.signIn() } }
            withContext(Dispatchers.IO) { post("steam") }
            api.retire()
            assertTrue(old.await().isFailure)
            assertFalse(api.signedIn)
            assertTrue(store.values.isEmpty())
            assertEquals(issued,closed)
        }
    }
}
