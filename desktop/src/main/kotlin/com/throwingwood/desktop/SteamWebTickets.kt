package com.throwingwood.desktop

import com.throwingwood.app.SteamUser
import com.throwingwood.pitch.SteamTickets
import kotlinx.coroutines.*
import java.io.IOException

/**
 * Sign-in tickets from the running Steam client: GetAuthTicketForWebApi and CancelAuthTicket.
 * Each request is a new ticket for one web service, cancelled when the caller closes it, or
 * here if it never reaches them. Never stored or logged. Steam is only called on the UI thread.
 */
internal class SteamWebTickets(private val bridge:SteamBridge,private val patience:Long=20_000):SteamTickets,AutoCloseable {
    private val waiting=mutableMapOf<Int,CompletableDeferred<ByteArray>>()
    private var open=true

    override suspend fun request(identity:String):SteamTickets.Ticket=withContext(Dispatchers.Main.immediate) {
        val ticket=if(open) bridge.ticket(identity) else 0
        if(ticket==0)throw IOException("Steam gave no ticket")
        val answer=CompletableDeferred<ByteArray>()
        waiting[ticket]=answer
        var given=false
        try {
            val bytes=withTimeoutOrNull(patience) { answer.await() } ?: throw IOException("Steam did not answer")
            if(bytes.isEmpty())throw IOException("Steam refused a ticket")
            SteamTickets.Ticket(bytes.toHexString()) { cancel(ticket) }.also { given=true }
        } finally {
            waiting.remove(ticket)
            if(!given)cancel(ticket)
        }
    }

    /** Hands out what the last pump brought. An answer nobody waits for was cancelled already. */
    fun answers() {
        val ticket=IntArray(1)
        while(true) {
            val answer=bridge.nextTicket(ticket) ?: return
            waiting[ticket[0]]?.complete(answer)
        }
    }

    private fun cancel(ticket:Int) {
        if(java.awt.EventQueue.isDispatchThread()) { if(open)bridge.cancelTicket(ticket) }
        else java.awt.EventQueue.invokeLater { if(open)bridge.cancelTicket(ticket) }
    }

    override fun close() {
        waiting.keys.forEach(bridge::cancelTicket)
        open=false
        waiting.values.toList().forEach { it.completeExceptionally(IOException("Steam closed")) }
        waiting.clear()
    }
}

/**
 * The switch for signing in with Steam, off by default: only the loopback account build
 * (`--local-accounts`) hands a player's Steam user and tickets to the game. Neither the plain
 * build nor `--production` does, whether Steam runs or not (docs/STEAM.md "One player").
 */
internal fun steamUser(args:Array<String>,steam:Steam?):SteamUser?=
    if(steam==null || "--local-accounts" !in args || "--production" in args) null
    else SteamUser(steam.user,steam.name.ifBlank { steam.user },steam.tickets)
