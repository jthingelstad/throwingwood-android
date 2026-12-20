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

class Game(dir:File,localPitches:Endpoints?=null,localAccounts:Boolean=false,tickets:SteamTickets?=null) : AutoCloseable {
    val engine=Engine()
    val session=Session(engine)
    val drawing=PitchCanvas(engine)
    val scenes=engine.call("scenes").items("scenes")
    val controls=Controls(Source.MOUSE)
    private val checkpoints=Checkpoints(dir)
    private val settings=Checkpoints(dir,"preferences")
    private val config=if(settings.exists) settings.read() else obj()
    val name=config.str("guest").ifBlank {
        engine.call("names.roll",obj("kind" to "player","seed" to Random.nextInt(Int.MAX_VALUE))).getString("text")
    }
    val face="day-king"
    // The shared Android promotion offers chips, which desktop cannot award yet.
    val accounts=false
    var player by mutableStateOf<JSONObject?>(null)
    val signed get()=player!=null
    val friends=localPitches!=null
    val chips=obj()
    val card=obj()
    var busy by mutableStateOf(false)
    var pitch by mutableStateOf<Pitch?>(null)
        private set
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private val api by lazy {
        val local=requireNotNull(localPitches).also { require(it.local) }
        // Never share account cookies with another desktop build or OS vault user.
        val credentials=object:Credentials {
            val guests=Vault(File(dir,"guests"))
            var cookie:String?=null
            override fun read(key:String)=if(key=="account")cookie else guests.read(key)
            override fun put(key:String,value:String?) {
                if(key=="account")cookie=value else guests.put(key,value)
            }
        }
        Transport(local,credentials,engine.version,client="desktop")
    }
    val login=if(localAccounts)SteamAccount(api,tickets) else null
    var authenticating by mutableStateOf(false)
    private var making:Job?=null
    fun replayBot():String?=null
    var revision by mutableIntStateOf(0)
    var backyard by mutableStateOf(Backyard(config.str("scene","day"),config.str("level","standard"),
        config.str("opening","2-4-6"),config.str("raising","hand"),config.str("wind","off"),
        config.optBoolean("togo",true),config.strings("a"),config.strings("b").ifEmpty { listOf("beginner") }))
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
            if(session.kind=="over" && !session.busy && page==Page.BOARD) page=Page.END
        }
        session.save={ track ->
            if(!track.has("uuid")) track.put("uuid",UUID.randomUUID().toString()).put("level",backyard.level)
                .put("owner","").put("bot",backyard.b.first())
            if(track.optBoolean("done")) checkpoints.clear() else checkpoints.save(track)
            saveExists=checkpoints.exists
        }
        persist()
    }
    fun persist() {
        val b=backyard
        settings.save(obj("guest" to name,"scene" to b.scene,"level" to b.level,"opening" to b.opening,
            "raising" to b.raising,"wind" to b.wind,"togo" to b.togo,"a" to JSONArray(b.a),
            "b" to JSONArray(b.b),"lag" to correction,"reduced" to reduced))
    }
    fun push(next:Page) {
        if(page==Page.BOARD)session.stroke.cancel()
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
        busy=false
        pitch?.leave()
        pitch=null
        session.gate={true}
        session.allowed={true}
        session.hurry={false}
        session.commit={_,_->}
        session.held={}
        session.abandon()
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
        val options=if(resume) checkpoints.read() else backyard.options(name)
        session.open(Session.Mode.BACKYARD,options,options.str("level",backyard.level))
        page=if(session.kind=="over")Page.END else Page.BOARD
    }
    fun practice(scene:String=backyard.scene) = attempt {
        home()
        session.open(Session.Mode.PRACTICE,obj("scene" to scene),backyard.level)
        page=Page.BOARD
    }
    fun attempt(block:()->Unit) {
        try { block() } catch(e:Exception) { error=e.message ?: "Could not open the game." }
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
                if(controls.scrollPage?.invoke(next)!=true)
                    controls.move(if(next)Direction.FORWARD else Direction.BACKWARD)
            }
            // The arrows and the left stick move a penalty kubb; the d-pad and Tab keep focus.
            Action.FOCUS -> if(overlay || page!=Page.BOARD || p.control !in listOf(Control.ARROWS,Control.LEFT_STICK) ||
                !controls.placePenalty(session,event.direction)) controls.move(event.direction)
            else -> attempt { controls.play(this,event) }
        }
    }
    fun refreshPlayer() {
        if(login?.hasSession==false)player=null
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
    fun join(code:String,create:Boolean=false) = attempt {
        require(friends && Transport.validCode(code))
        val r=Pitch(api,engine,scope,code,false,name,backyard.level,"",create)
        pitch=r
        r.available={session.mode!=Session.Mode.ONLINE || !session.busy}
        r.update={
            refreshPlayer()
            if(r.connected && r.n==0 && session.mode==Session.Mode.ONLINE && page in listOf(Page.BOARD,Page.END))page=Page.LOBBY
            revision++
        }
        r.installed={
            session.hurry={pitch===r && r.behind}
            session.gate=r::permission
            session.allowed={r.canWrite && r.shown}
            session.commit=r::act
            session.held=r::remember
            session.open(Session.Mode.ONLINE,level=seatThrow(r) ?: backyard.level,viewerSide=r.playingSide)
            stack.clear()
            page=if(session.kind=="over")Page.END else Page.BOARD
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
        pitch?.leave()
        scope.cancel()
        engine.close()
    }
}

data class Confirmation(val title:String,val detail:String,val label:String,val cancel:()->Unit,val yes:()->Unit)

/** The throw the match header keeps for this member's seat (none = Standard), or null with no seat. */
fun seatThrow(r:Pitch):String? = listOf("A","B").firstNotNullOfOrNull { side->
    r.match.child("players").items(side).find { it.str("id")==r.you }
}?.let { it.str("throw").ifBlank { "standard" } }
