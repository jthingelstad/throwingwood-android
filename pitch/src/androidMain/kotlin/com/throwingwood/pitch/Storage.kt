package com.throwingwood.pitch

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import android.util.Base64
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec


internal fun writeAtomic(file: File, bytes: ByteArray) {
    val atomic = AtomicFile(file)
    val stream = atomic.startWrite()
    try { stream.write(bytes); atomic.finishWrite(stream) }
    catch (e: Exception) { atomic.failWrite(stream); throw e }
}

actual class Vault(context: Context): Credentials {
    private val prefs = context.getSharedPreferences("vault", Context.MODE_PRIVATE)
    private val secret: SecretKey by lazy {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey("pitch", null) as? SecretKey) ?: KeyGenerator.getInstance("AES", "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder("pitch", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes("GCM").setEncryptionPaddings("NoPadding").build())
            generateKey()
        }
    }
    private fun cipher() = Cipher.getInstance("AES/GCM/NoPadding")
    override fun read(key: String): String? = runCatching {
        val bytes = Base64.decode(prefs.getString(key,null) ?: return null,Base64.NO_WRAP)
        val c = cipher()
        c.init(Cipher.DECRYPT_MODE,secret,GCMParameterSpec(128,bytes,0,12))
        c.updateAAD(key.encodeToByteArray())
        c.doFinal(bytes,12,bytes.size-12).decodeToString()
    }.getOrNull()
    override fun put(key: String,value: String?) {
        if (value==null) { prefs.edit().remove(key).apply(); return }
        val c = cipher()
        c.init(Cipher.ENCRYPT_MODE,secret)
        c.updateAAD(key.encodeToByteArray())
        val bytes = c.iv+c.doFinal(value.encodeToByteArray())
        prefs.edit().putString(key,Base64.encodeToString(bytes,Base64.NO_WRAP)).apply()
    }
}

internal fun readAtomic(file: File) = AtomicFile(file).readFully()
internal fun deleteAtomic(file: File) = AtomicFile(file).delete()
