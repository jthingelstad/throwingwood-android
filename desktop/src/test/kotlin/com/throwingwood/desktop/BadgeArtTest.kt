package com.throwingwood.desktop

import androidx.compose.foundation.layout.*
import androidx.compose.ui.*
import androidx.compose.ui.unit.*
import com.throwingwood.app.*
import com.throwingwood.engine.*
import com.throwingwood.pitch.*
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetAddress
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.zip.CRC32
import java.util.zip.DeflaterOutputStream
import javax.imageio.ImageIO
import kotlin.test.*
import kotlinx.coroutines.*
import okhttp3.mockwebserver.*
import okio.Buffer
import org.jetbrains.skia.Bitmap
import org.json.JSONArray

/** The site's badge pictures, asked for and kept (BadgeArt), against a loopback site. */
class BadgeArtTest {
    private val path="art/badges/winner-club-256.png"
    private fun png(color:Color,size:Int=256)=ByteArrayOutputStream().also { out->
        ImageIO.write(BufferedImage(size,size,BufferedImage.TYPE_INT_RGB).apply {
            createGraphics().apply { paint=color;fillRect(0,0,size,size);dispose() }
        },"png",out)
    }.toByteArray()
    /** [whole] with its pixel data changed and every checksum made right again. */
    private fun repacked(whole:ByteArray,change:(ByteArray)->ByteArray):ByteArray {
        val out=Buffer().write(whole,0,8)
        val from=Buffer().write(whole,8,whole.size-8)
        while(!from.exhausted()) {
            val length=from.readInt()
            val kind=from.readByteArray(4)
            val body=from.readByteArray(length.toLong()).let { if(String(kind)=="IDAT")change(it) else it }
            from.readInt()
            out.writeInt(body.size).write(kind).write(body)
            out.writeInt(CRC32().apply { update(kind);update(body) }.value.toInt())
        }
        return out.readByteArray()
    }
    private fun packed(bytes:ByteArray)=ByteArrayOutputStream().also { out-> DeflaterOutputStream(out).use { it.write(bytes) } }.toByteArray()
    private val red=png(Color.RED)
    private val blue=png(Color.BLUE)

    private inner class Site:okhttp3.mockwebserver.Dispatcher() {
        @Volatile var body=red
        @Volatile var tag="\"one\""
        @Volatile var code=200
        @Volatile var wait=0L
        val asked=CopyOnWriteArrayList<Pair<String,String?>>()
        override fun dispatch(request:RecordedRequest):MockResponse {
            val at=request.path.orEmpty()
            if(at=="/badges.json")return MockResponse().setBody(obj("v" to 1,"badges" to JSONArray(listOf("winner","newBadge").map {
                obj("id" to it,"name" to it,"levels" to obj("beginner" to 1,"club" to 2,"pro" to 3),
                    "icon" to "/art/badges/$it-{level}-{size}.png") })).toString())
            if(!at.startsWith("/art/badges/"))return MockResponse().setResponseCode(404)
            asked+=at to request.getHeader("If-None-Match")
            assertNull(request.getHeader("Cookie"))
            Thread.sleep(wait)
            if(code==200 && request.getHeader("If-None-Match")==tag)return MockResponse().setResponseCode(304).setHeader("ETag",tag)
            return MockResponse().setResponseCode(code).setHeader("ETag",tag).setBody(Buffer().write(body))
        }
    }
    private inner class Home(val dir:File,val site:Site,val server:MockWebServer) {
        var clock=1_800_000_000_000L
        val endpoints="http://127.0.0.1:${server.port}".let { Endpoints(it,it.replace("http","ws"),it,true) }
        private val api=Transport(endpoints,object:Credentials {
            override fun read(key:String):String?=null
            override fun put(key:String,value:String?) {}
        },"1",client="desktop")
        fun art(version:String="1",most:Long=1L shl 30)=BadgeArt(api,dir,version,{clock},most)
        fun day() { clock+=BadgeArt.DAY }
    }
    private fun home(test:suspend Home.()->Unit) {
        val dir=Files.createTempDirectory("badge-art").toFile()
        val site=Site()
        val server=MockWebServer().apply { dispatcher=site;start(InetAddress.getByName("127.0.0.1"),0) }
        try { runBlocking<Unit> { Home(dir,site,server).test() } }
        finally { runCatching { server.shutdown() };dir.deleteRecursively() }
    }

    @Test fun `the first show keeps the site's picture, and a restart draws it without asking`():Unit=home {
        val art=art()
        assertNull(art.kept(path))
        art.ask(path)
        assertContentEquals(red,art.kept(path))
        assertEquals(1,art.changes(path).value)
        assertEquals(listOf<Pair<String,String?>>("/$path" to null),site.asked.toList())
        val again=art()
        assertContentEquals(red,again.kept(path))
        again.ask(path)
        assertEquals(1,site.asked.size)
    }

    @Test fun `once a day by its ETag, a 304 keeping the copy and a new picture taking its place`():Unit=home {
        val art=art()
        art.ask(path)
        clock+=BadgeArt.DAY-1
        art.ask(path)
        assertEquals(1,site.asked.size)
        clock+=1
        art.ask(path);art.ask(path)
        assertEquals("/$path" to "\"one\"",site.asked.last())
        assertEquals(2,site.asked.size)
        assertContentEquals(red,art.kept(path))
        assertEquals(1,art.changes(path).value,"nothing to draw again")
        site.body=blue;site.tag="\"two\""
        day()
        art.ask(path)
        assertContentEquals(blue,art.kept(path))
        assertEquals(2,art.changes(path).value)
        day()
        art.ask(path)
        assertEquals("\"two\"",site.asked.last().second)
        // a clock set back a year does not stop the asking
        clock-=365*BadgeArt.DAY
        art.ask(path)
        assertEquals(5,site.asked.size)
    }

    @Test fun `what is no good picture changes nothing, and is not asked for again that day`():Unit=home {
        val art=art()
        art.ask(path)
        val big=red.copyOf(BadgeArt.LIMIT+1)
        val flipped=red.copyOf().also { it[60]=(it[60]+1).toByte() }
        assertContentEquals(red,repacked(red) { it })
        for((body,code) in listOf(repacked(red) { ByteArray(it.size) { 7 } } to 200,repacked(red) { packed(ByteArray(50)) } to 200,
            repacked(red) { it.copyOf(it.size/2) } to 200,"<html>".encodeToByteArray() to 200,red.copyOf(red.size-20) to 200,flipped to 200,
            png(Color.RED,1025) to 200,big to 200,ByteArray(0) to 200,blue to 404,blue to 500,blue to 302)) {
            site.body=body;site.code=code;site.tag="\"bad\""
            day()
            val before=site.asked.size
            art.ask(path);art.ask(path)
            assertEquals(before+1,site.asked.size)
            assertEquals("\"one\"",site.asked.last().second,"the copy's own tag, never the bad answer's")
            assertContentEquals(red,art.kept(path))
        }
        assertEquals(1,art.changes(path).value)
    }

    @Test fun `what the platform cannot draw is not kept`():Unit=home {
        val art=BadgeArt(Transport(endpoints,object:Credentials {
            override fun read(key:String):String?=null
            override fun put(key:String,value:String?) {}
        },"1",client="desktop"),dir,"1",{clock}) { !it.contentEquals(blue) }
        art.ask(path)
        site.body=blue;site.tag="\"two\""
        day()
        art.ask(path)
        assertContentEquals(red,art.kept(path))
        day()
        art.ask(path)
        assertEquals("\"one\"",site.asked.last().second)
    }

    @Test fun `every carried picture passes for a good one`() {
        val all=File("../renderer/src/main/assets/Art/badges").listFiles()!!.filter { it.extension=="png" }
        assertTrue(all.size>50)
        assertEquals(emptyList(),all.filterNot { BadgeArt.readable(it.readBytes()) }.map { it.name })
    }

    @Test fun `offline keeps what is drawn, and tries again in a minute`():Unit=home {
        val art=art()
        art.ask(path)
        day()
        val port=server.port
        server.shutdown()
        art.ask(path)
        assertContentEquals(red,art.kept(path))
        val back=MockWebServer().apply { dispatcher=site;start(InetAddress.getByName("127.0.0.1"),port) }
        try {
            site.body=blue;site.tag="\"two\""
            art.ask(path)
            assertEquals(1,site.asked.size,"not at once")
            clock+=BadgeArt.QUIET
            art.ask(path)
            assertContentEquals(blue,art.kept(path))
        } finally { back.shutdown() }
    }

    @Test fun `another version of the app drops the kept copies`():Unit=home {
        art("1").ask(path)
        val next=art("2")
        assertNull(next.kept(path))
        next.ask(path)
        assertEquals("/$path" to null,site.asked.last())
        assertNull(art("1").kept(path))
        assertEquals(1,File(dir,"badge-pictures").list()!!.size)
    }

    @Test fun `two views of a picture share one request, even when the first goes away`():Unit=home {
        site.wait=300
        val art=art()
        coroutineScope { repeat(5) { launch { art.ask(path) } } }
        assertEquals(1,site.asked.size)
        day()
        coroutineScope {
            val gone=launch { art.ask(path) }
            while(site.asked.size<2)delay(5)
            gone.cancel()
            launch { art.ask(path) }
        }
        assertEquals(2,site.asked.size)
    }

    @Test fun `the copies are bounded, and one cut short is no copy`():Unit=home {
        val art=art(most=red.size*2L)
        val all=listOf("beginner","club","pro").map { "art/badges/winner-$it-256.png" }
        for(p in all) { art.ask(p);delay(20) }
        assertEquals(listOf(false,true,true),all.map { art.kept(it)!=null })
        val file=File(dir,"badge-pictures").walk().first { it.isFile && it.length()==red.size.toLong() }
        file.writeBytes(red.copyOf(40))
        assertEquals(1,all.count { art.kept(it)!=null })
    }

    @Test fun `a card's level number names its picture`() {
        assertEquals(listOf("","beginner","club","pro",""),(0..4).map { Catalogs.level(it,false) })
        assertEquals("one",Catalogs.level(1,true))
    }

    /** The badge itself: the carried picture first, then the site's, in the same box. */
    @OptIn(ExperimentalComposeUiApi::class)
    @Test fun `a badge draws the carried picture, then the site's, in the same place`():Unit=home {
        site.wait=200
        withContext(Dispatchers.Main) { Game(dir,endpoints).use { g->
            val scene=ImageComposeScene(300,100,Density(1f),Dispatchers.Main) {
                Row { BadgeImage(g,"winner","club");BadgeImage(g,"newBadge","club")
                    Box(Modifier.width(10.dp).height(80.dp)) { Box(Modifier.offset(y=500.dp)) { BadgeImage(g,"winner","pro") } } }
            }
            try {
                fun at(x:Int)=Bitmap.makeFromImage(scene.render()).getColor(x,31)
                scene.render()
                val carried=at(31)
                assertNotEquals(0,carried)
                assertNotEquals(Color.RED.rgb,carried)
                g.refreshLists()
                withTimeout(8_000) { while(at(31)!=Color.RED.rgb || at(93)!=Color.RED.rgb)delay(10) }
                assertNotEquals(Color.RED.rgb,at(126),"the second badge ends where it did")
                assertEquals(setOf("/$path","/art/badges/newBadge-club-256.png"),site.asked.map { it.first }.toSet(),
                    "a badge off the screen is not asked for")
                assertEquals(2,site.asked.size)
            } finally { scene.close() }
        } }
    }
}
