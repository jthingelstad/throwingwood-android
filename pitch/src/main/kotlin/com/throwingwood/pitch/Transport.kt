package com.throwingwood.pitch

import com.throwingwood.engine.*
import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import android.util.Base64
import kotlinx.coroutines.*
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import java.security.MessageDigest
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

fun ByteArray.sha() = MessageDigest.getInstance("SHA-256").digest(this).joinToString("") { "%02x".format(it) }

interface Credentials {
    fun read(key: String): String?
    fun put(key: String, value: String?)
}

class Vault(context: Context): Credentials {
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

data class Endpoints(val api: String, val socket: String, val site: String, val local: Boolean) {
    init {
        if (local) {
            require(listOf(api,site,socket).all { Regex("^(http|ws)://127[.]0[.]0[.]1:[0-9]+$").matches(it) })
        } else {
            require(api=="https://throwingwood.com" && site==api && socket=="wss://pitch.throwingwood.workers.dev")
        }
    }
    companion object {
        val debug = Endpoints("http://127.0.0.1:8798","ws://127.0.0.1:8797","http://127.0.0.1:4322",true)
        val production = Endpoints("https://throwingwood.com","wss://pitch.throwingwood.workers.dev","https://throwingwood.com",false)
    }
}

class Refusal(val status: Int,val payload: JSONObject): Exception(payload.str("error","Request failed ($status)"))
class Transport(val endpoints: Endpoints, val vault: Credentials, val version: String, private val beta: Boolean=false) {
    private val http = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .connectTimeout(6,TimeUnit.SECONDS).readTimeout(12,TimeUnit.SECONDS)
        .connectionPool(ConnectionPool(5,4,TimeUnit.SECONDS)).retryOnConnectionFailure(false).build()
    private val ws = http.newBuilder().pingInterval(20,TimeUnit.SECONDS).build()
    private val monitor = Any()
    @Volatile private var session = vault.read("account")
    val signedIn get() = session!=null
    private fun request(url: String) = Request.Builder().url(url).header("User-Agent","ThrowingWood/$version (android)")
    suspend fun send(path: String, method: String="GET", body: JSONObject?=null): JSONObject =
        withContext(Dispatchers.IO) {
            val cookie = session
            val req = request(endpoints.api+"/api/"+path)
            if (cookie!=null) req.header("Cookie",cookie).header("x-throwing-wood-tz",TimeZone.getDefault().id)
            if (beta && !endpoints.local) req.header("x-throwing-wood-channel","play-beta")
            val data = if (method=="GET") null else (body ?: obj()).toString().toRequestBody("application/json".toMediaType())
            (if(path=="share") http.newBuilder().readTimeout(45,TimeUnit.SECONDS).build() else http).newCall(req.method(method,data).build()).execute().use { res ->
                val text = res.body?.string().orEmpty()
                val result=if (text.isBlank()) obj() else runCatching { JSONObject(text) }.getOrElse {
                    if (res.isSuccessful) throw Refusal(502,obj())
                    obj()
                }
                synchronized(monitor) {
                    if (cookie!=session) throw CancellationException("Session changed")
                    val name = if (endpoints.local) "tw_session" else "__Host-tw_session"
                    val new = Cookie.parseAll(res.request.url,res.headers).firstOrNull { it.name==name }
                    if ((path=="account/verify" && res.isSuccessful && new!=null) ||
                        res.code==401 && result.str("error")=="signed-out" ||
                        res.isSuccessful && (path=="account/signout" || path=="account" && method=="DELETE")) {
                        session=if (path=="account/verify" && res.isSuccessful) "$name=${new!!.value}" else null
                        vault.put("account",session)
                    }
                }
                if (!res.isSuccessful) throw Refusal(res.code,result)
                result
            }
        }
    fun open(code: String, listener: WebSocketListener): WebSocket {
        require(validCode(code))
        return ws.newWebSocket(request(endpoints.socket+"/ws?pitch="+code).build(),listener)
    }
    companion object {
        fun validCode(code:String)=Regex("^[2-9a-hjkmnp-z]{8,24}$").matches(code)
    }
    /** Only served artwork and configuration. No cookies, redirects or arbitrary origins. */
    suspend fun file(dir: File, path: String, digest: String="", expected: Long=0): File = withContext(Dispatchers.IO) {
        require(path.matches(Regex("[A-Za-z0-9_./-]{1,250}")) && ".." !in path && !path.startsWith('/'))
        val name=path.encodeToByteArray().sha()
        val file=File(dir,name)
        val tag=File(dir,"$name.etag")
        val json=path.endsWith(".json")
        if (!json && file.exists() && (digest.isBlank() || file.readBytes().sha()==digest)) return@withContext file
        val req=request(endpoints.site+"/"+path)
        if (file.exists() && tag.exists()) req.header("If-None-Match",tag.readText())
        http.newCall(req.build()).execute().use { response ->
            if (response.code==304 && file.exists()) return@withContext file
            check(response.isSuccessful)
            val source=response.body!!.source()
            check(!source.request(8L*1024*1024+1))
            val bytes=source.readByteArray()
            if (expected>0) require(expected==bytes.size.toLong())
            if (digest.isNotEmpty()) require(digest==bytes.sha())
            if (json) JSONObject(bytes.decodeToString())
            synchronized(monitor) {
                val atomic=AtomicFile(file)
                val stream=atomic.startWrite()
                try { stream.write(bytes); atomic.finishWrite(stream) } catch (e: Exception) {
                    atomic.failWrite(stream); throw e
                }
                tag.delete()
                response.header("ETag")?.let { tag.writeText(it) }
            }
            file
        }
    }
}
