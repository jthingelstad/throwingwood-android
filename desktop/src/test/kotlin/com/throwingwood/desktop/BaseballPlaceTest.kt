package com.throwingwood.desktop

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.unit.Density
import com.throwingwood.app.*
import com.throwingwood.engine.*
import com.throwingwood.input.*
import com.throwingwood.pitch.*
import com.throwingwood.renderer.*
import org.json.JSONArray
import org.json.JSONObject
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Image
import java.awt.Canvas
import java.awt.event.KeyEvent
import java.io.File
import java.nio.file.Files
import javax.swing.SwingUtilities
import kotlin.math.abs
import kotlin.test.*

/** Baseball's field kubbs left standing: placed by hand on the baseline by the side that defended,
 *  then red and first in the order (engine 4.1.3). The two positions are the web's own fixture. */
@OptIn(ExperimentalComposeUiApi::class)
class BaseballPlaceTest {
    private val fixture=JSONObject(javaClass.getResource("/baseball-place-4.1.json")!!.readText())

    private fun spans(vararg s:Pair<Double,Double>)=s.map {(a,b)->obj("x0" to a,"y0" to 0.0,"x1" to b,"y1" to 0.0)}

    /** The game kept on this device at one of the fixture's positions, resumed as a player would. */
    private fun kept(dir:File,position:String,rev:Int=4):Game {
        EngineCatalog().use {
            val e=it.engine()
            e.call("restore",obj("snap" to fixture.str(position),"strict" to true,"names" to "check"))
            Checkpoints(dir,"baseball-4").save(obj("engine" to e.version,"start" to fixture.str(position),"snap" to fixture.str(position),
                "h0" to e.call("hash").str("hash"),"hash" to e.call("hash").str("hash"),"log" to JSONArray(),"owner" to "","uuid" to "place",
                "variant" to "baseball","variantRev" to rev,"computer" to "beginner","level" to "standard"))
        }
        PublicModes(dir).update(obj("engine" to "4.1","beta" to JSONArray(),"disabled" to JSONArray(),"public" to JSONArray(listOf("baseball"))))
        return Game(dir,carried=EngineCatalog())
    }
    private class Screen(val g:Game,val w:Int,val h:Int,density:Float=1f):AutoCloseable {
        private val scene=ImageComposeScene(w,h,Density(density)) { DesktopUI(g) }
        private var time=System.nanoTime()
        private val keyboard=Keyboard()
        fun <T> picture(name:String?=null,read:(Bitmap)->T):T {
            repeat(5) { time+=100_000_000;scene.render(time).close() }
            time+=100_000_000
            return scene.render(time).use {image:Image->
                if(name!=null)File("build/review/baseball-place/$name.png").apply {parentFile.mkdirs()}.writeBytes(image.encodeToData()!!.bytes)
                read(Bitmap.makeFromImage(image))
            }
        }
        fun render(name:String?=null)=picture(name) {}
        fun pointer(type:PointerEventType,at:Offset,held:Boolean) {
            scene.sendPointerEvent(type,at,buttons=PointerButtons(isPrimaryPressed=held),
                button=PointerButton.Primary.takeIf {type!=PointerEventType.Move})
        }
        fun key(code:Int) {
            for(id in listOf(KeyEvent.KEY_PRESSED,KeyEvent.KEY_RELEASED))
                keyboard.dispatch(KeyEvent(Canvas(),id,System.currentTimeMillis(),0,code,KeyEvent.CHAR_UNDEFINED),g::press) {}
        }
        /** Where x of the near baseline is on the screen, by the board's own camera. */
        fun line(x:Double):Offset {
            val row=(0 until h).minBy {y->g.drawing.spot(w/2f,y.toFloat())?.let {abs(it.num("y"))} ?: 99.0}.toFloat()
            return Offset((0 until w).minBy {sx->abs(checkNotNull(g.drawing.spot(sx.toFloat(),row)).num("x")-x)}.toFloat(),row)
        }
        override fun close()=scene.close()
    }
    private fun board(position:String,w:Int,h:Int,density:Float=1f,test:Screen.()->Unit)=SwingUtilities.invokeAndWait {
        val dir=Files.createTempDirectory("place").toFile()
        try {
            kept(dir,position).use {g->
                g.startBaseball(true)
                assertEquals(Page.BOARD,g.page,g.error)
                g.session.reduced=true
                Screen(g,w,h,density).use(test)
            }
        } finally {dir.deleteRecursively()}
    }
    private fun red(b:Bitmap,xs:IntRange=0 until b.width,ys:IntRange=0 until b.height)=ys.sumOf {y->xs.count {x->
        val c=b.getColor(x,y)
        (c shr 16 and 255)>150 && (c shr 8 and 255)<90 && (c and 255)<90
    }}

    @Test fun aKubbKeepsToTheFreeStretches() {
        val free=spans(1.0 to 2.4,-2.4 to -.2) // in any order
        fun x(at:Double,from:Double?=null)=onLine(free,at,from).num("x")
        assertEquals(-1.0,x(-1.0))
        assertEquals(-2.4,x(-9.0))
        assertEquals(2.4,x(9.0))
        assertEquals(-.2,x(.3),"a tap goes to the nearest")
        assertEquals(1.0,x(.5))
        assertEquals(1.0,x(-.15,-.2),"a step into a taken stretch goes past it")
        assertEquals(-.2,x(.95,1.0))
        assertEquals(2.4,x(2.45,2.4),"nothing further that way")
        assertEquals(-2.4,x(-2.45,-2.4))
        assertEquals(1.05,x(1.05,1.0))
        assertEquals(0.0,onLine(free,0.0).num("y"))
        val p=Placement("K1","A",1,obj("x" to 2.4,"y" to 0.0),free)
        assertTrue(p.goes(-1,2.4));assertFalse(p.goes(1,2.4))
        assertNull(Placement.of(obj("kind" to "variant","variant" to obj("phase" to "choose"))))
        assertNull(Placement.of(obj("kind" to "throw","variant" to obj("place" to obj("free" to JSONArray(free),"at" to obj("x" to 0))))))
    }

    /** A host putting a kubb down for a player who left sees that player's end; a watcher keeps theirs. */
    @Test fun theSideWhoseKubbItIs() {
        EngineCatalog().use {
            val e=it.engine()
            e.call("restore",obj("snap" to fixture.str("place"),"strict" to true))
            val need=e.call("need")
            fun seen(sides:List<String>,mayAct:Boolean):Pair<String,Double> {
                e.call("setView",obj("side" to viewSide(obj("sides" to JSONArray(sides)),need,mayAct),"watch" to "tv"))
                val v=e.call("view").child("need").child("variant")
                return v.str("frame") to v.child("place").child("at").num("y")
            }
            assertEquals("A" to 0.0,seen(listOf("B"),true))
            assertEquals("A" to 0.0,seen(listOf("A"),true))
            assertEquals("B" to 8.0,seen(listOf("B"),false))
            assertEquals("B",viewSide(obj("sides" to JSONArray(listOf("B"))),obj("kind" to "throw","side" to "A"),true))
            assertEquals("A",viewSide(obj("sides" to JSONArray()),need,false))
        }
    }

    @Test fun threeKubbsByHand()=board("place",1280,800) {
        val s=g.session
        val tx=Phrases("en")
        val hand=assertNotNull(s.hand)
        assertEquals(3,hand.left)
        assertEquals("punish",s.phase)
        assertNull(firstLine(s,tx))
        render("wide-1-place")
        assertTrue(line(0.0).y in 400f..600f,"the baseline is over the panel")
        assertEquals(hand.at.num("x"),s.cursor!!.num("x"))
        // dragged along the line, then a tap
        val from=line(s.cursor!!.num("x"))
        pointer(PointerEventType.Move,from,false);render() // a mouse arrives before it presses
        pointer(PointerEventType.Press,from,true)
        for(x in listOf(-1.0,-.5,.4)) {
            pointer(PointerEventType.Move,line(x),true);render()
            assertEquals(onLine(hand.free,x).num("x"),s.cursor!!.num("x"),.02)
        }
        pointer(PointerEventType.Release,line(.4),false)
        render("wide-2-dragged")
        pointer(PointerEventType.Move,line(1.5),false);render()
        assertEquals(.4,s.cursor!!.num("x"),.02,"only while it is held")
        // off the line is still on it
        pointer(PointerEventType.Press,line(-.6).copy(y=300f),true);pointer(PointerEventType.Release,line(-.6).copy(y=300f),false)
        assertEquals(0.0,s.cursor!!.num("y"))
        // never into another kubb, however far it is sent
        for(way in listOf(KeyEvent.VK_LEFT,KeyEvent.VK_RIGHT)) repeat(140) {
            key(way)
            val x=s.cursor!!.num("x")
            assertTrue(hand.free.any {x>=it.num("x0")-1e-9 && x<=it.num("x1")+1e-9},"$x")
        }
        assertEquals(hand.free.maxOf {it.num("x1")},s.cursor!!.num("x"),1e-9,"it stepped past what stands there")
        g.press(Press(Control.LEFT_STICK,Source.XBOX,1.0,Direction.LEFT))
        val at=s.cursor!!.num("x")
        assertEquals(hand.free.maxOf {it.num("x1")}-.05,at,1e-9)
        render()
        assertNotNull(g.controls.select,"PLACE IT has the focus")
        g.press(Press(Control.SOUTH,Source.XBOX,2.0))
        val placed=s.track.items("log").last().child("a")
        assertEquals(listOf("variant","place",hand.kubb,"A"),listOf("type","act","kubb","frame").map(placed::str))
        assertEquals(at,placed.num("x"))
        fun told() {for(i in 0..9)if(s.busy)render()} // each one is told before the next
        told()
        assertEquals(2,assertNotNull(s.hand).left)
        assertNotEquals(hand.kubb,s.hand!!.kubb)
        render("wide-3-second")
        s.putDown();told()
        assertEquals(1,assertNotNull(s.hand).left)
        render("wide-4-last")
        s.putDown();told()
        assertNull(s.hand)
        assertFalse(s.placing)
        assertEquals("throw",s.kind)
        assertEquals("",s.notice)
        assertEquals(3,s.track.items("log").size)
        render("wide-5-after")
        assertEquals(0f,g.drawing.panel)
    }

    /** Clear of the panel at every shape, in the longest words. */
    @Test fun theLineIsNeverUnderThePanel() {
        for((name,w,h) in listOf(Triple("phone",780,1688),Triple("side",1688,780),Triple("small",880,600)))board("place",w,h,if(name=="small")1f else 2f) {
            for(language in listOf("en","de","fr")) {
                g.language.restoreGuest(language)
                render("$name-1-place-$language")
                assertTrue(g.drawing.panel>50f,name)
                assertTrue(line(0.0).y+25<h-g.drawing.panel,"$name $language ${line(0.0).y} ${g.drawing.panel}")
            }
        }
    }

    @Test fun theKubbToHitFirstIsRed() {
        for((name,w,h) in listOf(Triple("wide",1280,800),Triple("phone",780,1688)))board("first",w,h,if(name=="phone")2f else 1f) {
            val s=g.session
            assertEquals(1,mustFallFirst(s.need).size)
            assertEquals("Hit the red kubb first",firstLine(s,Phrases("en")))
            picture("$name-6-red") {b->
                assertTrue(red(b)>200,"$name ${red(b)}") // the pill
                // and the kubb itself, on the far baseline
                val far=(0 until h).minBy {y->g.drawing.spot(w/2f,y.toFloat())?.let {at->abs(at.num("y")-8)} ?: 99.0}
                val on=red(b,ys=far-30 until far+4)
                assertTrue(on>=8,"$name kubb $on")
            }
        }
        // two are said as two; none while kubbs are thrown in, as nothing is aimed at yet
        board("first",880,600) {
            val s=g.session
            val v=s.need.child("variant")
            val was=v.items("first")
            v.put("first",JSONArray(was+was))
            assertEquals("Hit the red kubb first",firstLine(s,Phrases("en")),"the same kubb twice is one")
            v.put("first",JSONArray(was+obj("id" to "other","x" to 0,"y" to 8)))
            assertEquals("Hit the red kubbs first",firstLine(s,Phrases("en")))
            s.need.child("setup").put("projectile","kubb")
            assertNull(firstLine(s,Phrases("en")))
        }
    }

    @Test fun anothersPlacingIsOnlyWatched()=board("place",1280,800) {
        val s=g.session
        s.engine.call("setControl",obj("sides" to JSONArray(),"cpu" to false))
        s.refresh()
        assertNull(s.hand)
        assertFalse(s.placing)
        val at=s.cursor!!.num("x")
        assertFalse(g.controls.placePenalty(s,Direction.RIGHT))
        render("wide-7-watched")
        pointer(PointerEventType.Press,Offset(640f,500f),true);pointer(PointerEventType.Release,Offset(640f,500f),false)
        s.putDown()
        assertEquals(at,s.cursor!!.num("x"))
        assertEquals(0,s.track.items("log").size)
        assertTrue(waitingWord(g,Phrases("en")).endsWith("PLACES A KUBB"))
    }

    /** The computer puts its own down by itself, in its turn of a game it plays on both sides. */
    @Test fun theComputerPlacesItsOwn() {
        EngineCatalog().use {
            val s=Session(it.engine())
            s.reduced=true
            var placed=0
            s.acted={type->if(type=="variant")placed++}
            for(seed in 1..6) {
                s.open(Session.Mode.WATCH,baseballOptions("Player","standard","beginner",6).put("seed",seed).put("cpu","both"))
                placed=0
                var asked=0
                for(i in 0 until 200_000) {
                    if(s.kind=="over")break
                    if(Placement.of(s.need)!=null) {asked++;assertNull(s.hand);assertFalse(s.placing)}
                    s.tick(.1)
                    if(s.busy && !s.wantsFrame)break
                }
                assertEquals("over",s.kind)
                if(asked>0) {assertTrue(placed>1,"$placed");return}
            }
            fail("no kubb was left standing")
        }
    }

    @Test fun aGameUnderTheOldRulesSaysSo()=SwingUtilities.invokeAndWait {
        val dir=Files.createTempDirectory("place").toFile()
        try {
            kept(dir,"place",rev=3).use {g->
                g.startBaseball(true)
                assertEquals(Page.BASEBALL,g.page)
                assertEquals("",g.error)
                Screen(g,390,844).use {it.render("phone-8-old-rules")}
                g.startBaseball()
                assertEquals(Page.BOARD,g.page,g.error)
            }
        } finally {dir.deleteRecursively()}
    }
}
