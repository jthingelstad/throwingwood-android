package com.throwingwood.app

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.throwingwood.engine.*
import com.throwingwood.pitch.*
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.ByteBuffer
import java.util.zip.CRC32
import kotlin.concurrent.thread

/** The gift card (API.md "The gift screen"): when the app asks, what it holds back and what it draws. */
class GiftTest {
    @get:Rule val rule=createAndroidComposeRule<MainActivity>()
    private val app=InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
    private val art=File(app.noBackupFilesDir,"art").apply { mkdirs() }

    private fun gift(id:String,chips:Int,emote:String?,title:String,message:String)=
        obj("id" to id,"kind" to "gift","chips" to chips,"emote" to (emote ?: JSONObject.NULL),"title" to title,"message" to message)
    private val chips=gift("test-chips",1000,null,"Merry Christmas","Thank you for playing.")
    private val wave=gift("test-emote",0,"wave-1","Thank you","For testing.")

    /** Two frames of [ms] each: a PNG's own bytes, framed as an animated one. */
    private fun animation(ms:Int):ByteArray {
        fun image(color:Int)=ByteArrayOutputStream().also {
            Bitmap.createBitmap(82,62,Bitmap.Config.ARGB_8888).apply { eraseColor(color) }.compress(Bitmap.CompressFormat.PNG,100,it)
        }.toByteArray()
        fun chunks(png:ByteArray)=buildList {
            val b=ByteBuffer.wrap(png,8,png.size-8)
            while(b.hasRemaining()) {
                val n=b.int;val type=ByteArray(4).also(b::get).decodeToString()
                add(type to ByteArray(n).also(b::get));b.int
            }
        }
        val out=ByteArrayOutputStream()
        val data=DataOutputStream(out)
        fun chunk(type:String,body:ByteArray) {
            val typed=type.encodeToByteArray()+body
            data.writeInt(body.size);data.write(typed);data.writeInt(CRC32().apply { update(typed) }.value.toInt())
        }
        fun frame(seq:Int)=ByteBuffer.allocate(26).putInt(seq).putInt(82).putInt(62).putInt(0).putInt(0)
            .putShort(ms.toShort()).putShort(1000).put(0).put(0).array()
        val one=chunks(image(Color.RED));val two=chunks(image(Color.BLUE))
        fun body(c:List<Pair<String,ByteArray>>)=c.filter { it.first=="IDAT" }.fold(ByteArray(0)) { a,b->a+b.second }
        data.write(image(Color.RED),0,8)
        chunk("IHDR",one.first { it.first=="IHDR" }.second)
        chunk("acTL",ByteBuffer.allocate(8).putInt(2).putInt(0).array())   // 0: for ever, so the app is what stops it
        chunk("fcTL",frame(0));chunk("IDAT",body(one))
        chunk("fcTL",frame(1));chunk("fdAT",ByteBuffer.allocate(4).putInt(2).array()+body(two))
        chunk("IEND",ByteArray(0))
        return out.toByteArray()
    }
    private fun kept(path:String)=File(art,path.encodeToByteArray().sha())
    private fun <T> withEmote(ms:Int,work:(Catalogs)->T):T {
        val moving=animation(ms)
        val files=listOf(kept("art/emotes/animations/wave-1.png") to moving,kept("art/emotes/stills/wave-1.png") to moving)
        try {
            files.forEach { (f,b)-> f.writeBytes(b) }
            return work(Catalogs(obj("catalogRevision" to "t","emotes" to JSONArray(listOf(obj("id" to "wave-1","n" to 1,"name" to "Big Wave",
                "tier" to "club","still" to "stills/wave-1.png","asset" to "animations/wave-1.png","revision" to "a",
                "sha256" to moving.sha(),"byteLength" to moving.size))))))
        } finally { files.forEach { it.first.delete() } }
    }
    private fun game():Game {
        lateinit var g:Game
        rule.runOnUiThread { g=ViewModelProvider.create(rule.activity)[GameModel::class.java].game }
        rule.waitUntil(20000) { g.loaded }
        return g
    }
    /** Shown once it is laid out: a slow emulator can be asked before. */
    private fun shown(text:String) {
        try { rule.waitUntil(10000) { rule.onNodeWithText(text).isDisplayed() } }
        catch(e:ComposeTimeoutException) {
            val roots=rule.onAllNodes(isRoot())
            throw AssertionError("\"$text\" is not shown on ${rule.activity.resources.configuration}:\n"+
                roots.fetchSemanticsNodes().indices.joinToString("\n") { roots[it].printToString() },e)
        }
    }
    private fun show(g:Game,lists:Catalogs,gifts:List<JSONObject>,still:Boolean) {
        rule.runOnUiThread {
            g.lists=lists
            rule.activity.setContent {
                // the app's own request for the catalog can end after this, with nothing in it
                LaunchedEffect(g.lists) { g.lists=lists }
                CompositionLocalProvider(LocalStill provides still) {
                    GiftCard(g,Gifts.view(gifts,true,{ it=="wave-1" },shop=true,locker=true)!!)
                }
            }
        }
    }

    @Test fun aGiftedEmotePlaysOnceUnderItsTitle():Unit = withEmote(1500) { lists->
        val g=game()
        show(g,lists,listOf(wave),still=false)
        shown("Thank you")
        rule.onAllNodesWithText(Gifts.NEW_EMOTE).assertCountEquals(0)
        rule.waitUntil(10000) { rule.onAllNodesWithTag("gift-playing").fetchSemanticsNodes().isNotEmpty() }
        rule.waitUntil(10000) { rule.onAllNodesWithTag("gift-playing").fetchSemanticsNodes().isEmpty() }
        shown("Big Wave")
    }

    @Test fun withAnimationsOffItStaysStillAndWithoutATitleItSaysANewEmote():Unit = withEmote(5000) { lists->
        val g=game()
        show(g,lists,listOf(JSONObject(wave.toString()).put("title","")),still=true)
        shown(Gifts.NEW_EMOTE)
        Thread.sleep(1500)
        rule.onAllNodesWithTag("gift-playing").assertCountEquals(0)
    }

    @Test fun aLongMessageStaysInItsRow():Unit = withEmote(5000) { lists->
        val g=game()
        val long="Thank you for playing this year and for every match you threw in the rain. ".repeat(6).trim()
        val word="W".repeat(180)
        show(g,lists,listOf(gift("a",1000,null,"Merry Christmas",long),gift("b",0,"wave-1","",word),chips),still=true)
        rule.waitUntil(10000) { rule.onNodeWithText("Open the shop",ignoreCase=true).isDisplayed() }
        val rows=listOf("Merry Christmas. Thank you for playing this year",word,"Merry Christmas. Thank you for playing.").map {
            rule.onNodeWithText(it,substring=true,useUnmergedTree=true).fetchSemanticsNode().boundsInRoot
        }
        val go=rule.onNodeWithText("Open the shop",ignoreCase=true).fetchSemanticsNode().boundsInRoot
        val density=rule.density.density
        for((i,r) in rows.withIndex()) {
            assertTrue("row $i is at most three lines: $r",r.height<=61*density)
            assertTrue("row $i ends inside the card: $r $go",r.right<=go.right)
            if(i>0)assertTrue("row $i is under the one before",r.top>=rows[i-1].bottom)
        }
        assertTrue("the buttons are under the list",go.top>=rows.last().bottom)
    }

    /** The debug build's api, one answer for each path. */
    private class Api:AutoCloseable {
        @Volatile var gifts=listOf<JSONObject>()
        @Volatile var down=false
        @Volatile var asked=0
        val seen=java.util.concurrent.CopyOnWriteArrayList<String>()
        private val socket=ServerSocket(8798,20,InetAddress.getByName("127.0.0.1"))
        init { thread(isDaemon=true) { while(!socket.isClosed) runCatching { socket.accept().use(::answer) } } }
        private fun answer(s:java.net.Socket) {
            val lines=s.getInputStream().bufferedReader()
            val path=lines.readLine().split(" ")[1]
            var length=0
            while(true) {
                val h=lines.readLine()
                if(h.isNullOrEmpty())break
                if(h.startsWith("content-length:",true))length=h.substringAfter(":").trim().toInt()
            }
            val sent=CharArray(length).also { var n=0;while(n<length) { val r=lines.read(it,n,length-n);if(r<0)break;n+=r } }.concatToString()
            var status="200 OK"
            val body=when {
                path.endsWith("/account/news") -> {
                    asked++
                    if(down) { status="500 Down";"{}" } else obj("news" to JSONArray(gifts),"balance" to 1240).toString()
                }
                path.endsWith("/account/news/seen") -> { seen+=JSONObject(sent).getJSONArray("ids").join(",");"{}" }
                else -> """{"account":{"id":"test-account","card":{"name":"Giddy Ginkgo"}}}"""
            }
            s.getOutputStream().write(("HTTP/1.1 $status\r\nContent-Type: application/json\r\n"+
                "Content-Length: ${body.length}\r\nConnection: close\r\n\r\n$body").encodeToByteArray())
        }
        override fun close()=socket.close()
    }

    @Test fun aFailedAskIsMadeAgainOnTheNextReturnAndAnEmoteWaitsUnseen():Unit = withEmote(5000) { lists->
        runBlocking(Dispatchers.Main) {
            val vault=Vault(app)
            val before=vault.read("account")
            val settings=kept("versions.json")
            val old=settings.takeIf { it.exists() }?.readBytes()
            val scope=CoroutineScope(Dispatchers.Main+SupervisorJob())
            val api=withContext(Dispatchers.IO) { Api() }
            var game:Game?=null
            suspend fun until(done:()->Boolean)=withTimeout(20000) { while(!done())delay(50) }
            try {
                api.down=true;api.gifts=listOf(chips,wave)
                vault.put("account","tw_session=test")
                settings.writeText("""{"schema":1,"social":{"accounts":true,"badges":true,"emotes":true,"chips":true}}""")
                val g=Game(app,scope).also { game=it }
                until { api.asked==1 }
                delay(500)
                assertNull(g.giftView())
                g.push(Page.SETTINGS)
                g.back()
                until { api.asked==2 }
                delay(500)
                assertNull("Back to the home asks too, and this one failed",g.giftView())
                api.down=false
                g.cameBack()
                until { g.giftView()!=null }
                assertEquals("asked again at once after a failure",3,api.asked)
                assertEquals("the emote waits for the catalog",listOf("test-chips"),g.giftView()!!.ids)
                g.giftChosen(g.giftView()!!,null)
                until { api.seen.size==1 }
                assertEquals(listOf("\"test-chips\""),api.seen.toList())
                assertNull(g.giftView())
                g.cameBack()
                g.push(Page.SETTINGS)
                g.back()
                delay(500)
                assertEquals("answered: not asked again within five minutes",3,api.asked)
                g.lists=lists
                assertEquals(listOf("test-emote"),g.giftView()!!.ids)
                assertEquals(Gifts.Kind.EMOTE,g.giftView()!!.kind)
            } finally {
                game?.close()
                scope.cancel()
                api.close()
                vault.put("account",before)
                app.getSharedPreferences("vault",0).edit().commit()
                if(old!=null)settings.writeBytes(old) else settings.delete()
            }
        }
    }
}
