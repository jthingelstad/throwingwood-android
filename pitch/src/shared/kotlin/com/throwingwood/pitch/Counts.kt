package com.throwingwood.pitch

import com.throwingwood.engine.obj
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit

/** Only fixed values can enter the counter. No account, cookie, URL or game state. */
/**
 * [platform] is the client's one spelling (the web's docs/ANALYTICS.md "Platform"): `Android`,
 * or Steam with its OS and CPU, `Steam macOS arm64` ([steamPlatform]).
 */
class Counts(private val enabled:Boolean,private val version:String,private val platform:String) {
    enum class Event(val label:String) {
        HOME("/home"), PRACTICE("/practice"), SOLO("/solo"), WATCH("/watch"), LOBBY("/online/lobby"), ONLINE("/online/match"),
        REPLAY("/replay"), SETTINGS("/settings"), START_SOLO("match_started_solo"), START_ONLINE("match_started_online"),
        START_PRACTICE("practice_started"), END_SOLO("match_finished_solo"), END_ONLINE("match_finished_online"),
        RESIGN("match_resigned"), CREATED("pitch_created"), JOINED("pitch_joined"), WATCHED("pitch_watched"), START_WATCH("watch_started"),
        FOLLOWED("pitch_followed"), PUSH_OPENED("push_opened"),
        SHARED("share_card_made"), SENT("feedback_sent"), ACCOUNT("account_created"),
        DAY("scene_day"), BEACH("scene_beach"), NIGHT("scene_night"), TOURNAMENT("scene_tournament"),
        COURT("scene_court"), SNOW("scene_snow"), BW("scene_bw"), NEON("scene_neon"), MARS("scene_mars"),
        HAND_STARTED("hand_started"), LESSON_DONE("hand_lesson_done"), LESSON_SKIP("hand_lesson_skip"),
        HIT_1("hand_hit_1"), HIT_3("hand_hit_3"), HIT_6("hand_hit_6"), HIT_12("hand_hit_12"),
        LET_DOWN("hand_let_down"), LEVEL_CHANGED("hand_level_changed"), HAND_GAME_FINISHED("hand_game_finished"),
        BEGINNER("opponent_beginner"), CLUB("opponent_club"), PRO("opponent_pro")
    }
    private val events=mutableMapOf<Event,Int>()
    private var day=0L
    private var client=""
    private val http by lazy {OkHttpClient.Builder().callTimeout(10,TimeUnit.SECONDS)
        .retryOnConnectionFailure(false).followRedirects(false).build()}
    fun add(event:Event) {
        // an error report's breadcrumb: the counted action's name (its screens are crumbs of their own)
        if(!event.label.startsWith("/"))Crumbs.add("count",event.label)
        if(!enabled)return
        val today=System.currentTimeMillis()/86400000
        if(day!=today){flush();day=today;client=UUID.randomUUID().toString()}
        events[event]=(events.getOrDefault(event,0)+1).coerceAtMost(9999)
    }
    fun scene(name:String){Event.entries.find{it.label=="scene_$name"}?.let(::add)}
    fun opponent(name:String){Event.entries.find{it.label=="opponent_$name"}?.let(::add)}
    fun flush(){
        if(!enabled || events.isEmpty())return
        val rows=JSONArray(events.map{(e,n)->obj("kind" to if(e.label.startsWith("/"))"screen" else "action","name" to e.label,"count" to n)})
        events.clear()
        val payload=obj("platform" to platform,"app_version" to version,"client_key" to client,"events" to rows)
        val req=Request.Builder().url("https://tinylytics.app/collector/app/kBzN1rZU3w1qyYHdjiFm")
            .post(payload.toString().toRequestBody("application/json".toMediaType())).build()
        http.newCall(req).enqueue(object:Callback{
            override fun onFailure(call:Call,e:IOException) {}
            override fun onResponse(call:Call,response:Response){response.close()}
        })
    }
}

/**
 * The desktop's platform, Steam with its OS and CPU (Jamie, 2026-12-21: "Steam should be
 * labeled including the architecture"): `Steam macOS arm64`, `Steam Windows x64`,
 * `Steam Linux x64`. [os] and [arch] are the JVM's `os.name` and `os.arch`.
 */
fun steamPlatform(os:String=System.getProperty("os.name").orEmpty(),arch:String=System.getProperty("os.arch").orEmpty()):String {
    val system=os.lowercase().let { when {
        it.startsWith("mac") -> "macOS"
        it.startsWith("windows") -> "Windows"
        else -> "Linux"
    } }
    val cpu=if(arch.lowercase() in setOf("aarch64","arm64")) "arm64" else "x64"
    return "Steam $system $cpu"
}

/**
 * A Steam build's error-report `os`, from the JVM's `os.name`: `mac`, `windows` or `linux`,
 * the api's names for them (the contract's `api.errorOses`), as [steamPlatform] names the same three.
 */
fun steamOs(os:String=System.getProperty("os.name").orEmpty()):String=os.lowercase().let { when {
    it.startsWith("mac") -> "mac"
    it.startsWith("windows") -> "windows"
    else -> "linux"
} }
