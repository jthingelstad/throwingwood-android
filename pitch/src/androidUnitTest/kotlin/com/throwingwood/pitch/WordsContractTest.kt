package com.throwingwood.pitch

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The lobby's words against the web's `contract/words.json` (vendored at the web commit
 * `WEB` in scripts/vendor.py; the web is the reference client). Every web word is either
 * one of this app's, equal, or listed below with why it is not here, so a new word on the
 * web fails this test until it is taken or listed. The iPhone holds the same file
 * (throwingwood-apple WordsContractTests).
 */
class WordsContractTest {
    private val contract=JSONObject(javaClass.getResource("/words.json")!!.readText())
    private val lobby=contract.getJSONObject("lobby")

    /** The web's key, then this app's word. */
    private val plain=mapOf(
        "sit" to LobbyWords.SIT, "tapSeat" to LobbyWords.TAP_SEAT, "hostStarts" to LobbyWords.HOST_STARTS,
        "quick" to LobbyWords.QUICK, "quickLine" to LobbyWords.QUICK_LINE, "changeScene" to LobbyWords.CHANGE_SCENE,
        "sides" to LobbyWords.SIDES, "game" to LobbyWords.GAME,
        "watching" to PitchSocial.WATCHING, "watchYou" to PitchSocial.WATCH_YOU, "throwLocked" to PitchSocial.THROW_LOCKED,
        "follow" to PitchSocial.FOLLOW, "following" to PitchSocial.FOLLOWING, "followOn" to PitchSocial.FOLLOW_ON,
"followQuiet" to PitchSocial.FOLLOW_QUIET,
        "unfollowed" to PitchSocial.UNFOLLOWED, "followTooMany" to PitchSocial.FOLLOW_TOO_MANY,
        "followFailed" to PitchSocial.FOLLOW_FAILED, "newerValue" to LobbyWords.NEWER_VALUE,
    )
    /** Web words the Android and desktop lobby does not show yet, and why. */
    private val notHere=mapOf(
        "the Android and desktop lobby has no such control or line yet (it is smaller than the web's and the iPhone's)" to setOf(
            "away","back","bot","card","cardLine","change","done","edit","emptySide","fill","fillTitle","followNoPush",
            "games","guest","host","house","invite","lastGame","level","madeBy","menu","more","moveTo","mute","muted",
            "noProfile","noShuffle","open","openSeats","options","optionsLine","optionsSub","optionsTitle","orBot","pin",
            "pinLine","pinOn","play","profile","quickNote","remove","removeBot","replay","replayLine","setBy","share",
            "shareGo","shareLine","shuffle","shuffleGo","shuffleName","shuffled","sitHere","sitOut","starts","teamName",
            "tellTag","unmute","view","watchNone","watchingTitle","withSide","you","yourThrow","line","modes","notes","owner"),
        "READY is the web's alone (Jamie, 2026-12-15)" to setOf("ready","notReady","isReady","readyCount"),
        "Sides is the web's alone (Jamie, 2026-12-15)" to setOf("sidesChoice"),
        "the web's line sends a player to the browser's site settings; an app's to its own notification " +
            "settings (PitchSocial.FOLLOW_DENIED, as the iPhone's)" to setOf("followDenied"),
        "checked below" to setOf("rows","values","throwLine","newerNote","newerOff"),
    )

    /** Rows newer than the contract vendored at `WEB`: Kubb Stacking (engine 3.3.0, Jamie
     *  2026-12-20), whose words are the web's src/ui/lobby-words.js on its stacking change,
     *  held meanwhile by the desktop StackingTest. Take it out when `WEB` moves to a commit
     *  whose words.json has it; [theStackingWordsAreTheWebs] then holds the note and the line. */
    private val newerThanContract=setOf("stacking")

    @Test fun theStackingWordsAreTheWebs() {
        if (!lobby.getJSONObject("rows").has("stacking")) return
        val notes=lobby.getJSONObject("notes").getJSONObject("stacking")
        for ((value,mine) in LobbyWords.NOTES.getValue("stacking")) assertEquals(value,notes.getString(value),mine)
        assertEquals(lobby.getJSONObject("line").getJSONObject("stacking").getString("on"),LobbyWords.LINE_ON["stacking"])
        assertEquals(lobby.getJSONObject("line").getJSONObject("togo").getString("on"),LobbyWords.LINE_ON["togo"])
    }

    @Test fun everyWebWordIsTheAppsOrListed() {
        val listed=notHere.values.flatten().toSet()
        val unknown=lobby.keys().asSequence().filter { it !in plain && it !in listed }.toList()
        assertTrue("web words this app neither has nor lists: $unknown",unknown.isEmpty())
        val gone=(plain.keys+listed).filter { !lobby.has(it) }
        assertTrue("words the web no longer has: $gone",gone.isEmpty())
    }

    @Test fun gameLogWordsAreTheWebs() {
        val games=contract.getJSONObject("games")
        for ((key,value) in mapOf("title" to GameLog.TITLE, "empty" to GameLog.EMPTY,
            "watched" to GameLog.WATCHED, "played" to GameLog.PLAYED, "won" to GameLog.WON,
            "lost" to GameLog.LOST, "aPitch" to GameLog.A_PITCH, "backyard" to GameLog.BACKYARD))
            assertEquals(key,games.getString(key),value)
    }

    @Test fun plainWordsAreTheWebs() {
        for ((key,mine) in plain) assertEquals(key,lobby.getString(key),mine)
    }

    @Test fun rowsSidesAndTheThrowLineAreTheWebs() {
        val rows=lobby.getJSONObject("rows")
        for ((key,mine) in LobbyWords.ROWS) {
            // a row newer than the vendored contract is listed, and leaves the list when it is in
            assertEquals(key,key in newerThanContract,!rows.has(key))
            if (rows.has(key)) assertEquals(key,rows.getString(key),mine)
        }
        val sides=contract.getJSONObject("sides")
        assertEquals(sides.getString("us"),LobbyWords.US)
        assertEquals(sides.getString("them"),LobbyWords.THEM)
        val cases=lobby.getJSONObject("throwLine").getJSONArray("cases")
        for (i in 0 until cases.length()) {
            val c=cases.getJSONObject(i)
            assertEquals(c.getString("text"),PitchSocial.throwLine(c.getJSONArray("args").getString(0)))
        }
    }

    /** A setting the pitch's engine lacks (docs/ENGINES.md): its note and the line while one is on. */
    @Test fun theNewerSettingWordsAreTheWebs() {
        assertEquals(lobby.getString("newerValue"),LobbyWords.NEWER_VALUE)
        val note=lobby.getJSONObject("newerNote").getJSONArray("cases")
        for (i in 0 until note.length()) note.getJSONObject(i).let { c ->
            assertEquals(c.getString("text"),LobbyWords.newerNote(c.getJSONArray("args").getString(0)))
        }
        val off=lobby.getJSONObject("newerOff").getJSONArray("cases")
        assertTrue(off.length()>=2)
        for (i in 0 until off.length()) off.getJSONObject(i).let { c ->
            val names=c.getJSONArray("args").getJSONArray(0).let { a -> (0 until a.length()).map { a.getString(it) } }
            assertEquals(c.getString("text"),LobbyWords.newerOff(names))
        }
        assertEquals("A, B and C are off for this game: not every player has the newest Throwing Wood.",
            LobbyWords.newerOff(listOf("A","B","C")))
    }

    @Test fun theAccountInUseWordsAreTheWebs() {
        val active=contract.getJSONObject("active")
        val mine=mapOf("title" to ACTIVE_TITLE,"line" to ACTIVE_LINE,"useHere" to ACTIVE_USE_HERE,
            "home" to ACTIVE_HOME,"failed" to ACTIVE_FAILED,"shop" to ACTIVE_SHOP)
        assertEquals(active.keys().asSequence().toSet(),mine.keys)
        for ((key,word) in mine) assertEquals(key,active.getString(key),word)
    }

    /** The line over a pitch match on an engine this build lacks is the web's
     *  `update.olderMatch` for an app that cannot watch it: this app shows nothing of such a match. */
    @Test fun theOlderMatchLineIsTheWebs() {
        val cases=contract.getJSONObject("update").getJSONObject("olderMatch").getJSONArray("cases")
        val app=(0 until cases.length()).map { cases.getJSONObject(it) }.single {
            val args=it.getJSONArray("args")
            args.getString(0)=="app" && !args.getBoolean(1)
        }
        assertEquals(app.getString("text"),EngineWords.OLD_MATCH)
    }
}
