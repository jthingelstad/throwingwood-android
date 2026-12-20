package com.throwingwood.pitch

import java.io.File
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.*
import java.nio.file.attribute.AclEntry
import java.nio.file.attribute.AclEntryPermission
import java.nio.file.attribute.AclEntryType
import java.nio.file.attribute.AclFileAttributeView
import java.nio.file.attribute.PosixFilePermissions
import java.util.concurrent.ConcurrentHashMap

/** Commit in the same directory. Never truncate the last playable checkpoint. */
internal fun writeAtomic(file: File, bytes: ByteArray) {
    val dir = file.parentFile.toPath()
    Files.createDirectories(dir)
    val temp = Files.createTempFile(dir, ".writing", ".tmp")
    try {
        runCatching { ownerOnly(temp) }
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

/** Owner read and write only: 0600 where POSIX, an owner-only ACL where not (Windows). */
internal fun ownerOnly(path: Path): Boolean {
    val store = Files.getFileStore(path)
    if (store.supportsFileAttributeView("posix")) {
        Files.setPosixFilePermissions(path, PosixFilePermissions.fromString(if (Files.isDirectory(path)) "rwx------" else "rw-------"))
        return true
    }
    val view = Files.getFileAttributeView(path, AclFileAttributeView::class.java) ?: return false
    view.acl = listOf(AclEntry.newBuilder().setType(AclEntryType.ALLOW).setPrincipal(view.owner)
        .setPermissions(AclEntryPermission.entries.toSet()).build())
    return true
}

private val hashed = Regex("[0-9a-f]{64}")

/**
 * The fallback, and the layout of builds before the secret store: one owner-only file per
 * key, named by the key's SHA-256. Where the folder cannot be made private, keys live in
 * memory for this run only.
 */
private class KeyFiles(private val dir: File, private val notice: (String) -> Unit) {
    private val memory = ConcurrentHashMap<String, String>()
    private val private by lazy {
        Files.createDirectories(dir.toPath())
        runCatching { ownerOnly(dir.toPath()) }.getOrDefault(false).also {
            if (!it) notice("this folder cannot be made private, so keys are kept in memory for this run only: $dir")
        }
    }
    fun names(): List<String> = dir.listFiles()?.filter { it.isFile && hashed.matches(it.name) }?.map { it.name }.orEmpty()
    fun read(name: String): String? = memory[name] ?: File(dir, name).takeIf { it.isFile }?.readText()
    fun put(name: String, value: String?) {
        if (value == null) { memory.remove(name); Files.deleteIfExists(File(dir, name).toPath()) }
        else if (private) writeAtomic(File(dir, name), value.encodeToByteArray())
        else memory[name] = value
    }
}

/**
 * Member ids, pitch keys and account tokens. They live in the operating system's secret
 * store ([Keyring]) under the key's SHA-256. Without one they stay in owner-only files in
 * [dir], and the first run that has a store moves those files into it. A failed store
 * write keeps the value in its file, so nothing a player holds is dropped.
 */
actual class Vault(
    private val dir: File,
    private val store: SecretStore? = Keyring.system(),
    private val notice: (String) -> Unit = Keyring::noticeOnce,
) : Credentials {
    private val files = KeyFiles(dir, notice)

    init {
        if (store == null) {
            notice("no secret store is available (${Keyring.failure ?: "none given"}), " +
                "so keys are kept in a file readable only by you: $dir")
        } else {
            for (name in files.names()) files.read(name)?.let { move(store, name, it) }
        }
    }

    /** Into the store, then out of the file; a value the store did not take stays put. */
    private fun move(store: SecretStore, name: String, value: String) {
        try {
            store.write(name, value)
            if (store.read(name) == value) files.put(name, null)
            else notice("${store.description} did not keep a key, so it stays in its file in $dir")
        } catch (e: Exception) {
            notice("a key could not be moved into ${store.description} (${e.message}), so it stays in its file in $dir")
        }
    }

    override fun read(key: String): String? {
        val name = key.encodeToByteArray().sha()
        val store = store ?: return files.read(name)
        val held = try { store.read(name) } catch (e: Exception) {
            notice("${store.description} could not be read (${e.message})")
            null
        }
        // A file entry is newer than the store's: it was written when the store refused it.
        val file = files.read(name) ?: return held
        move(store, name, file)
        return file
    }

    override fun put(key: String, value: String?) {
        val name = key.encodeToByteArray().sha()
        val store = store ?: return files.put(name, value)
        try {
            if (value == null) store.delete(name) else store.write(name, value)
        } catch (e: Exception) {
            notice("${store.description} refused a key (${e.message}), so it is kept in a file in $dir")
            if (value != null) return files.put(name, value)
        }
        files.put(name, null)
    }
}

internal fun readAtomic(file: File) = file.readBytes()
internal fun deleteAtomic(file: File) { Files.deleteIfExists(file.toPath()) }
