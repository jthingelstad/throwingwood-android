package com.throwingwood.desktop

import java.io.File

/** The native side of [Steam] (desktop/src/main/cpp/steam_jni.c). Text is UTF-8 bytes. */
internal class SteamBridge {
    external fun start():ByteArray?
    external fun stop()
    external fun restart(app:Int):Boolean
    external fun pump()
    external fun user():Long
    external fun name():ByteArray

    // Steam Input (SteamInput.kt). A number is 0 for a name Steam does not know (yet).
    external fun pads(pads:LongArray,families:IntArray):Int
    external fun set(name:String):Long
    external fun digital(name:String):Long
    external fun analog(name:String):Long
    external fun activate(pad:Long,set:Long)
    external fun pressed(pad:Long,digital:Long):Boolean
    external fun stick(pad:Long,analog:Long,out:FloatArray)
    external fun origins(pad:Long,set:Long,action:Long,stick:Boolean):IntArray
    external fun label(origin:Int):ByteArray
    external fun picture(origin:Int):ByteArray

    // Sign-in tickets (SteamWebTickets.kt).
    external fun ticket(identity:String):Int
    external fun cancelTicket(ticket:Int)
    external fun nextTicket(ticket:IntArray):ByteArray?

    companion object {
        fun file(library:String="steambridge"):File?=System.getProperty("java.library.path").orEmpty()
            .split(File.pathSeparator).map { File(it,System.mapLibraryName(library)) }.firstOrNull { it.isFile }

        /**
         * The bridge from java.library.path, or null in a build without one: CI's, and any
         * made without the Steamworks SDK (docs/STEAM.md). A bridge that will not load is
         * reported and left out too, so Steam never stops the game from starting.
         */
        fun load(library:String="steambridge"):SteamBridge? {
            val file=file(library) ?: return null
            return try {
                // Windows does not look beside a DLL for the ones it needs (Gamepads, SDL3.dll).
                File(file.parentFile,"steam_api64.dll").takeIf { it.isFile }?.let { System.load(it.absolutePath) }
                System.load(file.absolutePath)
                SteamBridge()
            } catch(e:LinkageError) {
                System.err.println("Steam is off: ${e.message}")
                null
            }
        }
    }
}

/**
 * A running Steam client. Without the bridge, without Steam, or when Steam did not start
 * the game, [open] gives null and the game is the plain desktop one. Opened on the main
 * thread before the window, so Steam's overlay can find it; from then on the UI thread's.
 */
internal class Steam private constructor(private val bridge:SteamBridge):AutoCloseable {
    /** The Steam user playing, never the owner of a shared copy. */
    val user:String=bridge.user().toULong().toString()
    val name:String get()=bridge.name().decodeToString()
    val input=SteamInput(bridge)
    /** Asks this user's client for sign-in tickets. Who gets to use it is [steamUser]'s choice. */
    val tickets=SteamWebTickets(bridge)
    private var open=true

    fun pump() { if(open) { bridge.pump();tickets.answers() } }
    override fun close() {
        if(!open)return
        open=false
        tickets.close()
        bridge.stop()
    }

    companion object {
        /** The App ID a depot's image is packaged with (-PsteamAppId), or null before there is one. */
        val app:Int? get()=System.getProperty("throwingwood.steam.app")?.toIntOrNull()?.takeIf { it>0 }

        /** Whether Steam is starting the game again itself: this copy was opened outside it. */
        fun relaunches(bridge:SteamBridge?,app:Int?=Steam.app)=bridge!=null && app!=null && bridge.restart(app)

        fun open(bridge:SteamBridge?):Steam? {
            val why=(bridge ?: return null).start() ?: return Steam(bridge)
            System.err.println("Steam is off: ${why.decodeToString()}")
            return null
        }
    }
}
