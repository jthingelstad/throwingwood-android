package com.throwingwood.app

import com.throwingwood.pitch.Counts.Event

import android.app.Application
import android.net.Uri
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
/** Ties the [Game] to the activity's ViewModel: its scope, and its end when the activity is finished. */
class GameModel(context: Application): AndroidViewModel(context) {
    val game=Game(context,viewModelScope)
    override fun onCleared() { game.close() }
}

class Game(val context: Application,scope:CoroutineScope):
    GameCore(EngineCatalog(context.assets,AndroidBuild.VERSION_NAME),scope) {
    val controls=Controls(com.throwingwood.input.Source.TOUCH)
    val local=AndroidBuild.DEBUG || localDevice()
    /** A release build on a device, never a test run: the counts and error reports send only from one. */
    private val sends=!local && runCatching { Class.forName("androidx.test.runner.AndroidJUnitRunner") }.isFailure
    override val counts=Counts(sends,AndroidBuild.VERSION_NAME,"Android")
    override val api = Transport(if(local) Endpoints.debug else Endpoints.production,Vault(context),AndroidBuild.VERSION_NAME,AndroidBuild.BETA)
    override val reports=ErrorReporter(sends,api.endpoints.api+"/api/report",AndroidBuild.VERSION_NAME,
        AndroidBuild.VERSION_CODE.toString(),Crashes.tally(context)).also {
        it.isOn={ feature("errorReports") }
    }
    val files = context.noBackupFilesDir
    val art = File(files,"art").apply { mkdirs() }
    private var canvas:PitchCanvas?=null
    /** Made the first time the board or a preview draws, from the board's engine. */
    val drawing get()=canvas ?: PitchCanvas(session.engine).also { canvas=it }
    override fun drawWith(e:Engine) { canvas?.use(e) }
    var draftName by mutableStateOf("")
    var draftMode by mutableStateOf("quick")
    var draftPin by mutableStateOf("")
    var draftScene by mutableStateOf("")
    private var shownPage by mutableStateOf(Page.PLAY)
    /** The page shown; each change is an error report's `screen` breadcrumb. */
    override var page:Page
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
    var guest by mutableStateOf(randomName())
    var sound by mutableStateOf(true)
    var haptics by mutableStateOf(true)
    var reduced by mutableStateOf(false)
    var left by mutableStateOf(false)
    var account by mutableStateOf(obj())
    var pitches by mutableStateOf(obj())
    var games by mutableStateOf(obj())
    var detail by mutableStateOf(obj())
    // A group transfer can enter another lobby before its pitch record arrives.
    val lobbyFallback get()=if(detail.str("code")==pitch?.code)detail.str("scene","day") else "day"
    var lookup by mutableStateOf(obj())
    override val store=CatalogStore(api,art)
    override val badgeArt=BadgeArt(api,art,"${AndroidBuild.VERSION_NAME}+${AndroidBuild.VERSION_CODE}") { picture(it)!=null }
    var receipt by mutableStateOf("")
    var code by mutableStateOf("")
    var sceneSelected: (String)->Unit = {}
    private var settingsLoaded=false
    private var openingLink:Uri?=null
    var pendingPitch by mutableStateOf("")
    var display by mutableStateOf(false)
    var sheet by mutableStateOf(obj())
    var loaded by mutableStateOf(false)
    override val checkpoints = Checkpoints(files)
    override val results = ResultQueue(files,"result-")
    override val client = "android"
    private val claims by lazy { GuestClaims(api.vault) }
    /** Gifts the api gave and this player has not seen (API.md "Gifts"), for the card over the home. */
    var gifts by mutableStateOf<List<JSONObject>>(emptyList())
    var giftBalance by mutableStateOf<Int?>(null)
    private val giftAsks=GiftAsks { android.os.SystemClock.elapsedRealtime() }
    override val signed get() = account.has("id")
    /** Whose games these are. Known without a signal too, while [signed] waits for the account. */
    override val accountId get() = account.str("id").ifEmpty { api.owner }
    override fun modeAccess(mode:KubbMode)=friends && mayStart(mode)
    override val card get() = account.child("card")
    override val name get() = card.str("name",guest)
    val face get() = card.str("king","day-king").let { if ('-' in it) it else "$it-king" }
    fun randomName()=engine.call("names.roll",obj("kind" to "player","seed" to Random.nextInt(Int.MAX_VALUE))).getString("text")
    private val configKey=stringPreferencesKey("settings")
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
    init {
        ErrorMoment.start(context)
        session.acted={ Crumbs.add("play",it) }
        Crumbs.add("screen",screenOf(page))
        reports.detail=::errorDetail
        Crashes.install(context,AndroidBuild.VERSION_NAME,AndroidBuild.VERSION_CODE.toString(),{ session.engine.version },{ errorMode() },::errorDetail)
        if(!local)scope.launch {while(isActive){delay(180000);counts.flush()}}
        session.changed={
            // a player's controls held back by its own playback, and the next action waiting
            if(session.mode==Session.Mode.ONLINE && !session.busy)pitch?.playbackFinished()
            revision++
            // a bot's emote once the action has played (engine 3.2.1 `banter`)
            session.banter()?.let(::botEmote)
            if (session.kind=="over" && !session.busy && session.mode!=Session.Mode.REPLAY && page==Page.BOARD) {
                if(session.mode==Session.Mode.BACKYARD || session.mode==Session.Mode.ONLINE && pitch?.playingSide!=null)
                    localGames?.progress?.finish(session.engine.minor==Supported.NEWEST)
                page=Page.END
                counts.add(if(session.mode==Session.Mode.ONLINE)Event.END_ONLINE else Event.END_SOLO)
                if (session.mode==Session.Mode.ONLINE) {
                    val r=pitch
                    if(!signed && r!=null && !r.observer) api.vault.read("pitch.${r.code}.player.key")?.let { key->
                        val proof="throwing-wood seat ${r.code} ${r.n} $key".encodeToByteArray().sha()
                        claims.keep(r.code,r.n,proof)
                    }
                    refreshAccount()
                    if(r!=null) pitchPayment(r)
                }
            }
        }
        loadCheckpoints(files)
        session.save=::saveSolo
        scope.launch {
            val saved=runCatching { JSONObject(context.preferences.data.first()[configKey] ?: "{}") }.getOrDefault(obj())
            val config=Preferences.of(saved)
            language.deviceChanged(context.resources.configuration.locales.toLanguageTags().split(','))
            language.restoreGuest(config.guestLanguage)
            localGames?.progress?.recognize(saveExists || config.throws>0 || api.signedIn)
            throwsMade=config.throws
            guest=config.guest.ifEmpty { guest }
            sound=config.sound
            haptics=config.haptics
            reduced=config.reduced
            left=config.left
            backyard=if(localGames!=null && !saved.has("level"))config.backyard.copy(level="easy") else config.backyard
            session.reduced=reduced
            loaded=true
            launch { keepAlertLanguage() }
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
    internal suspend fun saveGuestLanguage() {
        val setting=language.guest
        context.preferences.edit { data ->
            val prefs=JSONObject(data[configKey] ?: "{}")
            if(setting==null)prefs.remove("guestLanguage") else prefs.put("guestLanguage",setting)
            data[configKey]=prefs.toString()
        }
    }
    fun persist() {
        val data=Preferences(backyard,guest,sound,reduced,throwsMade,haptics,left,guestLanguage=language.guest).json()
        session.reduced=reduced
        scope.launch { context.preferences.edit { it[configKey]=data.toString() } }
    }
    override fun requestEnded(failure:Exception?) {
        if (failure is Refusal && failure.status==401 && !api.signedIn) clearAccount()
    }
    fun runTask(show:Boolean=true, work: suspend () -> Unit) {
        scope.launch {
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
            is Refusal -> AccountWords.of(e){phrases(it)} ?: when(e.status) {
                401 -> "Sign in to continue."
                404 -> "That link or code is no longer available."
                429 -> "Slow down and try again."
                else -> phrases(e.payload.str("error","Try again").title())+". "+e.payload.strings("suggestions").joinToString()
            }
            is java.io.IOException -> NO_CONNECTION
            is EngineException -> "The game couldn’t make that move."
            is NotCarried -> EngineWords.OLD_REPLAY
            else -> "Something went wrong. Please try again."
        }
        // the type and where, never the message: it can quote what the player typed
        android.util.Log.w("ThrowingWood",e.javaClass.simpleName+" "+ErrorReport.frames(e).take(3).joinToString(" "))
        report(e)
    }
    override fun push(next:Page) {
        if(page==Page.BOARD && session.usesHand)session.stroke.cancel()
        if(next in collectionPages)refreshLists()
        if(next==Page.MAKE) {
            draftScene=backyard.scene;draftName="";draftMode=if(signed)"open" else "quick";draftPin=""
        }
        error=""; pages.add(page); page=next }
    fun tab(next: Page) {
        pages.clear(); error=""; page=next
        when(next) {
            Page.PITCHES -> { findAccount(); listPitches() }
            Page.LOCKER,Page.BADGES,Page.YOU -> refreshAccount()
            Page.PLAY -> cameBack()
            else -> findAccount()
        }
    }
    fun back() {
        error="";afterCard=null
        when (page) {
            Page.BOARD -> {session.stroke.cancel();push(Page.MENU)}
            Page.LOBBY,Page.END -> home()
            else -> {
                page=pages.removeLastOrNull() ?: Page.PLAY
                if(page==Page.BOARD && session.mode==Session.Mode.ONLINE && session.kind=="over" && !session.busy) { page=Page.END; pitch?.let(::pitchPayment) }
                if(page==Page.PLAY)cameBack()
            }
        }
    }
    fun home() {
        localGames?.abandon()
        controls.reset()
        leavePitch(); display=false;afterCard=null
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
        if(localGames!=null)return startLocal(LocalGames.Target.PRACTICE,scene=scene)
        home()
        runTask {
            session.open(Session.Mode.PRACTICE,obj("scene" to scene),backyard.level)
            counts.add(Event.START_PRACTICE);counts.scene(scene)
            tab(Page.BOARD)
        }
    }
    internal fun openLocal(work:()->Unit) {
        prize=obj(); receipt="";clearNewBadges()
        runTask { work() }
    }
    fun play(resume:Boolean=saveExists) {
        if(localGames?.let { !resume || it.saved(KubbMode.KUBB) }==true)return startLocal(LocalGames.Target.KUBB,resume)
        home(); prize=obj(); receipt="";clearNewBadges()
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
    fun finishReplay(){
        if(replayReturn) {
            session.abandon()
            session.open(Session.Mode.BACKYARD,session.track)
            tab(Page.END)
        } else home()
    }
    fun replayLocal(t:JSONObject)=replay(t)
    fun replay(t:JSONObject=if(session.mode==Session.Mode.REPLAY)currentReplay else session.track) {
        if(session.mode!=Session.Mode.REPLAY)replayReturn=page==Page.END && session.mode==Session.Mode.BACKYARD
        // on the engine it was recorded with; one this build does not carry is a record only
        val recorded=try { engines.engineFor(t.str("engine")) } catch(e:NotCarried) { error=EngineWords.OLD_REPLAY; return }
        currentReplay=t
        useEngine(recorded)
        session.open(Session.Mode.REPLAY,t)
        tab(Page.BOARD)
    }
    fun clearAccount() {
        if(pitch?.modePitch==true)home()
        forgetRewards()
        account=obj(); language.load(null); games=obj(); pitches=obj()
        gifts=emptyList(); giftBalance=null; giftAsks.forget()
        api.vault.put("push",null)
    }
    /** Signed in on this phone, but the account could not be read: the app was opened with no
     *  signal. Asked again when the app or a tab comes back, or it looks signed out until the
     *  next launch. */
    fun findAccount() { if(settingsLoaded && api.signedIn && !signed) refreshAccount() }
    fun refreshAccount() {
        refreshLists()
        if (!api.signedIn || !enabled("accounts")) return
        val read=language.beginRead()
        runTask(false) {
            account=api.send("account").child("account")
            language.load(account,read)
            findGames()
            retryResults(); loadRewards(); loadNews()
            if(claims.send(account.str("id")) { api.send("account/claim","POST",it) }>0)loadRewards()
        }
    }
    /** The app is in front again: what a return asks for. */
    fun cameBack() { findAccount(); loadNews(); if(signed)retryResults() }
    /** Asks for gifts not yet seen (it pays any that are due), signed in: as the account is
     *  heard, and when the player comes back to the app or the home ([GiftAsks]). Not while a
     *  card waits or shows. A failed call shows nothing and never holds up the home. */
    private fun loadNews() {
        if (!signed || !enabled("badges")) return
        if (Gifts.needsCatalog(gifts)) refreshLists()
        val whose=accountId
        if (giftView()!=null || !giftAsks.begin(whose)) return
        runTask(false) {
            var answered=false
            try {
                val answer=api.send("account/news")
                answered=true
                if (accountId!=whose) return@runTask
                val list=Gifts.of(answer)
                giftBalance=if(answer.opt("balance") is Number) answer.optInt("balance") else null
                gifts=list
                if (list.isEmpty()) return@runTask
                if (Gifts.needsCatalog(list)) refreshLists()
                loadRewards()
            } finally { giftAsks.end(whose,answered) }
        }
    }
    /** What the gift card shows now, or null. A gift with an emote waits for the catalog. */
    fun giftView()=Gifts.view(gifts,catalog.has("emotes"),{ id-> known.any { it.str("id")==id } },
        shop=enabled("emotes") && (enabled("chips") || chips.optBoolean("preview")),locker=enabled("emotes"))
    /** Either button or back: every gift the card showed is seen, on every device. */
    fun giftChosen(view:Gifts.View,go:Gifts.Go?) {
        // one held back for its emote stays, to show when it can
        gifts=gifts.filterNot { it.str("id") in view.ids }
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
            if(cursor.isNotBlank()) result.put("pitches",JSONArray(PitchList.append(pitches.items("pitches"),result.items("pitches"))))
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
            detail=pitchRecord(id)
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
        runTask { lookup=tagRecord(id); push(Page.LOOKUP) }
    }
    fun link(uri:Uri?) {
        if (uri?.scheme!="https" || uri.host !in listOf("play.throwingwood.com","throwingwood.com")) return
        if (!settingsLoaded) { openingLink=uri; return }
        val path=uri.pathSegments
        if(path.size!=2) return
        // a notice for the pitch this player is on: its match, or its lobby, with nothing to leave
        val here=pitch
        if(here!=null && path.first()=="p" && path.last()==here.code && uri.fragment==null) {
            if(uri.getQueryParameter("from")=="push")counts.add(Event.PUSH_OPENED)
            if(page !in listOf(Page.BOARD,Page.END,Page.LOBBY))
                tab(if(here.n<1 || session.mode!=Session.Mode.ONLINE)Page.LOBBY else if(session.kind=="over" && !session.busy)Page.END else Page.BOARD)
            return
        }
        if(page==Page.BOARD || pitch!=null) { pendingPitch=uri.toString();return }
        when(path.first()) {
            "p" -> if(Transport.validCode(path.last()) && uri.getQueryParameter("from")=="push") {
                // a pitch you follow: its lobby, as a player
                counts.add(Event.PUSH_OPENED)
                runTask {
                    val declared=uri.getQueryParameter("variant")
                    val mode=declared?.let {KubbMode.of(it,uri.getQueryParameter("game").orEmpty())}
                    if(declared!=null && (mode==null || mode==KubbMode.MANY))error=ModePitch.UPDATE
                    else if(!accountKnown() && mode!=null)error=NO_CONNECTION
                    // signed out since: its card, which offers to sign in
                    else if(mode!=null && !signed)openCode(path.last(),true)
                    else openInvitation(path.last(),requireMode=mode)
                }
            } else if(Transport.validCode(path.last())) runTask {
                val n=uri.fragment?.toIntOrNull()
                val code=path.last()
                val mode=uri.getQueryParameter("variant")
                val expected=mode?.let {KubbMode.of(it,uri.getQueryParameter("game").orEmpty())}
                if(mode!=null && (expected==null || expected==KubbMode.MANY || localGames==null)) {
                    error=ModePitch.UPDATE
                    return@runTask
                }
                if(localGames!=null && n==null) {
                    when(val target=stagedLink(code,requiresBaseball=mode!=null)) {
                        is SharedLink.Replay -> watch(target.data)
                        is SharedLink.Record -> {
                            val p=target.data
                            val actual=KubbMode.of(p.str("variant","kubb"),p.str("game"))
                            if(actual==null || expected!=null && actual!=expected || actual!=KubbMode.KUBB && !actual.validRecord(p))
                                error=ModePitch.UPDATE
                            else {detail=p;push(Page.PITCH)}
                        }
                    }
                    return@runTask
                }
                val r=api.replay(code,n,expected?.variant ?: "any")
                if(expected!=null && expected.variant.orEmpty()!=r.str("variant"))error=ModePitch.UPDATE
                else if(n!=null || r.optBoolean("sealed"))watch(r.child("replay")) else pitchCard(code)
            }
            "t" -> byTag(path.last())
        }
    }
    override fun showPage(p:Page)=tab(p)
    /** Only the Play build has a store to update from; a Preview is never locked out. */
    override fun online()=if(context.packageName=="com.throwingwood.app" &&
        ReleaseSettings.onlineUpdate(versions,AndroidBuild.VERSION_NAME)!=null) ReleaseSettings.Online.UPDATE else ReleaseSettings.Online.OPEN
    override fun joined(r:Pitch,watch:Boolean,make:Boolean) { code=r.code }
    override fun startAgain(r:Pitch)=runTask { r.start(stamp()) }
    /** The throw chosen in Settings, told to the pitch so every seat in its lobby shows it. */
    fun chooseThrow(level:String) {
        if(throwLocked) return
        backyard=backyard.copy(level=level);persist()
        pitch?.setThrow(level)
    }
    fun close() { counts.flush();pitch?.leave();engines.close() }
}

internal val Game.accounts get() = true
internal val Game.friends get() = true

/** An emote on screen: its id, its place (you, opponent or spectator) and who sent it. */
