package com.throwingwood.engine

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The golden tests, for every engine the build carries: each against its own corpus
 *  (the newest's beside the probe, an older one's in `older/<mm>/`, so a case-insensitive disk never folds it into the
 *  library's own `Engines/`; scripts/vendor.py). */
abstract class GoldenSuite {
    companion object {
        /** The matches in each carried engine's golden corpus, by major.minor. */
        val CORPUS = mapOf("4.1" to 35, "3.3" to 35, "3.2" to 32)
        /** "k/n" plays every n-th match from the k-th (CI's shards side by side); none, all. */
        fun shard(text: String?): Pair<Int, Int> {
            if (text.isNullOrEmpty()) return 0 to 1
            val (k, n) = text.split("/").map { it.toInt() }
            require(n >= 1 && k in 0 until n) { "golden shard $text" }
            return k to n
        }
    }
    /** This run's share of each corpus: k/n plays the matches whose index is k mod n. */
    open fun shard(): Pair<Int, Int> = 0 to 1
    abstract fun text(file: String): String
    abstract fun catalog(): EngineCatalog
    /** The engines this suite plays: every carried one, or a share of them (the JVM runs
     *  the newest's and the older ones' in two forks side by side, for CI's five minutes). */
    open fun minors(catalog: EngineCatalog) = catalog.carries

    private fun eachEngine(test: (Engine, String) -> Unit) = catalog().use { catalog ->
        val release=listOf(Supported.NEWEST) + Supported.older
        assertEquals(if(catalog.newest==Supported.DEVELOPMENT)listOf(Supported.DEVELOPMENT)+release else release,catalog.carries)
        for (mm in minors(catalog)) test(catalog.engine(mm), when(mm) {
            Supported.DEVELOPMENT -> "development/"
            Supported.NEWEST -> ""
            else -> "older/$mm/"
        })
    }

    @Test fun mathProbe() = eachEngine { engine, _ ->
        if (shard().first != 0) return@eachEngine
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

    @Test fun corpus() = eachEngine { engine, folder ->
        val fixture = JSONObject(text(folder + "hashes.json"))
        // recorded by this engine's minor: a patch keeps its release's corpus (3.1.1 plays 3.1.0's)
        assertEquals(EngineCatalog.majorMinor(fixture.getString("version")), engine.minor)
        engine.trusted(text(folder + "drive.lua") + "\nreturn 'ready'")
        var actions = 0
        val matches = fixture.items("matches")
        // each corpus's size, by the engine that recorded it (3.3 added two Kubb Stacking matches)
        assertEquals(engine.minor, CORPUS[engine.minor], matches.size)
        val (k, n) = shard()
        var played = 0
        matches.forEachIndexed { i, match ->
            if (i % n != k) return@forEachIndexed
            played++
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
        // every action of this share compared (the whole corpus: 1,251 in 3.3's, 1,150 in 3.2's)
        assertEquals((matches.indices.count { it % n == k }), played)
        assertEquals(matches.filterIndexed { i, _ -> i % n == k }.sumOf { it.items("actions").size }, actions)
        assertTrue(actions > 0)
        if (n == 1) assertTrue(actions > 1000)
    }
}
