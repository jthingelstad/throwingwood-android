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

class Game(root:File,localPitches:Endpoints?=null,localAccounts:Boolean=false,val steam:SteamUser?=null,
           carried:EngineCatalog?=null) : AutoCloseable {
    private val partition=steam?.scope(requireNotNull(localPitches))
    private val dir=if(partition==null) root else File(root,"steam/$partition")
    private var retired=false
    /** Every engine this build carries (docs/ENGINES.md); each its own Lua state, an older one made when a match needs it. */
    val engines=carried ?: EngineCatalog()
    /** The newest engine: new solo, practice and local matches, the lobby's reducers. */
    val engine=engines.engine()
    val session=Session(engine)
    val drawing=PitchCanvas(engine)
    /** The board plays and draws from [e]: the newest, or a pitch's, kept match's or replay's own. */
    fun useEngine(e:Engine) { session.use(e); drawing.use(e) }
    val scenes=engine.call("scenes").items("scenes")
    val controls=Controls(Source.MOUSE)
    private val checkpoints=Checkpoints(dir)
    private val settings=Checkpoints(dir,"preferences")
    private val config=if(settings.exists) settings.read() else obj()
    val name=config.str("guest").ifBlank {
        engine.call("names.roll",obj("kind" to "player","seed" to Random.nextInt(Int.MAX_VALUE))).getString("text")
    }
    val face="day-king"
    val accounts=localAccounts
    var player by mutableStateOf<JSONObject?>(null)
        private set
    val signed get()=player!=null
    val friends=localPitches!=null
    val card get()=player?.child("card") ?: obj()
    var chips by mutableStateOf(obj())
    var badges by mutableStateOf(obj())
    var emotes by mutableStateOf(obj())
    var selected by mutableStateOf(obj())
    var prize by mutableStateOf(obj())
    var lists by mutableStateOf(Catalogs())
    var pickTurn:((Boolean)->Boolean)?=null
    var toast by mutableStateOf("")
    var bubble by mutableStateOf<Bubble?>(null)
    var sound by mutableStateOf(config.optBoolean("sound",true))
    val art by lazy { File(dir,"art").apply { mkdirs() } }
    private val store by lazy { CatalogStore(api,art) }
    private val results=File(dir,"results")
    private val submitting=mutableSetOf<String>()
    private var bubbleJob:Job?=null
    private var rewardsJob:Job?=null
    private var generation=0
    private var before:Set<String>?=null
    val newBadges get()=before?.let { old-> earned().filterNot { it.key() in old } }.orEmpty()
    private fun earned()=badges.items("badges").filter { it.str("level").isNotEmpty() }
    private fun JSONObject.key()=str("id")+"-"+str("level")
    private fun begin() {
        prize=obj()
        before=if(badges.has("badges"))earned().map { it.key() }.toSet() else null
        if(friends)refreshLists()
    }
    var busy by mutableStateOf(false)
    var pitch by mutableStateOf<Pitch?>(null)
        private set
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private val transport=lazy {
        val local=requireNotNull(localPitches).also { require(it.local) }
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
        Transport(local,credentials,desktopVersion,client="desktop")
    }
    val api by transport
    val login=if(localAccounts)SteamAccount(api,steam?.tickets) else null
    var authenticating by mutableStateOf(false)
    var editingAccount=false
    private var making:Job?=null
    fun replayBot():String?=null
    var revision by mutableIntStateOf(0)
    var backyard by mutableStateOf(Backyard(config.str("scene","day"),config.str("level","standard"),
        config.str("opening","2-4-6"),config.str("raising","hand"),config.str("wind","off"),
        config.optBoolean("togo",true),config.strings("a"),config.strings("b").ifEmpty { listOf("beginner") },
        stacking=config.optBoolean("stacking")))
    var saveExists by mutableStateOf(checkpoints.exists)
    var correction by mutableDoubleStateOf(config.num("lag").coerceIn(0.0,.25))
    var reduced by mutableStateOf(config.optBoolean("reduced"))
    var fullscreen by mutableStateOf(false)
    var padSeen by mutableStateOf(false)
    var page by mutableStateOf(Page.PLAY)
    private val stack=mutableListOf<Page>()
    val overBoard get() = Page.BOARD in stack
    var initialScene="day"
    var sceneSelected:(String)->Unit={}
    var error by mutableStateOf("")
    var check by mutableStateOf<LatencyCheck?>(null)
    var botMenu by mutableStateOf<BotOptions?>(null)
    var confirmed by mutableStateOf<Confirmation?>(null)
    var active by mutableStateOf(true)

    init {
        session.changed={
            if(session.mode==Session.Mode.ONLINE && !session.busy)pitch?.playbackFinished()
            revision++
            // a bot's emote once the action has played (engine 3.2.1 `banter`)
            session.banter()?.let(::botEmote)
            if(session.kind=="over" && !session.busy && page==Page.BOARD) {
                page=Page.END
                pitch?.let { payment(it) }
            }
        }
        session.save={ track ->
            if(!track.has("uuid")) track.put("uuid",UUID.randomUUID().toString()).put("level",backyard.level)
                .put("owner",player?.str("id").orEmpty()).put("bot",backyard.b.first())
            if(track.optBoolean("done")) {
                val owner=track.str("owner")
                if(accounts && owner.isNotBlank() && !track.optBoolean("submitted") && track.str("uuid").matches(Regex("[a-f0-9-]{36}"))) {
                    track.put("submitted",true)
                    Checkpoints(results,track.str("uuid")).save(obj("owner" to owner,
                        "g" to SoloGame.message(track,track.str("engine").ifEmpty { engine.version },"desktop")))
                    retryResults()
                }
                checkpoints.clear()
            } else checkpoints.save(track)
            saveExists=checkpoints.exists
        }
        persist()
        if (steam!=null && login!=null) {
            scope.launch {
                val settings=runCatching {
                    JSONObject(api.file(art,"versions.json",validate={it.optInt("schema")==1}).readText())
                }.getOrNull()
                if(!retired && settings!=null)versions=settings
            }
            if(login.hasSession) restoreLogin()
        }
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
    fun persist() {
        val b=backyard
        settings.save(obj("guest" to name,"scene" to b.scene,"level" to b.level,"opening" to b.opening,
            "raising" to b.raising,"wind" to b.wind,"togo" to b.togo,"stacking" to b.stacking,"a" to JSONArray(b.a),
            "b" to JSONArray(b.b),"lag" to correction,"sound" to sound,"reduced" to reduced))
    }
    fun push(next:Page) {
        if(page==Page.BOARD)session.stroke.cancel()
        if(next==Page.ACCOUNT && signed)loadRewards()
        if(next in collectionPages) {
            refreshLists()
            if(next==Page.LOCKER || next==Page.BADGES || next==Page.PICK)loadRewards()
        }
        stack.add(page)
        page=next
    }
    fun back() {
        if(authenticating)return
        when {
            botMenu!=null -> botMenu=null
            confirmed!=null -> { confirmed?.cancel?.invoke();confirmed=null }
            check!=null -> check=null
            error.isNotEmpty() -> error=""
            page==Page.BOARD -> push(Page.MENU)
            page==Page.END || page==Page.LOBBY || page==Page.MAKE -> home()
            else -> page=stack.removeLastOrNull() ?: Page.PLAY
        }
    }
    fun home() {
        making?.cancel()
        botJob?.cancel()
        bubbleJob?.cancel()
        bubble=null
        prize=obj()
        before=null
        busy=false
        pitch?.leave()
        pitch=null
        session.gate={true}
        session.allowed={true}
        session.hurry={false}
        session.commit={_,_->}
        session.held={}
        session.abandon()
        useEngine(engine)
        controls.reset()
        stack.clear()
        page=Page.PLAY
    }
    fun chooseScene(select:(String)->Unit) {
        initialScene=if(page==Page.MENU)session.scene else backyard.scene
        sceneSelected=select
        push(Page.SCENES)
    }
    fun play(resume:Boolean=saveExists) = attempt {
        home()
        begin()
        val options=if(resume) checkpoints.read() else backyard.options(name)
        // a kept match carries on on the engine it was made on; a new one is the newest's
        if(resume) useEngine(engines.engineFor(options.str("engine")))
        session.open(Session.Mode.BACKYARD,options,options.str("level",backyard.level))
        page=if(session.kind=="over")Page.END else Page.BOARD
    }
    fun practice(scene:String=backyard.scene) = attempt {
        home()
        begin()
        session.open(Session.Mode.PRACTICE,obj("scene" to scene),backyard.level)
        page=Page.BOARD
    }
    fun attempt(block:()->Unit) {
        try { block() }
        catch(e:NotCarried) { error=EngineWords.OLD_REPLAY }
        catch(e:Exception) { error=e.message ?: "Could not open the game." }
    }

    fun pressed(time:Double) = session.tap(time,correction)
    fun press(p:Press) {
        if (!active) return
        if (p.source.glyphs!=null) padSeen=true
        if(controls.source!=p.source && page==Page.BOARD && session.ready) controls.clear?.invoke()
        controls.source=p.source
        val context=when {
            check!=null && !check!!.done(p.seconds) -> Context.PITCH
            botMenu!=null || check!=null || confirmed!=null || error.isNotBlank() -> Context.MENU
            p.source==Source.KEYBOARD && controls.select!=null && page==Page.BOARD -> Context.MENU
            else -> controls.context(this)
        }
        val event=p.resolve(context) ?: return
        if(check!=null && context==Context.PITCH) {
            when(event.action) {
                Action.THROW -> check?.tap(p.seconds)
                Action.BACK,Action.MENU -> back()
                else -> Unit
            }
            return
        }
        val overlay=botMenu!=null || check!=null || confirmed!=null || error.isNotBlank()
        when(event.action) {
            Action.BACK -> back()
            Action.MENU -> if(!overlay) controls.menu(this)
            Action.SELECT -> {
                val selected=controls.select
                if(selected==null)controls.move(Direction.FORWARD)
                else {
                    if(page==Page.BOARD && session.ready)controls.clear?.invoke()
                    attempt(selected)
                }
            }
            Action.NEXT,Action.PREVIOUS -> {
                val next=event.action==Action.NEXT
                if(pickTurn?.invoke(next)!=true && controls.scrollPage?.invoke(next)!=true)
                    controls.move(if(next)Direction.FORWARD else Direction.BACKWARD)
            }
            // The arrows and the left stick move a penalty kubb; the d-pad and Tab keep focus.
            Action.FOCUS -> if(overlay || page!=Page.BOARD || p.control !in listOf(Control.ARROWS,Control.LEFT_STICK) ||
                !controls.placePenalty(session,event.direction)) controls.move(event.direction)
            else -> attempt { controls.play(this,event) }
        }
    }
    private var versions by mutableStateOf(obj())
    fun enabled(key:String)=friends && ReleaseSettings.social(versions,key)

    fun setAccount(account:JSONObject?) {
        if(retired)return
        matchEnd.clear()
        generation++
        rewardsJob?.cancel()
        player=account
        chips=obj();badges=obj();emotes=obj();selected=obj();prize=obj();before=null
        toast="";busy=false
        if(!signed) {
            if(page in collectionPages)home()
            return
        }
        refreshLists()
        retryResults()
        loadRewards()
    }
    fun runTask(show:Boolean=true,work:suspend ()->Unit) {
        val started=generation
        scope.launch {
            if(show)busy=true
            try { work() }
            catch(e:CancellationException) { throw e }
            catch(_:Exception) { if(started==generation && show)error="Could not finish. Please try again." }
            finally {
                if(started==generation && show)busy=false
                refreshPlayer()
            }
        }
    }
    private fun refreshLists() {
        if(!friends)return
        scope.launch { lists=store.refresh() }
    }
    private fun loadRewards() {
        if(!signed)return
        rewardsJob?.cancel()
        rewardsJob=scope.launch {
            val settings=withContext(Dispatchers.IO) {
                runCatching { JSONObject(api.file(art,"versions.json",validate={it.optInt("schema")==1}).readText()) }.getOrNull()
            }
            if(settings!=null)versions=settings
            if(!enabled("badges"))return@launch
            suspend fun fetch(key:String,apply:(JSONObject)->Unit) {
                try { apply(api.send("account/$key")) }
                catch(e:CancellationException) { throw e }
                catch(_:Exception) { refreshPlayer() }
            }
            launch { fetch("chips"){chips=it} }
            launch { fetch("badges"){badges=it} }
            if(enabled("emotes"))launch { fetch("emotes"){emotes=it} }
        }
    }

    /** A saved game and a queued result both belong to the original player. */
    private fun retryResults() {
        val owner=player?.str("id") ?: return
        results.listFiles()?.filter { it.isFile && it.name.matches(Regex("[a-f0-9-]{36}")) }
            ?.sortedByDescending { it.lastModified() }?.forEachIndexed { i,file->
                if(file.name in submitting)return@forEachIndexed
                if(i>=8 || System.currentTimeMillis()-file.lastModified()>86_400_000) {
                    file.delete();return@forEachIndexed
                }
                val entry=runCatching { Checkpoints(results,file.name).read() }.getOrNull() ?: return@forEachIndexed
                if(entry.str("owner")!=owner)return@forEachIndexed
                submitting+=file.name
                runTask(false) {
                    try {
                        val result=api.send("game","POST",obj("forAccount" to owner,"g" to entry.child("g")))
                        file.delete()
                        if(player?.str("id")==owner) {
                            if(session.mode==Session.Mode.BACKYARD && session.track.str("uuid")==file.name)
                                prize=result.child("reward")
                            loadRewards()
                        }
                    } finally { submitting-=file.name }
                }
            }
    }
    private val matchEnd=MatchEnd()
    private fun payment(r:Pitch) {
        if(!signed || !enabled("badges") || r.observer || r.playingSide==null)return
        val number=r.n
        val started=generation
        val owner=player?.str("id").orEmpty()
        val made=r.paymentMade
        val current=matchEnd.begin(r,number,owner,made) ?: return
        val still={ current() && r.paymentMade==made && started==generation && r===pitch && r.n==number && !r.elsewhere }
        runTask(false) {
            val found=PitchChips.lookup(api,owner,r.code,made,number,still)
            if(still()) {
                found?.let { (paid,answer)->
                    prize=paid.put("preview",answer.optBoolean("preview"))
                    if (made==null) chips=answer
                }
                loadRewards()
            }
        }
    }
    fun sendEmote(id:String) {
        if(signed && id in owned) {
            react(id,pitch,::showEmote)
            if(pitch?.let { it.watching || it.observer } != true)session.banterAnswer(id,session.viewerSide)?.let(::botEmote)
        }
    }
    private var botJob:Job?=null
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
            if(session.busy || page!=Page.BOARD && page!=Page.END || !lists.has(id)) return@launch
            bubbleJob?.cancel()
            bubble=Bubble(id,session.botRole(e),"",e.str("name"))
            bubbleJob=scope.launch { delay(2500); bubble=null }
        }
    }
    private fun showEmote(id:String,role:String,member:String) {
        val current=pitch
        val match=current?.n
        bubbleJob?.cancel()
        bubbleJob=scope.launch {
            bubble=null
            if(!lists.has(id) && friends)lists=store.refresh(id)
            else if(friends && soundIndex.str("catalogRevision")!=catalog.str("catalogRevision"))refreshLists()
            if(!lists.has(id) || pitch!==current || match!=pitch?.n)return@launch
            val name=current?.members?.objects()?.find { it.str("id")==member }?.child("me")?.str("name").orEmpty()
            bubble=Bubble(id,role,member,name)
            delay(2500)
            bubble=null
        }
    }
    fun refreshPlayer() {
        if(login?.hasSession==false && signed)setAccount(null)
    }
    fun make() {
        if(busy || !friends)return
        busy=true
        making=scope.launch {
            try {
                val response=api.send("pitches","POST",obj("quick" to true,"name" to JSONObject.NULL,"scene" to backyard.scene))
                join(response.child("pitch").getString("code"),true)
            } catch(e:CancellationException) { throw e }
            catch(e:Exception) { error="Could not open a Quick Pitch. Check the local server." }
            finally { busy=false; refreshPlayer() }
        }
    }
    fun join(code:String,create:Boolean=false,watch:Boolean=false) = attempt {
        require(friends && Transport.validCode(code))
        val r=Pitch(api,engines,scope,code,watch,name,backyard.level,"",create)
        pitch=r
        r.available={session.mode!=Session.Mode.ONLINE || !session.busy}
        r.update={
            if(pitch===r && r.elsewhere && page!=Page.LOBBY) {
                session.abandon()
                stack.clear()
                page=Page.LOBBY
                matchEnd.clear()
            }
            refreshPlayer()
            if(r.connected && r.n==0 && session.mode==Session.Mode.ONLINE && page in listOf(Page.BOARD,Page.END))page=Page.LOBBY
            revision++
        }
        r.onEmote=::showEmote
        var installedNumber=0
        r.installed={
            if(installedNumber!=r.n) {
                installedNumber=r.n
                matchEnd.clear()
                begin()
            }
            session.hurry={pitch===r && r.behind}
            session.gate=r::permission
            session.allowed={r.canWrite && r.shown}
            session.commit=r::act
            session.held=r::remember
            // the match's own engine: a pitch on an older one plays on that Lua state
            useEngine(engines.engine(checkNotNull(r.matchEngine?.minor)))
            session.open(Session.Mode.ONLINE,level=seatThrow(r) ?: backyard.level,viewerSide=r.playingSide)
            stack.clear()
            page=if(session.kind=="over")Page.END else Page.BOARD
            if(page==Page.END)payment(r)
        }
        r.controlChanged={
            if(pitch===r && session.mode==Session.Mode.ONLINE && !session.busy) {
                session.stroke.cancel()
                session.refresh()
            }
        }
        r.startAgain={attempt { r.start(stamp()) }}
        r.onMove={ result,action -> session.stroke.cancel(); session.remote(result,action) }
        page=Page.LOBBY
        r.connect()
    }
    override fun close() {
        if(retired)return
        retired=true
        active=false
        matchEnd.clear()
        generation++
        pitch?.leave()
        scope.cancel()
        if(transport.isInitialized())api.retire()
        player=null
        chips=obj(); badges=obj(); emotes=obj(); selected=obj(); prize=obj(); before=null
        engines.close()
    }
}

data class Confirmation(val title:String,val detail:String,val label:String,val cancel:()->Unit,val yes:()->Unit)

/** The throw the match header keeps for this member's seat (none = Standard), or null with no seat. */
fun seatThrow(r:Pitch):String? = listOf("A","B").firstNotNullOfOrNull { side->
    r.match.child("players").items(side).find { it.str("id")==r.you }
}?.let { it.str("throw").ifBlank { "standard" } }
