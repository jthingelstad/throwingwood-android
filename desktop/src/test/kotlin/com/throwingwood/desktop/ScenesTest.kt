package com.throwingwood.desktop

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import com.throwingwood.app.*
import com.throwingwood.engine.*
import com.throwingwood.renderer.*
import java.nio.file.Files
import javax.swing.SwingUtilities
import kotlin.test.*

@OptIn(ExperimentalComposeUiApi::class)
class ScenesTest {
    /** The scene picker, then a pitch in every scene, for a few frames each: the renderer keeps
     *  its paths from frame to frame, and one freed while drawing Techno ended the app. */
    @Test fun `every scene draws in the picker and on the pitch`() {
        val dir=Files.createTempDirectory("tw-scenes").toFile()
        try {
            SwingUtilities.invokeAndWait {
                Game(dir).use { g ->
                    val ids=g.scenes.map { it.str("id") }
                    assertTrue("neon" in ids,ids.toString())
                    // tall enough for every tile
                    val scene=ImageComposeScene(1280,2000,Density(1f)) { DesktopUI(g) }
                    var time=System.nanoTime()
                    fun frames()=repeat(3) { time+=100_000_000; scene.render(time).close() }
                    try {
                        g.chooseScene { }
                        frames()
                        for(id in ids) {
                            g.home()
                            g.session.open(Session.Mode.PRACTICE,obj("scene" to id),"standard")
                            g.page=Page.BOARD
                            frames()
                            assertEquals(id,g.session.scene)
                            assertEquals("",g.error)
                        }
                    } finally { scene.close() }
                }
            }
        } finally { dir.deleteRecursively() }
    }
}
