package com.throwingwood.pitch

import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.NativeLibrary
import com.sun.jna.NativeLong
import com.sun.jna.Pointer
import com.sun.jna.WString
import com.sun.jna.ptr.PointerByReference
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit

/**
 * One item per name in the operating system's secret store. Names are the Vault's hashed
 * keys. Every call either does what it says or throws.
 */
interface SecretStore {
    /** Where the items live, for a log line: "the macOS Keychain". */
    val description: String
    fun read(name: String): String?
    fun write(name: String, value: String)
    fun delete(name: String)
}

class KeyringException(message: String) : Exception(message)

/**
 * Opens the platform's secret store through JNA: the login Keychain on macOS, Credential
 * Manager on Windows and the Secret Service (libsecret over D-Bus) on Linux. A store is
 * used only after a write, read and delete of a probe item succeed within [timeoutMs].
 */
object Keyring {
    const val SERVICE = "Throwing Wood"
    /** `-Dthrowingwood.keyring=off` keeps keys in files (tests, and a player's own choice). */
    const val SWITCH = "throwingwood.keyring"

    /** Why [system] has no store, once it has looked. */
    @Volatile var failure: String? = null
        private set

    private val system: SecretStore? by lazy {
        if (System.getProperty(SWITCH) == "off") { failure = "$SWITCH is off"; return@lazy null }
        open(SERVICE).onFailure { failure = it.message ?: it.javaClass.simpleName }.getOrNull()
    }

    /** The app's store, probed once per run; null when there is none. */
    fun system(): SecretStore? = system

    fun open(service: String, timeoutMs: Long = 5000): Result<SecretStore> {
        val task = FutureTask {
            val host = System.getProperty("os.name").lowercase()
            val store = when {
                host.startsWith("mac") -> MacKeychain(service)
                host.startsWith("windows") -> WindowsCredentials(service)
                else -> SecretService(service)
            }
            store.write("probe", "ok")
            if (store.read("probe") != "ok") throw KeyringException("${store.description} did not return the probe")
            store.delete("probe")
            store
        }
        // A locked store can wait on an unlock prompt nobody sees: give up rather than hang.
        Thread(task, "keyring-probe").apply { isDaemon = true; start() }
        return runCatching { task.get(timeoutMs, TimeUnit.MILLISECONDS) }.recoverCatching {
            task.cancel(true)
            val cause = (it as? java.util.concurrent.ExecutionException)?.cause ?: it
            throw KeyringException(when (cause) {
                is java.util.concurrent.TimeoutException -> "the secret store did not answer in ${timeoutMs / 1000} s"
                is UnsatisfiedLinkError, is NoClassDefFoundError -> "no secret store library (${cause.message})"
                else -> cause.message ?: cause.javaClass.simpleName
            })
        }
    }

    private val told = ConcurrentHashMap.newKeySet<String>()
    /** Each distinct message once per run, on standard error. */
    fun noticeOnce(message: String) { if (told.add(message)) System.err.println("Throwing Wood: $message") }
}

private val utf8 = mapOf(Library.OPTION_STRING_ENCODING to "UTF-8")

/** Generic password items in the login Keychain, through the SecItem API. */
private class MacKeychain(private val service: String) : SecretStore {
    override val description = "the macOS Keychain"

    @Suppress("FunctionName")
    private interface CoreFoundation : Library {
        fun CFStringCreateWithCString(alloc: Pointer?, text: String, encoding: Int): Pointer?
        fun CFDataCreate(alloc: Pointer?, bytes: ByteArray, length: NativeLong): Pointer?
        fun CFDictionaryCreate(alloc: Pointer?, keys: Array<Pointer>, values: Array<Pointer>, count: NativeLong,
                               keyCallbacks: Pointer, valueCallbacks: Pointer): Pointer?
        fun CFDataGetLength(data: Pointer): NativeLong
        fun CFDataGetBytePtr(data: Pointer): Pointer
        fun CFRelease(ref: Pointer)
    }

    @Suppress("FunctionName")
    private interface Security : Library {
        fun SecItemAdd(attributes: Pointer, result: Pointer?): Int
        fun SecItemCopyMatching(query: Pointer, result: PointerByReference): Int
        fun SecItemUpdate(query: Pointer, attributes: Pointer): Int
        fun SecItemDelete(query: Pointer): Int
    }

    private val cf = Native.load("CoreFoundation", CoreFoundation::class.java, utf8)
    private val sec = Native.load("Security", Security::class.java, utf8)
    private val cfLib = NativeLibrary.getInstance("CoreFoundation")
    private val secLib = NativeLibrary.getInstance("Security")
    private fun constant(lib: NativeLibrary, name: String) = lib.getGlobalVariableAddress(name).getPointer(0)
    private val keyCallbacks = cfLib.getGlobalVariableAddress("kCFTypeDictionaryKeyCallBacks")
    private val valueCallbacks = cfLib.getGlobalVariableAddress("kCFTypeDictionaryValueCallBacks")
    private val yes = constant(cfLib, "kCFBooleanTrue")
    private val kClass = constant(secLib, "kSecClass")
    private val genericPassword = constant(secLib, "kSecClassGenericPassword")
    private val kService = constant(secLib, "kSecAttrService")
    private val kAccount = constant(secLib, "kSecAttrAccount")
    private val kLabel = constant(secLib, "kSecAttrLabel")
    private val kData = constant(secLib, "kSecValueData")
    private val kReturnData = constant(secLib, "kSecReturnData")
    private val kMatchLimit = constant(secLib, "kSecMatchLimit")
    private val matchOne = constant(secLib, "kSecMatchLimitOne")

    /** Created CoreFoundation objects, released when the call ends. */
    private inner class Owned {
        val refs = mutableListOf<Pointer>()
        fun keep(ref: Pointer?) = (ref ?: throw KeyringException("CoreFoundation is out of memory")).also { refs.add(it) }
        fun string(text: String) = keep(cf.CFStringCreateWithCString(null, text, 0x08000100))
        fun data(bytes: ByteArray) = keep(cf.CFDataCreate(null, bytes, NativeLong(bytes.size.toLong())))
        fun dict(vararg pairs: Pair<Pointer, Pointer>) = keep(cf.CFDictionaryCreate(null,
            Array(pairs.size) { pairs[it].first }, Array(pairs.size) { pairs[it].second },
            NativeLong(pairs.size.toLong()), keyCallbacks, valueCallbacks))
        fun item(name: String) = arrayOf(kClass to genericPassword, kService to string(service), kAccount to string(name))
    }

    private fun <T> owned(block: Owned.() -> T): T {
        val owned = Owned()
        try { return owned.block() } finally { owned.refs.forEach(cf::CFRelease) }
    }

    private fun fail(what: String, status: Int): Nothing = throw KeyringException("Keychain $what failed (OSStatus $status)")

    override fun read(name: String): String? = owned {
        val out = PointerByReference()
        when (val status = sec.SecItemCopyMatching(dict(*item(name), kReturnData to yes, kMatchLimit to matchOne), out)) {
            0 -> {
                val data = out.value ?: return@owned null
                try {
                    val size = cf.CFDataGetLength(data).toInt()
                    (if (size == 0) ByteArray(0) else cf.CFDataGetBytePtr(data).getByteArray(0, size)).decodeToString()
                }
                finally { cf.CFRelease(data) }
            }
            NOT_FOUND -> null
            else -> fail("read", status)
        }
    }

    override fun write(name: String, value: String) = owned {
        val data = data(value.encodeToByteArray())
        var status = sec.SecItemAdd(dict(*item(name), kData to data, kLabel to string(service)), null)
        if (status == DUPLICATE) status = sec.SecItemUpdate(dict(*item(name)), dict(kData to data))
        if (status != 0) fail("write", status)
    }

    override fun delete(name: String) = owned {
        val status = sec.SecItemDelete(dict(*item(name)))
        if (status != 0 && status != NOT_FOUND) fail("delete", status)
    }

    private companion object {
        const val NOT_FOUND = -25300
        const val DUPLICATE = -25299
    }
}

/** Generic credentials in Windows Credential Manager, named "<service>/<name>". */
private class WindowsCredentials(private val service: String) : SecretStore {
    override val description = "Windows Credential Manager"

    @Suppress("FunctionName")
    private interface Advapi32 : Library {
        fun CredWriteW(credential: Pointer, flags: Int): Boolean
        fun CredReadW(target: WString, type: Int, flags: Int, credential: PointerByReference): Boolean
        fun CredDeleteW(target: WString, type: Int, flags: Int): Boolean
        fun CredFree(buffer: Pointer)
    }

    private val api = Native.load("Advapi32", Advapi32::class.java)
    private fun target(name: String) = "$service/$name"
    private fun wide(text: String) = Memory((text.length + 1) * 2L).apply { setWideString(0, text) }
    private fun fail(what: String): Nothing = throw KeyringException("Credential Manager $what failed (error ${Native.getLastError()})")

    // CREDENTIALW on 64-bit Windows: Flags 0, Type 4, TargetName 8, Comment 16, LastWritten 24,
    // CredentialBlobSize 32, CredentialBlob 40, Persist 48, AttributeCount 52, Attributes 56,
    // TargetAlias 64, UserName 72; 80 bytes.
    override fun read(name: String): String? {
        val out = PointerByReference()
        if (!api.CredReadW(WString(target(name)), GENERIC, 0, out)) {
            if (Native.getLastError() == NOT_FOUND) return null
            fail("read")
        }
        val credential = out.value
        try {
            val size = credential.getInt(32)
            return (if (size == 0) ByteArray(0) else credential.getPointer(40).getByteArray(0, size)).decodeToString()
        } finally { api.CredFree(credential) }
    }

    override fun write(name: String, value: String) {
        val bytes = value.encodeToByteArray()
        if (bytes.size > MAX_BLOB) throw KeyringException("a value of ${bytes.size} bytes is too large for Credential Manager")
        val blob = Memory(maxOf(1, bytes.size).toLong()).apply { write(0, bytes, 0, bytes.size) }
        val targetName = wide(target(name))
        val user = wide(service)
        val credential = Memory(80).apply {
            clear()
            setInt(4, GENERIC)
            setPointer(8, targetName)
            setInt(32, bytes.size)
            setPointer(40, blob)
            setInt(48, PERSIST_LOCAL_MACHINE)
            setPointer(72, user)
        }
        try { if (!api.CredWriteW(credential, 0)) fail("write") } finally { blob.clear() }
    }

    override fun delete(name: String) {
        if (!api.CredDeleteW(WString(target(name)), GENERIC, 0) && Native.getLastError() != NOT_FOUND) fail("delete")
    }

    private companion object {
        const val GENERIC = 1
        const val PERSIST_LOCAL_MACHINE = 2
        const val NOT_FOUND = 1168
        const val MAX_BLOB = 5 * 512
    }
}

/** The Secret Service over D-Bus, through libsecret's simple password API. */
private class SecretService(service: String) : SecretStore {
    override val description = "the Secret Service"
    private val label = service

    @Suppress("FunctionName")
    private interface LibSecret : Library {
        fun secret_password_store_sync(schema: Pointer, collection: String?, label: String, password: String,
                                       cancellable: Pointer?, error: PointerByReference, vararg attributes: Any?): Int
        fun secret_password_lookup_sync(schema: Pointer, cancellable: Pointer?, error: PointerByReference, vararg attributes: Any?): Pointer?
        fun secret_password_clear_sync(schema: Pointer, cancellable: Pointer?, error: PointerByReference, vararg attributes: Any?): Int
        fun secret_password_free(password: Pointer)
    }

    @Suppress("FunctionName")
    private interface GLib : Library { fun g_error_free(error: Pointer) }

    private fun <T : Library> load(type: Class<T>, vararg names: String): T {
        var last: Throwable? = null
        for (name in names) try { return Native.load(name, type, utf8) } catch (e: UnsatisfiedLinkError) { last = e }
        throw last!!
    }

    private val secret = load(LibSecret::class.java, "libsecret-1.so.0", "secret-1")
    private val glib = load(GLib::class.java, "libglib-2.0.so.0", "glib-2.0")

    // SecretSchema on 64-bit Linux: name 0, flags 8, attributes[32] of {name, type} from 16
    // (16 bytes each), reserved 528, reserved1..7 from 536; 592 bytes. One string attribute.
    private val schemaName = Memory(64).apply { setString(0, "com.throwingwood.$service".replace(' ', '-'), "UTF-8") }
    private val keyName = Memory(8).apply { setString(0, "key", "UTF-8") }
    private val schema = Memory(592).apply { clear(); setPointer(0, schemaName); setPointer(16, keyName) }

    private fun <T> call(what: String, block: (PointerByReference) -> T): T {
        val error = PointerByReference()
        val result = block(error)
        error.value?.let {
            val message = it.getPointer(8)?.getString(0, "UTF-8")
            glib.g_error_free(it)
            throw KeyringException("Secret Service $what failed: $message")
        }
        return result
    }

    override fun read(name: String): String? =
        call("lookup") { secret.secret_password_lookup_sync(schema, null, it, "key", name, null) }?.let {
            try { it.getString(0, "UTF-8") } finally { secret.secret_password_free(it) }
        }

    override fun write(name: String, value: String) {
        val stored = call("store") { secret.secret_password_store_sync(schema, null, label, value, null, it, "key", name, null) }
        if (stored == 0) throw KeyringException("Secret Service store failed")
    }

    override fun delete(name: String) {
        call("clear") { secret.secret_password_clear_sync(schema, null, it, "key", name, null) }
    }
}
