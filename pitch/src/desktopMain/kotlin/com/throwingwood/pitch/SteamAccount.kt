package com.throwingwood.pitch

import com.throwingwood.engine.*
import org.json.JSONObject
import java.io.Closeable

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

    suspend fun start(email: String) {
        check(!hasSession)
        api.send("account/start", "POST", obj("email" to email.trim(), "newsletter" to false))
    }

    suspend fun verify(email: String, code: String): JSONObject {
        check(!hasSession)
        return api.send("account/verify", "POST", obj("email" to email.trim(), "code" to code))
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

    suspend fun signIn(): JSONObject {
        check(!hasSession)
        return checkNotNull(tickets).request("throwingwood").use {
            api.send("account/steam", "POST", obj("ticket" to it.hex)).getJSONObject("account")
        }
    }
}
