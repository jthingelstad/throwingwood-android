package com.throwingwood.app

import androidx.compose.runtime.*
import com.throwingwood.engine.*
import com.throwingwood.pitch.*
import com.throwingwood.renderer.*
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject

/**
 * The game's platform-neutral state and logic, one copy for Android and the desktop. Each
 * platform's `Game` extends it and gives it what only that platform has: the engines it
 * carries, a coroutine scope that ends with the game, the drawing surface and the catalog
 * store. Behaviour that must match on both platforms lives here, with JVM tests in
 * desktop/src/test (CoreTest).
 */
abstract class GameCore(
    /** Every engine this build carries (docs/ENGINES.md); each its own Lua state, an older one made when a match needs it. */
    val engines:EngineCatalog,
    protected val scope:CoroutineScope,
) {
    /** The newest engine: new solo, practice and local matches, the lobby's reducers. */
    val engine=engines.engine()
    val session=Session(engine)
    val scenes:List<JSONObject> = engine.call("scenes").items("scenes")
    /** The board plays and draws from [e]: the newest, or a pitch's, kept match's or replay's own. */
    fun useEngine(e:Engine) { session.use(e); drawWith(e) }
    /** The platform's drawing follows the board's engine. */
    protected abstract fun drawWith(e:Engine)

    abstract var page:Page
    abstract val signed:Boolean
    abstract val pitch:Pitch?
    var revision by mutableIntStateOf(0)
    var busy by mutableStateOf(false)
    var error by mutableStateOf("")
    var toast by mutableStateOf("")
    var selected by mutableStateOf(obj())
    /** The emote picker's page turn while it shows (Page Up and Down, LB and RB). */
    var pickTurn:((Boolean)->Boolean)?=null

    // Remote settings (the web's versions.json, docs/VERSIONS.md)
    var versions by mutableStateOf(obj())
        protected set
    /** A social switch: on only for a JSON true (ReleaseSettings.social). */
    open fun enabled(key:String)=ReleaseSettings.social(versions,key)
    /** versions.json's `features` switch for a riskier way in: off hides it, never stops what is under way. */
    fun feature(key:String)=ReleaseSettings.feature(versions,key)

    // The catalogs: emotes, their sounds and the badges
    var lists by mutableStateOf(Catalogs())
    /** Where the catalogs come from, or null where this build has no site to ask. */
    protected abstract val store:CatalogStore?
    fun refreshLists() {
        val from=store ?: return
        scope.launch { lists=from.refresh() }
    }

    // Emotes (the web's docs/EMOTES.md)
    var emotes by mutableStateOf(obj())
    var bubble by mutableStateOf<Bubble?>(null)
    private var bubbleJob:Job?=null
    protected var botJob:Job?=null
    /** Stops a bot's emote waiting to show and the bubble on screen. */
    protected fun quietEmotes() { botJob?.cancel(); bubbleJob?.cancel(); bubble=null }

    /** An emote this player sends: one they own or a favorite, to the pitch or, alone, to the board. */
    fun sendEmote(id:String) {
        if(signed && (id in owned || id in favorites)) {
            react(id,pitch,::showEmote)
            if(pitch?.let { it.watching || it.observer } != true)session.banterAnswer(id,session.viewerSide)?.let(::botEmote)
        }
    }
    /** An emote at [role]'s place: one the catalog lacks waits for a refresh, and shows only if the match is the same. */
    fun showEmote(id:String,role:String="you",member:String="") {
        if(!lists.has(id)) {
            val from=store ?: return
            val r=pitch
            val match=r?.n
            scope.launch {
                lists=from.refresh(id)
                if(pitch===r && match==r?.n && lists.has(id))display(id,role,member)
            }
        } else {
            display(id,role,member)
            if(soundIndex.str("catalogRevision")!=catalog.str("catalogRevision"))refreshLists()
        }
    }
    private fun display(id:String,role:String,member:String) {
        if(known.none { it.str("id")==id }) return
        val name=pitch?.members?.objects()?.find { it.str("id")==member }?.child("me")?.str("name").orEmpty()
        show(Bubble(id,role,member,name))
    }
    private fun show(b:Bubble) {
        bubbleJob?.cancel()
        bubble=b
        bubbleJob=scope.launch { delay(BUBBLE_MS); bubble=null }
    }
    /**
     * A bot's emote (the web's docs/EMOTES.md "Bots"): after the engine's delay, at the bot's
     * place with its name, unless a throw is playing by then. Shown whether signed in or not;
     * never sent or counted.
     */
    fun botEmote(e:JSONObject) {
        val id=e.str("id")
        if(id.isEmpty() || !enabled("emotes")) return
        botJob?.cancel()
        val asked=session.matchKey()
        botJob=scope.launch {
            delay(e.optLong("delay").coerceAtLeast(0))
            if(session.matchKey()!=asked) return@launch
            if(session.busy || page!=Page.BOARD && page!=Page.END) return@launch
            if(!lists.has(id) || known.none { it.str("id")==id }) return@launch
            show(Bubble(id,session.botRole(e),"",e.str("name")))
        }
    }

    companion object {
        /** How long an emote stays up, as on the web. */
        const val BUBBLE_MS=2500L
    }
}

/**
 * The settings a player chooses, as each platform keeps them: one JSON object (Android's
 * DataStore `settings` key, the desktop's `preferences` file). Keys a platform does not use
 * keep their defaults and round-trip unchanged.
 */
data class Preferences(
    /** A first launch plays a Beginner computer, as both platforms always read an empty config. */
    val backyard:Backyard=Backyard(b=listOf("beginner")),
    val guest:String="",
    val sound:Boolean=true,
    val reduced:Boolean=false,
    /** Android: the throws made, for the first-throws hints; haptics; the left-handed layout. */
    val throws:Int=0,
    val haptics:Boolean=true,
    val left:Boolean=false,
    /** Desktop: the display's measured lag, seconds, 0 to 0.25. */
    val lag:Double=0.0,
) {
    fun json():JSONObject {
        val b=backyard
        return obj("throws" to throws,"guest" to guest,"sound" to sound,"haptics" to haptics,"left" to left,
            "reduced" to reduced,"lag" to lag,"scene" to b.scene,"level" to b.level,"opening" to b.opening,
            "raising" to b.raising,"wind" to b.wind,"togo" to b.togo,"stacking" to b.stacking,
            "a" to JSONArray(b.a),"b" to JSONArray(b.b))
    }
    companion object {
        fun of(config:JSONObject)=Preferences(
            Backyard(config.str("scene","day"),config.str("level","standard"),config.str("opening","2-4-6"),
                config.str("raising","hand"),config.str("wind","off"),config.optBoolean("togo",true),
                config.strings("a"),config.strings("b").ifEmpty { listOf("beginner") },
                stacking=config.optBoolean("stacking")),
            guest=config.str("guest"),sound=config.optBoolean("sound",true),reduced=config.optBoolean("reduced"),
            throws=config.optInt("throws"),haptics=config.optBoolean("haptics",true),left=config.optBoolean("left"),
            lag=config.num("lag").coerceIn(0.0,.25))
    }
}
