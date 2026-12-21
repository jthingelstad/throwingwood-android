package com.throwingwood.desktop

import com.throwingwood.app.*
import com.throwingwood.engine.*
import com.throwingwood.pitch.*
import com.throwingwood.renderer.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.json.JSONArray
import kotlin.test.*

/** The shared game core (ui/src/shared GameCore.kt) on its own: what Android and the desktop both run. */
@OptIn(ExperimentalCoroutinesApi::class)
class CoreTest {
    private class Core(scope:CoroutineScope):GameCore(EngineCatalog(),scope) {
        override fun drawWith(e:Engine) {}
        override var page=Page.BOARD
        override var signed=true
        override val pitch:Pitch?=null
        override val store:CatalogStore?=null
        fun settings(vararg on:String) { versions=obj("schema" to 1,"social" to obj(*on.map { it to true }.toTypedArray())) }
    }
    private fun catalog(vararg ids:String)=Catalogs(obj("catalogRevision" to "r","emotes" to JSONArray(ids.mapIndexed { i,id->
        obj("id" to id,"defaultAvailable" to (i<8),"name" to id) })),obj("catalogRevision" to "r"))
    private fun core(test:suspend TestScope.(Core)->Unit)=runTest {
        val core=Core(this)
        try { test(core) } finally { core.engines.close() }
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
            stacking=true),"Ada",sound=false,reduced=true,throws=4,haptics=false,left=true,lag=.1)
        assertEquals(chosen,Preferences.of(chosen.json()))
        assertEquals(.25,Preferences.of(obj("lag" to 3)).lag)
        assertEquals(0.0,Preferences.of(obj("lag" to -1)).lag)
    }
}
