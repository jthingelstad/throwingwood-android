package com.throwingwood.desktop

import com.throwingwood.engine.*
import com.throwingwood.pitch.*
import org.json.JSONArray
import org.json.JSONObject
import kotlin.test.*

/** SEND FEEDBACK's message, as the web's tests/net/reports.test.mjs and paint.test.mjs hold it. */
class GameReportTest {
    private fun snap(turn:Int,fill:Int=0)=obj("opts" to obj("teams" to obj("A" to obj("players" to JSONArray(listOf(obj("name" to "Oak","key" to "memberkey-one")))))),
        "turn" to turn,"fill" to "x".repeat(fill)).toString()
    private val throwing=obj("type" to "throw","seq" to 4)
    private val rest=listOf(obj("id" to "king","kind" to "king","x" to 0,"y" to 4,"z" to .15,"qw" to 1))
    private val now=listOf(obj("id" to "a1","kind" to "kubb","team" to "A","x" to 1.23456,"y" to 0,"toppled" to true))
    private fun report(fill:Int=0,seq:Int=4)=GameReport.of(obj("mode" to "pitch","client" to "android"),
        obj("kind" to "match","start" to snap(1,fill),"actions" to JSONArray(listOf(throwing)),"now" to snap(3,fill)),snap(2),
        obj("seq" to seq,"result" to obj("hits" to 1),"items" to JSONArray(rest)),now,listOf("memberkey-two"))

    @Test fun aThrowGoesWithTheGameAndNoMemberId() {
        val r=report().throwLooked("It went left","",null).child("r")
        assertEquals("throw",r.str("kind"))
        assertEquals("It went left",r.str("happened"))
        assertFalse(r.has("text"))
        assertEquals(1,r.child("lastThrow").child("result").optInt("hits"))
        assertEquals(2,JSONObject(r.child("snapshots").str("before")).optInt("turn"))
        assertEquals(1.2346,r.items("pieces")[0].num("x"))
        assertFalse("memberkey" in r.toString())
        assertTrue("member2" in r.child("snapshots").str("now"))
    }
    @Test fun paintGoesWithThePiecesItsPictureShowed() {
        val paint=Paint.message(.2,listOf(listOf(Paint.At(0.0,4.0),Paint.At(.004,4.001),Paint.At(99.0,-99.0)),emptyList()))
        assertEquals("""[[[0,4],[6,-4]]]""",paint!!.getJSONArray("strokes").toString().replace(".0",""))
        val r=report().anything("  Nice game  ",paint).child("r")
        assertEquals("Nice game",r.str("text"))
        assertFalse(r.has("happened"))
        assertEquals("king",r.items("pieces")[0].str("id"))
        // the next throw's rest is not this one's picture
        assertEquals("a1",report(seq=5).picture[0].str("id"))
        assertNull(Paint.message(.2,emptyList()))
    }
    @Test fun aLongGameIsCutToFitAndSaysSo() {
        val r=report(40_000).throwLooked("Left","",null).child("r")
        assertEquals(listOf("history"),r.getJSONArray("dropped").toList())
        assertTrue(r.child("snapshots").isNull("start"))
        assertFalse(r.child("snapshots").isNull("before"))
        assertTrue(obj("r" to r).toString().length<=GameReport.BYTES)
    }
    @Test fun paintIsLimited() {
        val long=List(40) {i->List(50) {Paint.At(it/10.0-2,i/10.0)}}
        val strokes=Paint.message(9.0,long)!!.also {assertEquals(1.0,it.num("brush"))}.getJSONArray("strokes")
        assertEquals(Paint.POINTS,(0 until strokes.length()).sumOf {strokes.getJSONArray(it).length()})
    }
    @Test fun aKubbIsSeenFromAbove() {
        val up=Paint.footprint(obj("kind" to "kubb","x" to 1,"y" to 2))
        assertFalse(up.lying)
        assertEquals(.07,up.outline.maxOf {it.x}-up.outline.minOf {it.x},1e-9)
        val h=Math.sqrt(.5)
        val down=Paint.footprint(obj("kind" to "kubb","x" to 1,"y" to 2,"qw" to h,"qx" to h))
        assertTrue(down.lying)
        assertEquals(.15,down.outline.maxOf {it.y}-down.outline.minOf {it.y},1e-9)
    }
}
