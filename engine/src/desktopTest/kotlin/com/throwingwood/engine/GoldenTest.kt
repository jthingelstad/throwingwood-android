package com.throwingwood.engine

/** The newest engine's golden corpus. */
class GoldenTest : GoldenSuite() {
    override fun text(file: String) = checkNotNull(javaClass.getResource("/$file")) { file }.readText()
    override fun catalog() = EngineCatalog()
    override fun minors(catalog: EngineCatalog) = listOf(catalog.newest)
}

/** Each older engine's against its own, in a fork beside the newest's (none while OLDER is empty). */
class OlderGoldenTest : GoldenSuite() {
    override fun text(file: String) = checkNotNull(javaClass.getResource("/$file")) { file }.readText()
    override fun catalog() = EngineCatalog()
    override fun minors(catalog: EngineCatalog) = catalog.carries.drop(1)
}
