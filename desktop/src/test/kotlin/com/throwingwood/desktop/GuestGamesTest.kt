package com.throwingwood.desktop

import com.throwingwood.app.GuestGames
import com.throwingwood.engine.obj
import java.nio.file.Files
import kotlin.test.*

/** What Your games lists for a guest: this device's games of today. */
class GuestGamesTest {
    private val root=Files.createTempDirectory("guest-games").toFile()
    private var now=1_790_000_000_000L
    private fun open()=GuestGames(root) {now}
    @AfterTest fun clean() {root.deleteRecursively()}

    @Test fun aGameIsKeptOnceNewestFirstAndAfterARestart() {
        val games=open()
        games.keep(obj("kind" to "device","uuid" to "a"))
        now+=1000
        games.keep(obj("kind" to "pitch","code" to "abcdefgh","n" to 1))
        games.keep(obj("kind" to "pitch","code" to "abcdefgh","n" to 1))
        games.keep(obj("kind" to "device","uuid" to "a"))
        games.keep(obj("kind" to "pitch","code" to "abcdefgh","n" to 2))
        assertEquals(listOf(2,1,0),open().today().map {it.optInt("n")})
    }
    @Test fun onlyTodaysAndAtMostEight() {
        val games=open()
        for(n in 1..10)games.keep(obj("kind" to "pitch","code" to "abcdefgh","n" to n))
        assertEquals(GuestGames.MOST,games.today().size)
        now+=2*86_400_000L
        assertTrue(games.today().isEmpty())
        games.keep(obj("kind" to "device","uuid" to "b"))
        assertEquals(1,open().today().size)
        games.clear()
        assertTrue(open().today().isEmpty())
    }
}
