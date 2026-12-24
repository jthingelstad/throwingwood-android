package com.throwingwood.pitch

import com.throwingwood.engine.*
import org.json.JSONObject
import java.io.Closeable
import java.io.IOException

/** The native bridge owns GetAuthTicketForWebApi and CancelAuthTicket.
 * Obtain a different ticket per attempt. Never persist one in the vault. */
fun interface SteamTickets {
    suspend fun request(identity: String): Ticket
    class Ticket(val hex: String, private val cancel: () -> Unit): Closeable {
        override fun close() = cancel()
    }
}

/** The same transport and player as email sign-in. No Steam-only player creation. */
class SteamAccount(private val api: Transport, private val tickets: SteamTickets? = null) {
    val available get() = tickets != null
    val hasSession get() = api.signedIn
    suspend fun player(): JSONObject = api.send("account").getJSONObject("account")
    suspend fun signOut() { api.send("account/signout", "POST") }

    /** [language] is this screen's: the mail's, for an address the api keeps none for. */
    suspend fun start(email: String, language: String) {
        check(!hasSession)
        api.send("account/start", "POST", obj("email" to email.trim(), "newsletter" to false, "intent" to "existing", "language" to language))
    }

    suspend fun verify(email: String, code: String): JSONObject {
        check(!hasSession)
        try {
            return api.send("account/verify", "POST", obj("email" to email.trim(), "code" to code, "intent" to "existing"))
                .getJSONObject("account")
        } catch (e: Refusal) {
            val proof=e.payload.str("proof")
            if (e.status!=409 || e.message!="no-player" || proof.isBlank()) throw e
            throw NewPlayer(email.trim(), proof)
        }
    }

    class NewPlayer internal constructor(val address: String, internal val proof: String): Exception("no-player")

    suspend fun create(choice: NewPlayer): JSONObject {
        check(!hasSession)
        return api.send("account/create","POST",obj("email" to choice.address,"proof" to choice.proof))
            .getJSONObject("account")
    }

    /** Call only for the account the player just confirmed after verifying email. */
    suspend fun link(account: String) {
        check(hasSession && account.isNotBlank())
        checkNotNull(tickets).request("throwingwood").use {
            val reply = api.send("account/steam/link", "POST", obj("account" to account, "ticket" to it.hex))
            check(reply.optBoolean("linked"))
        }
    }

    suspend fun signIn(expectedTag: String?=null): JSONObject {
        check(!hasSession)
        return checkNotNull(tickets).request("throwingwood").use {
            api.send("account/steam", "POST", obj("ticket" to it.hex), expectedSteamTag=expectedTag)
                .getJSONObject("account")
        }
    }

    suspend fun startPair(): SteamPair {
        check(!hasSession)
        val provider=checkNotNull(tickets)
        val reply=provider.request("throwingwood").use {
            api.send("account/steam/pair/start","POST",obj("ticket" to it.hex))
        }
        return SteamPair(reply, api, provider, this)
    }
}

/** A request lives only on this desktop. Its QR contains just the public code. */
class SteamPair internal constructor(reply: JSONObject, private val api: Transport,
                                     private val provider: SteamTickets, private val login: SteamAccount) {
    val code=reply.getString("code")
    private val poll=reply.getString("poll")
    val expires=reply.getLong("expires")
    val interval=reply.getInt("every").coerceIn(5,60)*1000L
    val url="https://play.throwingwood.com/steam/#"+code
    private var approved: String?=null
    private var ended=false
    init {
        require(Regex("STEAM-[23456789ABCDEFGHJKMNPQRSTVWXYZ]{4}-[23456789ABCDEFGHJKMNPQRSTVWXYZ]{4}").matches(code))
        require(Regex("[a-zA-Z0-9_-]{43}").matches(poll))
    }
    class Player(val name: String, val tag: String)
    private fun body()=obj("code" to code,"poll" to poll)
    private fun checkOpen() {
        if (ended || System.currentTimeMillis()>=expires) throw Refusal(409,obj("error" to "pair-expired"))
    }

    suspend fun poll(): Player? {
        checkOpen()
        val reply=api.send("account/steam/pair/poll","POST",body())
        checkOpen()
        if (reply.opt("waiting")==true) { approved=null; return null }
        val tag=reply.getString("tag")
        check(Regex("#[23456789ABCDEFGHJKMNPQRSTVWXYZ]{8}").matches(tag))
        approved=tag
        return Player(reply.str("name").ifBlank { "Throwing Wood player" },tag)
    }

    suspend fun cancel() {
        if (ended) return
        ended=true
        check(api.send("account/steam/pair/cancel","POST",body()).opt("cancelled")==true)
    }

    /** The player's Cancel. The request is over here at once, and nothing else holds its poll token:
     *  with no signal it only runs out at the api by itself. */
    suspend fun drop() {
        try { cancel() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { }
    }

    suspend fun finish(confirm: String): JSONObject {
        checkOpen()
        check(approved==confirm)
        provider.request("throwingwood").use {
            checkOpen()
            ended=true
            try {
                val response=api.send("account/steam/pair/finish","POST",body().put("confirm",confirm).put("ticket",it.hex))
                if (response.opt("linked")!=true) throw IOException("Missing confirmation")
            } catch (e: Refusal) {
                if (e.status<500) throw e
            } catch (_: IOException) {
                // Finish may have committed. Only a new sign-in can prove the result.
            }
        }
        return login.signIn(expectedTag=confirm)
    }
}
