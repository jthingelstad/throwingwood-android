package com.throwingwood.pitch

interface Credentials {
    fun read(key: String): String?
    fun put(key: String, value: String?)
}

expect class Vault : Credentials
