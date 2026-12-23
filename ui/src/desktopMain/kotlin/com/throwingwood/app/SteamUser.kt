package com.throwingwood.app

import androidx.compose.runtime.*
import com.throwingwood.pitch.*
import com.throwingwood.engine.*
import java.io.File

/** Snapshot from the host. Use the authenticated user, never the owner of a shared copy. */
class SteamUser(private val user: String, val name: String, val tickets: SteamTickets) {
    init { require(user.isNotBlank() && name.isNotBlank()) }
    internal fun scope(env: Endpoints): String =
        "desktop/steam/v1/${env.api}/${env.site}/${env.socket}/$user".encodeToByteArray().sha()
}

/** Called on the UI thread on login, logout and every Steam user change.
 * Drop the whole UI, saved-game directory and transport together, even on A → B → A. */
class SteamPlayers(private val root: File, private val endpoints: Endpoints) : AutoCloseable {
    var game by mutableStateOf<Game?>(null)
        private set
    fun select(user: SteamUser?) {
        val previous=game
        game=null
        previous?.close()
        if(user!=null) game=Game(root,endpoints,true,user,developmentCatalog("desktop Steam",::engineResources))
    }
    override fun close()=select(null)
}
