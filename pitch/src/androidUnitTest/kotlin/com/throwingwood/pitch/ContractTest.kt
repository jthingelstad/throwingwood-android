package com.throwingwood.pitch

import com.throwingwood.engine.*
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The web's contract (contract/platforms.json and the files it names, installed by
 * scripts/vendor.py sync at the web commit it pins): the same cases the web and the Apple
 * apps test against.
 */
class ContractTest {
    private fun json(name:String)=JSONObject(javaClass.getResource(name)!!.readText())
    private val platforms=json("/platforms.json")
    private val social=json("/references/social-contract.json")

    @Test fun socialSwitchesReadAsTheWebsCases() {
        val cases=platforms.getJSONArray("switches").objects().toList()
        val keys=cases.flatMap { c-> c.optJSONObject("file")?.optJSONObject("social")?.keys()?.asSequence()?.toList().orEmpty() }.toSet()
        assert(cases.size>=5 && keys.size>=10)
        for((i,c) in cases.withIndex()) {
            val file=c.optJSONObject("file") ?: JSONObject()
            val enabled=c.getJSONObject("enabled")
            for(key in keys) assertEquals("case $i, $key",enabled.optBoolean(key),ReleaseSettings.social(file,key))
        }
    }

    @Test fun errorTextIsScrubbedAsTheWebs() {
        val cases=social.getJSONArray("redact")
        assert(cases.length()>0)
        for(i in 0 until cases.length()) {
            val (message,expected)=cases.getJSONArray(i).let { it.getString(0) to it.getString(1) }
            assertEquals(message,expected,ErrorScrub.message(message))
        }
    }

    @Test fun theDirectoryPagesAsTheWebs() {
        val pages=social.getJSONArray("pages")
        val rows=(0 until pages.length()).fold(emptyList<JSONObject>()) { rows,i-> PitchList.append(rows,pages.getJSONArray(i).objects().toList()) }
        assertEquals(social.getJSONArray("actions").let { a-> (0 until a.length()).map(a::getString) },rows.map { PitchList.action(it).lowercase() })
    }

    @Test fun aFullIdleHouseOpensAsOnTheWeb() {
        fun row(vararg pairs:Pair<String,Any?>)=JSONObject().apply { pairs.forEach { (k,v)-> put(k,v ?: JSONObject.NULL) } }
        assertEquals("JOIN",PitchList.action(row("house" to true,"free" to null)))
        assertEquals("JOIN",PitchList.action(row("house" to true,"free" to 1)))
        assertEquals("WATCH",PitchList.action(row("house" to true,"free" to 0,"state" to "playing")))
        assertEquals(PitchList.OPEN,PitchList.action(row("house" to true,"free" to 0,"state" to "idle")))
        assertEquals("the web's rowAction word","open",PitchList.OPEN.lowercase())
    }
}
