package com.throwingwood.engine

import org.junit.Assert.assertEquals

/** The newest engine's golden corpus. */
class GoldenTest : GoldenSuite() {
    override fun text(file: String) = checkNotNull(javaClass.getResource("/$file")) { file }.readText()
    override fun catalog() = EngineCatalog()
    override fun minors(catalog: EngineCatalog) = listOf(catalog.newest)
    override fun shard() = shard(System.getProperty("golden.shard"))
}

/** An older engine's against its own, each in a class so that its fork plays beside the others'. */
abstract class OlderGolden(private val minor: String) : GoldenSuite() {
    override fun text(file: String) = checkNotNull(javaClass.getResource("/$file")) { file }.readText()
    override fun catalog() = EngineCatalog()
    override fun minors(catalog: EngineCatalog): List<String> {
        // an engine the build takes up needs a class here, or its goldens would not play
        assertEquals(listOf("3.3", "3.2"), catalog.carries.drop(1))
        return listOf(minor)
    }
    override fun shard() = shard(System.getProperty("golden.shard"))
}
class Golden33Test : OlderGolden("3.3")
class Golden32Test : OlderGolden("3.2")
