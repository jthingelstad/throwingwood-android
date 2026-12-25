package com.throwingwood.desktop

import com.throwingwood.app.*
import java.nio.file.Files
import javax.swing.SwingUtilities
import kotlin.test.*

/**
 * A slow device: a few long frames, each with a few milliseconds for the engine, so the
 * baton has hit before the throw's recording is whole. The knock still sounds, as the web's.
 */
class SlowFramesTest {
    private fun knocks(frame:Double):Int {
        val dir=Files.createTempDirectory("slow-frames").toFile()
        var heard=0
        try {
            Game(dir,null,false).use { g ->
                val s=g.session
                g.startBaseball()
                assertTrue(s.guided && s.lesson,g.error)
                s.feedback={kind,_ -> if(kind=="knock")heard++}
                val start=System.nanoTime()*1e-9-5.0
                g.pressed(start);g.pressed(start+2.5);g.pressed(start+3.7)
                assertTrue(s.busy,"the baton flies")
                var n=0
                while(s.busy && n++<5000)s.tick(frame)
                assertEquals(true,s.lessonResult)
            }
        } finally {dir.deleteRecursively()}
        return heard
    }

    @Test fun aHitIsHeardOnASlowDevice()=SwingUtilities.invokeAndWait {
        assertTrue(knocks(1.0/60)>0,"at sixty frames a second")
        assertTrue(knocks(.4)>0,"at a few frames a second")
    }
}
