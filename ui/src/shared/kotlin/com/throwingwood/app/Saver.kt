package com.throwingwood.app

import kotlinx.coroutines.*

/**
 * Writes the device's settings. A write that fails (a full disk) never reaches the player or
 * closes the app: the settings hold for this run, the error is [failed]'s once, and the write
 * is tried again until it lands. [write] takes the settings as they are when it runs, so a late
 * try never puts back an older choice.
 */
class Saver(private val scope:CoroutineScope,private val failed:(Exception)->Unit,private val write:suspend ()->Unit) {
    private var job:Job?=null
    private var failing=false
    /** Starts at once, on the caller's thread: a write that does not suspend is done on return. */
    fun save() {
        job?.cancel()
        job=scope.launch(start=CoroutineStart.UNDISPATCHED) {
            while(true) {
                try { write();failing=false;return@launch }
                catch(e:CancellationException) { throw e }
                catch(e:Exception) { if(!failing) { failing=true;failed(e) } }
                delay(RETRY_MS)
            }
        }
    }
    companion object { const val RETRY_MS=30_000L }
}
