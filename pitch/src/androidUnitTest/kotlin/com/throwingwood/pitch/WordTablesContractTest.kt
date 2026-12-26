package com.throwingwood.pitch

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The word tables the web added to `contract/words.json` on 2026-12-21 (and `active`), as
 * the lobby's are held in WordsContractTest. A word this app keeps as a named constant is
 * held equal; every other is listed, so a new or renamed web word fails until it is taken
 * or listed. The listed ones are not shown by the Android and desktop app, or shown inline
 * in its screens; moving one to a named constant moves it from `rest` to `held`.
 */
class WordTablesContractTest {
    private val contract=JSONObject(javaClass.getResource("/words.json")!!.readText())
    private class Table(val held:Map<String,String>,val rest:Set<String>)

    private val tables=mapOf(
        "active" to Table(mapOf("title" to ACTIVE_TITLE, "line" to ACTIVE_LINE, "useHere" to ACTIVE_USE_HERE, "home" to ACTIVE_HOME, "failed" to ACTIVE_FAILED, "shop" to ACTIVE_SHOP), setOf()),
        "away" to Table(mapOf(), setOf("away","other","waiting","you")),
        "pin" to Table(mapOf(), setOf("back","boxes","delete","has","hidden","hide","join","label","line","noPin","none","optional","playingNow","rowHas","rowHasHost","rowNoteNone","rowNoteOn","rowTitle","show","title","wait","watch","wrong")),
        "chips" to Table(mapOf(), setOf("badge","balance","bought","down","earned","empty","fresh","gift","giftEmote","kubbs","left","lost","spent","streak","title","won")),
        "pitchCard" to Table(mapOf("follow" to PitchSocial.FOLLOW, "followPin" to PitchSocial.FOLLOW_PIN, "followOff" to PitchSocial.FOLLOW_OFF, "playedHidden" to PitchSocial.PLAYED_HIDDEN, "followFailed" to PitchSocial.FOLLOW_FAILED, "followTooMany" to PitchSocial.FOLLOW_TOO_MANY, "quick" to LobbyWords.QUICK, "open" to PitchList.OPEN), setOf("againFailed","back","changeScene","done","fadedText","fadedTitle","failed","fixed","following","followingNote","games","kicker","lastOne","loading","madeBy","madeIt","madeItRow","modes","none","notFollowing","notFollowingNote","on","openAgain","pin","pinDigits","pinNote","playedFacts","playedHere","playedNone","playedTitle","players","scene","sceneNote","seeAll","share","shared","showMore","sortGames","sortLast","stakes","stakesDone","stakesFailed","stakesNotOwner","stakesStays","stakesStops","stakesTitle","tryAgain","unfollow","you","youPlayed","yours")),
        "you" to Table(mapOf(), setOf("all","back","badges","badgesOwn","badgesTheirs","cancel","done","edit","faded","fadesIn","failed","following","followingGroup","games","gone","guest","lastGame","lastGameCap","loading","madeByYou","madeIt","noBadgesOwn","noBadgesTheirs","noGames","noGamesCap","noPitchesOwn","noPitchesTheirs","pin","pitchCount","pitches","playedOn","player","playsOn","seeAll","share","shared","showMore","tryAgain","whatPlayersSee","withYou","withoutGame","youPlayHere","youPlayedCap","yourLead","yourTitle")),
        "end" to Table(mapOf("backyard" to GameLog.BACKYARD, "follow" to PitchSocial.FOLLOW, "following" to PitchSocial.FOLLOWING), setOf("again","balance","chips","guest","home","left","newLevels","onTurn","quick","replay","share","signIn","vs","wins","you","youWin")),
        "outOfStep" to Table(mapOf(), setOf("host","leave","line","newMatch","takeOff","text","title","wait")),
        "scene" to Table(mapOf(), setOf("cancel","change","changeFailed","changeNotOwner","changeScene","changed","done","pick")),
    )

    @Test fun heldWordsAreTheWebs() {
        for ((name,table) in tables) for ((key,mine) in table.held)
            assertEquals("$name.$key",contract.getJSONObject(name).getString(key),mine)
    }

    @Test fun everyWebWordIsHeldOrListed() {
        for ((name,table) in tables) {
            val words=contract.getJSONObject(name).keys().asSequence().toSet()
            val unknown=words-table.held.keys-table.rest
            assertTrue("$name: web words neither held nor listed: $unknown",unknown.isEmpty())
            val gone=table.held.keys+table.rest-words
            assertTrue("$name: words the web no longer has: $gone",gone.isEmpty())
        }
    }

    @Test fun theHollerIsGone() {
        val all=contract.toString().lowercase()
        assertTrue("a Holler word is back in the contract","holler" !in all)
    }
}
