package com.throwingwood.engine

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.nio.file.Files

/** The engines a build carries (docs/ENGINES.md), with a second engine made at test time. */
class EngineCatalogTest {
    private fun <T> withTwo(test: (EngineCatalog) -> T): T {
        val dir = Files.createTempDirectory("engines").toFile()
        try { return twoEngines(dir).use(test) } finally { dir.deleteRecursively() }
    }

    @Test fun theBuildCarriesTheNewestAndWhatOlderNames() = EngineCatalog().use { bundled ->
        assertEquals(listOf(Supported.NEWEST) + Supported.older, bundled.carries)
        assertEquals(bundled.carries.size, bundled.versions.size)
        assertEquals(Supported.NEWEST, bundled.newest)
        assertEquals(bundled.versions[0], bundled.engine().version)
    }

    @Test fun anOlderEngineIsCarriedBesideTheNewestAndMadeOnlyWhenAsked() = withTwo { catalog ->
        val (newest, old) = catalog.carries
        assertTrue(EngineCatalog.compare(old, newest) < 0)
        assertEquals(newest, catalog.newest)
        assertTrue(catalog.has(catalog.versions[1]) && catalog.has(newest) && !catalog.has("0.9") && !catalog.has(null))
        // reading the catalog runs no Lua: each engine is made the first time it is asked for
        assertNull(catalog.loaded(newest)); assertNull(catalog.loaded(old))
        val top = catalog.engine()
        assertNull(catalog.loaded(old))
        val older = catalog.engine(old)
        assertSame(older, catalog.engine(catalog.versions[1]))
        assertSame(top, catalog.engineFor(null))
        assertEquals(old, older.minor)
        assertEquals(catalog.versions.take(2), listOf(top.version, older.version))
        for((i,minor) in catalog.carries.withIndex()) {
            if(i>1)assertNull(catalog.loaded(minor))
            assertEquals(catalog.versions[i],catalog.engine(minor).version)
        }
        assertNotEquals(top.version, older.version)
        try { catalog.engine("0.9"); fail("0.9 is not carried") } catch (e: NotCarried) { assertEquals("0.9", e.minor) }
    }

    @Test fun eachEngineIsItsOwnLuaState() = withTwo { catalog ->
        val (a, b) = catalog.carries.map { catalog.engine(it) }
        assertNotSame(a, b)
        assertEquals("set", a.trusted("shared_by_mistake = 'newest' return 'set'"))
        assertEquals("nil", b.trusted("return tostring(shared_by_mistake)"))
        assertEquals("newest", a.trusted("return shared_by_mistake"))
        // each names its own version, from its own modules
        assertEquals(a.version, a.call("engineVersion").getString("version"))
        assertEquals(b.version, b.call("engineVersion").getString("version"))
        // a match made on one is unknown to the other
        a.call("new", JSONObject("""{"mode":"match","seed":1001,"first":"A","teams":{"A":{"name":"Mighty Maple","players":[{"name":"Mighty Maple"}]},"B":{"name":"Lucky Larch","players":[{"name":"Lucky Larch"}]}}}"""))
        assertEquals("throw", a.call("need").getString("kind"))
        try { b.call("need"); fail("the other engine has no session") } catch (e: EngineException) { assertTrue(e.reason, "no session" in e.reason) }
    }

    @Test fun anOlderFolderIsCarriedOnlyUnderItsOwnMinorBelowTheNewest() {
        val dir = Files.createTempDirectory("engines").toFile()
        try {
            val bundled = EngineCatalog()
            val newestFiles = engineResources("Engine")
            val copy = EngineCatalog.relabel(newestFiles, java.io.File(dir, "old"), "3.1.9")
            assertEquals(listOf(Supported.NEWEST), EngineCatalog("t", newestFiles, mapOf("0.1" to copy)).carries)
            val (major, minor) = bundled.newest.split(".").map { it.toInt() }
            val newer = EngineCatalog.relabel(newestFiles, java.io.File(dir, "new"), "$major.${minor + 1}.0")
            assertEquals(listOf(Supported.NEWEST), EngineCatalog("t", newestFiles, mapOf("$major.${minor + 1}" to newer)).carries)
            assertEquals(listOf(Supported.NEWEST), EngineCatalog("t", newestFiles, mapOf(Supported.NEWEST to newestFiles)).carries)
            assertFalse(EngineCatalog("t", newestFiles, mapOf("3.1" to copy)).carries.isEmpty())
        } finally { dir.deleteRecursively() }
    }

    @Test fun aClosedCatalogClosesEveryEngineItMade() {
        val dir = Files.createTempDirectory("engines").toFile()
        try {
            val catalog = twoEngines(dir)
            val engines = catalog.carries.map { catalog.engine(it) }
            catalog.close()
            for (e in engines) try { e.raw("hash"); fail("still open") } catch (_: IllegalStateException) {}
            try { catalog.engine(); fail("made after close") } catch (_: IllegalStateException) {}
        } finally { dir.deleteRecursively() }
    }

    @Test fun majorMinorAndCompareReadVersionsAsTheEngineDoes() {
        assertEquals("3.2", EngineCatalog.majorMinor("3.2.0"))
        assertEquals("3.2", EngineCatalog.majorMinor("3.2+engines"))
        assertEquals("3.10", EngineCatalog.majorMinor("3.10.1-dev"))
        assertNull(EngineCatalog.majorMinor("three"))
        assertTrue(EngineCatalog.compare("3.9", "3.10") < 0)
        assertTrue(EngineCatalog.compare("4.0", "3.10") > 0)
    }
}
