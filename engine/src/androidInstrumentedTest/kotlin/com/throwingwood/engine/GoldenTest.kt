package com.throwingwood.engine

import androidx.test.platform.app.InstrumentationRegistry

class GoldenTest : GoldenSuite() {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    override fun text(file: String) = instrumentation.context.assets.open(file).bufferedReader().use { it.readText() }
    override fun catalog() = developmentCatalog("test") { root ->
        { path -> instrumentation.targetContext.assets.open("$root/$path").use { it.readBytes() } }
    }
    override fun shard() = shard(InstrumentationRegistry.getArguments().getString("goldenShard"))
}
