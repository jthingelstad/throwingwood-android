package com.throwingwood.pitch

import com.throwingwood.engine.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.*
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.TimeZone
import java.util.UUID
import java.util.concurrent.TimeUnit

fun ByteArray.sha() = MessageDigest.getInstance("SHA-256").digest(this).joinToString("") { "%02x".format(it) }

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
class Transport(val endpoints: Endpoints, val vault: Credentials, val version: String, private val beta: Boolean=false, val client:String="android") {
    private val http = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .connectTimeout(6,TimeUnit.SECONDS).readTimeout(12,TimeUnit.SECONDS)
        .connectionPool(ConnectionPool(5,4,TimeUnit.SECONDS)).retryOnConnectionFailure(false).build()
    private val ws = http.newBuilder().pingInterval(Tunes.PING_MS,TimeUnit.MILLISECONDS).build()
    private val monitor = Any()
    @Volatile private var closed = false
    @Volatile private var session = vault.read("account")
    val signedIn get() = session!=null
    @Volatile private var kept = vault.read("owner").orEmpty()
    /** The signed-in account's id, kept with its session so a launch with no signal still knows
     *  whose games are on this device. It names an owner and grants nothing. "" signed out. */
    val owner get() = if(session!=null) kept else ""
    /** A session whose account nobody has heard yet: a build before 4.0 kept no owner, and the
     *  first launch after it may have no signal. Its games are kept under a name of their own,
     *  never a guest's, until this same session's account answers ([games], [claimed]). */
    @Volatile var unheard=vault.read("unheard").orEmpty()
        private set
    /** Whose games a new one here joins: the account's, "" for a guest. */
    val games:String get()=synchronized(monitor) {
        if(session==null)return ""
        if(kept.isEmpty() && unheard.isEmpty())unheard="unheard-"+UUID.randomUUID().also { vault.put("unheard","unheard-$it") }
        kept.ifEmpty { unheard }
    }
    /** The games kept under [unheard] are the owner's now; or the session ended, and they are nobody's. */
    fun claimed() { synchronized(monitor) { if(unheard.isNotEmpty()) { unheard="";vault.put("unheard",null) } } }
    private fun keepOwner(id:String) {
        if(id==kept)return
        kept=id
        vault.put("owner",id.ifEmpty { null })
        if(vault.read("player")!=null)vault.put("player",null)
    }
    /** Who that is, by name and face (never the email), so a launch with no signal still shows them.
     *  The account's own answer replaces it, and it goes when the session does. */
    var player:JSONObject?
        get() {
            val kept=vault.read("player")?.let {runCatching {JSONObject(it)}.getOrNull()}
            return kept?.takeIf {signedIn && it.str("id").isNotEmpty() && it.str("id")==owner}
        }
        set(account) {
            val card=account?.child("card")
            vault.put("player",account?.let {obj("id" to it.str("id"),"card" to if(card!!.has("name"))obj("name" to card.str("name"),"king" to card.str("king")) else obj()).toString()})
        }
    /** Retire an entire desktop user. Never let a late login repopulate their vault. */
    fun retire() {
        synchronized(monitor) { closed=true; session=null }
        http.dispatcher.cancelAll()
    }
    private fun request(url: String) = Request.Builder().url(url).header("User-Agent","ThrowingWood/$version ($client)")
    suspend fun send(path: String, method: String="GET", body: JSONObject?=null,
                     expectedSteamTag: String?=null): JSONObject =
        withContext(Dispatchers.IO) {
            val pair = client=="desktop" && path.startsWith("account/steam/pair/")
            val cookie = synchronized(monitor) {
                if (closed || (pair && session!=null)) throw CancellationException("Session changed")
                session
            }
            val req = request(endpoints.api+"/api/"+path).header("x-throwing-wood-modes","4.1")
            // active: this app plays on one device at a time (API.md "The device in use")
            if (cookie!=null) req.header("Cookie",cookie).header("x-throwing-wood-tz",TimeZone.getDefault().id)
                .header("x-throwing-wood-active","1")
            if (beta && !endpoints.local) req.header("x-throwing-wood-channel","play-beta")
            val data = if (method=="GET") null else (body ?: obj()).toString().toRequestBody("application/json".toMediaType())
            (if(path=="share") http.newBuilder().readTimeout(45,TimeUnit.SECONDS).build() else http).newCall(req.method(method,data).build()).execute().use { res ->
                val text = res.body?.string().orEmpty()
                val result=if (text.isBlank()) obj() else runCatching { JSONObject(text) }.getOrElse {
                    if (res.isSuccessful) throw Refusal(502,obj())
                    obj()
                }
                synchronized(monitor) {
                    if (closed || cookie!=session) throw CancellationException("Session changed")
                    val name = if (endpoints.local) "tw_session" else "__Host-tw_session"
                    val new = Cookie.parseAll(res.request.url,res.headers).firstOrNull { it.name==name }
                    val login = (path=="account/verify" || path=="account/steam" || path=="account/create") && res.isSuccessful
                    if (login && expectedSteamTag!=null && result.child("account").str("tag")!=expectedSteamTag)
                        throw Refusal(409,obj("error" to "account-changed"))
                    if (login && (new==null || new.value.isBlank() || new.expiresAt<=System.currentTimeMillis() ||
                            result.child("account").str("id").isBlank())) throw Refusal(502,obj())
                    if (login ||
                        res.code==401 && result.str("error")=="signed-out" ||
                        res.isSuccessful && (path=="account/signout" || path=="account" && method=="DELETE")) {
                        // another sign-in never takes over what an unheard session left
                        claimed()
                        session=if (login) "$name=${new!!.value}" else null
                        vault.put("account",session)
                        keepOwner(if (login) result.child("account").str("id") else "")
                    } else if (res.isSuccessful && path=="account" && method=="GET") result.child("account").str("id")
                        .takeIf { it.isNotBlank() }?.let(::keepOwner)
                }
                if (!res.isSuccessful) throw Refusal(res.code,result)
                result
            }
        }
    /** A pitch's kept replay, or match [n]'s (API.md "replay": GET `?pitch=<code>&n=<match>`). */
    suspend fun replay(code: String, n: Int? = null, variant:String?=null): JSONObject {
        require(validCode(code))
        require(variant==null || variant in listOf("any","baseball","speed","power"))
        return send("replay?pitch=$code" + (n?.let { "&n=$it" } ?: "") + (variant?.let { "&variant=$it" } ?: ""))
    }
    fun open(code: String, listener: WebSocketListener): WebSocket {
        check(!closed)
        require(validCode(code))
        return ws.newWebSocket(request(endpoints.socket+"/ws?pitch="+code).build(),listener)
    }
    companion object {
        fun validCode(code:String)=Regex("^[2-9a-hjkmnp-z]{8,24}$").matches(code)
    }
    /** A picture's answer: [bytes] on a 200 of at most the limit, else null (304, refused, too big). */
    class Served(val bytes:ByteArray?,val etag:String)
    /** One served picture, asked for again by its [etag]. No cookies or redirects. Throws only with no answer. */
    fun picture(path:String,etag:String,limit:Int):Served {
        require(path.matches(Regex("[A-Za-z0-9_./-]{1,250}")) && ".." !in path && !path.startsWith('/'))
        val req=request(endpoints.site+"/"+path)
        if(etag.isNotEmpty())req.header("If-None-Match",etag)
        return http.newCall(req.build()).execute().use { res->
            val source=res.body?.source()
            Served(if(res.code!=200 || source==null || source.request(limit+1L))null else source.readByteArray(),
                res.header("ETag").orEmpty())
        }
    }
    /** Six pictures or sounds at a time, as a browser asks one site: the Shop has ninety. */
    private val art=Semaphore(6)
    /** Never a connection kept from before, which the server may have closed since. */
    private val fresh=http.newBuilder().connectionPool(ConnectionPool(0,1,TimeUnit.SECONDS)).build()
    /** Only served artwork and configuration. No cookies, redirects or arbitrary origins. */
    suspend fun file(dir: File, path: String, digest: String="", expected: Long=0, validate:(JSONObject)->Boolean={true}): File = withContext(Dispatchers.IO) {
        require(path.matches(Regex("[A-Za-z0-9_./-]{1,250}")) && ".." !in path && !path.startsWith('/'))
        val name=path.encodeToByteArray().sha()
        val file=File(dir,name)
        val tag=File(dir,"$name.etag")
        val json=path.endsWith(".json")
        if (!json && file.exists() && (digest.isBlank() || file.readBytes().sha()==digest)) return@withContext file
        val req=request(endpoints.site+"/"+path)
        if (json && file.exists() && tag.exists() && runCatching { validate(JSONObject(file.readText())) }.getOrDefault(false)) req.header("If-None-Match",tag.readText())
        fun load(line:OkHttpClient=http):File=line.newCall(req.build()).execute().use { response ->
            if (response.code==304 && file.exists()) return@use file
            check(response.isSuccessful)
            val source=response.body!!.source()
            check(!source.request(8L*1024*1024+1))
            val bytes=source.readByteArray()
            if (expected>0) require(expected==bytes.size.toLong())
            if (digest.isNotEmpty()) require(digest==bytes.sha())
            if (json) require(validate(JSONObject(bytes.decodeToString())))
            synchronized(monitor) {
                writeAtomic(file, bytes)
                tag.delete()
                response.header("ETag")?.let { tag.writeText(it) }
            }
            file
        }
        if(json)return@withContext load()
        // a picture or a sound whose line drops, before it answers or halfway, is asked for
        // again on a new line: its page asks only once
        try { return@withContext art.withPermit { load() } } catch(_:IOException) { delay(150) }
        try { return@withContext art.withPermit { load(fresh) } } catch(_:IOException) { delay(600) }
        art.withPermit { load(fresh) }
    }
}
