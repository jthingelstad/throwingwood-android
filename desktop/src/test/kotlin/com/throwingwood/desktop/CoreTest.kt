package com.throwingwood.desktop

import com.throwingwood.app.*
import com.throwingwood.engine.*
import com.throwingwood.pitch.*
import com.throwingwood.renderer.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.json.JSONArray
import org.json.JSONObject
import okhttp3.mockwebserver.*
import java.io.File
import java.net.InetAddress
import java.nio.file.Files
import java.util.UUID
import kotlin.test.*

/** The shared game core (ui/src/shared GameCore.kt) on its own: what Android and the desktop both run. */
@OptIn(ExperimentalCoroutinesApi::class)
class CoreTest {
    private class Core(scope:CoroutineScope,dir:File,site:String="http://127.0.0.1:9",queue:File=dir):GameCore(EngineCatalog(),scope) {
        override fun drawWith(e:Engine) {}
        override var page=Page.BOARD
        override var signed=true
        override var accountId="first"
        override val name="Player 1"
        override var card=obj("name" to "Brave Birch")
        override val me get()=obj("id" to accountId,"card" to card)
        override fun push(next:Page) { page=next }
        var shown=mutableListOf<Page>()
        override fun showPage(p:Page) { shown+=p; page=p }
        override fun startAgain(r:Pitch) {}
        var floor=ReleaseSettings.Online.OPEN
        override fun online()=floor
        override val counts=Counts(false,"0.0.0","Steam test")
        override val reports=ErrorReporter(false,"http://127.0.0.1:9/api/report","0.0.0",null,FileTally(File(dir,"tally")))
        override val store:CatalogStore?=null
        override val api=Transport(Endpoints(site,site.replace("http","ws"),site,true),object:Credentials {
            override fun read(key:String):String?=null
            override fun put(key:String,value:String?) {}
        },"0.0.0",client="desktop")
        override val checkpoints=Checkpoints(dir)
        public override val results=ResultQueue(queue,"result-")
        override val client="desktop"
        val failures=mutableListOf<Exception?>()
        override fun requestEnded(failure:Exception?) { failures+=failure }
        init { session.save=::saveSolo }
        fun retry()=retryResults()
        fun settings(vararg on:String) { versions=obj("schema" to 1,"social" to obj(*on.map { it to true }.toTypedArray())) }
    }
    private fun catalog(vararg ids:String)=Catalogs(obj("catalogRevision" to "r","emotes" to JSONArray(ids.mapIndexed { i,id->
        obj("id" to id,"defaultAvailable" to (i<8),"name" to id) })),obj("catalogRevision" to "r"))
    private fun core(test:suspend TestScope.(Core)->Unit)=runTest {
        val dir=Files.createTempDirectory("core").toFile()
        val core=Core(this,dir)
        try { test(core) } finally { core.engines.close();dir.deleteRecursively() }
    }
    private val wave=obj("id" to "wave-1","name" to "Beginner","side" to "B","delay" to 400)

    @Test fun aBotEmoteShowsAfterItsDelayAndThenGoes()=core { g->
        g.settings("emotes")
        g.lists=catalog("wave-1")
        g.botEmote(wave)
        assertNull(g.bubble)
        advanceTimeBy(401)
        assertEquals(Bubble("wave-1","opponent","","Beginner"),g.bubble)
        advanceTimeBy(GameCore.BUBBLE_MS+1)
        assertNull(g.bubble)
    }

    @Test fun aBotEmoteNeedsTheSwitchTheCatalogAndTheBoard()=core { g->
        g.lists=catalog("wave-1")
        g.botEmote(wave)
        advanceUntilIdle()
        assertNull(g.bubble,"the emotes switch is off")
        g.settings("emotes")
        g.lists=Catalogs(obj(),obj())
        g.botEmote(wave)
        advanceUntilIdle()
        assertNull(g.bubble,"not in the catalog")
        // in the sound index alone, not the catalog the picker shows: Android's check, now both
        g.lists=Catalogs(obj(),obj("emotes" to obj("wave-1" to obj())))
        g.botEmote(wave)
        advanceUntilIdle()
        assertNull(g.bubble,"not a known emote")
        g.lists=catalog("wave-1")
        g.page=Page.MENU
        g.botEmote(wave)
        advanceUntilIdle()
        assertNull(g.bubble,"off the board")
    }

    @Test fun aNewMatchDropsTheLastMatchsBotEmote()=core { g->
        g.settings("emotes")
        g.lists=catalog("wave-1")
        g.botEmote(wave)
        g.session.open(Session.Mode.BACKYARD,Backyard(togo=false).options("Player 1",3))
        advanceUntilIdle()
        assertNull(g.bubble)
    }

    @Test fun aFavoriteSendsBeforeTheInventoryLoads()=core { g->
        // Android's rule, now both: owned or a favorite (the free eight until the player picks)
        g.lists=catalog("wave-1","wave-2")
        g.sendEmote("wave-1")
        assertEquals(Bubble("wave-1","you"),g.bubble)
        g.bubble=null
        g.emotes=obj("owned" to JSONArray(),"fav" to JSONArray(listOf("wave-2")))
        g.sendEmote("wave-1")
        assertNull(g.bubble,"neither owned nor a favorite")
        g.sendEmote("wave-2")
        assertEquals("wave-2",g.bubble?.id)
        g.signed=false
        g.bubble=null
        g.sendEmote("wave-2")
        assertNull(g.bubble,"signed out")
    }

    @Test fun anUnknownEmoteWithNoSiteShowsNothing()=core { g->
        g.showEmote("wave-9")
        advanceUntilIdle()
        assertNull(g.bubble)
    }

    @Test fun preferencesKeepEveryKeyAndTheirDefaults() {
        val empty=Preferences.of(obj())
        assertEquals(Preferences(),empty)
        assertEquals(listOf("beginner"),empty.backyard.b)
        assertTrue(empty.sound && empty.haptics && empty.backyard.togo)
        val chosen=Preferences(Backyard("beach","hard","2-4-6","hand","on",false,listOf("club"),listOf("pro"),
            stacking=true),"Ada",sound=false,reduced=true,throws=4,haptics=false,left=true,lag=.1,
            pitchOptions=mapOf("wind" to "light","togo" to "off"))
        assertEquals(chosen,Preferences.of(chosen.json()))
        assertEquals(.25,Preferences.of(obj("lag" to 3)).lag)
        assertEquals(0.0,Preferences.of(obj("lag" to -1)).lag)
    }

    @Test fun theQueueKeepsTheNewestForTwoWeeks() {
        val dir=Files.createTempDirectory("queue").toFile()
        try {
            var now=10*ResultQueue.AGE
            val queue=ResultQueue(dir,"result-") { now }
            val ids=List(ResultQueue.KEEP+2) { UUID.randomUUID().toString() }
            ids.forEachIndexed { i,id-> queue.add(id,obj("n" to i)); File(dir,"result-$id").setLastModified(now-ResultQueue.AGE+1000L*i) }
            File(dir,"result-not-a-uuid").writeText("{}")
            File(dir,"backyard").writeText("{}")
            assertFailsWith<IllegalArgumentException> { queue.add("../x",obj()) }
            assertEquals(ids.takeLast(ResultQueue.KEEP).reversed(),queue.recent())
            assertFalse(File(dir,"result-"+ids[0]).exists())
            assertTrue(File(dir,"backyard").exists() && File(dir,"result-not-a-uuid").exists())
            assertEquals(9,queue.read(ids[9])?.optInt("n"))
            now+=2001
            assertEquals(ids.takeLast(ResultQueue.KEEP-1).reversed(),queue.recent(),"too old")
        } finally { dir.deleteRecursively() }
    }

    @Test fun aResultFinishedSignedOutGoesToTheFirstAccount() {
        val dir=Files.createTempDirectory("results").toFile()
        val sent=mutableListOf<JSONObject>()
        val server=MockWebServer().apply {
            dispatcher=object:Dispatcher() {
                override fun dispatch(request:RecordedRequest)=when(request.path) {
                    "/api/game" -> { sent+=JSONObject(request.body.readUtf8())
                        MockResponse().setBody(obj("reward" to obj("amount" to 4),"tag" to "ABCD2345").toString()) }
                    else -> MockResponse().setResponseCode(401).setBody("{}")
                }
            }
            start(InetAddress.getByName("127.0.0.1"),0)
        }
        try {
            runBlocking {
                val g=Core(this,dir,"http://127.0.0.1:${server.port}")
                try {
                    g.signed=false;g.accountId=""
                    g.session.open(Session.Mode.BACKYARD,Backyard(togo=false).options("Player 1",12))
                    assertTrue(g.saveExists)
                    g.session.act(obj("type" to "resign","side" to "A"))
                    assertFalse(g.saveExists)
                    val uuid=g.session.track.str("uuid")
                    assertEquals("",g.results.read(uuid)?.str("owner"))
                    g.signed=true;g.accountId="first"
                    g.retry()
                    withTimeout(8000) { while(g.prize.optInt("amount")!=4)delay(10) }
                    assertEquals("first",sent.single().str("forAccount"))
                    assertEquals("desktop",sent.single().child("g").str("client"))
                    assertNull(g.results.read(uuid))
                    // a match already submitted is never queued twice
                    g.session.track.put("done",true)
                    g.session.save(g.session.track)
                    assertTrue(g.results.recent().isEmpty())
                    // the rewards ask fails: the platform hears of it
                    g.settings("badges")
                    g.loadRewards()
                    withTimeout(8000) { while(g.failures.none { it is Refusal })delay(10) }
                    assertEquals(401,(g.failures.first { it is Refusal } as Refusal).status)
                } finally { coroutineContext.cancelChildren();g.engines.close() }
            }
        } finally { server.shutdown();dir.deleteRecursively() }
    }

    @Test fun aResultThatCannotBeQueuedKeepsItsMatch() {
        val dir=Files.createTempDirectory("results").toFile()
        val queue=File(dir,"queue").apply { writeText("not a folder") }
        try {
            runBlocking {
                val g=Core(this,dir,queue=queue)
                try {
                    g.signed=false;g.accountId=""
                    g.session.open(Session.Mode.BACKYARD,Backyard(togo=false).options("Player 1",12))
                    runCatching { g.session.act(obj("type" to "resign","side" to "A")) }
                    // the write failed: the match stays saved, not marked sent
                    assertTrue(g.saveExists)
                    assertFalse(g.session.track.optBoolean("submitted"))
                    // once the disk takes it, the same match is queued
                    queue.delete();queue.mkdirs()
                    g.session.save(g.session.track)
                    assertFalse(g.saveExists)
                    assertEquals(listOf(g.session.track.str("uuid")),g.results.recent())
                } finally { coroutineContext.cancelChildren();g.engines.close() }
            }
        } finally { dir.deleteRecursively() }
    }

    @Test fun theFloorAndTheSwitchKeepABuildOffline()=core { g->
        g.join("abcdefgh")
        assertEquals("Online play is temporarily unavailable.",g.error)
        assertNull(g.pitch)
        g.settings("pitches")
        g.floor=ReleaseSettings.Online.UPDATE
        g.error=""
        g.join("abcdefgh")
        assertEquals("Update to play online.",g.error)
        g.floor=ReleaseSettings.Online.OFF
        assertEquals(GameCore.UNAVAILABLE,g.onlineRefusal())
        assertNull(g.pitch)
        assertTrue(g.shown.isEmpty())
        g.floor=ReleaseSettings.Online.OPEN
        assertNull(g.onlineRefusal())
        assertFailsWith<IllegalArgumentException> { g.join("../bad") }
        assertFalse(g.throwLocked)
    }

    @Test fun theDailyCapSurvivesARestart() {
        val dir=Files.createTempDirectory("tally").toFile()
        try {
            val file=File(dir,"error-tally")
            assertNull(FileTally(file).day())
            FileTally(file).set("2026-12-21",3)
            assertEquals("2026-12-21",FileTally(file).day())
            assertEquals(3,FileTally(file).count())
            file.writeText("not json")
            assertNull(FileTally(file).day())
        } finally { dir.deleteRecursively() }
    }

    @Test fun aLoopbackDesktopIsNeverProductionAndPlaysWithoutTheFloor() {
        val dir=Files.createTempDirectory("loopback").toFile()
        try {
            runBlocking(Dispatchers.Main) {
                Game(dir).use { g-> assertFalse(g.production); assertEquals(GameCore.UNAVAILABLE,g.onlineRefusal()) }
                Game(dir,Endpoints("http://127.0.0.1:9","ws://127.0.0.1:9","http://127.0.0.1:9",true)).use { g->
                    assertFalse(g.production)
                    assertNull(g.onlineRefusal())
                }
            }
        } finally { dir.deleteRecursively() }
    }

    @Test fun eachPageCountsItsScreen()=core { g->
        g.page=Page.PLAY
        assertEquals(Counts.Event.HOME,g.screen())
        g.page=Page.SETTINGS
        assertEquals(Counts.Event.SETTINGS,g.screen())
        g.page=Page.BOARD
        g.session.open(Session.Mode.PRACTICE,Backyard(togo=false).options("Player 1",12))
        assertEquals(Counts.Event.PRACTICE,g.screen())
        g.page=Page.END
        assertNull(g.screen())
    }
}
