package com.throwingwood.pitch

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The timings against the web's `contract/words.json` `numbers`, the ones both native
 * clients share. Each this app has is equal ([Tunes]); each it has no counterpart for is
 * listed with why, so a new number fails until it is taken or listed.
 */
class NumbersContractTest {
    private val numbers=JSONObject(javaClass.getResource("/words.json")!!.readText()).getJSONObject("numbers")

    private val held=mapOf<String,Number>(
        "pitch.hostLateMs" to Tunes.HOST_LATE_MS,
        "pitch.pingMs" to Tunes.PING_MS, "pitch.firstRetryMs" to Tunes.FIRST_RETRY_MS,
        "pitch.retryMs" to Tunes.RETRY_MS, "pitch.retryMaxMs" to Tunes.RETRY_MAX_MS,
        "pitch.retryJitter" to Tunes.RETRY_JITTER, "emotes.playMs" to Tunes.EMOTE_PLAY_MS,
        "emotes.quick" to Tunes.EMOTE_PAGE, "emotes.favMax" to Tunes.FAV_MAX,
    )
    private val notHere=mapOf(
        "Android and the desktop send no aim, and draw none of another's" to
            setOf("aim.hz","aim.delayMs","aim.holdMaxMs","aim.staleMs"),
        "OkHttp's protocol ping keeps the socket: it fails the socket when a ping's pong is late" to
            setOf("pitch.pongMs"),
        "a lobby write here waits on the socket, which a drop ends (no timer of its own)" to setOf("pitch.answerMs"),
        "this app sends one action at a time and waits for its answer, so it never meets the pace" to
            setOf("pitch.actWindow","pitch.actBurst","pitch.actRate","pitch.rateRetryMs","pitch.logRetryMs"),
        "the emote button has no rest, a replay plays no emotes, and the picker has no Most used row" to
            setOf("emotes.cooldownMs","emotes.replayCapMs","emotes.kept","emotes.top"),
    )

    private fun value(path:String):Number { val (group,key)=path.split("."); return numbers.getJSONObject(group).get(key) as Number }

    @Test fun theTimingsThisAppHasAreTheWebs() {
        for ((path,mine) in held) assertEquals(path,value(path).toDouble(),mine.toDouble(),0.0)
    }

    @Test fun everyNumberIsHeldOrListed() {
        val all=numbers.keys().asSequence().flatMap { g-> numbers.getJSONObject(g).keys().asSequence().map { "$g.$it" } }.toSet()
        val listed=notHere.values.flatten().toSet()
        val unknown=all-held.keys-listed
        assertTrue("contract numbers this app neither holds nor lists: $unknown",unknown.isEmpty())
        val gone=(held.keys+listed)-all
        assertTrue("numbers the contract no longer has: $gone",gone.isEmpty())
    }

    @Test fun thePickerPageIsTheTunes() { assertEquals(Tunes.EMOTE_PAGE,PitchSocial.PAGE) }

    @Test fun theBackoffIsTheWebs() {
        // the first try comes at once (under 300 ms), then 1, 2, 4, 8 and at most 10 seconds, a quarter either way
        assertEquals(0L,Tunes.retryWait(0) { 0.0 })
        assertEquals(299L,Tunes.retryWait(0) { 0.999 })
        assertEquals(1000L,Tunes.retryWait(1) { 0.5 })
        assertEquals(750L,Tunes.retryWait(1) { 0.0 })
        assertEquals(8000L,Tunes.retryWait(4) { 0.5 })
        assertEquals(10000L,Tunes.retryWait(5) { 0.5 })
        assertEquals(12500L,Tunes.retryWait(30) { 1.0 })
    }
}
