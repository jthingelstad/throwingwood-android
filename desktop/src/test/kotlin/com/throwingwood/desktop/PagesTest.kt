package com.throwingwood.desktop

import com.throwingwood.app.*
import com.throwingwood.engine.*
import com.throwingwood.input.*
import com.throwingwood.pitch.*
import java.io.File
import java.nio.file.Files
import javax.swing.SwingUtilities
import kotlin.test.*
import org.json.JSONArray

/** The bar's pages as the web has them: a mode's games, and the ways between the tabs. */
class PagesTest {
    private val en=Phrases("en")
    private fun game(test:(Game)->Unit)=SwingUtilities.invokeAndWait {
        val root=Files.createTempDirectory("pages").toFile()
        Checkpoints(root,"hand-taught").save(obj("handTaught" to true))
        try { Game(root).use(test) } finally {root.deleteRecursively()}
    }

    @Test fun aModesGamesSayWhoseTurnItIsAndWhatCanBeOpened() {
        fun row(n:Int,vararg more:Pair<String,Any>)=obj("variant" to "baseball","n" to n,"side" to "A","started" to n*1000L,
            "pitch" to obj("code" to "abcdefgh"),"vs" to JSONArray(listOf(obj("name" to "Kind Kapok"))),*more)
        val opened=mutableListOf<String>()
        val online=ModeOnline("me",listOf(row(1,"over" to true,"won" to true),row(2,"turn" to "A")),
            listOf(obj("variant" to "baseball","code" to "hgfedcba","made" to 9000L),obj("variant" to "baseball","code" to "abcdefgh","made" to 1L)))
        val rows=onlineRows(online,emptySet(),en,{code,_->opened+=code},{g,_->opened+="replay ${g.optInt("n")}"})
        assertEquals(listOf("Waiting for a friend","You vs Kind Kapok","You vs Kind Kapok"),rows.map {it.name})
        val (waiting,now,won)=rows
        assertTrue(waiting.open);assertFalse(waiting.yours)
        assertTrue(now.open);assertTrue(now.yours);assertEquals("Your turn",now.line)
        assertFalse(won.open);assertEquals("You won",won.line)
        rows.forEach {it.play!!()}
        assertEquals(listOf("hgfedcba","abcdefgh","replay 1"),opened)
    }

    @Test fun backClosesACardBeforeItLeavesThePage()=game {g->
        g.push(Page.SETTINGS)
        g.over=Over(Page.SETTINGS,"Throw",null) {}
        g.back()
        assertNull(g.over)
        assertEquals(Page.SETTINGS,g.page)
        g.back()
        assertEquals(Page.PLAY,g.page)
        // a card left open under another page is not the other page's
        g.over=Over(Page.SETTINGS,"Throw",null) {}
        g.push(Page.ABOUT);g.back()
        assertEquals(Page.PLAY,g.page)
    }

    @Test fun aTabLeavesNothingUnderIt()=game {g->
        g.push(Page.SETTINGS);g.push(Page.ABOUT)
        g.tab(Page.PLAY)
        assertEquals(Page.PLAY,g.page)
        g.push(Page.SETTINGS)
        // the shoulders turn tabs on a tab's own page only
        g.press(Press(Control.RB,Source.XBOX,1.0))
        assertEquals(Page.SETTINGS,g.page)
        g.back()
        assertEquals(Page.PLAY,g.page)
    }

    @Test fun theThrowLevelIsKept()=game {g->
        g.chooseThrow("hard")
        assertEquals("hard",g.backyard.level)
        val before=g.name
        for(i in 1..20)if(g.name==before)g.shuffleName()
        assertNotEquals(before,g.name)
    }
}
