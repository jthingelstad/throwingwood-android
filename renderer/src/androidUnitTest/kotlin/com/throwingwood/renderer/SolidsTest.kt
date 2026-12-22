package com.throwingwood.renderer

import com.throwingwood.engine.*
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** The pieces' order and light against the web's. pieces.json holds frames from seeded games, each
 *  with the pairs that overlap on the screen (`behind`: back, front; found by casting rays, not by
 *  either renderer), and every scene's light as the web's own modules give it. */
class SolidsTest {
    private val fixture = JSONObject(javaClass.getResource("/pieces.json")!!.readText())
    private val shapes = mapOf(
        "king" to """{"w":0.09,"h":0.3}""", "kubb" to """{"w":0.07,"h":0.15}""",
        "baton" to """{"r":0.022,"length":0.3}""", "stake" to """{"r":0.0095,"h":0.15}""",
    ).mapValues { Profile(JSONObject(it.value)) }

    private fun solids(frame: JSONObject): List<Solid> {
        val items = frame.getJSONArray("items")
        return List(items.length()) { items.getJSONObject(it).let { o -> Solid(o,shapes.getValue(o.str("kind"))) } }
    }
    private fun frames() = fixture.getJSONArray("frames").let { f -> List(f.length()) { f.getJSONObject(it) } }

    @Test fun everyOverlappingPairIsPaintedBackToFront() {
        var pairs = 0
        var wrongByCentre = 0
        frames().forEachIndexed { n,frame ->
            val all = solids(frame)
            val cam = Camera(frame.getJSONObject("camera"),400f,240f)
            val order = paintOrder(all,cam)
            assertEquals(all.toSet(),order.toSet())
            val behind = frame.getJSONArray("behind")
            for (k in 0 until behind.length()) {
                val pair: JSONArray = behind.getJSONArray(k)
                val back = all[pair.getInt(0)]; val front = all[pair.getInt(1)]
                pairs++
                if (cam.depth(back.center) < cam.depth(front.center)) wrongByCentre++
                assertTrue("frame $n: ${back.kind} ${pair.getInt(0)} goes behind ${front.kind} ${pair.getInt(1)}",
                    order.indexOf(back) < order.indexOf(front))
            }
        }
        assertEquals(112,pairs)
        assertEquals("the frames must hold pairs that centre depth gets wrong",18,wrongByCentre)
    }

    @Test fun everySceneIsLitAsOnTheWeb() {
        val lights = fixture.getJSONObject("lights")
        for (key in lights.keys()) {
            val web = lights.getJSONObject(key)
            val light = Light.of(key.substringBefore('/'),key.endsWith("/turned"))
            val l = web.getJSONArray("L")
            val toward = V(l.getDouble(0),l.getDouble(1),l.getDouble(2))
            assertEquals(key,1.0,light.toward.dot(toward),1e-5)
            val fallen = light.cast(V(0.0,0.0,1.0))
            assertEquals(key,web.getDouble("shadowX"),fallen.x,1e-5)
            assertEquals(key,web.getDouble("shadowY"),fallen.y,1e-5)
            // a face turned just past each threshold, both ways
            val side = toward.cross(V(0.0,0.0,1.0)).unit()
            fun face(lit: Double) = light.toward*lit + side*kotlin.math.sqrt(1-lit*lit)
            val away = web.getDouble("awayBelow"); val top = web.getDouble("topAbove")
            assertEquals(key,"shade",light.tone(face(away-.01),false))
            assertEquals(key,"endShade",light.tone(face(away-.01),true))
            assertEquals(key,"light",light.tone(face(away+.01),false))
            assertEquals(key,"light",light.tone(face(top-.01),false))
            assertEquals(key,"top",light.tone(face(top+.01),false))
            assertEquals(key,"end",light.tone(face(top+.01),true))
        }
    }

    @Test fun theHullKeepsOnlyTheEdge() {
        val grid = List(121) { V((it%11).toDouble(),(it/11).toDouble()) }
        assertEquals(setOf(0,10,110,120),hull(grid).toSet())
        assertEquals(4,hull(grid).size)
        val circle = List(60) { val a = it*Math.PI/30; V(Math.cos(a),Math.sin(a)) }
        assertEquals(60,hull(circle+List(20) { V(it*.03,.1) }).size)
    }
}
