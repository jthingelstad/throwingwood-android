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

private val entry = Regex("([0-9a-f]{64})(\\.pending|\\.deleted)?")

/**
 * The fallback, and the layout of builds before the secret store: one owner-only file per
 * key, named by the key's SHA-256. Where the folder cannot be made private, entries live
 * in memory for this run only.
 */
private class KeyFiles(private val dir: File, private val notice: (String) -> Unit) {
    private val memory = ConcurrentHashMap<String, String>()
    private val private by lazy {
        Files.createDirectories(dir.toPath())
        runCatching { ownerOnly(dir.toPath()) }.getOrDefault(false).also {
            if (!it) notice("this folder cannot be made private, so keys are kept in memory for this run only: $dir")
        }
    }
    /** Hashed names with entries of this kind: "" plain, ".pending" or ".deleted". */
    fun names(kind: String): List<String> = ((dir.listFiles()?.filter { it.isFile }?.map { it.name }).orEmpty() + memory.keys)
        .mapNotNull { entry.matchEntire(it) }.filter { it.groupValues[2] == kind }.map { it.groupValues[1] }.distinct()
    fun read(file: String): String? = memory[file] ?: File(dir, file).takeIf { it.isFile }?.readText()
    fun put(file: String, value: String?) {
        if (value == null) { memory.remove(file); Files.deleteIfExists(File(dir, file).toPath()) }
        else if (private) writeAtomic(File(dir, file), value.encodeToByteArray())
        else memory[file] = value
    }
    fun has(file: String) = memory.containsKey(file) || File(dir, file).isFile
}

/**
 * Member ids, pitch keys and account tokens. They live in the operating system's secret
 * store ([Keyring]) under the key's SHA-256. Without one they stay in owner-only files in
 * [dir]. Nothing a player holds is dropped or replaced because the store failed:
 * - "<name>": written with no store (earlier builds, or a store that failed its probe).
 *   The first run with a store moves it in, unless the store already holds that key:
 *   then the stored value is the original and the file a stand-in, and the file goes.
 * - "<name>.pending": a value the store refused. It is newer than the store's and wins.
 * - "<name>.deleted": a deletion the store refused. It hides the stored value until the
 *   store deletes it.
 * - A key the store cannot read is answered from memory for the rest of the run, and what
 *   is written to it then stays in memory, so the stored value is never overwritten.
 */
actual class Vault(
    private val dir: File,
    private val store: SecretStore? = Keyring.system(),
    private val notice: (String) -> Unit = Keyring::noticeOnce,
) : Credentials {
    private val files = KeyFiles(dir, notice)
    private val unread = ConcurrentHashMap.newKeySet<String>()
    private val runOnly = ConcurrentHashMap<String, String>()
    @Volatile private var marked = false

    init {
        if (store == null) {
            notice("no secret store is available (${Keyring.failure ?: "none given"}), " +
                "so keys are kept in a file readable only by you: $dir")
        } else {
            for (name in files.names(DELETED)) erase(store, name)
            for (name in files.names(PENDING)) files.read(name + PENDING)?.let { move(store, name, it, newer = true) }
            for (name in files.names("")) files.read(name)?.let { move(store, name, it, newer = false) }
        }
    }

    /** Remember that this folder's keys went to a store, so a later run without one hides deletions. */
    private fun usedStore() {
        if (marked) return
        if (!files.has(STORED)) files.put(STORED, "")
        marked = true
    }

    /** Into the store, then out of the file. A stand-in never replaces a stored original. */
    private fun move(store: SecretStore, name: String, value: String, newer: Boolean) {
        val file = if (newer) name + PENDING else name
        try {
            if (!newer && !files.has(name + DELETED) && store.read(name) != null) { files.put(file, null); return }
            store.write(name, value)
            usedStore()
            if (store.read(name) == value) { files.put(file, null); files.put(name + DELETED, null) }
            else notice("${store.description} did not keep a key, so it stays in its file in $dir")
        } catch (e: Exception) {
            notice("a key could not be moved into ${store.description} (${e.message}), so it stays in its file in $dir")
        }
    }

    private fun erase(store: SecretStore, name: String) {
        try { store.delete(name); files.put(name + DELETED, null) } catch (e: Exception) {
            files.put(name + DELETED, "")
            notice("${store.description} refused to delete a key (${e.message}); it is hidden and deleted later")
        }
    }

    override fun read(key: String): String? {
        val name = key.encodeToByteArray().sha()
        val store = store ?: return files.read(name + PENDING) ?: files.read(name)
        if (name in unread) return runOnly[name]
        files.read(name + PENDING)?.let { move(store, name, it, newer = true); return it }
        if (files.has(name + DELETED)) { erase(store, name); return files.read(name) }
        val held = try { store.read(name) } catch (first: Exception) {
            try { store.read(name) } catch (e: Exception) {
                unread.add(name)
                notice("${store.description} could not be read (${e.message}); until the next run the game " +
                    "uses keys of its own and leaves the stored ones alone")
                // A file from a run without the store still answers, for this run only.
                return files.read(name)?.also { runOnly[name] = it }
            }
        }
        files.read(name)?.let { move(store, name, it, newer = false); return held ?: it }
        return held
    }

    override fun put(key: String, value: String?) {
        val name = key.encodeToByteArray().sha()
        val store = store
        if (store == null) {
            files.put(name + PENDING, null)
            files.put(name, value)
            if (value == null && files.has(STORED)) files.put(name + DELETED, "")
            return
        }
        if (value == null) {
            runOnly.remove(name)
            files.put(name + PENDING, null)
            files.put(name, null)
            erase(store, name)
            return
        }
        if (name in unread) { runOnly[name] = value; return }
        try {
            store.write(name, value)
            usedStore()
            files.put(name + PENDING, null)
            files.put(name, null)
            files.put(name + DELETED, null)
        } catch (e: Exception) {
            notice("${store.description} refused a key (${e.message}), so it is kept in a file in $dir")
            files.put(name + PENDING, value)
        }
    }

    private companion object {
        const val PENDING = ".pending"
        const val DELETED = ".deleted"
        const val STORED = "stored"
    }
}

internal fun readAtomic(file: File) = file.readBytes()
internal fun deleteAtomic(file: File) { Files.deleteIfExists(file.toPath()) }
