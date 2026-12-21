package com.throwingwood.app

import com.throwingwood.pitch.Counts.Event

import android.app.Application
import android.net.Uri
import android.util.AtomicFile
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import com.throwingwood.engine.*
import com.throwingwood.pitch.*
import com.throwingwood.renderer.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import kotlin.random.Random

private val android.content.Context.preferences by preferencesDataStore(name="device")
class Game(val context: Application): AndroidViewModel(context) {
    val controls=Controls(com.throwingwood.input.Source.TOUCH)
    val local=AndroidBuild.DEBUG || localDevice()
    /** A release build on a device, never a test run: the counts and error reports send only from one. */
    private val sends=!local && runCatching { Class.forName("androidx.test.runner.AndroidJUnitRunner") }.isFailure
    val counts=Counts(sends,AndroidBuild.VERSION_NAME)
    val api = Transport(if(local) Endpoints.debug else Endpoints.production,Vault(context),AndroidBuild.VERSION_NAME,AndroidBuild.BETA)
    val reports=ErrorReporter(sends,api.endpoints.api+"/api/report",AndroidBuild.VERSION_NAME,
        AndroidBuild.VERSION_CODE.toString(),Crashes.tally(context)).also {
        it.isOn={ feature("errorReports") }
    }
    val files = context.noBackupFilesDir
    val art = File(files,"art").apply { mkdirs() }
    /** Every engine this build carries (docs/ENGINES.md); each its own Lua state, an older one made when a match needs it. */
    val engines = EngineCatalog(context.assets,AndroidBuild.VERSION_NAME)
    /** The newest engine: new solo, practice and local matches, the lobby's reducers. */
    val engine = engines.engine()
    val scenes=engine.call("scenes").items("scenes")
    val session=Session(engine)
    private var canvas:PitchCanvas?=null
    /** Made the first time the board or a preview draws, from the board's engine. */
    val drawing get()=canvas ?: PitchCanvas(session.engine).also { canvas=it }
    /** The board plays and draws from [e]: the newest, or a pitch's, kept match's or replay's own. */
    fun useEngine(e:Engine) { session.use(e); canvas?.use(e) }
    var backyard by mutableStateOf(Backyard())
    var draftName by mutableStateOf("")
    var draftMode by mutableStateOf("quick")
    var draftPin by mutableStateOf("")
    var draftScene by mutableStateOf("")
    private var shownPage by mutableStateOf(Page.PLAY)
    /** The page shown; each change is an error report's `screen` breadcrumb. */
    var page:Page
        get()=shownPage
        set(next) {
            shownPage=next
            val name=screenOf(next)
            if(name!=Crumbs.shared.screen) Crumbs.add("screen",name)
        }
    /** A page's name for the crumbs: the counts' screen where it has one. */
    fun screenOf(p:Page)=when(p) {
        Page.PLAY->Event.HOME.label
        Page.SETTINGS->Event.SETTINGS.label
        Page.LOBBY->Event.LOBBY.label
        Page.BOARD->when(session.mode) {
            Session.Mode.PRACTICE->Event.PRACTICE.label
            Session.Mode.BACKYARD->Event.SOLO.label
            Session.Mode.ONLINE->Event.ONLINE.label
            Session.Mode.REPLAY->Event.REPLAY.label
        }
        else->"/"+p.name.lowercase()
    }
    var throwsMade by mutableIntStateOf(0)
    var fumbles by mutableIntStateOf(0)
    fun pressed(time:Double) {
        session.tap(time)
        if(session.stroke.phase==TimedThrow.Phase.THROW) {
            if(session.busy) {
                throwsMade=minOf(9,throwsMade+1);fumbles=0;persist()
            } else if(session.stroke.message.isNotBlank()) fumbles++
        }
    }
    var offeredOpening=false
    val overBoard get()=Page.BOARD in pages || Page.END in pages
    private val pages=mutableListOf<Page>()
    var error by mutableStateOf("")
    var busy by mutableStateOf(false)
    var revision by mutableIntStateOf(0)
    var guest by mutableStateOf(randomName())
    var sound by mutableStateOf(true)
    var haptics by mutableStateOf(true)
    var reduced by mutableStateOf(false)
    var left by mutableStateOf(false)
    var account by mutableStateOf(obj())
    var versions by mutableStateOf(obj())
    var chips by mutableStateOf(obj())
    var badges by mutableStateOf(obj())
    val store=CatalogStore(api,art)
    var lists by mutableStateOf(Catalogs())
    var emotes by mutableStateOf(obj())
    var pitches by mutableStateOf(obj())
    var games by mutableStateOf(obj())
    var detail by mutableStateOf(obj())
    var lookup by mutableStateOf(obj())
    var pitch by mutableStateOf<Pitch?>(null)
    var prize by mutableStateOf(obj())
    var selected by mutableStateOf(obj())
    var bubble by mutableStateOf<Bubble?>(null)
    /** The emote picker's page turn while it shows (Page Up and Down, LB and RB). */
    var pickTurn:((Boolean)->Boolean)?=null
    var receipt by mutableStateOf("")
    var code by mutableStateOf("")
    var sceneSelected: (String)->Unit = {}
    private var settingsLoaded=false
    private var openingLink:Uri?=null
    var pendingPitch by mutableStateOf("")
    var display by mutableStateOf(false)
    var toast by mutableStateOf("")
    var sheet by mutableStateOf(obj())
    var loaded by mutableStateOf(false)
    private val checkpoints = Checkpoints(files)
    var saveExists by mutableStateOf(checkpoints.exists)
    /** Gifts the api gave and this player has not seen (API.md "Gifts"), for the card over the home. */
    var gifts by mutableStateOf<List<JSONObject>>(emptyList())
    var giftBalance by mutableStateOf<Int?>(null)
    private var newsAsked=false
    val signed get() = account.has("id")
    val card get() = account.child("card")
    val name get() = card.str("name",guest)
    val face get() = card.str("king","day-king").let { if ('-' in it) it else "$it-king" }
    fun enabled(key:String)=ReleaseSettings.social(versions,key)
    /** versions.json's `features` switch for a riskier way in: off hides it, never stops what is under way. */
    fun feature(key:String)=ReleaseSettings.feature(versions,key)
    fun randomName()=engine.call("names.roll",obj("kind" to "player","seed" to Random.nextInt(Int.MAX_VALUE))).getString("text")
    private val configKey=stringPreferencesKey("settings")
    private var bubbleJob: Job?=null
    private val pending=mutableSetOf<String>()
    /** Where in the app the player is, for an error report's `mode`. */
    fun errorMode()=when(page) {
        Page.PLAY->ErrorMode.HOME
        Page.SETTINGS->ErrorMode.SETTINGS
        Page.LOBBY->if(pitch?.observer==true)ErrorMode.OBSERVE else ErrorMode.PITCH
        Page.BOARD,Page.END,Page.MENU,Page.SHEET->when(session.mode) {
            Session.Mode.PRACTICE->ErrorMode.PRACTICE
            Session.Mode.BACKYARD->ErrorMode.SOLO
            Session.Mode.REPLAY->ErrorMode.WATCH
            Session.Mode.ONLINE->if(pitch?.observer==true)ErrorMode.OBSERVE else ErrorMode.PITCH
        }
        else->ErrorMode.OTHER
    }
    /**
     * Version 2's detail for an error report made now (ErrorDetail.kt): the device's moment,
     * the crumbs, and the game on the board with every name a placeholder. Reads; calls no Lua.
     */
    fun errorDetail():JSONObject {
        val extra=runCatching {
            ErrorDetail.gameDetail(session.trail(),session.engine.version,session.phase,session.need,
                mapOf("cpuSpeed" to session.speed,"throwLevel" to session.stroke.level),session.scene,session.computer)
        }.getOrNull()
        runCatching {
            // the match's tags, never a player's: the pitch's on a pitch (as the web's, while
            // accounts and names are on), the kept solo match's while its end card shows
            val r=pitch
            val pitchTag=r?.doc?.str("pitchTag")?.takeIf { enabled("accounts") && enabled("names") }
            val gameTag=keptGame?.takeIf { (uuid,_)->
                r==null && session.mode==Session.Mode.BACKYARD && page==Page.END && session.kind=="over" &&
                    session.track.str("uuid")==uuid
            }?.second
            val tags=ErrorDetail.matchTags(pitchTag,gameTag)
            val context=extra?.optJSONObject("context")
            if(context!=null) tags.keys().forEach { context.put(it,tags.get(it)) }
        }
        return Crumbs.shared.detail(ErrorMoment.context(),extra)
    }
    /** The solo match the api kept (`game`'s `{ ok, tag }`): its uuid and its tag, for [errorDetail]. */
    @Volatile private var keptGame:Pair<String,String>?=null
    init {
        ErrorMoment.start(context)
        session.acted={ Crumbs.add("play",it) }
        Crumbs.add("screen",screenOf(page))
        reports.detail=::errorDetail
        Crashes.install(context,AndroidBuild.VERSION_NAME,AndroidBuild.VERSION_CODE.toString(),{ session.engine.version },{ errorMode() },::errorDetail)
        if(!local)viewModelScope.launch {while(isActive){delay(180000);counts.flush()}}
        session.changed={
            // a player's controls held back by its own playback, and the next action waiting
            if(session.mode==Session.Mode.ONLINE && !session.busy)pitch?.playbackFinished()
            revision++
            // a bot's emote once the action has played (engine 3.2.1 `banter`)
            session.banter()?.let(::botEmote)
            if (session.kind=="over" && !session.busy && session.mode!=Session.Mode.REPLAY && page==Page.BOARD) {
                page=Page.END
                counts.add(if(session.mode==Session.Mode.ONLINE)Event.END_ONLINE else Event.END_SOLO)
                if (session.mode==Session.Mode.ONLINE) {
                    val r=pitch
                    if(!signed && r!=null && !r.observer) api.vault.read("pitch.${r.code}.player.key")?.let { key->
                        val proof="throwing-wood seat ${r.code} ${r.n} $key".encodeToByteArray().sha()
                        api.vault.put("claim",obj("pitch" to r.code,"n" to r.n,"proof" to proof).toString())
                    }
                    refreshAccount()
                    if(r!=null) pitchPayment(r)
                }
            }
        }
        session.save=::saveSolo
        viewModelScope.launch {
            val config=runCatching { JSONObject(context.preferences.data.first()[configKey] ?: "{}") }.getOrDefault(obj())
            throwsMade=config.optInt("throws")
            guest=config.str("guest",guest)
            sound=config.optBoolean("sound",true)
            haptics=config.optBoolean("haptics",true)
            reduced=config.optBoolean("reduced")
            left=config.optBoolean("left")
            backyard=Backyard(config.str("scene","day"),config.str("level","standard"),config.str("opening","2-4-6"),
                config.str("raising","hand"),config.str("wind","off"),config.optBoolean("togo",true),
                config.strings("a"),config.strings("b").ifEmpty { listOf("beginner") },
                stacking=config.optBoolean("stacking"))
            session.reduced=reduced
            loaded=true
            persist()
            refreshLists()
            for (path in listOf("versions.json","look.json","names-words.json")) {
                launch {
                    suspend fun load() = withContext(Dispatchers.IO) {
                        val entry=runCatching { api.file(art,path) }.getOrElse { File(art,path.encodeToByteArray().sha()) }
                        JSONObject(entry.readText())
                    }
                    runCatching {
                        val data=load()
                        when(path) {
                            "versions.json" -> {
                                if (data.opt("schema")==1) versions=data
                                Crashes.sendKept(context,reports)
                            }
                            "look.json" -> if (!session.busy) engine.call("look.apply",data)
                            "names-words.json" -> if (!session.busy) engine.call("names.extend",data)
                        }
                    }
                    if (path=="versions.json" && isActive) {
                        settingsLoaded=true
                        refreshAccount()
                        val pending=openingLink
                        openingLink=null
                        link(pending)
                    }
                }
            }
        }
    }
    fun persist() {
        val b=backyard
        val data=obj("throws" to throwsMade,"guest" to guest,"sound" to sound,"haptics" to haptics,"left" to left,"reduced" to reduced,
            "scene" to b.scene,"level" to b.level,"raising" to b.raising,"wind" to b.wind,
            "togo" to b.togo,"stacking" to b.stacking,"opening" to b.opening,"a" to JSONArray(b.a),"b" to JSONArray(b.b))
        session.reduced=reduced
        viewModelScope.launch { context.preferences.edit { it[configKey]=data.toString() } }
    }
    fun runTask(show:Boolean=true, work: suspend () -> Unit) {
        viewModelScope.launch {
            if(show) busy=true
            try { work() }
            catch(e: CancellationException) { throw e }
            catch(e: Exception) {
                if (e is Refusal && e.status==401 && !api.signedIn) clearAccount()
                if (show) problem(e)
            } finally { if(show) busy=false }
        }
    }
    fun problem(e:Throwable) {
        error=when(e) {
            is Refusal -> when(e.status) {
                401 -> "Sign in to continue."
                404 -> "That link or code is no longer available."
                429 -> "Slow down and try again."
                else -> e.payload.str("error","Try again").title()+". "+e.payload.strings("suggestions").joinToString()
            }
            is java.io.IOException -> "Can't connect. Check your connection and try again."
            is EngineException -> "The game couldn’t make that move."
            is NotCarried -> EngineWords.OLD_REPLAY
            else -> "Something went wrong. Please try again."
        }
        // the type and where, never the message: it can quote what the player typed
        android.util.Log.w("ThrowingWood",e.javaClass.simpleName+" "+ErrorReport.frames(e).take(3).joinToString(" "))
        reports.report(e,session.engine.version,errorMode())
        Crumbs.add("error",e.javaClass.simpleName)
    }
    fun push(next:Page) {
        if(next in collectionPages)refreshLists()
        if(next==Page.MAKE) {
            draftScene=backyard.scene;draftName="";draftMode=if(signed)"open" else "quick";draftPin=""
        }
        error=""; pages.add(page); page=next }
    fun tab(next: Page) {
        pages.clear(); error=""; page=next
        when(next) {
            Page.PITCHES -> listPitches()
            Page.LOCKER,Page.BADGES,Page.YOU -> refreshAccount()
            else -> Unit
        }
    }
    fun back() {
        error=""
        when (page) {
            Page.BOARD -> {session.stroke.cancel();push(Page.MENU)}
            Page.LOBBY,Page.END -> home()
            else -> {
                page=pages.removeLastOrNull() ?: Page.PLAY
                if(page==Page.BOARD && session.mode==Session.Mode.ONLINE && session.kind=="over" && !session.busy) { page=Page.END; pitch?.let(::pitchPayment) }
            }
        }
    }
    fun home() {
        botJob?.cancel()
        controls.reset()
        pitch?.leave(); pitch=null; display=false;session.abandon();useEngine(engine)
        session.gate={true}; session.allowed={true}; session.hurry={false}; session.commit={_,_->}; session.held={}
        session.stroke.cancel(); bubble=null
        tab(Page.PLAY)
    }
    var initialScene="day"
    fun chooseScene(onChosen:(String)->Unit) {
        initialScene=when(page) {
            Page.MAKE->draftScene
            Page.PITCH->detail.str("scene","day")
            Page.MENU->session.scene
            else->backyard.scene
        }
        sceneSelected=onChosen
        push(Page.SCENES)
    }
    fun practice(scene:String=backyard.scene) {
        home()
        runTask {
            session.open(Session.Mode.PRACTICE,obj("scene" to scene),backyard.level)
            counts.add(Event.START_PRACTICE);counts.scene(scene)
            tab(Page.BOARD)
        }
    }
    fun play(resume:Boolean=saveExists) {
        home(); prize=obj(); receipt="";earnedBefore=levelKeys()
        runTask {
            val options=if (resume) checkpoints.read() else backyard.options(name)
            // a kept match carries on on the engine it was made on; a new one is the newest's
            if (resume) useEngine(engines.engineFor(options.str("engine")))
            session.open(Session.Mode.BACKYARD,options,if (resume) options.str("level",backyard.level) else backyard.level)
            if(!resume){counts.add(Event.START_SOLO);counts.scene(session.scene);counts.opponent(backyard.b.first())}
            tab(if (session.kind=="over") Page.END else Page.BOARD)
        }
    }
    private var currentReplay=obj()
    /**
     * The bot's level in the replay on the board, as the web's botLevelOf reads its start:
     * the side named "Computer", or the options' `computer`. Null when no bot played.
     */
    fun replayBot():String? = runCatching {
        val start=JSONObject(currentReplay.str("start"))
        val o=start.optJSONObject("opts") ?: start
        listOf("A","B").firstNotNullOfOrNull { side ->
            o.optJSONObject("teams")?.optJSONObject(side)?.takeIf { it.str("name")=="Computer" }
                ?.optJSONArray("players")?.optJSONObject(0)?.str("level")?.ifBlank { null }
        } ?: o.str("computer").ifBlank { null }
    }.getOrNull()?.takeIf { it in ranks }
    var replayReturn=false
    var earnedBefore=setOf<String>()
    fun levelKeys()=badges.items("badges").map { it.str("id")+"-"+it.str("level") }.toSet()
    fun finishReplay(){
        if(replayReturn) {
            session.abandon()
            session.open(Session.Mode.BACKYARD,session.track)
            tab(Page.END)
        } else home()
    }
    fun replay(t:JSONObject=if(session.mode==Session.Mode.REPLAY)currentReplay else session.track) {
        if(session.mode!=Session.Mode.REPLAY)replayReturn=page==Page.END && session.mode==Session.Mode.BACKYARD
        // on the engine it was recorded with; one this build does not carry is a record only
        val recorded=try { engines.engineFor(t.str("engine")) } catch(e:NotCarried) { error=EngineWords.OLD_REPLAY; return }
        counts.add(Event.OPENED)
        currentReplay=t
        useEngine(recorded)
        session.open(Session.Mode.REPLAY,t)
        tab(Page.BOARD)
    }
    private fun store(key:String,text:String) {
        val file=AtomicFile(File(files,key))
        val output=file.startWrite()
        try { output.write(text.encodeToByteArray()); file.finishWrite(output) }
        catch(e: Exception) { file.failWrite(output); throw e }
    }
    private fun read(key:String)=JSONObject(AtomicFile(File(files,key)).readFully().decodeToString())
    private fun saveSolo(t:JSONObject) {
        if(!t.has("uuid")) t.put("uuid",UUID.randomUUID()).put("level",backyard.level)
            .put("owner",account.str("id"))
        if (!t.optBoolean("done")) {
            checkpoints.save(t); saveExists=true
            return
        }
        if(t.optBoolean("submitted")) return
        t.put("submitted",true)
        // with the last snapshot as `final` when it lines up and fits, so the api pays at once
        val g=SoloGame.message(t,t.str("engine").ifEmpty { engine.version })
        val key="result-"+t.str("uuid")
        store(key,obj("owner" to t.str("owner"),"g" to g,"at" to System.currentTimeMillis()).toString())
        checkpoints.clear(); saveExists=false
        retryGames()
    }
    private fun retryGames() {
        val owner=account.str("id")
        val recent=files.listFiles()?.filter { it.name.startsWith("result-") }?.sortedByDescending { it.lastModified() }.orEmpty()
        recent.forEachIndexed { i,file ->
            if(file.name in pending) return@forEachIndexed
            if(i>=8 || System.currentTimeMillis()-file.lastModified()>86_400_000) { file.delete(); return@forEachIndexed }
            if(owner.isEmpty()) return@forEachIndexed
            val entry=read(file.name)
            if(entry.str("owner").isEmpty()) store(file.name,entry.put("owner",owner).toString())
            if(entry.str("owner")!=owner) return@forEachIndexed
            pending+=file.name
            runTask(false) {
                try {
                    if (account.str("id")!=owner) return@runTask
                    val r=api.send("game","POST",obj("forAccount" to owner,"g" to entry.getJSONObject("g")))
                    if (file.name=="result-"+session.track.str("uuid")) {
                        prize=r.child("reward")
                        r.str("tag").takeIf { ErrorDetail.MATCH_TAG.matches(it) }?.let { keptGame=session.track.str("uuid") to it }
                    }
                    file.delete(); loadRewards()
                } finally { pending-=file.name }
            }
        }
    }
    /**
     * A pitch match is paid when the api verifies it, after the end card is up: ask
     * account/chips for the payment naming this pitch and match (PitchChips) and show it on
     * the card, then load the badges, which the same verification counted. Signed in, a seat.
     */
    private val matchEnd=MatchEnd()
    private fun pitchPayment(r:Pitch) {
        if(!signed || !enabled("badges") || r.observer || r.playingSide==null) return
        val n=r.n
        val owner=account.str("id")
        val made=r.paymentMade
        val current=matchEnd.begin(r,n,owner,made) ?: return
        val still={ current() && r.paymentMade==made && owner==account.str("id") && pitch===r && r.n==n &&
            !r.elsewhere && session.mode==Session.Mode.ONLINE }
        viewModelScope.launch {
            val found=PitchChips.lookup(api,owner,r.code,made,n,still)
            if(!still()) return@launch
            found?.let { (paid,answer)->
                prize=paid.put("preview",answer.optBoolean("preview"))
                if (made==null) chips=answer
            }
            loadRewards()
        }
    }
    fun clearAccount() {
        matchEnd.clear()
        account=obj(); badges=obj(); chips=obj(); emotes=obj(); games=obj(); prize=obj(); pitches=obj()
        gifts=emptyList(); giftBalance=null
        api.vault.put("push",null)
    }
    fun refreshAccount() {
        refreshLists()
        if (!api.signedIn || !enabled("accounts")) return
        runTask(false) { account=api.send("account").child("account"); retryGames(); loadRewards(); loadNews()
            api.vault.read("claim")?.let { saved->
                val claim=JSONObject(saved)
                val owner=account.str("id")
                if(claim.str("forAccount",owner)==owner) {
                    api.vault.put("claim",claim.put("forAccount",owner).toString())
                    api.send("account/claim","POST",claim)
                    api.vault.put("claim",null)
                    loadRewards()
                }
            } }
    }
    fun loadRewards() {
        if (!signed || !enabled("badges")) return
        runTask(false) { chips=api.send("account/chips") }
        runTask(false) { badges=api.send("account/badges") }
        if(enabled("emotes"))runTask(false) { emotes=api.send("account/emotes") }
    }
    /** Asks once a launch, signed in, for gifts not yet seen (it pays any that are due). A
     *  failed call shows nothing and never holds up the home. */
    private fun loadNews() {
        if (newsAsked || !signed || !enabled("badges")) return
        newsAsked=true
        runTask(false) {
            val answer=api.send("account/news")
            val list=Gifts.of(answer)
            if (list.isEmpty()) return@runTask
            giftBalance=if(answer.opt("balance") is Number) answer.optInt("balance") else null
            gifts=list
            loadRewards()
        }
    }
    /** What the gift card shows now, or null. A gift with an emote waits for the catalog,
     *  so the card never shows it as chips alone and marks it seen. */
    fun giftView()=if(Gifts.needsCatalog(gifts) && !catalog.has("emotes")) null else Gifts.view(gifts,{ id-> known.any { it.str("id")==id } },
        shop=enabled("emotes") && (enabled("chips") || chips.optBoolean("preview")),locker=enabled("emotes"))
    /** Either button or back: every gift the card showed is seen, on every device. */
    fun giftChosen(view:Gifts.View,go:Gifts.Go?) {
        gifts=emptyList()
        runTask(false) { api.send("account/news/seen","POST",obj("ids" to JSONArray(view.ids))) }
        when (go) {
            Gifts.Go.SHOP -> { tab(Page.LOCKER); push(Page.SHOP) }
            Gifts.Go.LOCKER -> {
                // the Locker on the emote's own page: it plays, owned; back leaves the Locker.
                // It stars nothing: every player starts with the free eight as the favorites.
                val id=view.items.first().emote ?: return
                tab(Page.LOCKER)
                runTask {
                    emotes=api.send("account/emotes")
                    if (page==Page.LOCKER) known.find { it.str("id")==id }?.let { selected=it; push(Page.EMOTE) }
                }
            }
            else -> Unit
        }
    }
    fun listPitches(filter:String="all",q:String="",cursor:String="",location:String="") {
        runTask {
            val result=api.send("pitches/list?filter=$filter&q=${Uri.encode(q)}$location"+if(cursor.isBlank()) "" else "&cursor=${Uri.encode(cursor)}")
            if(cursor.isNotBlank()) result.put("pitches",JSONArray(pitches.items("pitches")+result.items("pitches")))
            pitches=result
        }
    }
    fun findPitch(input:String,filter:String="all",location:String="") {
        val raw=input.trim()
        val id=raw.substringAfterLast("/").substringBefore("?")
        if(id.startsWith("#") || "/t/" in raw) {byTag(id);return}
        if("/p/" in raw) {pitchCard(id.substringBefore("#"));return}
        // Ordinary names can also be syntactically valid codes. Search the directory
        // and only try the code when no name matches.
        runTask {
            val data=api.send("pitches/list?filter=$filter&q=${Uri.encode(raw)}$location")
            pitches=data
            if(data.items("pitches").isEmpty() && Transport.validCode(id.lowercase())) {
                openCode(id.lowercase(),false)
            }
        }
    }
    private suspend fun openCode(id:String,reportMissing:Boolean) {
        try {
            detail=api.send("pitch/$id").getJSONObject("pitch")
            push(Page.PITCH)
        } catch(e:Refusal) {
            if(e.status!=404)throw e
            val house=api.send("pitches/list?filter=house").items("pitches")
                .find { it.optBoolean("house") && it.str("code")==id }
            if(house!=null) { detail=house;join(id) }
            else if(reportMissing) throw e
        }
    }
    fun pitchCard(id:String) {
        if(!Transport.validCode(id)) { error="Check the pitch code."; return }
        runTask { openCode(id,true) }
    }
    fun byTag(tag:String) {
        val id=tag.trim().removePrefix("#").uppercase()
        if(!id.matches(Regex("[A-Z0-9]{8}"))) { error="Check the tag.";return }
        runTask { lookup=api.send("tag/$id"); push(Page.LOOKUP) }
    }
    fun link(uri:Uri?) {
        if (uri?.scheme!="https" || uri.host !in listOf("play.throwingwood.com","throwingwood.com")) return
        if (!settingsLoaded) { openingLink=uri; return }
        val path=uri.pathSegments
        if(path.size!=2) return
        if(page==Page.BOARD || pitch!=null) { pendingPitch=uri.toString();return }
        when(path.first()) {
            "p" -> if(Transport.validCode(path.last()) && uri.getQueryParameter("from")=="push") {
                // a pitch you follow: its lobby, as a player
                counts.add(Event.PUSH_OPENED)
                join(path.last())
            } else if(Transport.validCode(path.last())) runTask {
                val n=uri.fragment?.toIntOrNull()
                val code=path.last()
                val r=api.send("replay","POST",obj("pitch" to code,"n" to n))
                if(n!=null || r.optBoolean("sealed"))watch(r.child("replay")) else pitchCard(code)
            }
            "t" -> byTag(path.last())
        }
    }
    fun join(id:String,watch:Boolean=false, pin:String="",make:Boolean=false) {
        if(context.packageName=="com.throwingwood.app" && ReleaseSettings.onlineUpdate(versions,AndroidBuild.VERSION_NAME)!=null) {
            error="Update to play online."
            return
        }
        if(!enabled("pitches")){error="Online play is temporarily unavailable.";return}
        require(Transport.validCode(id))
        pitch?.leave()
        if(session.mode==Session.Mode.ONLINE) session.abandon()
        val r=Pitch(api,engines,viewModelScope,id,watch,name,backyard.level,pin,make)
        code=id; pitch=r
        r.available={session.mode!=Session.Mode.ONLINE || !session.busy}
        r.update={
            if(r.n==0 && r.connected && session.mode==Session.Mode.ONLINE && page in listOf(Page.BOARD,Page.END)) tab(Page.LOBBY)
            // the account went to another device: the lobby says so, with USE HERE
            if(r.elsewhere && pitch===r && page!=Page.LOBBY) { matchEnd.clear(); session.abandon(); tab(Page.LOBBY) }
            revision++
        }
        r.onHouse={ go -> if(Transport.validCode(go)) join(go) }
        r.problem={ reports.report(it,session.engine.version,errorMode()); Crumbs.add("error",it.javaClass.simpleName) }
        var lastMatch=0
        r.installed={
            if(lastMatch!=r.n) {
                matchEnd.clear()
                lastMatch=r.n;earnedBefore=levelKeys();prize=obj()
                if(!watch)counts.add(Event.START_ONLINE)
            }
            session.hurry={ pitch===r && r.behind }
            session.gate=r::permission; session.allowed={ r.shown }; session.commit=r::act; session.held=r::remember
            // the match's own engine: a pitch on an older one plays on that Lua state
            useEngine(engines.engine(checkNotNull(r.matchEngine?.minor)))
            session.open(Session.Mode.ONLINE,level=seatThrow(r) ?: backyard.level,viewerSide=r.playingSide)
            tab(if(session.kind=="over") Page.END else Page.BOARD)
            if(page==Page.END) pitchPayment(r)
        }
        r.controlChanged={
            if(pitch===r && session.mode==Session.Mode.ONLINE && !session.busy) {
                session.stroke.cancel()
                session.refresh()
            }
        }
        r.onMove={ result,action -> session.stroke.cancel();session.remote(result,action) }
        r.startAgain={ runTask { r.start(stamp()) } }
        r.onEmote=::showEmote
        counts.add(when{make->Event.CREATED;watch->Event.WATCHED;else->Event.JOINED})
        tab(Page.LOBBY)
        r.connect()
    }
    fun refreshLists() { viewModelScope.launch { lists=store.refresh() } }
    fun showEmote(id:String,role:String="you",member:String="") {
        if(!lists.has(id)) {
            val r=pitch
            val match=r?.n
            viewModelScope.launch {
                lists=store.refresh(id)
                if(pitch===r && match==r?.n && lists.has(id))display(id,role,member)
            }
        } else {
            display(id,role,member)
            if(soundIndex.str("catalogRevision")!=catalog.str("catalogRevision"))refreshLists()
        }
    }
    private fun display(id:String,role:String,member:String) {
        if(known.none { it.str("id")==id }) return
        bubbleJob?.cancel()
        val name=pitch?.members?.objects()?.find { it.str("id")==member }?.child("me")?.str("name").orEmpty()
        bubble=Bubble(id,role,member,name)
        bubbleJob=viewModelScope.launch { delay(2500); bubble=null }
    }
    fun sendEmote(id:String) {
        if(signed && (id in owned || id in favorites)) {
            react(id,pitch,::showEmote)
            if(pitch?.let { it.watching || it.observer } != true)session.banterAnswer(id,session.viewerSide)?.let(::botEmote)
        }
    }
    private var botJob: Job?=null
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
        botJob=viewModelScope.launch {
            delay(e.optLong("delay").coerceAtLeast(0))
            if(session.matchKey()!=asked) return@launch
            if(session.busy || page!=Page.BOARD && page!=Page.END) return@launch
            if(!lists.has(id) || known.none { it.str("id")==id }) return@launch
            bubbleJob?.cancel()
            bubble=Bubble(id,session.botRole(e),"",e.str("name"))
            bubbleJob=viewModelScope.launch { delay(2500); bubble=null }
        }
    }
    /**
     * A match this device plays a seat in runs: the pitch keeps the seat's throw (server 40),
     * so Settings shows the Throw row locked (PitchSocial.THROW_LOCKED), free again at the end.
     */
    val throwLocked get()=pitch?.let { r-> session.mode==Session.Mode.ONLINE && r.n>0 && session.kind!="over" &&
        listOf("A","B").any { side-> r.match.child("players").items(side).any { it.str("id")==r.you } } } ?: false
    /** The throw chosen in Settings, told to the pitch so every seat in its lobby shows it. */
    fun chooseThrow(level:String) {
        if(throwLocked) return
        backyard=backyard.copy(level=level);persist()
        pitch?.setThrow(level)
    }
    override fun onCleared() { counts.flush();pitch?.leave();engines.close() }
}

internal val Game.accounts get() = true
internal val Game.friends get() = true

/** An emote on screen: its id, its place (you, opponent or spectator) and who sent it. */

/** The throw the match header keeps for this member's seat (none = Standard), or null with no seat. */
fun seatThrow(r:Pitch):String? = listOf("A","B").firstNotNullOfOrNull { side->
    r.match.child("players").items(side).find { it.str("id")==r.you }
}?.let { it.str("throw").ifBlank { "standard" } }
