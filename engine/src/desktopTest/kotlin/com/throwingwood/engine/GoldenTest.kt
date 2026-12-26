package com.throwingwood.engine

/** The newest engine's golden corpus. */
class GoldenTest : GoldenSuite() {
    override fun text(file: String) = checkNotNull(javaClass.getResource("/$file")) { file }.readText()
    override fun catalog() = EngineCatalog()
    override fun minors(catalog: EngineCatalog) = listOf(catalog.newest)
    override fun shard() = shard(System.getProperty("golden.shard"))
}
