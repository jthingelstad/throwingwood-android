package com.throwingwood.pitch

import kotlin.math.pow

/**
 * The web's shared timings this app has (the contract's words.json `numbers`, the web's
 * `src/net/pitch-client.js` tune and its emotes), milliseconds unless the name says
 * otherwise. NumbersContractTest holds each to the contract and lists the ones this app
 * has no counterpart for.
 */
object Tunes {
    /** The socket's keep-alive (`pitch.pingMs`). */
    const val PING_MS=20_000L
    /** After a drop: the first try at a random wait under this (`pitch.firstRetryMs`) ... */
    const val FIRST_RETRY_MS=300L
    /** ... then this, doubled each time (`pitch.retryMs`) ... */
    const val RETRY_MS=1_000L
    /** ... up to this (`pitch.retryMaxMs`) ... */
    const val RETRY_MAX_MS=10_000L
    /** ... each with this much jitter either way, a quarter (`pitch.retryJitter`). */
    const val RETRY_JITTER=0.25
    /** So long after a change of host, or after joining, the host before may still have acted
     *  as host (`pitch.hostLateMs`). */
    const val HOST_LATE_MS=10_000L
    /** A racer away this long is out of Kubb 99 (`tune.laneAwayMs`; the pitch takes it from 30 s). */
    const val LANE_AWAY_MS=31_000L
    /** What came while a race was made again is taken in this long a piece, with a frame drawn between. */
    const val DRAIN_MS=40L
    /** How long an emote plays over its sender (`emotes.playMs`). */
    const val EMOTE_PLAY_MS=2_500L
    /** The emote picker's page: the quick row and each page after it (`emotes.quick`). */
    const val EMOTE_PAGE=8
    /** The most favorites, the quick row (`emotes.favMax`). */
    const val FAV_MAX=8

    /** The wait before reconnect try [attempt] (0, the first, after a drop), as the web's. */
    fun retryWait(attempt:Int,random:()->Double=Math::random):Long =
        if (attempt==0) (random()*FIRST_RETRY_MS).toLong()
        else (minOf(RETRY_MAX_MS.toDouble(),RETRY_MS*2.0.pow(attempt-1))*(1-RETRY_JITTER+random()*2*RETRY_JITTER)).toLong()
}
