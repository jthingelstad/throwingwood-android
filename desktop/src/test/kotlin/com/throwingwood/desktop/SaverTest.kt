package com.throwingwood.desktop

import com.throwingwood.app.*
import com.throwingwood.pitch.Checkpoints
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlin.test.*

/** The device's settings when they cannot be written, as on a full disk. */
@OptIn(ExperimentalCoroutinesApi::class)
class SaverTest {
    @Test fun aFailedWriteIsTriedAgainWithTheSettingsOfThen() = runTest {
        var full=true
        var sound=true
        val kept=mutableListOf<Boolean>()
        val failures=mutableListOf<Exception>()
        val saver=Saver(backgroundScope,{ failures+=it }) { if(full)throw IOException("no space left");kept+=sound }
        saver.save()
        sound=false
        saver.save()
        advanceTimeBy(Saver.RETRY_MS*3)
        assertEquals(1,failures.size,"one report, however many tries")
        assertTrue(kept.isEmpty())
        full=false
        advanceTimeBy(Saver.RETRY_MS*3)
        assertEquals(listOf(false),kept,"once, and the later choice")
        full=true
        saver.save()
        assertEquals(2,failures.size,"a new trouble is reported again")
    }

    @Test fun theGameGoesOnWhenItsSettingsCannotBeWritten() {
        val dir=Files.createTempDirectory("settings").toFile()
        try {
            runBlocking(Dispatchers.Main) {
                Game(dir).use { g->
                    // a folder with something in it where the file belongs: the write is refused
                    val file=File(dir,"preferences").apply { delete();mkdirs() }
                    File(file,"in the way").writeText("")
                    g.reduced=true
                    g.persist()
                    assertEquals("",g.error,"nothing is said to the player")
                    file.deleteRecursively()
                    g.persist()
                }
            }
            assertTrue(Checkpoints(dir,"preferences").read().getBoolean("reduced"))
        } finally { dir.deleteRecursively() }
    }
}
