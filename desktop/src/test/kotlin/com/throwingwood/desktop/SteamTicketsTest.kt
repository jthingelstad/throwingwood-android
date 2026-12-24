package com.throwingwood.desktop

import com.throwingwood.engine.*
import com.throwingwood.pitch.*
import kotlinx.coroutines.*
import okhttp3.mockwebserver.*
import org.json.JSONObject
import java.io.IOException
import java.net.InetAddress
import java.nio.file.Files
import kotlin.test.*

/** Sign-in tickets against the scripted client, up to the account request that carries one. */
class SteamTicketsTest {
    private fun opened(test:suspend CoroutineScope.(Steam)->Unit):Unit=runBlocking { withContext(Dispatchers.Main) {
        SteamStub.reset(running=true)
        Steam.open(SteamStub.bridge)!!.use { test(it) }
    } }

    @Test fun aTicketIsForOneServiceAndCancelledAfterUse()=opened { steam ->
        val asked=async { steam.tickets.request("throwingwood") }
        yield()
        assertEquals("throwingwood",SteamStub.asked())
        assertFalse(asked.isCompleted,"Steam answers in a later pump")
        steam.pump()
        val ticket=asked.await()
        assertEquals("0aff01",ticket.hex)
        assertFalse(SteamStub.cancelled(1))
        withContext(Dispatchers.IO) { ticket.close() }
        yield()
        withContext(Dispatchers.IO) { java.awt.EventQueue.invokeAndWait {} }
        assertTrue(SteamStub.cancelled(1))
        val next=async { steam.tickets.request("throwingwood") }
        yield();steam.pump()
        assertEquals("0aff02",next.await().hex,"every request is a new ticket")
    }

    @Test fun aRefusalIsAFailedRequest()=opened { steam ->
        SteamStub.tickets(SteamStub.Reply.REFUSE_AT_ONCE)
        assertFailsWith<IOException> { steam.tickets.request("throwingwood") }
        SteamStub.tickets(SteamStub.Reply.REFUSE)
        val asked=async { runCatching { steam.tickets.request("throwingwood") } }
        yield();steam.pump()
        assertIs<IOException>(asked.await().exceptionOrNull())
        assertTrue(SteamStub.cancelled(1))
    }

    @Test fun silenceTimesOutAndLeavingCancels()=opened { steam ->
        SteamStub.tickets(SteamStub.Reply.SILENT)
        assertFailsWith<IOException> { SteamWebTickets(SteamStub.bridge,50).request("throwingwood") }
        assertTrue(SteamStub.cancelled(1))
        val left=launch { steam.tickets.request("throwingwood") }
        yield();left.cancelAndJoin()
        assertTrue(SteamStub.cancelled(2))
        val open=async { runCatching { steam.tickets.request("throwingwood") } }
        yield();steam.close()
        assertIs<IOException>(open.await().exceptionOrNull())
        assertTrue(SteamStub.cancelled(3))
        assertFailsWith<IOException> { steam.tickets.request("throwingwood") }
    }

    @Test fun onlyTheLocalAccountBuildHandsThemOver()=opened { steam ->
        assertNull(steamUser(arrayOf(),steam))
        assertNull(steamUser(arrayOf("--production"),steam))
        assertNull(steamUser(arrayOf("--local-pitches"),steam))
        assertNull(steamUser(arrayOf("--local-accounts"),null))
        assertEquals(steam.name,assertNotNull(steamUser(arrayOf("--local-accounts"),steam)).name)
    }

    @Test fun signingInSendsTheTicketAndCancelsIt()=opened { steam ->
        val dir=Files.createTempDirectory("steam-tickets").toFile()
        val server=MockWebServer().apply {
            enqueue(MockResponse().addHeader("Set-Cookie","tw_session=first; Path=/; HttpOnly")
                .setBody(obj("account" to obj("id" to "original")).toString()))
            start(InetAddress.getByName("127.0.0.1"),0)
        }
        val url="http://127.0.0.1:${server.port}"
        val pumping=launch { while(true) { steam.pump();delay(10) } }
        try {
            val api=Transport(Endpoints(url,url.replace("http","ws"),url,true),Vault(dir),desktopVersion,client="desktop")
            assertEquals("original",SteamAccount(api,steam.tickets).signIn().getString("id"))
            val sent=server.takeRequest()
            assertEquals("/api/account/steam",sent.path)
            assertEquals("0aff01",JSONObject(sent.body.readUtf8()).getString("ticket"))
            assertTrue(SteamStub.cancelled(1))
        } finally {
            pumping.cancel()
            server.shutdown()
            dir.deleteRecursively()
        }
    }
}
