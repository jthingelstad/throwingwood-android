package com.throwingwood.engine

class GoldenTest : GoldenSuite() {
    override fun text(file: String) = checkNotNull(javaClass.getResource("/$file")).readText()
    override fun engine() = Engine()
}
