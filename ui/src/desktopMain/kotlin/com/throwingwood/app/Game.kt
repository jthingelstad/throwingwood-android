package com.throwingwood.app

import androidx.compose.runtime.*
import com.throwingwood.engine.*
import com.throwingwood.input.*
import com.throwingwood.pitch.*
import com.throwingwood.renderer.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlinx.coroutines.*
import java.util.UUID
import kotlin.random.Random

/**
 * The desktop game. [site] is where it plays online: null for none (the default build),
 * the loopback servers of development and tests, or [Endpoints.production], which only
 * `--production` asks for. Only a production build counts, reports its errors and obeys
 * versions.json's `steam` floor.
 */
class Game(root:File,site:Endpoints?=null,localAccounts:Boolean=false,val steam:SteamUser?=null,
           carried:EngineCatalog?=null,localCredentials:Credentials?=null) : GameCore(carried ?: EngineCatalog(),CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)),
    AutoCloseable {
    private val partition=steam?.scope(requireNotNull(site))
    /** Pointed at throwingwood.com: counts, error reports and the online floor are on. */
    val production=site?.local==false
    private val dir=if(partition==null) root else File(root,"steam/$partition")
    private var retired=false
    val drawing=PitchCanvas(engine)
    override fun drawWith(e:Engine) { drawing.use(e) }
    val controls=Controls(Source.MOUSE)
    override val checkpoints=Checkpoints(dir)
    private val settings=Checkpoints(dir,"preferences")
    private val saver=Saver(scope,::report) { write() }
    private val config=Preferences.of(if(settings.exists) settings.read() else obj())
    private var guest by mutableStateOf(config.guest.ifBlank(::randomName))
    fun shuffleName() { guest=randomName();persist() }
    /** The card's name once there is one, as on the phones: others on a pitch see this. */
    override val name get()=card.str("name",guest)
    fun randomName()=engine.call("names.roll",obj("kind" to "player","seed" to Random.nextInt(Int.MAX_VALUE))).getString("text")
    val face get()=card.str("king","day-king").let { if('-' in it)it else "$it-king" }
    val accounts=localAccounts
    var player by mutableStateOf<JSONObject?>(null)
        private set
    override val signed get()=player!=null
    override val accountId get()=player?.str("id").orEmpty()
    override fun modeAccess(mode:KubbMode)=friends && mayStart(mode)
    val friends=site!=null
    override val me get()=player ?: obj()
    override val card get()=player?.child("card") ?: obj()
    var sound by mutableStateOf(config.sound)
    val art by lazy { File(dir,"art").apply { mkdirs() } }
    private val catalogs by lazy { CatalogStore(api,art) }
    override val store get()=if(friends) catalogs else null
    private val pictures by lazy { BadgeArt(api,art,desktopVersion) { picture(it)!=null } }
    override val badgeArt get()=if(friends) pictures else null
    override val results=ResultQueue(File(dir,"results"))
    override val client="desktop"
    private var generation=0
    private fun begin() {
        prize=obj()
        clearNewBadges()
        if(friends)refreshLists()
    }
    private val transport=lazy {
        val local=requireNotNull(site)
        // Never share account cookies with another desktop build or OS vault user.
        val credentials=object:Credentials {
            val guests=Vault(File(dir,"guests"))
            var cookie:String?=null
            override fun read(key:String)=when {
                partition!=null -> guests.read("$partition/$key")
                key=="account" -> cookie
                else -> guests.read(key)
            }
            override fun put(key:String,value:String?) {
                when {
                    partition!=null -> guests.put("$partition/$key",value)
                    key=="account" -> cookie=value
                    else -> guests.put(key,value)
                }
            }
        }
        check(localCredentials==null || local.local && steam==null)
        Transport(local,localCredentials ?: credentials,desktopVersion,client="desktop")
    }
    override val api by transport
    override val hasApi get()=friends
    override val counts=Counts(production,desktopVersion,steamPlatform())
    override val reports=ErrorReporter(production,(site ?: Endpoints.debug).api+"/api/report",desktopVersion,null,
        FileTally(File(dir,"error-tally")),client=com.throwingwood.pitch.ApiNames.STEAM_CLIENT,os=com.throwingwood.pitch.steamOs()).also {
        it.isOn={ feature("errorReports") }
        it.detail={ Crumbs.shared.detail(obj("device" to "desktop")) }
    }
    val login=if(localAccounts)SteamAccount(api,steam?.tickets) else null
    var authenticating by mutableStateOf(false)
    /** The player who has just verified their email here, and so may link Steam. */
    var linkCandidate by mutableStateOf<String?>(null)
    private var making:Job?=null
    /** A replay opened from a finished game's card goes back to it. */
    var correction by mutableDoubleStateOf(config.lag)
    var reduced by mutableStateOf(config.reduced)
    var fullscreen by mutableStateOf(false)
    var padSeen by mutableStateOf(false)
    override var page by mutableStateOf(Page.PLAY)
    private val stack=mutableListOf<Page>()
    override val under get()=stack.lastOrNull {it !in accountPages}
    val overBoard get() = Page.BOARD in stack || Page.END in stack
    var initialScene="day"
    var sceneSelected:(String)->Unit={}
    var check by mutableStateOf<LatencyCheck?>(null)
    var confirmed by mutableStateOf<Confirmation?>(null)
    /** The window is in front: input counts. Another in front of it stops no match. */
    var active by mutableStateOf(true)
    /** The window is minimized: nothing is drawn, and a race against the computer waits. */
    var hidden by mutableStateOf(false)
    /** A match this player is in is not over, whatever page is open over it (the web's leave-guard). */
    val inPlay get()=(page==Page.BOARD || overBoard) && session.kind!="over" && when(session.mode) {
        Session.Mode.BACKYARD -> true
        Session.Mode.ONLINE -> pitch?.playingSide!=null
        else -> false
    }
    /** The window's close button: asked first in a match, once. True when it may close now. */
    fun mayClose(close:()->Unit):Boolean {
        if(!inPlay || check!=null || error.isNotEmpty() || confirmed?.title==phrases("Close the game?"))return true
        session.stroke.cancel()
        confirmed?.cancel?.invoke()
        confirmed=Confirmation(phrases("Close the game?"),phrases("Your match is not over."),phrases("Close"),{},close)
        return false
    }

    init {
        session.view.on=true
        session.changed={
            if(session.mode==Session.Mode.ONLINE && !session.busy)pitch?.playbackFinished()
            revision++
            // a bot's emote once the action has played (engine 3.2.1 `banter`)
            session.banter()?.let(::botEmote)
            ends()
        }
        language.restoreGuest(config.guestLanguage)
        loadCheckpoints(dir)
        localGames?.progress?.recognize(config.throws>0 || threwBefore())
        pitchOptions=config.pitchOptions
        session.pace=config.pace
        backyard=if(localGames!=null && !settings.exists)config.backyard.copy(level="easy") else config.backyard
        session.save=::saveSolo
        persist()
        Crumbs.add("screen",Counts.Event.HOME.label)
        // production asks at once (until it answers, the floor keeps the build offline); the
        // loopback builds as before, with Steam or with the rewards
        if(production || steam!=null && login!=null) scope.launch {
            while(!retired) {
                val settings=withContext(Dispatchers.IO) { runCatching {
                    JSONObject(api.file(art,"versions.json",validate={it.optInt("schema")==1}).readText())
                }.getOrNull() }
                if(!retired && settings!=null)versions=settings
                // started with no connection: asked again until there is one
                if(settings!=null || !production)break
                delay(60_000)
            }
        }
        if(production) scope.launch { while(isActive) { delay(180_000); counts.flush() } }
        if (steam!=null && login!=null && login.hasSession) restoreLogin()
    }
    fun restoreLogin() {
        val account=login ?: return
        if(authenticating || !account.hasSession)return
        authenticating=true
        scope.launch {
            try { setAccount(account.player()) }
            catch(e:CancellationException) { throw e }
            catch(_:Exception) { /* Never show cached player data before the server confirms. */ }
            finally { authenticating=false }
        }
    }
    /** Started with no connection, the session is asked about again once the pitches answer. */
    override fun findAccount() { if(steam!=null && !signed)restoreLogin() }
    /** For the language picker, which says itself when its choice was not kept. */
    internal fun saveGuestLanguage()=write()
    fun persist()=saver.save()
    private fun write() {
        settings.save(config.copy(backyard=backyard,guest=guest,sound=sound,reduced=reduced,lag=correction,guestLanguage=language.guest,pitchOptions=pitchOptions,pace=session.pace).json())
    }
    override fun push(next:Page) {
        if(page==Page.BOARD)session.stroke.cancel()
        if(next==Page.ACCOUNT && signed)loadRewards()
        if(next in collectionPages) {
            refreshLists()
            if(next==Page.LOCKER || next==Page.BADGES || next==Page.PICK)loadRewards()
        }
        stack.add(page)
        page=next
    }
    /** One of the bar's pages, with nothing under it. */
    fun tab(next:Page) {
        if(authenticating)return
        stack.clear();pitchCards.open.clear();error="";page=next
        if(next in collectionPages && next!=Page.SHOP) { refreshLists();loadRewards() }
        if(next==Page.PITCHES) {pitchSearch.clear();listPitches()}
        cameBack()
    }
    /** The end card, as soon as the board is in front: also when the game ended behind the menu. */
    private fun ends() {
        if(session.kind=="over" && !session.busy && session.mode!=Session.Mode.REPLAY && onScreen==Page.BOARD) {
            if(page==Page.PICK)stack.removeLastOrNull() // the end card closes the emote tray
            if(session.mode==Session.Mode.BACKYARD || session.mode==Session.Mode.ONLINE && pitch?.playingSide!=null)
                localGames?.progress?.finish(session.engine.minor==Supported.NEWEST)
            page=Page.END
            if(session.mode!=Session.Mode.WATCH)
                counts.add(if(session.mode==Session.Mode.ONLINE) Counts.Event.END_ONLINE else Counts.Event.END_SOLO)
            pitch?.let { keepGuestPitch(it);pitchPayment(it) }
        }
    }
    /** Signed in: the page it was done on goes, and what waited for it still waits. */
    internal fun signInDone() {if(page==Page.ACCOUNT && stack.isNotEmpty())page=stack.removeLast()}
    fun back() {
        if(authenticating)return
        if(confirmed==null && error.isEmpty()) {
            overNow?.let {over=it.from;return}
            if(page==Page.PITCH && pitchCards.back())return
        }
        afterCard=null
        when {
            error.isNotEmpty() -> error=""
            confirmed!=null -> { confirmed?.cancel?.invoke();confirmed=null }
            check!=null -> check=null
            gift!=null -> giftChosen(gift!!,null)
            page==Page.BOARD && meter?.back()==true -> Unit
            page==Page.BOARD && closeCard!=null -> closeCard?.invoke()
            page==Page.BOARD -> {session.stroke.cancel();push(Page.MENU)}
            page==Page.END || page==Page.LOBBY -> home()
            else -> { page=stack.removeLastOrNull() ?: Page.PLAY;cameBack();ends() }
        }
    }
    /** The gift card, over the home only, never a match. */
    val gift get()=if(page==Page.PLAY && signed)giftView() else null
    /** The home again, or the window. */
    fun cameBack() { if(page==Page.PLAY)loadNews() }
    fun home() {
        localGames?.abandon()
        making?.cancel()
        quietEmotes()
        prize=obj()
        clearNewBadges()
        busy=false
        afterCard=null;linkCandidate=null
        leavePitch()
        controls.reset()
        stack.clear()
        page=Page.PLAY
        cameBack()
    }
    fun chooseScene(select:(String)->Unit) {
        initialScene=if(page==Page.MENU)session.scene else backyard.scene
        sceneSelected=select
        push(Page.SCENES)
    }
    internal fun openLocal(work:()->Unit)=attempt { begin(); work() }
    fun play(resume:Boolean=saveExists) {
        if(localGames?.let { !resume || it.saved(KubbMode.KUBB) }==true)return startLocal(LocalGames.Target.KUBB,resume)
        attempt {
            home()
            begin()
            val options=if(resume) checkpoints.read() else yard.options(name)
            if(resume && droppedOld(options))return@attempt
            // a kept match carries on on the engine it was made on; a new one is the newest's
            if(resume) useEngine(engines.engineFor(options.str("engine")))
            session.open(Session.Mode.BACKYARD,options,options.str("level",yard.level))
            if(!resume) { counts.add(Counts.Event.START_SOLO); counts.scene(session.scene); counts.opponent(backyard.b.first()) }
            page=if(session.kind=="over")Page.END else Page.BOARD
        }
    }
    fun finishReplay() {
        if(leavePitchReplay())return
        session.abandon()
        session.open(Session.Mode.BACKYARD,session.track)
        page=Page.END
    }
    fun replayLocal(t:JSONObject) {
        val back=page==Page.END && session.mode==Session.Mode.BACKYARD
        home()
        replayReturn=back
        useEngine(engines.engineFor(t.str("engine")))
        session.open(Session.Mode.REPLAY,t)
        page=Page.BOARD
    }
    fun practice(scene:String=backyard.scene) {
        if(localGames!=null)return startLocal(LocalGames.Target.PRACTICE,scene=scene)
        attempt {
            home()
            begin()
            session.open(Session.Mode.PRACTICE,obj("scene" to scene),backyard.level)
            counts.add(Counts.Event.START_PRACTICE); counts.scene(scene)
            page=Page.BOARD
        }
    }
    fun attempt(block:()->Unit) {
        try { block() }
        catch(e:NotCarried) { error=EngineWords.OLD_REPLAY }
        // what the engine says of itself is for the report, never for a player
        catch(e:EngineException) { report(e); error="The game couldn’t make that move." }
        catch(e:Exception) { report(e); error=e.message ?: "Could not open the game." }
    }

    fun pressed(time:Double) = session.tap(time,correction)
    /** What a control of [source] would do now: throw, skip or move around a menu. */
    /** A solo race waits for GO ON, over the board. */
    val held get()=page==Page.BOARD && session.raceHeld
    fun context(source:Source,seconds:Double)=when {
        check!=null && !check!!.done(seconds) -> Context.PITCH
        check!=null || confirmed!=null || error.isNotBlank() || held -> Context.MENU
        source==Source.KEYBOARD && controls.select!=null && page==Page.BOARD -> Context.MENU
        else -> controls.context(this)
    }
    fun press(p:Press) {
        if (!active) return
        if (p.source.glyphs!=null) padSeen=true
        if(controls.source!=p.source && page==Page.BOARD && session.ready) controls.clear?.invoke()
        controls.source=p.source
        val context=context(p.source,p.seconds)
        val overlay=check!=null || confirmed!=null || error.isNotBlank() || held
        if(!overlay && controls.closesMoves(this,p)) return
        val event=p.resolve(context) ?: return
        if(check!=null && context==Context.PITCH) {
            when(event.action) {
                Action.THROW -> check?.tap(p.seconds)
                Action.BACK,Action.MENU -> back()
                else -> Unit
            }
            return
        }
        when(event.action) {
            Action.BACK -> back()
            Action.MENU -> if(!overlay) controls.menu(this)
            Action.SELECT -> if(!overlay && page==Page.BOARD && meter?.aiming!=null)meter?.choose() else {
                val selected=controls.select
                if(selected==null) { if(page!=Page.BOARD || session.local || overlay)controls.move(Direction.FORWARD) }
                else {
                    if(page==Page.BOARD && session.ready)controls.clear?.invoke()
                    attempt(selected)
                }
            }
            Action.NEXT,Action.PREVIOUS -> {
                val next=event.action==Action.NEXT
                if(pickTurn?.invoke(next)!=true && controls.scrollPage?.invoke(next)!=true && (overlay || overNow!=null || !turnTab(next)))
                    controls.move(if(next)Direction.FORWARD else Direction.BACKWARD)
            }
            // The arrows and the left stick move a penalty kubb; the d-pad and Tab keep focus.
            Action.FOCUS -> if(!overlay && page==Page.BOARD && meter?.nudge(event.direction)==true)Unit else if(overlay || page!=Page.BOARD || p.control !in listOf(Control.ARROWS,Control.LEFT_STICK) ||
                !controls.placePenalty(session,event.direction)) controls.move(event.direction)
            else -> attempt { controls.play(this,event) }
        }
    }
    override fun enabled(key:String)=friends && super.enabled(key)

    fun setAccount(account:JSONObject?) {
        if(retired)return
        // (a guest who signs in keeps the place they came with)
        if(pitch?.modePitch==true && signed && account?.str("id")!=accountId)home()
        generation++
        forgetRewards()
        player=account
        language.load(account)
        selected=obj()
        toast="";busy=false
        if(!signed) {
            if(page in collectionPages || page==Page.EDIT || page==Page.GAMES)home()
            return
        }
        refreshLists()
        retryResults()
        findGames()
        loadRewards()
        loadNews()
    }
    fun runTask(show:Boolean=true,work:suspend ()->Unit) {
        val started=generation
        scope.launch {
            if(show)busy=true
            try { work() }
            catch(e:CancellationException) { throw e }
            catch(e:Exception) {
                report(e)
                if(started==generation && show)error="Could not finish. Please try again."
            }
            finally {
                if(started==generation && show)busy=false
                refreshPlayer()
            }
        }
    }
    /** Signing in, one thing at a time: nothing else about the account is done meanwhile. */
    internal fun signingIn(work:suspend ()->Unit) {
        if(authenticating)return
        authenticating=true
        scope.launch { try { work() } finally { refreshPlayer();authenticating=false } }
    }
    override suspend fun beforeRewards() {
        val settings=withContext(Dispatchers.IO) {
            runCatching { JSONObject(api.file(art,"versions.json",validate={it.optInt("schema")==1}).readText()) }.getOrNull()
        }
        if(settings!=null)versions=settings
    }
    override fun requestEnded(failure:Exception?)=refreshPlayer()
    override fun sameAccount():()->Boolean { val started=generation; return { started==generation } }
    /** The same player with the card just saved: nothing else of theirs changes. */
    internal fun cardSaved(account:JSONObject) { if(account.str("id")==accountId)player=account }
    internal fun accountSaved(account:JSONObject)=cardSaved(account)
    /** The throw level this device plays with, from Settings. */
    fun chooseThrow(level:String) {
        if(throwLocked)return
        backyard=backyard.copy(level=level);persist()
        pitch?.setThrow(level)
    }
    /** A game of the list, by its tag: its replay, the record of a game having no page here. */
    fun openGame(tag:String)=runTask {
        val owner=accountId
        val result=tagRecord(tag.removePrefix("#").uppercase())
        if(owner!=accountId || page!=Page.GAMES)return@runTask
        val replay=result.child("replay")
        if(!replay.has("start") && !replay.has("setup"))error="Replay unavailable." else attempt { replayLocal(replay.put("names","check")) }
    }
    fun refreshPlayer() {
        if(login?.hasSession==false && signed)setAccount(null)
    }
    fun make() {
        if(busy || !friends)return
        beforeHosting { makeQuickPitch() }
    }
    private fun makeQuickPitch() {
        busy=true
        making=scope.launch {
            try {
                val response=api.send("pitches","POST",obj("quick" to true,"name" to JSONObject.NULL,"scene" to backyard.scene))
                join(response.child("pitch").getString("code"),make=true)
            } catch(e:CancellationException) { throw e }
            catch(e:Exception) { error="The game could not be made. Try again in a moment." }
            finally { busy=false; refreshPlayer() }
        }
    }
    override fun showPage(p:Page) { stack.clear();pitchCards.open.clear(); page=p }
    /** A build with no site plays no one; the loopback servers of development and tests are always open. */
    override fun onlineRefusal()=when {
        !friends -> UNAVAILABLE
        !production -> null
        else -> super.onlineRefusal()
    }
    /** Steam's floor: without a `steam` block it can read, a production build stays offline. */
    override fun online()=ReleaseSettings.steamOnline(versions,desktopVersion)
    override fun matchBegins(r:Pitch,watch:Boolean)=begin()
    override fun pitchChanged(r:Pitch)=refreshPlayer()
    override fun startAgain(r:Pitch)=attempt { r.start(stamp()) }
    override fun close() {
        if(retired)return
        retired=true
        active=false
        counts.flush()
        matchEnd.clear()
        generation++
        pitch?.leave()
        scope.cancel()
        if(transport.isInitialized())api.retire()
        player=null
        chips=obj(); badges=obj(); emotes=obj(); selected=obj(); prize=obj()
        engines.close()
    }
}

data class Confirmation(val title:String,val detail:String,val label:String,val cancel:()->Unit,val yes:()->Unit)

/** The error reports' day and count (ErrorReporter's daily cap), in one small file. */
class FileTally(file:File):ErrorTally {
    private val store=Checkpoints(file.parentFile,file.name)
    private fun read()=runCatching { store.read() }.getOrNull() ?: obj()
    override fun day()=read().optString("day").ifEmpty { null }
    override fun count()=read().optInt("count")
    override fun set(day:String,count:Int) { runCatching { store.save(obj("day" to day,"count" to count)) } }
}
