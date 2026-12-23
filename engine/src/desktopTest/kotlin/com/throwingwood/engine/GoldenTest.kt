package com.throwingwood.engine

/** The newest engine's golden corpus. */
class GoldenTest : GoldenSuite() {
    override fun text(file: String) = checkNotNull(javaClass.getResource("/$file")) { file }.readText()
    override fun catalog() = EngineCatalog()
    override fun minors(catalog: EngineCatalog) = listOf(catalog.newest)
    override fun shard() = shard(System.getProperty("golden.shard"))
}

/** Each older engine's against its own (3.2's beside 3.3), in a fork beside the newest's. */
class OlderGoldenTest : GoldenSuite() {
    override fun text(file: String) = checkNotNull(javaClass.getResource("/$file")) { file }.readText()
    override fun catalog() = EngineCatalog()
    override fun minors(catalog: EngineCatalog) = catalog.carries.drop(1)
    override fun shard() = shard(System.getProperty("golden.shard"))
}
