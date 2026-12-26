package com.throwingwood.desktop

import com.throwingwood.pitch.*
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.*
import org.json.JSONObject
import java.net.InetAddress
import kotlin.test.*

class SteamAccountTest {
    private class Memory : Credentials {
        private val values = mutableMapOf<String, String?>()
        val cookie get() = values["account"]
        override fun read(key: String) = values[key]
        override fun put(key: String, value: String?) { values[key] = value }
    }

    @Test fun emailAndSteamUseOnePlayerAndCancelEachTicket() = runBlocking {
        val store = Memory()
        val server = MockWebServer()
        server.start(InetAddress.getByName("127.0.0.1"), 0)
        try {
            val url = "http://127.0.0.1:${server.port}"
            val endpoints = Endpoints(url, url.replace("http", "ws"), url, true)
            val api = Transport(endpoints, store, "3.2.0", client="desktop")
            var cancelled = 0
            val account = SteamAccount(api) { audience ->
                assertEquals("throwingwood", audience)
                SteamTickets.Ticket((cancelled+1).toString().repeat(32)) { cancelled++ }
            }
            val response = """{"account":{"id":"same","card":{"name":"Tall Pine"}},"made":false}"""
            fun ok() = MockResponse().setBody("{}")
            fun login(token: String) = MockResponse().setBody(response)
                .addHeader("Set-Cookie", "tw_session=$token; Path=/; HttpOnly")
            fun request(path: String, cookie: String? = null): RecordedRequest {
                val req = server.takeRequest()
                assertEquals("/api/$path", req.path)
                assertEquals(cookie, req.getHeader("Cookie"))
                return req
            }

            server.enqueue(MockResponse().setResponseCode(409).setBody("""{"error":"steam-unlinked"}"""))
            assertEquals("steam-unlinked", assertFailsWith<Refusal> { account.signIn() }.message)
            assertFalse(api.signedIn)
            request("account/steam")
            assertEquals(1, cancelled)
            server.enqueue(ok())
            server.enqueue(login("email"))
            val address = "player" + "@example.invalid"
            account.start(address, "sv")
            val id = account.verify(address, "123456").getString("id")
            assertEquals("sv", JSONObject(request("account/start").body.readUtf8()).getString("language"))
            request("account/verify")
            assertEquals("tw_session=email", store.cookie)
            assertFailsWith<IllegalStateException> { account.signIn() }
            server.enqueue(MockResponse().setResponseCode(409).setBody("""{"error":"steam-linked"}"""))
            assertEquals("steam-linked", assertFailsWith<Refusal> { account.link(id) }.message)
            request("account/steam/link", "tw_session=email")
            assertEquals("tw_session=email", store.cookie)
            server.enqueue(MockResponse().setBody("""{"linked":true}"""))
            account.link(id)
            val link = JSONObject(request("account/steam/link", "tw_session=email").body.readUtf8())
            assertEquals(id, link.getString("account"))
            assertEquals("3".repeat(32), link.getString("ticket"))
            server.enqueue(ok())
            account.signOut()
            request("account/signout", "tw_session=email")
            assertNull(store.cookie)
            server.enqueue(MockResponse().setBody(response))
            assertEquals(502, assertFailsWith<Refusal> { account.signIn() }.status)
            request("account/steam")
            assertFalse(api.signedIn)
            server.enqueue(login("steam"))
            assertEquals(id, account.signIn().getString("id"))
            val signIn = request("account/steam")
            assertEquals("5".repeat(32), JSONObject(signIn.body.readUtf8()).getString("ticket"))
            assertEquals("tw_session=steam", store.cookie)
            assertEquals(5, cancelled)
            server.enqueue(MockResponse().setBody(response))
            assertEquals(id, account.player().getString("id"))
            assertEquals("1", request("account", "tw_session=steam").getHeader("x-throwing-wood-active"))
        } finally { server.shutdown() }
    }
}
