package com.throwingwood.engine

import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class GoldenTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private fun text(file: String) = instrumentation.context.assets.open(file).bufferedReader().use { it.readText() }
    private fun engine() = Engine(instrumentation.targetContext.assets)

    @Test fun mathProbe() = engine().use { engine ->
        val probes = JSONObject(text("math-probe.json")).items("probes")
        val args = JSONArray()
        probes.forEach { p ->
            val row = JSONArray().put(p.getString("fn"))
            val a = p.getJSONArray("args")
            repeat(a.length()) { row.put(a.getString(it)) }
            args.put(row)
        }
        val answer = JSONArray(engine.trusted(text("probe.lua") + "\nreturn mathProbe([==[$args]==])"))
        probes.forEachIndexed { i, p -> assertEquals(p.toString(), p.getString("bits"), answer.getString(i)) }
    }

    @Test fun corpus() = engine().use { engine ->
        val fixture = JSONObject(text("hashes.json"))
        assertEquals(fixture.getString("version"), engine.version)
        engine.trusted(text("drive.lua") + "\nreturn 'ready'")
        var actions = 0
        val matches = fixture.items("matches")
        assertEquals(32, matches.size)
        matches.forEachIndexed { i, match ->
            val play = JSONObject(engine.trusted(
                "return tw.web.json.encode(tw.golden.play(tw.golden.matches()[${i+1}]))"))
            val name = match.getString("name")
            for (field in listOf("name", "start", "turns")) assertEquals(name, match.get(field), play.get(field))
            if (match.optJSONObject("winner") != null) {
                for (key in listOf("winner","thrown","hits","turns"))
                    assertEquals(name, match.child("winner").get(key), play.child("winner").get(key))
            } else assertEquals(name, match.get("winner"), play.get("winner"))
            val actual = play.items("actions")
            assertEquals(name, match.items("actions").size, actual.size)
            match.items("actions").forEachIndexed { j, action ->
                for (field in listOf("hash", "type")) assertEquals("$name $j", action.get(field), actual[j].get(field))
                actions++
            }
        }
        assertEquals(1150, actions)
    }
}
