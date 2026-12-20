package com.throwingwood.desktop

import com.throwingwood.pitch.*
import org.junit.Assume.assumeTrue
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import java.util.UUID
import kotlin.test.*

/**
 * Where the desktop keeps member ids, pitch keys and account tokens: the OS secret store,
 * or owner-only files when there is none. Moving from files to a store loses nothing.
 */
class VaultTest {
    private class FakeStore(var refuse: Boolean = false, var unreadable: Boolean = false) : SecretStore {
        val items = mutableMapOf<String, String>()
        override val description = "the fake store"
        override fun read(name: String) = if (unreadable) throw KeyringException("locked") else items[name]
        override fun write(name: String, value: String) { if (refuse) throw KeyringException("refused"); items[name] = value }
        override fun delete(name: String) { if (refuse) throw KeyringException("refused"); items.remove(name) }
    }

    private fun folder(block: (File) -> Unit) {
        val dir = Files.createTempDirectory("vault").toFile()
        try { block(File(dir, "guests")) } finally { dir.deleteRecursively() }
    }
    /** Key files of every kind: "<hash>", "<hash>.pending" and "<hash>.deleted". */
    private fun File.entries() = listFiles()?.filter { Regex("[0-9a-f]{64}.*").matches(it.name) }.orEmpty()

    @Test fun withoutAStoreKeysStayInOwnerOnlyFilesAndTheLogSaysSoOnce() = folder { dir ->
        val said = mutableListOf<String>()
        val vault = Vault(dir, null) { said += it }
        vault.put("pitch.abcdefgh.player", "member-1")
        vault.put("account", "tw_session=one")
        assertEquals("member-1", vault.read("pitch.abcdefgh.player"))
        assertEquals("member-1", Vault(dir, null) {}.read("pitch.abcdefgh.player"))
        assertEquals(1, said.size)
        assertTrue("kept in a file" in said.single(), said.single())
        assertEquals(2, dir.entries().size)
        if (Files.getFileStore(dir.toPath()).supportsFileAttributeView("posix")) {
            for (file in dir.entries())
                assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(file.toPath())))
            assertEquals("rwx------", PosixFilePermissions.toString(Files.getPosixFilePermissions(dir.toPath())))
        }
        vault.put("account", null)
        assertNull(vault.read("account"))
        assertEquals(1, dir.entries().size)
    }

    @Test fun theFirstRunWithAStoreMovesEveryFileIntoItAndDeletesTheFiles() = folder { dir ->
        val old = Vault(dir, null) {}
        old.put("pitch.abcdefgh.player", "member-1")
        old.put("pitch.abcdefgh.player.key", "key-1")
        old.put("account", "tw_session=one")
        val store = FakeStore()
        val said = mutableListOf<String>()
        val vault = Vault(dir, store) { said += it }
        assertEquals(3, store.items.size)
        assertEquals(emptyList(), dir.entries())
        assertEquals("member-1", vault.read("pitch.abcdefgh.player"))
        assertEquals("key-1", vault.read("pitch.abcdefgh.player.key"))
        assertEquals("tw_session=one", vault.read("account"))
        assertEquals(emptyList(), said)
        vault.put("account", null)
        assertEquals(2, store.items.size)
        // Nothing is written to the folder while the store works.
        vault.put("claim", "{}")
        assertEquals(emptyList(), dir.entries())
    }

    @Test fun aStoreThatRefusesLeavesTheFilesAndLosesNothing() = folder { dir ->
        Vault(dir, null) {}.put("pitch.abcdefgh.player", "member-1")
        val store = FakeStore(refuse = true)
        val said = mutableListOf<String>()
        val vault = Vault(dir, store) { said += it }
        assertEquals(1, dir.entries().size)
        assertEquals("member-1", vault.read("pitch.abcdefgh.player"))
        vault.put("pitch.abcdefgh.player.key", "key-1")
        assertEquals("key-1", vault.read("pitch.abcdefgh.player.key"))
        assertEquals(2, dir.entries().size)
        assertTrue(said.isNotEmpty())
        // The next run with a working store takes both.
        store.refuse = false
        val later = Vault(dir, store) {}
        assertEquals(emptyList(), dir.entries())
        assertEquals("member-1", later.read("pitch.abcdefgh.player"))
        assertEquals("key-1", later.read("pitch.abcdefgh.player.key"))
    }

    @Test fun aFileWrittenWhileTheStoreRefusedWinsOverTheStoresOlderValue() = folder { dir ->
        val store = FakeStore()
        Vault(dir, store) {}.put("pitch.abcdefgh.player.key", "key-1")
        store.refuse = true
        Vault(dir, store) {}.put("pitch.abcdefgh.player.key", "key-2")
        store.refuse = false
        val vault = Vault(dir, store) {}
        assertEquals("key-2", vault.read("pitch.abcdefgh.player.key"))
        assertEquals(emptyList(), dir.entries())
    }

    @Test fun anUnreadableStoreFallsBackToTheFileWithoutThrowing() = folder { dir ->
        Vault(dir, null) {}.put("account", "tw_session=one")
        val store = FakeStore(refuse = true, unreadable = true)
        val vault = Vault(dir, store) {}
        assertEquals("tw_session=one", vault.read("account"))
        assertNull(vault.read("missing"))
    }

    @Test fun aStoreThatCannotBeReadNeverHasItsMemberIdReplaced() = folder { dir ->
        val store = FakeStore()
        Vault(dir, store) {}.put("pitch.abcdefgh.player", "member-1")
        store.unreadable = true
        val vault = Vault(dir, store) {}
        assertNull(vault.read("pitch.abcdefgh.player"))
        // What a pitch does with no member id: make one for this run.
        vault.put("pitch.abcdefgh.player", "member-2")
        assertEquals("member-2", vault.read("pitch.abcdefgh.player"))
        assertEquals(emptyList(), dir.entries())
        store.unreadable = false
        assertEquals("member-1", Vault(dir, store) {}.read("pitch.abcdefgh.player"))
    }

    @Test fun aRefusedDeletionHidesTheOldValueUntilTheStoreDeletesIt() = folder { dir ->
        val store = FakeStore()
        Vault(dir, store) {}.put("account", "tw_session=one")
        store.refuse = true
        val vault = Vault(dir, store) {}
        vault.put("account", null)
        assertNull(vault.read("account"))
        assertNull(Vault(dir, store) {}.read("account"))
        assertEquals(1, store.items.size)
        store.refuse = false
        Vault(dir, store) {}
        assertEquals(0, store.items.size)
        assertEquals(emptyList(), dir.entries())
        // Signing in again after a hidden deletion is kept.
        store.refuse = true
        Vault(dir, store) {}.put("account", "tw_session=one")
        Vault(dir, store) {}.put("account", null)
        store.refuse = false
        val again = Vault(dir, store) {}
        again.put("account", "tw_session=two")
        assertEquals("tw_session=two", Vault(dir, store) {}.read("account"))
    }

    @Test fun aRunWhoseStoreFailedItsProbeNeverReplacesTheStoredIdentity() = folder { dir ->
        val store = FakeStore()
        Vault(dir, store) {}.apply { put("pitch.abcdefgh.player", "member-1"); put("account", "tw_session=one") }
        // The next run finds no store (a locked Keychain, a probe that timed out).
        val outage = Vault(dir, null) {}
        assertNull(outage.read("pitch.abcdefgh.player"))
        outage.put("pitch.abcdefgh.player", "member-2")
        outage.put("account", null)
        assertEquals("member-2", outage.read("pitch.abcdefgh.player"))
        // With the store back, the original id stands and the sign-out holds.
        val back = Vault(dir, store) {}
        assertEquals("member-1", back.read("pitch.abcdefgh.player"))
        assertNull(back.read("account"))
        assertEquals(1, store.items.size)
        assertEquals(emptyList(), dir.entries())
    }

    @Test fun theSwitchTurnsTheSystemStoreOff() {
        assertEquals("off", System.getProperty(Keyring.SWITCH))
        assertNull(Keyring.system())
        assertNotNull(Keyring.failure)
    }

    /**
     * The real store, under a test service only, and every item removed afterwards. macOS
     * CI has an unlocked login Keychain; Linux CI has no Secret Service on D-Bus, so the
     * test is skipped there with the store's own reason.
     */
    @Test fun theOperatingSystemsStoreKeepsWhatItIsGiven() {
        val opened = Keyring.open("Throwing Wood Test")
        val mac = System.getProperty("os.name").lowercase().startsWith("mac")
        if (mac && System.getenv("CI") != null) assertTrue(opened.isSuccess, "${opened.exceptionOrNull()?.message}")
        assumeTrue("No secret store here: ${opened.exceptionOrNull()?.message}", opened.isSuccess)
        val store = opened.getOrThrow()
        val name = "test-" + UUID.randomUUID()
        try {
            assertNull(store.read(name))
            store.write(name, "first ✓")
            assertEquals("first ✓", store.read(name))
            store.write(name, "second")
            assertEquals("second", store.read(name))
            store.delete(name)
            assertNull(store.read(name))
            store.delete(name)
        } finally {
            runCatching { store.delete(name) }
            runCatching { store.delete("probe") }
        }
    }
}
