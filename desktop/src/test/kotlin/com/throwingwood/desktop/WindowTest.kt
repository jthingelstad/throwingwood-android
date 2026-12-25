package com.throwingwood.desktop

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import com.throwingwood.app.*
import com.throwingwood.engine.*
import com.throwingwood.input.*
import com.throwingwood.renderer.*
import java.io.File
import java.awt.Canvas
import java.awt.event.KeyEvent
import java.awt.event.MouseEvent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.*
import java.nio.file.Files
import javax.swing.SwingUtilities
import kotlin.test.*

private class VirtualPad(private val pads:Gamepads,private val game:Game):AutoCloseable {
    private external fun attach():Int
    private external fun set(id:Int,button:Int,down:Boolean):Boolean
    private external fun tilt(id:Int,axis:Int,value:Int):Boolean
    private external fun detach(id:Int)
    init { System.loadLibrary("virtualpad") }
    private val id=attach()
    init {
        check(id!=0)
        pads.poll { }
        check(set(id,-1,false))
        pads.poll { }
    }
    fun press(button:Int) {
        check(set(id,button,true))
        pads.poll(game::press)
        check(set(id,button,false))
        pads.poll(game::press)
    }
    /** Holds or lets go of a button, then reads the queue through [accept]. */
    fun hold(button:Int,down:Boolean,accept:(Press)->Unit=game::press) {
        check(set(id,button,down))
        pads.poll(accept)
    }
    /** Sets a stick axis (SDL_GamepadAxis: 0 left x, 1 left y; y grows downward). */
    fun stick(axis:Int,value:Int,accept:(Press)->Unit=game::press) {
        check(tilt(id,axis,value))
        pads.poll(accept)
    }
    override fun close() = detach(id)
}

/** A computer's kubb throw, to replay boosted as Team B's (the web's pitch-frame test does
 *  the same): thrown three times as hard, it lands out. */
private fun computerKubbThrow():org.json.JSONObject {
    val e=Engine()
    try {
        e.call("new",Backyard(togo=false).options("A",1).put("cpu","both"))
        repeat(400) {
            val n=e.call("view").child("need")
            when(n.str("kind")) {
                "raise" -> e.call("apply",obj("type" to "raise"))
                "punish" -> e.call("apply",obj("type" to "punish","x" to n.child("cursor").num("x"),"y" to n.child("cursor").num("y")))
                "throw" -> {
                    var f=obj()
                    for(j in 0..600) { f=e.call("frame",obj("dt" to 1/60.0)); if(f.has("action")) break }
                    if(n.child("setup").str("projectile")=="kubb") return f.getJSONObject("action")
                }
                else -> fail(n.str("kind"))
            }
        }
        fail("no kubb throw")
    } finally { e.close() }
}

/** A Backyard match of two people on this screen, played until Team A places a penalty kubb. */
private fun untilPenalty(g:Game) {
    val s=g.session
    val out=computerKubbThrow()
    g.home()
    s.open(Session.Mode.BACKYARD,Backyard(togo=false).options("Player 1",1).put("cpu","none"))
    g.page=Page.BOARD
    fun tap(time:Double)=g.press(Press(Control.SOUTH,Source.XBOX,time))
    var boosted=0
    repeat(300) {
        if(s.kind=="punish" && s.local && !s.busy) return
        when {
            s.busy -> repeat(2000) { if(s.busy)s.tick(.08) }
            s.kind=="raise" -> s.act(obj("type" to "raise"))
            s.ready && s.need.str("side")=="B" && s.need.child("setup").str("projectile")=="kubb" && boosted<4 -> {
                val a=org.json.JSONObject(out.toString()).put("seq",s.need.opt("throws"))
                a.getJSONObject("launch").put("speed",a.getJSONObject("launch").num("speed")*3)
                s.act(a)
                boosted++
            }
            s.ready -> {
                val dial=s.state.child("dial")
                val power=(dial.num("powerHi")+dial.num("powerLo"))/2
                val stop=(dial.num("releaseHi")+dial.num("releaseLo"))/2
                tap(10.0); tap(10+power/90); tap(10+power/90+(power+stop)/400)
            }
            else -> fail(s.kind)
        }
        assertTrue(g.error.isEmpty(),g.error)
    }
    fail("no penalty kubb for Team A")
}

@OptIn(ExperimentalComposeUiApi::class)
class WindowTest {
    /** Start on Home, the lobby, the end card and the pitch menu; a held d-pad and stick
     *  repeating at the web's pace; a penalty kubb placed with the stick and the arrows. */
    /** Settings' licenses take no focus, so a controller scrolls them (Codex on #67). */
    @Test fun aControllerScrollsTheLicenses() = SwingUtilities.invokeAndWait {
        val dir=Files.createTempDirectory("notices-test").toFile()
        try {
            Game(dir).use { g ->
                val scene=ImageComposeScene(1280,800,Density(1f)) { DesktopUI(g) }
                var time=System.nanoTime()
                fun render() = repeat(3) { time+=100_000_000; scene.render(time).close() }
                try {
                    render()
                    g.push(Page.SETTINGS); render()
                    assertNull(g.controls.scrollPage,"Settings moves focus, not the page")
                    g.push(Page.NOTICES); render()
                    assertNotNull(g.controls.scrollPage,"the licenses scroll")
                    g.back(); render()
                    assertNull(g.controls.scrollPage)
                } finally { scene.close() }
            }
        } finally { dir.deleteRecursively() }
    }

    /** Esc and a controller's B close Settings' About. */
    @Test fun aboutOpensAndCloses() = SwingUtilities.invokeAndWait {
        val dir=Files.createTempDirectory("about-test").toFile()
        try {
            Game(dir).use { g ->
                val scene=ImageComposeScene(1280,800,Density(1f)) { DesktopUI(g) }
                var time=System.nanoTime()
                fun render(name:String?=null) = repeat(5) { i->
                    time+=100_000_000
                    scene.render(time).use {
                        if(i==4 && name!=null)File("build/review/about/$name.png").apply { parentFile.mkdirs() }.writeBytes(it.encodeToData()!!.bytes)
                    }
                }
                try {
                    g.push(Page.SETTINGS); render("settings")
                    for((control,source) in listOf(Control.ESC to Source.KEYBOARD,Control.EAST to Source.XBOX)) {
                        g.push(Page.ABOUT); render("about")
                        assertEquals(Page.ABOUT,g.page)
                        g.press(Press(control,source,time*1e-9)); render()
                        assertEquals(Page.SETTINGS,g.page,"$control")
                    }
                } finally { scene.close() }
            }
        } finally { dir.deleteRecursively() }
    }

    /** A card closed with the keys or a controller gives the focus back to the button it came from. */
    @Test fun aClosedCardGivesTheFocusBack() = SwingUtilities.invokeAndWait {
        val dir=Files.createTempDirectory("focus-test").toFile()
        try {
            Game(dir).use { g ->
                val scene=ImageComposeScene(1280,800,Density(1f)) { DesktopUI(g) }
                var time=System.nanoTime()
                fun render() = repeat(6) { time+=100_000_000; scene.render(time).close() }
                fun press(control:Control,source:Source) { g.press(Press(control,source,time*1e-9)); render() }
                try {
                    render(); g.push(Page.SETTINGS); render()
                    for((select,source,back) in listOf(Triple(Control.ENTER,Source.KEYBOARD,Control.ESC),Triple(Control.SOUTH,Source.XBOX,Control.EAST))) {
                        g.controls.source=source; render()
                        repeat(3) { g.controls.move(Direction.FORWARD); render() }
                        press(select,source); press(back,source)
                        assertEquals(Page.SETTINGS,g.page,"$source: back closes the card, not the page")
                        // the same button again: were it the page's first one, Back, this would leave Settings
                        press(select,source)
                        assertEquals(Page.SETTINGS,g.page,"$source: the focus is on the button the card came from")
                        press(back,source)
                        assertEquals(Page.SETTINGS,g.page,"$source: a card was open again")
                        g.controls.reset()
                    }
                } finally { scene.close() }
            }
        } finally { dir.deleteRecursively() }
    }

    /** The key hints ran under ARC in German at the smallest window. */
    @Test fun theHintsKeepClearOfTheThrow() = SwingUtilities.invokeAndWait {
        val dir=Files.createTempDirectory("hints-test").toFile()
        try {
            Game(dir).use { g ->
                for(language in listOf("de","sv","en")) {
                    g.language.restoreGuest(language)
                    g.session.open(Session.Mode.BACKYARD,Backyard(togo=false).options("Player 1",1))
                    g.page=Page.BOARD
                    g.controls.source=Source.KEYBOARD
                    val scene=ImageComposeScene(880,600,Density(1f)) { DesktopUI(g) }
                    try {
                        var time=System.nanoTime()
                        repeat(5) { time+=100_000_000; scene.render(time).close() }
                        time+=100_000_000
                        scene.render(time).use { image ->
                            File("build/review/hints-$language.png").apply { parentFile.mkdirs() }.writeBytes(image.encodeToData()!!.bytes)
                            val pixels=org.jetbrains.skia.Bitmap.makeFromImage(image)
                            // the strip between the hints and the ARC plate is grass, never the dark plate
                            assertTrue((540..590).all { y -> (574..582).all { x -> (pixels.getColor(x,y) shr 8) and 255>70 } },language)
                        }
                    } finally { scene.close() }
                }
            }
        } finally { dir.deleteRecursively() }
    }

    @Test fun padsOnMenusAndPenalty() = SwingUtilities.invokeAndWait {
        val dir=Files.createTempDirectory("pads-test").toFile()
        val out=File("build/review/1280x800").apply { mkdirs() }
        try {
            Game(dir).use { g ->
                val scene=ImageComposeScene(1280,800,Density(1f)) { DesktopUI(g) }
                var time=System.nanoTime()
                fun render(file:String?=null) {
                    repeat(5) { i ->
                        time+=100_000_000
                        scene.render(time).use {
                            if(i==4 && file!=null) File(out,"$file.png").writeBytes(it.encodeToData()!!.bytes)
                        }
                    }
                }
                val keyboard=Keyboard()
                fun key(code:Int) {
                    for(id in listOf(KeyEvent.KEY_PRESSED,KeyEvent.KEY_RELEASED))
                        keyboard.dispatch(KeyEvent(Canvas(),id,System.currentTimeMillis(),0,code,KeyEvent.CHAR_UNDEFINED),g::press){}
                }
                try {
                    Gamepads().use { pads ->
                        VirtualPad(pads,g).use { pad ->
                            render()
                            // Start: Home opens Settings, as the web's gear; B comes back.
                            pad.press(6)
                            render()
                            assertEquals(Page.SETTINGS,g.page)
                            pad.press(1)
                            render()
                            assertEquals(Page.PLAY,g.page)
                            // Esc on a menu stays Back: it opens nothing on Home.
                            key(KeyEvent.VK_ESCAPE)
                            assertEquals(Page.PLAY,g.page)

                            // A held direction: one press, then repeats at least 340 ms after it
                            // and at least 110 ms apart, read from the presses' own times (a slow
                            // render on CI can make a repeat due by any poll); letting go ends it.
                            val seen=mutableListOf<Press>()
                            fun record(p:Press) { seen.add(p); g.press(p) }
                            fun held(control:Control) {
                                assertTrue(seen.size>=2,"no repeat: $seen")
                                assertFalse(seen.first().repeat)
                                assertTrue(seen.drop(1).all { it.repeat })
                                assertTrue(seen.all { it.control==control && it.direction==Direction.DOWN },seen.toString())
                                assertTrue(seen[1].seconds-seen[0].seconds>=.34-1e-6,seen.toString())
                                seen.drop(1).zipWithNext { a,b -> assertTrue(b.seconds-a.seconds>=.11-1e-6,seen.toString()) }
                            }
                            pad.hold(12,true,::record) // D-pad down
                            render()
                            Thread.sleep(450); pads.poll(::record)
                            Thread.sleep(120); pads.poll(::record)
                            pad.hold(12,false,::record)
                            held(Control.DPAD)
                            val dpad=seen.size
                            Thread.sleep(400); pads.poll(::record)
                            assertEquals(dpad,seen.size)
                            render()
                            assertNotNull(g.controls.select)
                            // The left stick held down repeats the same way.
                            seen.clear()
                            pad.stick(1,32767,::record)
                            Thread.sleep(450); pads.poll(::record)
                            pad.stick(1,0,::record)
                            held(Control.LEFT_STICK)
                            val stick=seen.size
                            Thread.sleep(400); pads.poll(::record)
                            assertEquals(stick,seen.size)
                            render()

                            // The lobby has no menu of its own here: Start opens Settings.
                            g.page=Page.LOBBY
                            pad.press(6)
                            assertEquals(Page.SETTINGS,g.page)
                            pad.press(1)
                            assertEquals(Page.LOBBY,g.page)

                            // A penalty kubb: the stick and the arrows move it 0.05 from the
                            // engine's proposal, within the need's bounds; A confirms it.
                            untilPenalty(g)
                            val s=g.session
                            render()
                            assertNotNull(g.controls.select)
                            val start=s.cursor!!
                            val n=s.need.optInt("n")
                            pad.stick(1,-32767) // up
                            pad.stick(1,0)
                            pad.stick(0,32767) // right
                            pad.stick(0,0)
                            val b=s.need.child("bounds")
                            assertEquals(start.num("x")+.05,s.cursor!!.num("x"),1e-9)
                            assertEquals((start.num("y")+.05).coerceIn(b.num("yMin"),b.num("yMax")),s.cursor!!.num("y"),1e-9)
                            key(KeyEvent.VK_LEFT)
                            key(KeyEvent.VK_LEFT)
                            val x=start.num("x")-.05
                            val y=s.cursor!!.num("y")
                            assertEquals(x,s.cursor!!.num("x"),1e-9)
                            assertEquals(Source.KEYBOARD,g.controls.source)
                            render("penalty")
                            // so far it has only moved: nothing placed, focus still on Confirm
                            assertEquals("punish",s.kind)
                            assertEquals(n,s.need.optInt("n"))
                            // a click puts it where it lands, and never out of bounds
                            fun click(at:Offset) {
                                scene.sendPointerEvent(PointerEventType.Press,at,button=PointerButton.Primary)
                                scene.sendPointerEvent(PointerEventType.Release,at,button=PointerButton.Primary)
                                render()
                            }
                            val spot=checkNotNull(g.drawing.spot(560f,500f))
                            click(Offset(560f,500f))
                            assertEquals(spot.num("x").coerceIn(b.num("xMin"),b.num("xMax")),s.cursor!!.num("x"),1e-6)
                            assertEquals(spot.num("y").coerceIn(b.num("yMin"),b.num("yMax")),s.cursor!!.num("y"),1e-6)
                            click(Offset(560f,799f))
                            assertTrue(s.cursor!!.num("y")>=b.num("yMin"))
                            // a refused place says why, until one is taken
                            s.act(obj("type" to "punish","x" to 0.0,"y" to -1.0,"frame" to s.need.opt("frame")))
                            assertTrue(s.notice.isNotBlank())
                            val refused=s.notice
                            s.place(x,y);render()
                            pad.press(0)
                            repeat(2000) { if(s.busy)s.tick(.08) }
                            val placed=s.track.items("log").last().child("a")
                            assertEquals("punish",placed.str("type"))
                            assertNotEquals(refused,s.notice)
                            assertEquals(x,placed.num("x"),1e-9)
                            assertEquals(y,placed.num("y"),1e-9)
                            assertTrue(s.kind!="punish" || s.need.optInt("n")>n)

                            // The end card: Start opens the pitch menu, and Start closes it.
                            g.page=Page.END
                            render()
                            pad.press(6)
                            assertEquals(Page.MENU,g.page)
                            pad.press(6)
                            assertEquals(Page.END,g.page)
                        }
                    }
                } finally { scene.close() }
            }
        } finally { dir.deleteRecursively() }
    }

    @Test fun deck() = review(1280,800)
    @Test fun wide() = review(1280,720)

    private fun review(width:Int,height:Int) = SwingUtilities.invokeAndWait {
        val dir=Files.createTempDirectory("backyard-test").toFile()
        val out=File("build/review/${width}x$height").apply { mkdirs() }
        com.throwingwood.pitch.Checkpoints(dir,"hand-taught").save(obj("handTaught" to true))
        try {
            Game(dir).use { g ->
                val scene=ImageComposeScene(width,height,Density(1f)) { DesktopUI(g) }
                var time=System.nanoTime()
                fun render(file:String?=null) {
                    repeat(5) { i ->
                        time+=100_000_000
                        scene.render(time).use {
                            if(i==4 && file!=null) File(out,"$file.png").writeBytes(it.encodeToData()!!.bytes)
                        }
                    }
                }
                try {
                    render("home")
                    g.practice()
                    render()
                    val s=g.session
                    val component=Canvas()
                    val whenMs=System.currentTimeMillis()
                    fun click(at:Offset) {
                        val press=MouseEvent(component,MouseEvent.MOUSE_PRESSED,whenMs-800,
                            MouseEvent.BUTTON1_DOWN_MASK,at.x.toInt(),at.y.toInt(),1,false,MouseEvent.BUTTON1)
                        scene.sendPointerEvent(PointerEventType.Press,at,
                            type=PointerType.Mouse,button=PointerButton.Primary,nativeEvent=press)
                        scene.sendPointerEvent(PointerEventType.Release,at,
                            type=PointerType.Mouse,button=PointerButton.Primary)
                    }
                    // the pitch only aims: THROW starts the throw
                    click(Offset(550f,300f))
                    render()
                    assertEquals(TimedThrow.Phase.THROW,s.stroke.phase)
                    click(Offset(width-120f,height-100f))
                    render("throw")
                    assertEquals(TimedThrow.Phase.POWER,s.stroke.phase)
                    val keyboard=Keyboard()
                    fun key(code:Int,modifiers:Int=0) {
                        for(id in listOf(KeyEvent.KEY_PRESSED,KeyEvent.KEY_RELEASED)) {
                            val e=KeyEvent(component,id,System.currentTimeMillis(),modifiers,code,KeyEvent.CHAR_UNDEFINED)
                            assertTrue(keyboard.dispatch(e,g::press){g.fullscreen=!g.fullscreen})
                        }
                    }
                    key(KeyEvent.VK_F11)
                    assertTrue(g.fullscreen)
                    key(KeyEvent.VK_ENTER,KeyEvent.ALT_DOWN_MASK)
                    assertFalse(g.fullscreen)
                    key(KeyEvent.VK_ESCAPE)
                    render()
                    assertEquals(Page.MENU,g.page)
                    Gamepads().use { pads ->
                        VirtualPad(pads,g).use { pad ->
                            pad.press(12) // D-pad down
                            render("focus")
                            assertEquals(Source.XBOX,g.controls.source)
                            assertNotNull(g.controls.select)
                            pad.press(1) // east
                            render()
                            assertEquals(Page.BOARD,g.page)
                            pad.press(-1) // right trigger
                            assertEquals(TimedThrow.Phase.POWER,s.stroke.phase)
                            pad.press(6) // Start
                            assertEquals(Page.MENU,g.page)
                            render()
                            pad.press(0) // south
                            render()
                            assertEquals(Page.BOARD,g.page)
                            g.home()
                            render()
                            assertNotNull(g.controls.select)
                            pad.press(11) // PLAY is first, Change is over it
                            render()
                            pad.press(0)
                            render()
                            assertEquals(Page.SETUP,g.page)
                            pad.press(12)
                            render()
                            assertNotNull(g.controls.select)
                            pad.press(1)
                            render()
                            assertEquals(Page.PLAY,g.page)
                            pad.press(14) // right to Practice
                            render()
                            pad.press(0)
                            render()
                            assertEquals(Page.BOARD,g.page)
                            assertEquals(Session.Mode.PRACTICE,s.mode)
                        }
                    }
                    g.home()
                    g.play(false)
                    render("backyard")
                    assertTrue(g.saveExists)
                } finally { scene.close() }
            }
            Game(dir).use { g ->
                g.play()
                assertEquals(Page.BOARD,g.page,g.error)
                assertEquals(Session.Mode.BACKYARD,g.session.mode)
            }
        } finally { dir.deleteRecursively() }
    }
}
