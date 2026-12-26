package com.throwingwood.app

import androidx.compose.runtime.*
import java.net.NetworkInterface

/** Whether the device has a network at all, as the web's `navigator.onLine`: offline is another thing to say than a server that does not answer. */
object Network {
    var online by mutableStateOf(true)
    /** Asked after a request that failed. Android tells of each change itself (ErrorMoment.kt); a computer is asked for a connected interface. */
    var probe: ()->Boolean = {
        runCatching {NetworkInterface.getNetworkInterfaces().asSequence().any {it.isUp && !it.isLoopback && it.inetAddresses.asSequence().any {a->!a.isLinkLocalAddress}}}.getOrDefault(true)
    }
    fun look() {online=probe()}
}
