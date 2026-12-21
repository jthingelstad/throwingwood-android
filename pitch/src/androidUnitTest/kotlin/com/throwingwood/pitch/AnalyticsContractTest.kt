package com.throwingwood.pitch

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The counts against the web's `contract/words.json` `analytics` (vendored at `WEB` in
 * scripts/vendor.py): the only screen and action names a client may count, and every
 * client's platform label. Each name this app counts is the contract's; each contract name
 * it does not count is listed with why, so a new name fails until it is counted or listed.
 */
class AnalyticsContractTest {
    private val analytics=JSONObject(javaClass.getResource("/words.json")!!.readText()).getJSONObject("analytics")
    private fun list(key:String)=analytics.getJSONArray(key).let { a-> (0 until a.length()).map { a.getString(it) } }
    private val screens=list("screens")
    private val actions=list("actions")

    /** Contract names this app does not count, and why. */
    private val notCounted=mapOf(
        "the computer against itself, the web's alone" to setOf("/watch","watch_started"),
        "the Kid match: Android and the desktop have none" to setOf("match_started_kid","match_finished_kid"),
        "the web's refusal of a newer browser save; the apps keep their own files" to setOf("old_data_refused"),
    )

    @Test fun everyCountedNameIsTheContracts() {
        for (e in Counts.Event.entries) {
            val named=if (e.label.startsWith("/")) screens else actions
            assertTrue("${e.name} counts ${e.label}, not a contract name",e.label in named)
        }
    }

    @Test fun everyContractNameIsCountedOrListed() {
        val counted=Counts.Event.entries.map { it.label }.toSet()
        val listed=notCounted.values.flatten().toSet()
        val unknown=(screens+actions).filter { it !in counted && it !in listed }
        assertTrue("contract names this app neither counts nor lists: $unknown",unknown.isEmpty())
        val gone=listed.filter { it !in screens && it !in actions }
        assertTrue("listed names the contract no longer has: $gone",gone.isEmpty())
        assertTrue("a listed name is counted after all",listed.none { it in counted })
        assertEquals(list("kidActions").toSet(),notCounted.getValue("the Kid match: Android and the desktop have none"))
    }

    @Test fun eachPlatformLabelIsTheContractsExactly() {
        val platforms=list("platforms")
        assertTrue("Android" in platforms)
        // every OS and CPU the Steam builds ship for, as the JVM names them
        val steam=mapOf(
            ("Mac OS X" to "aarch64") to "Steam macOS arm64",
            ("Windows 11" to "amd64") to "Steam Windows x64",
            ("Windows 10" to "amd64") to "Steam Windows x64",
            ("Linux" to "amd64") to "Steam Linux x64",
        )
        for ((system,label) in steam) {
            assertEquals(system.toString(),label,steamPlatform(system.first,system.second))
            assertTrue(label in platforms)
        }
        assertEquals(platforms.filter { it.startsWith("Steam ") }.toSet(),steam.values.toSet())
    }
}
