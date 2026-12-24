package com.throwingwood.desktop

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import com.throwingwood.app.*
import com.throwingwood.input.*
import com.throwingwood.renderer.Session
import java.nio.file.Files
import kotlinx.coroutines.*
import kotlin.test.*

class WatchBotsTest {
    /** Two bots play a match to its end by themselves, and nothing of it is kept as a game. */
    @Test fun theBotsPlayAloneAndNothingIsKept()=runBlocking {
        val dir=Files.createTempDirectory("tw-watch").toFile()
        try {
            withContext(Dispatchers.Main) { Game(dir,null,false).use { g->
                g.watchBots()
                val s=g.session
                assertEquals("",g.error)
                assertEquals(Session.Mode.WATCH,s.mode)
                assertEquals(Page.BOARD,g.page)
                assertTrue(s.isCpu)
                assertFalse(s.local)
                val opening=s.need.optString("side")
                picture(g,"board")
                assertNotNull(s.free.lens,"the whole pitch, as the web opens it")
                picture(g,"phone",390,844)
                var frames=0
                while(!s.busy && frames++<2000)s.tick(1/20.0)
                assertTrue(s.busy)
                val skip=assertNotNull(Press(Control.TAP,Source.KEYBOARD,1.0).resolve(Context.PLAYBACK))
                assertEquals(Action.SKIP,skip.action)
                g.controls.play(g,skip)
                assertTrue(s.busy,"Space or a controller's button does not cut a watched throw short")
                s.speed=4
                frames=0
                while(s.kind!="over" && frames++<200_000) {
                    s.tick(1/20.0)
                    if(s.busy && frames%2==0)s.skip()
                    assertFalse(s.ready)
                }
                while(s.busy)s.skip()
                assertEquals("over",s.kind)
                assertEquals(Page.END,g.page)
                assertFalse(g.saveExists)
                picture(g,"end")
                g.watchBots()
                assertEquals(Page.BOARD,g.page)
                assertNotEquals(opening,s.need.optString("side"),"the other side throws first")
                picture(g,"again")
                assertNotNull(s.free.lens)
                s.open(Session.Mode.ONLINE)
                assertNull(s.free.lens,"a match with friends has the thrower's own view")
            } }
        } finally { dir.deleteRecursively() }
    }
    private fun picture(g:Game,name:String,w:Int=1280,h:Int=800) {
        val scene=ImageComposeScene(w,h,Density(1f)) {DesktopUI(g)}
        try {
            var time=System.nanoTime()
            repeat(8) {time+=100_000_000;scene.render(time).close()}
            scene.render(time).use {java.io.File("build/review/watch","$name.png").apply {parentFile.mkdirs();writeBytes(it.encodeToData()!!.bytes)}}
        } finally {scene.close()}
    }
}
