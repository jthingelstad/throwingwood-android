package com.throwingwood.pitch

import java.io.File
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.*
import java.nio.file.attribute.PosixFilePermissions

/** Commit in the same directory. Never truncate the last playable checkpoint. */
internal fun writeAtomic(file: File, bytes: ByteArray) {
    val dir = file.parentFile.toPath()
    Files.createDirectories(dir)
    val temp = Files.createTempFile(dir, ".writing", ".tmp")
    try {
        if (Files.getFileStore(temp).supportsFileAttributeView("posix")) {
            Files.setPosixFilePermissions(temp, PosixFilePermissions.fromString("rw-------"))
        }
        FileChannel.open(temp, StandardOpenOption.WRITE).use {
            val data = ByteBuffer.wrap(bytes)
            while (data.hasRemaining()) it.write(data)
            it.force(true)
        }
        Files.move(temp, file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    } finally {
        Files.deleteIfExists(temp)
    }
}

/** Interim guest storage only. Plaintext, owner-only. Fail closed without POSIX permissions. */
actual class Vault(private val dir: File) : Credentials {
    private fun file(key: String): File {
        dir.mkdirs()
        require(Files.getFileStore(dir.toPath()).supportsFileAttributeView("posix"))
        return File(dir, key.encodeToByteArray().sha())
    }
    override fun read(key: String) = file(key).takeIf { it.isFile }?.readText()
    override fun put(key: String, value: String?) {
        if (value == null) Files.deleteIfExists(file(key).toPath())
        else writeAtomic(file(key), value.encodeToByteArray())
    }
}

internal fun readAtomic(file: File) = file.readBytes()
internal fun deleteAtomic(file: File) { Files.deleteIfExists(file.toPath()) }
