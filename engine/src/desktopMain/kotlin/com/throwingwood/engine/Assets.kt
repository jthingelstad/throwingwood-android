package com.throwingwood.engine

fun Engine() = Engine("desktop 3.2.0") {
    checkNotNull(Engine::class.java.getResourceAsStream("/Engine/$it")) { it }.use { stream -> stream.readBytes() }
}
