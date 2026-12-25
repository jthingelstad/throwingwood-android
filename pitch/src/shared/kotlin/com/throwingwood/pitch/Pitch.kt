package com.throwingwood.pitch

import com.throwingwood.engine.*
import kotlinx.coroutines.*
import okhttp3.*
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import kotlin.random.Random

/** Revision 3 socket. State and Lua belong to the UI dispatcher. A reconnect
 * requests the full log and rebuilds it before accepting any input. */
/** The words of `contract/words.json` `active`. */
const val ACTIVE_TITLE="Playing on another device"
const val ACTIVE_LINE="You are signed in here too. Use this device to play here; the other one stops."
const val ACTIVE_USE_HERE="USE HERE"
const val ACTIVE_HOME="HOME"
const val ACTIVE_FAILED="That did not work. Try again in a moment."
const val ACTIVE_SHOP="Playing on another device"

/**
 * One pitch on the socket. Several engines (docs/ENGINES.md): the lobby's reducers run on
 * the newest engine this build carries; the next match runs on the pitch's engine, the
 * newest the host and every seated player carry (`pitch.engineFor`), and each match on its
 * own engine (`match.engine`), never on one this build does not carry ([oldMatch]).
 */
/** Rows of the newest engine's card that are never a newer setting: the web's (scene, and its HIDDEN_ROWS). */
private val NOT_NEWER=setOf("scene","set","games")
private fun JSONObject.ids(key: String)=optJSONArray(key)?.let { a -> List(a.length()) { a.getString(it) } }.orEmpty()

class Pitch(private val api: Transport, private val engines: LuaCatalog, private val scope: CoroutineScope,
            val code: String, val observer: Boolean, private val name: String,
            level: String, pin: String, private val make: Boolean,
            val invite:ModePitch?=null) {
    val mode get()=invite?.mode ?: KubbMode.KUBB
    val modePitch get()=mode!=KubbMode.KUBB
    val race get()=mode.race
    /** Kubb 99: up to eight people, a lane each, with computers in the rest. */
    val many get()=mode==KubbMode.MANY
    var modeAccess:()->Boolean={false}
    /** The welcome stands in front of a mode's lobby: to play or only to watch is theirs to say first. */
    var welcoming:()->Boolean={false}
    /** They play: the free place in a mode's pitch is taken now. */
    fun sit() {if(modePitch) {fillSeats();update()}}
    private var sitsLate=(invite?.sitAfter ?: 0)>0
    private var sitting:Job?=null
    /** The host who only watched the pitch they brought everybody from came first, to stay the host: the players sit
     *  first, and they take a place after that, if one is still free (the web's `seatsLate`). */
    private fun waitsToSit():Boolean {
        if(sitsLate && sitting==null)sitting=scope.launch {
            delay(checkNotNull(invite).sitAfter)
            sitsLate=false
            if(!left) {fillSeats();update()}
        }
        return sitsLate
    }
    private var startedFor=-1
    private var retriedCard=false
    private val offered get()=if(modePitch) listOf(Supported.NEWEST) else engines.carries
    private val compatible get()=Supported.NEWEST in engines.carries
    val live get()=connected && !rebuilding && !resyncing && sent==null
    /** A match is running here and is being put together from its log: a long one takes a while. */
    val settingOut get()=connected && n>0 && rebuilding
    /** A pitch for a build that carries one engine (the tests' stand-in). */
    constructor(api: Transport, engine: Lua, scope: CoroutineScope, code: String, observer: Boolean, name: String,
                level: String, pin: String, make: Boolean) : this(api, OneEngine(engine), scope, code, observer, name, level, pin, make)
    /** The newest engine: the lobby's reducers, as the web runs them. */
    var paymentMade: Long? = null
        private set
    private val newest by lazy { engines.lua(engines.carries.first()) }
    private val several get() = engines.carries.size > 1
    /** The engine of the match on the board: null in the lobby and for a match this build does not carry. */
    var matchEngine: Lua? = null
        private set
    /** The match number of a match on an engine this build does not carry: shown as an old match, never played. */
    private var oldAt = -1
    /** The match on the pitch is on an engine this build does not carry ([EngineWords.OLD_MATCH]). */
    val oldMatch get() = n > 0 && oldAt == n
    var update: () -> Unit = {}
    var installed: () -> Unit = {}
    /** Another device's action, applied here: the engine's result and the action. */
    var onMove: (JSONObject, JSONObject) -> Unit = { _,_ -> }
    var controlChanged: ()->Unit = {}
    /** The pitch did not take this player's resignation: the match goes on. */
    var resignRefused: ()->Unit = {}
    /** An emote another member sent: its id, the place (`spectator` for a watcher's, else
     *  `opponent`) and the member who sent it. */
    var onEmote: (String, String, String) -> Unit = { _,_,_ -> }
    var onHouse: (String) -> Unit = {}
    /** Protocol $5 move. Keep this unsequenced reply separate from lobby
     * and gameplay writes. An unanswered move is never replayed. */
    var onTransfer:((String,KubbMode?)->Unit)?=null
    private val moves get()=compatible && onTransfer!=null
    private var moveReply:Pair<String,CompletableDeferred<JSONObject?>>?=null
    private var watchAttempts=0
    fun waitForPlayers() {if(observer)watchAttempts=11}
    private fun cancelMove() {moveReply?.second?.complete(null)}
    val mayMove get()=moves && mine && !observer && canWrite && !oldMatch && !elsewhere &&
        doc.isNull("house") && available() && (n==0 || matchEngine?.call("need")?.str("kind")=="over")
    suspend fun transfer(code:String,target:KubbMode):Boolean {
        if(!mayMove || target==mode || this.code==code || !Transport.validCode(code))return false
        return askMove(target,obj("to" to code))!=null
    }
    /** Who here cannot go to a pitch in [target], by name, asked before anybody leaves (server 70). None when
     *  it is not known: then everybody who can goes, as before. */
    suspend fun whoStays(target:KubbMode):List<String> {
        if(!mayMove || target==mode)return emptyList()
        val who=askMove(target,obj("ask" to true))?.optJSONArray("who") ?: return emptyList()
        return (0 until who.length()).map {nameOf(who.optString(it))}
    }
    private suspend fun askMove(target:KubbMode,ask:JSONObject):JSONObject? {
        val id=UUID.randomUUID().toString()
        val frame=ask.put("t","move").put("id",id)
        target.variant?.let {frame.put("variant",it)}
        target.named?.let {frame.put("game",it)}
        val reply=CompletableDeferred<JSONObject?>()
        moveReply=id to reply
        return try {
            if(socket?.send(frame.toString())==true)withTimeoutOrNull(12000){reply.await()} else null
        } finally {
            moveReply=null
            if(!left)update()
        }
    }
    var available: () -> Boolean = { true }
    /** An error that put the match out of step, for the app's error report. */
    var problem: (Throwable) -> Unit = {}
    /** This member's throw (`me.throw`, none for Standard), sent at join and by [setThrow]. */
    var level=level
        private set
    private var socket: WebSocket?=null
    /** Opens the pitch's socket: the server's own, or a recorded exchange in the conformance tests. */
    internal var open: (String, WebSocketListener) -> WebSocket = api::open
    private var generation=0
    private var retry=0
    private var left=false
    private var wsJob: Job?=null
    private val memberKey = (invite?.let { "${it.mode.id}.${it.account}." } ?: "") +
        "pitch.$code." + if (observer) "observer" else "player"
    private var member=api.vault.read(memberKey) ?: UUID.randomUUID().toString().also { api.vault.put(memberKey,it) }
    /** A refused key is given up for a new member id once (PROTOCOL.md 3a, `bad-key`). */
    private var renewed=false
    var doc = obj()
        private set
    var members = JSONArray()
        private set
    var connected=false
        private set
    var status="Connecting…"
        private set
    /**
     * The account is in use on another device (API.md "The device in use", PROTOCOL.md 3b
     * and 5 "release"): a player's card was refused or the pitch let this device go. Final
     * until [useHere]; never a sign-out. A watcher watches on as a guest instead.
     */
    var elsewhere=false
        private set
    /** The hourly card ask while on this pitch: what keeps this device the one in use. */
    private var renewal: Job?=null
    var host=""
        private set(value) {
            if (value!=field) hostAt=heardAt
            field=value
            if (n>0 && value.isNotEmpty()) hosts+=value
        }
    /** Every member who has been host during the match on the board. */
    private val hosts=linkedSetOf<String>()
    /** When the host last changed, or this member last joined: by the arrival of its frame. */
    private var hostAt=0L
    /** When the frame in hand arrived: it may have waited behind a playback since. */
    private var heardAt=0L
    internal var clock: () -> Long = { System.nanoTime()/1_000_000 }
    val mine get()=host==member
    val you get()=member
    val match get()=doc.child("match")
    // The host can drive both sides. Only a player in the lineup has a grade.
    val playingSide:String? get()=if(observer)null else ModePitch.sidesIn(match.child("players")).firstOrNull { side->
        match.child("players").items(side).any {it.str("id")==member && !it.optBoolean("cpu")}
    }
    /** The match number: 0 while the lobby holds no match (backToLobby sets it null), else its
     *  header's, or the last start or head the pitch sent when the header has none. */
    val n get()=doc.optJSONObject("match")?.let { m -> m.optInt("n").takeIf { it>0 } ?: matchN } ?: 0
    private var matchN=0
    var seq=0
        private set
    internal var version=0
        private set
    internal var serial=0
        private set
    /** The lobby, or a match installed here (rebuilt or resumed): a later join resumes from it
     *  with `v`, `n` and `seq` (PROTOCOL.md 7). Not while a match's log is still coming: a join
     *  then asks for the whole match again. */
    private var held=false
    /** A gap in `s` or a refusal asked for the whole pitch: stamped frames wait for its `state`. */
    private var resyncing=false
    /** The last action the pitch refused (`id`, `why`), and the code and `why` that ended this
     *  connection for good: what a test reads, and the app's error report. */
    internal var refused: JSONObject?=null
        private set
    val stopped get()=ended!=null
    /** What the pitch said when it asked for its PIN (PROTOCOL.md 4c): `why` (needed, wrong or wait), `retry` and
     *  `pitch` (its name, scene and host). Null once this device is in, or is refused for something else. */
    var asksPin: JSONObject?=null
        private set
    /** No PIN is taken before this ([clock]'s milliseconds): too many were wrong. */
    var pinWait=0L
        private set
    val pinWaits get()=clock()<pinWait
    /** The PIN it joins with, in memory only. */
    var pin=pin
        private set
    /** Joins again with the PIN somebody typed. */
    fun joinWithPin(digits: String) { pin=digits; connect() }
    internal var ended: JSONObject?=null
        private set
    /** The last lobby write: `landed`, and the error code when it was refused. */
    internal var lastWrite: JSONObject?=null
        private set
    private var sent: JSONObject?=null
    /** [sent] is an action that never went out: made while the line was down. */
    private var unsent=false
    private var rebuilding=false
    internal var head=obj()
        private set
    internal var start=obj()
        private set
    internal var log=JSONArray()
        private set
    /** The match as a replay takes it: its start and the actions up to when it was last put on the board,
     *  then [since], those played on the board after that. */
    fun played(since:JSONArray):JSONObject {
        val all=JSONArray(log.objects())
        since.objects().forEach { all.put(obj("a" to it)) }
        val snap=start.str("snap")
        return (if(snap.isNotEmpty())obj("start" to snap) else obj("setup" to start.child("meta").opt("setup")))
            .put("h0",start.str("h0").ifEmpty { null }).put("log",all)
    }
    private var page=0
    private var waiting=false
    /** The frames not yet taken, each with when it arrived and when it may be shown: a throw waits for its aim. */
    private val inbound=ArrayDeque<Triple<JSONObject,Long,Long>>()
    /** The ids of this member's writes not yet answered: one at most, but for a race's lanes. */
    internal val outbox get()=listOfNotNull(sent?.str("id"))+laneOut.map {it.str("id")}
    val canWrite get()=live && !observer && moveReply==null
    /** Actions received and not yet shown: what a watcher is behind by. */
    val backlog get()=inbound.count { it.first.str("t")=="act" }
    private var controlsSomething=false
    /**
     * A watcher (the web's Game.watcher()): in a match with no side of its own and no seat it
     * plays, the host's computer seats included. Only a watcher is hurried ([behind]).
     */
    val watching get()=n>0 && (observer || playingSide==null && !controlsSomething)
    /**
     * A watcher with actions waiting behind the one on its board (the web's
     * Game.catchingUp()): the board skips that playback and the rest after it, so a
     * watcher stays within the current turn. Asked each frame; false the moment it is live.
     */
    val behind get()=watching && backlog>0
    fun call(method: String,args: JSONObject=obj())=callOn(newest,method,args)
    private fun callOn(lua: Lua,method: String,args: JSONObject)=lua.call("pitch.$method",args).opt("value")
    /** The pitch's engine this client announces: null for its newest (what it joins with). */
    private var spoken: String?=null
    /** What this client says it carries (`me`): every engine, the pitch's named (`pitch.announce`). */
    private fun announcement()=call("announce",obj("carries" to JSONArray(offered),"engine" to spoken)) as JSONObject
    private var roomKey: List<Any?>?=null
    private var roomValue=obj()
    /**
     * The next match's engine, as the web's Pitch.roomEngine: `{ engine, missing, unknown }`
     * from `pitch.engineFor` (the host and the lineup's players; this member only when it
     * hosts or has a side), and `speak`, the engine this member announces, which counts it
     * either way. `engine` is null when the players share none. Kept while the document,
     * the members and the host are the same.
     */
    fun roomEngine(): JSONObject {
        val key=listOf(doc,members,host,member)
        if (key==roomKey) return roomValue
        val top=engines.carries.first()
        roomValue=if (!several) obj("engine" to top,"missing" to JSONArray(),"unknown" to JSONArray(),"speak" to top) else {
            val own=call("engineFor",obj("doc" to doc,"members" to members,"host" to host,"me" to member,"carries" to JSONArray(offered))) as JSONObject
            val counted=mine || call("sideOf",obj("doc" to doc,"id" to member)) is String
            val room=if (counted) own else call("engineFor",obj("doc" to doc,"members" to members,"host" to host)) as JSONObject
            JSONObject(room.toString()).put("speak",own.opt("engine"))
        }
        roomKey=key
        return roomValue
    }
    /** The major.minor the next match runs on, or null while the players share none. */
    val nextEngine get()=roomEngine().str("engine").ifEmpty { null }
    /** Say the pitch's engine to the pitch when it changed (the web's Pitch.speak). */
    private fun speak(minor: String?) {
        if (!several || !connected || minor==null) return
        val next=minor.takeIf { it!=engines.carries.first() }
        if (next==spoken) return
        spoken=next
        send(obj("t" to "me","me" to announcement()))
    }
    private var newerKey: List<Any?>?=null
    private var newerValue=emptyList<NewerRow>()
    private val defaults by lazy { (call("constants") as JSONObject).child("OPTION_DEFAULTS") }
    /**
     * The settings of the newest engine's card (`optionRows`) that the next match's engine
     * lacks, as the web's `newerRows` (src/ui/lobby.js): the Scene, Kubbs and Games rows left
     * out; each `on` when the newest's `optionsOf` holds a value other than its default.
     * Shown with [LobbyWords.NEWER_VALUE] and [newerNote], never dropped silently. Empty when
     * the next match plays the newest, or the players share no engine.
     */
    fun newerRows(scene: String): List<NewerRow> {
        val mm=nextEngine
        val top=engines.carries.first()
        // an engine this build does not carry (a watcher whose players share only a newer
        // one): its rows cannot be read, and the lobby shows the old-match words instead
        if (!several || mm==null || mm==top || mm !in engines.carries) return emptyList()
        val key=listOf(roomKey,scene)
        if (key==newerKey) return newerValue
        fun rows(lua: Lua)=(callOn(lua,"optionRows",obj("scene" to scene,"pitch" to true)) as JSONObject).getJSONArray("rows")
            .let { a -> (0 until a.length()).map { a.getJSONArray(it) } }
        val have=rows(engines.lua(mm)).map { it.getString(0) }.toSet()
        val held=call("optionsOf",obj("doc" to doc)) as? JSONObject ?: obj()
        newerValue=rows(newest).filter { it.getString(0).let { k -> k !in have && k !in NOT_NEWER } }.map {
            val k=it.getString(0)
            NewerRow(k,LobbyWords.ROWS[k] ?: it.optString(1),
                !held.isNull(k) && held.has(k) && !defaults.isNull(k) && defaults.has(k) && held.get(k).toString()!=defaults.get(k).toString())
        }
        newerKey=key
        return newerValue
    }
    /** Why a [newerRows] setting is not on this pitch: [LobbyWords.newerNote] with the newest major.minor. */
    val newestVersion get()=engines.carries.first()
    fun newerNote()=LobbyWords.newerNote(newestVersion)
    /** The line under the seats while a [newerRows] setting is on ([LobbyWords.newerOff]), or null. */
    fun newerOff(scene: String)=newerRows(scene).filter { it.on }.map { it.label }.takeIf { it.isNotEmpty() }?.let(LobbyWords::newerOff)
    /** [newerNote] when the setting [key] is one the next match's engine lacks, else null (it is available). */
    fun unavailable(key: String, scene: String)=if (newerRows(scene).any { it.key==key }) newerNote() else null
    private fun context():JSONObject {
        val here=members.objects().filter { it.optBoolean("connected") }.map { it.str("id") }.toMutableSet()
        // Mode seats always wait for their owners. Nobody stands in for an absent player.
        if(modePitch) for(side in ModePitch.sidesIn(match.child("players")))here+=match.child("players").items(side).map { it.str("id") }
        return obj("players" to match.opt("players"),"cpu" to match.opt("cpu"),"host" to host,
            "connected" to JSONArray(here))
    }
    fun permission(): Boolean {
        if (!canWrite || n==0) return false
        // a host who is not racing still throws for the computers
        if(race)return playingSide!=null || many && mine
        if(modePitch && playingSide==null)return false
        val need=(matchEngine ?: return false).call("need")
        return if (need.optBoolean("cpu")) mine else call("mayAct",obj("ctx" to context(),"need" to need,"me" to member))==true
    }
    /** [permission] as of the last change to the match or its members: what the board shows.
     *  A side the host may stand in for is shown only while its player is away. */
    @Volatile var shown=false
        private set
    /** The member whose turn it is has gone: their [name], and who acts for them ([mine] here,
     *  otherwise [actor], null while everyone waits). The web's awayLine. */
    data class Away(val name:String,val actor:String?,val mine:Boolean,val kind:String)
    @Volatile var away:Away?=null
        private set
    /** Whose turn it is, for the header: who acts ([name], [mine] on this device), whose throw it is when
     *  another acts for them ([owner]), a computer player in a team ([bot]) and who still owes the throw to go. */
    data class Turn(val kind:String,val name:String,val mine:Boolean,val owner:String="",val cpu:Boolean=false,
        val bot:String?=null,val many:Boolean=false,val owe:List<String> =emptyList(),
        /** Whose picture goes with it, by member id or a bot's level: who acts, and whose throw it is. */
        val actor:String="",val thrower:String="",val level:String="")
    @Volatile var turn:Turn?=null
        private set
    private fun turnNow(need:JSONObject):Turn? {
        val kind=need.str("kind")
        if(race || kind=="over" || kind.isEmpty())return null
        if(kind=="togo") {
            val owe=need.optJSONArray("owe")?.let {a->(0 until a.length()).map(a::getString)}.orEmpty()
            return Turn(kind,"",need.str("side").isNotEmpty() && shown,owe=owe)
        }
        val actor=call("shownActor",obj("ctx" to context(),"need" to need)) as? String ?: return null
        val thrower=need.child("setup").child("thrower")
        if(actor=="cpu")return Turn(kind,"",false,cpu=true,bot=if(thrower.optBoolean("cpu") && match.str("cpu")!=need.str("side"))
            nameOf(thrower.str("key")).ifBlank {thrower.str("name")}.ifBlank {null} else null,
            level=thrower.str("level").ifBlank {doc.child("settings").str("computer","club")})
        val owner=if(kind=="throw")thrower.str("key") else ""
        return Turn(kind,nameOf(actor),shown,if(owner.isNotEmpty() && owner!=member)nameOf(owner) else "",
            many=match.child("players").items(need.str("side")).size>1,actor=actor,thrower=owner)
    }
    /** Null when nobody is away, for the computer's turn and for the one who is. */
    private fun awayNow(need:JSONObject):Away? {
        val kind=need.str("kind")
        if(race || kind=="over" || need.optBoolean("cpu"))return null
        val actor=call("shownActor",obj("ctx" to context(),"need" to need)) as? String ?: return null
        if(actor=="cpu")return null
        val here=members.objects().filter { it.optBoolean("connected") }.map { it.str("id") }
        val owner=if(kind=="throw")need.child("setup").child("thrower").str("key") else ""
        val gone=listOf(owner,actor).firstOrNull { it.isNotEmpty() && it !in here } ?: return null
        if(gone==member)return null
        return Away(nameOf(gone),if(actor in here)nameOf(actor) else null,actor==member,kind)
    }
    fun nameOf(id:String):String {
        val players=match.child("players")
        return (ModePitch.sidesIn(players).flatMap(players::items).find { it.str("id")==id }?.str("name") ?: "")
            .ifBlank { members.objects().find { it.str("id")==id }?.child("me")?.str("name") ?: "" }
    }
    fun connect() {
        // in use on another device: only USE HERE connects again (a pending resync or send must not)
        if (left || elsewhere) return
        cancelMove()
        if(modePitch && !compatible)return stop(ModePitch.UPDATE)
        ended=null
        generation++; remaking=false
        val epoch=generation
        socket?.cancel()
        inbound.clear()
        // an action not yet answered is sent again after the join, unchanged (PROTOCOL.md 7);
        // a lobby write is not: its base may be gone
        if(sent?.optBoolean("claim")==true) { sent=null; held=false }
        if (sent?.str("t")!="act") sent=null
        connected=false; rebuilding=false; resyncing=false
        status=if (retry>0) "Reconnecting…" else "Connecting…"
        Crumbs.add("net",if (retry>0) "reconnecting" else "connecting")
        update()
        wsJob=scope.launch {
            val card=if (!api.signedIn) null else try { askCard() } catch (e: CancellationException) { throw e }
                catch (e: Refusal) {
                    if (e.status==409 && e.payload.str("error")=="active-elsewhere") {
                        // a player waits for USE HERE rather than joining as a guest; a watcher watches on
                        if (!observer) { if (epoch==generation && !left) inUseElsewhere(); return@launch }
                    }
                    null
                } catch (e: Exception) { null }
            if (epoch!=generation || left) return@launch
            keepCard()
            val me=announcement().put("name",name).put("level","club")
            if (level!="standard") me.put("throw",level)
            if (ready) me.put("ready",true)
            fun hello()=obj("t" to "join","member" to member,"me" to me,
                "role" to if(observer)"observer" else "player","create" to (make || modePitch && !observer),"rev" to 3,
                "key" to api.vault.read("$memberKey.key"),"card" to card,"emotes" to 1,"pin" to pin.ifEmpty { null }).also {
                    // resume: the document version and the last action held, an unanswered own one
                    // included, but not one the pitch cannot have (ahead of its head, it answers
                    // with the whole match)
                    if(moves)it.put("moves",1)
                    if(modePitch)it.put("variant",mode.id)
                    if(race)it.put("lanes",1)
                    if (!observer) it.put("matchPay",1)
                    if (held && !race) it.put("v",version).put("n",n).put("seq",if (unsent) seq else heldSeq())
                }
            joinAgain={ socket?.send(hello().toString()) }
            socket=open(code,object: WebSocketListener(){
                override fun onOpen(webSocket: WebSocket,response: Response) { webSocket.send(hello().toString()) }
                override fun onMessage(webSocket: WebSocket,text: String) {
                    scope.launch {
                        if (epoch==generation && !left && text!="pong") runCatching {
                            require(text.length<1024*1024)
                            val f=JSONObject(text)
                            val at=clock()
                            val ts=(f.opt("ts") as? Number)?.toDouble()
                            // an aim is never queued: it is drawn when its time comes, or not at all
                            if(f.str("t")=="cast") {
                                if(f.str("m")!=member && aimIn.push(f.str("m"),f.child("d"),ts,at.toDouble()))onAim()
                                return@runCatching
                            }
                            val swings=!race && f.str("t")=="act" && f.child("a").str("type")=="throw"
                            inbound.addLast(Triple(f,at,at+if(swings)aimIn.holdFor(ts,at.toDouble()).toLong() else 0))
                            require(inbound.size<512)
                            drain()
                        }.onFailure { problem(it); stop("This match is out of step.") }
                    }
                }
                override fun onFailure(webSocket: WebSocket,t: Throwable,response: Response?)=dropped(epoch)
                /** The pitch closes the line (a deploy): answered, or [onClosed] never comes. */
                override fun onClosing(webSocket: WebSocket,code: Int,reason: String) { webSocket.close(1000,null) }
                override fun onClosed(webSocket: WebSocket,code: Int,reason: String)=dropped(epoch)
            })
        }
    }
    private var joinAgain: () -> Unit = {}
    private fun resignation()=sent?.str("t")=="act" && sent?.child("a")?.str("type")=="resign"
    private fun resync() {
        if (resyncing) return
        // the engine here may hold an action the pitch refused: a join before the state's
        // rebuild asks for the whole match
        held=false
        resyncing=true
        send(obj("t" to "resync"))
    }
    private suspend fun askCard(): String? =
        api.send("account/card-token","POST",obj("pitch" to code,"watch" to true.takeIf { observer })).optString("card").ifBlank { null }
    /** Asks for the card again each hour while on this pitch, so this device stays the one in use. */
    private fun keepCard() {
        if (renewal?.isActive==true || !api.signedIn) return
        renewal=scope.launch {
            while (!left) {
                delay(3_600_000)
                if (left || elsewhere) break
                runCatching { askCard() }
            }
        }
    }
    private fun inUseElsewhere() {
        elsewhere=true; rebuilding=false
        stop(ACTIVE_TITLE)
    }
    /** USE HERE: this device takes the account (`account/use-here`), then joins again with a new card. */
    suspend fun useHere() {
        try { api.send("account/use-here","POST") }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { status=ACTIVE_FAILED; update(); return }
        elsewhere=false; retry=0
        connect()
    }
    private fun dropped(epoch: Int) {
        scope.launch {
            if (epoch!=generation || left) return@launch
            cancelMove()
            connected=false; status="Reconnecting…"; Crumbs.add("net","reconnecting"); update()
            delay(Tunes.retryWait(retry++))
            if (epoch==generation && !left) connect()
        }
    }
    /** Ended: [message] is what happened (a refusal's code, or words), [words] what the lobby says. */
    private fun stop(message: String, why: String="", words: String=message) {
        cancelMove()
        ended=obj("code" to message,"why" to why.ifEmpty { null })
        generation++; remaking=false; socket?.cancel(); socket=null; connected=false
        Crumbs.add("net",if (message=="replaced") "replaced" else "closed")
        // the app leaves the board: a join after this (USE HERE) installs the whole match again
        held=false
        status=words; sent=null; laneOut.clear(); inbound.clear(); update()
    }
    /** Off this screen: Home, Back, the app closed or another pitch opened. A player stays on the pitch,
     *  away, as on the web (its page only closes): their seat, turn and place as host wait for them.
     *  A watcher has nothing to keep, so theirs is given up, as is a place given up on purpose ([forGood]). */
    fun leave(forGood: Boolean=observer) {
        cancelMove()
        inbound.clear()
        left=true; generation++; remaking=false; wsJob?.cancel(); renewal?.cancel()
        if(forGood)socket?.send("""{"t":"leave"}""")
        socket?.close(1000,null)
        socket=null; connected=false
        Crumbs.add("net","closed")
    }
    fun drain() {
        if (waiting || remaking) return
        waiting=true
        val from=clock()
        try {
            while(inbound.isNotEmpty() && !remaking) {
                // many at once (after a race was made again): a few, then the screen, then the rest
                if(clock()-from>Tunes.DRAIN_MS) {
                    scope.launch { delay(16); drain() }
                    break
                }
                val (f,at,due)=inbound.first()
                if (due>clock()) {
                    scope.launch { delay(due-clock()); drain() }
                    break
                }
                if (!available() && f.str("t") !in listOf("emote","cast","ok","pong")) {
                    scope.launch { delay(35); drain() }
                    break
                }
                inbound.removeFirst()
                heardAt=at
                receive(f)
            }
        } catch (e: Exception) { problem(e); stop("This match is out of step.") }
        finally { waiting=false }
    }
    private fun send(message: JSONObject) {
        if (socket?.send(message.toString())!=true) connect()
    }
    private fun write(message: JSONObject) {
        check(canWrite)
        sent=message.put("id",UUID.randomUUID().toString())
        unsent=false
        send(message)
        update()
    }
    fun edit(method: String,args: JSONObject) {
        if (!canWrite) return
        val next=call(method,args.put("doc",doc)) as? JSONObject ?: return
        if(status==CHOOSE_SIDE)status="" // the sides are changing
        write(obj("t" to "set","base" to version,"doc" to next))
    }
    /**
     * The host's first write on a new pitch, as the web's `made`: their own [options], and the [record]'s scene,
     * name, tag and who can join, the same the pitch server writes from it.
     */
    fun setOut(options:JSONObject,record:JSONObject) {
        if(!canWrite || !mine)return
        val set=call("setOptions",obj("doc" to doc,"options" to options)) as? JSONObject
        val own=if(record.str("scene").isEmpty())null else call("setPitch",obj("doc" to (set ?: doc),"pitch" to obj("scene" to record.str("scene"),
            "open" to record.optBoolean("open",record.str("mode")=="open"),"name" to record.str("name").ifEmpty {null},"tag" to record.str("tag").ifEmpty {null}))) as? JSONObject
        (own ?: set)?.let {write(obj("t" to "set","base" to version,"doc" to it))}
    }
    /** The host's own fields of the document, which the engine's reducers keep as they are (the web's
     *  setSides and setTeamName): how many seats a side shows, and a side's team name. */
    private fun put(change:JSONObject.()->Unit) {
        if(!canWrite || !mine)return
        write(obj("t" to "set","base" to version,"doc" to JSONObject(doc.toString()).apply(change)))
    }
    fun setSides(n:Int) { if(n in LobbySeats.SIDES && n!=LobbySeats.sidesOf(doc))put {put("sides",n)} }
    /** The team name the host picked for [side], if the engine makes such a name. */
    fun teamName(side:String)=doc.child("teamNames").str(side).takeIf {it.isNotEmpty() && teamPasses(it)}
    /** The host the PIN gate names, once the engine has passed the name: null for none. */
    val asksHost:String? get() {
        val name=asksPin?.child("pitch")?.str("host").orEmpty().ifEmpty {return null}
        val said=runCatching {newest.call("names.check",obj("document" to obj(),"members" to JSONArray().put(obj("id" to "host","me" to obj("name" to name)))))}.getOrNull()
        return name.takeIf {said?.optBoolean("allowed")==true && said.items("names").any {it.optBoolean("ok")}}
    }
    private fun teamPasses(name:String)=(newest.call("names.valid",obj("kind" to "team","text" to name))).optBoolean("ok")
    fun setTeamName(side:String,name:String) {
        if(teamPasses(name))put {put("teamNames",JSONObject(child("teamNames").toString()).put(side,name))}
    }
    /** The host deals the same people and bots to the two sides again. False when it could not. */
    fun shuffleTeams(random:Random=Random):Boolean {
        if(!canWrite || !mine)return false
        fun teams(d:JSONObject)=(call("lobbyOf",obj("doc" to d)) as JSONObject).child("teams").let {t->listOf("A","B").associateWith {t.ids(it)}}
        val was=teams(doc)
        fun same(a:Map<String,List<String>>,b:Map<String,List<String>>)=listOf("A","B").all {a.getValue(it).toSet()==b.getValue(it).toSet()}
        // a deal that moves nobody would still start a new series: deal again, a few times
        val to=(0..8).firstNotNullOfOrNull {LobbySeats.shuffled(was,random).takeIf {!same(it,was)}} ?: return false
        var d=doc
        fun step(method:String,args:JSONObject)=(call(method,args.put("doc",d)) as? JSONObject)?.also {d=it}!=null
        fun bot(id:String)=id.startsWith("cpu:")
        // everyone off, then the bots to their places, in passes, since a full side frees a seat first
        for(id in was.values.flatten())if(!bot(id))step("joinTeam",obj("id" to id,"side" to JSONObject.NULL))
        var moved=true
        while(moved) {
            moved=false
            for((side,ids) in to)for(id in ids)if(bot(id) && id !in teams(d).getValue(side) && step("moveComputer",obj("id" to id,"side" to side)))moved=true
        }
        for((side,ids) in to)ids.forEachIndexed {i,id->if(bot(id))step("moveComputer",obj("id" to id,"side" to side,"index" to i))}
        for((side,ids) in to)for(id in ids)if(!bot(id))step("joinTeam",obj("id" to id,"side" to side))
        if(!same(teams(d),to))return false
        write(obj("t" to "set","base" to version,"doc" to d))
        return true
    }
    /** READY, a guest's word to the host (`me.ready`): off again when the seat is left or a game starts. */
    var ready=false
        private set
    fun setReady(on:Boolean) {
        if(on==ready)return
        ready=on
        if(connected)send(obj("t" to "me","me" to obj("ready" to if(on)true else JSONObject.NULL)))
        update()
    }
    private fun unready() {
        if(ready && (n>0 || listOf("A","B").none {member in doc.child("teams").ids(it)}))setReady(false)
    }
    /** The host takes a member off the pitch for good (PROTOCOL.md "kick"). Everyone hears `left`. */
    fun kick(id:String) { if(mine && connected && id!=member)send(obj("t" to "kick","member" to id)) }
    /** A guest's new name, told to everybody here. */
    fun setName(next:String) { if(connected)send(obj("t" to "me","me" to obj("name" to next))) }
    /** The pitch's record changed (its scene): the pitch reads it again and sends the new document. */
    fun askRecord() { if(connected && !observer)send(obj("t" to "record")) }
    private val CHOOSE_SIDE="Choose a side first."
    /** The host starts the next match: set by the app (it holds the clock). */
    var startAgain: () -> Unit = {}
    private var againFor=-1
    /** The teams PLAY AGAIN began to wait with, and for which match number. */
    private var againWait:Pair<Int,String>?=null
    /** The people with a seat who are not on the pitch now, by id. */
    private fun seatsAway():List<String> {
        val here=members.objects().filter { it.optBoolean("connected") }.map { it.str("id") }
        return listOf("A","B").flatMap { doc.child("teams").ids(it) }.filter { !it.startsWith("cpu:") && it !in here }
    }
    /** In the lobby: who the next match waits for, by name. A race is run by both at once, and PLAY
     *  AGAIN is for the same people; any other game starts without them and keeps their turn. */
    val waitingFor:String? get() {
        if(n!=0 || !connected)return null
        val waits=if(modePitch)race && !many && listOf("A","B").none { ModePitch.seats(doc,it).isBlank() }
            else asked()!=null
        return if(waits)seatsAway().firstOrNull { it!=member }?.let(::nameOf) else null
    }
    /** The lobby, while a PLAY AGAIN waits for its answer. */
    private fun asked()=(call("lobbyOf",obj("doc" to doc)) as? JSONObject)
        ?.takeIf { it.optBoolean("again") && !it.optBoolean("started") && it.optInt("n",-1)!=againFor }
    /** PLAY AGAIN pressed by any player (engine 1.13.1, the document's `again`): the host
     *  starts the next match with the same teams and options, once a match number, as the
     *  web's startAgain and the iPhone's do. */
    private fun checkAgain() {
        if (invite!=null || !mine || observer || !canWrite) return
        val l=asked() ?: return
        val ln=l.optInt("n",-1)
        val teams=l.child("teams").toString()
        if(seatsAway().isNotEmpty()) {
            if(againWait?.first!=ln)againWait=ln to teams
            return
        }
        // other teams than were waited with: the host presses START
        val waited=againWait?.takeIf { it.first==ln }
        againWait=null
        againFor=ln
        if(waited!=null && waited.second!=teams)return
        scope.launch { startAgain() }
    }
    /** The host takes whoever left the pitch for good off the teams, between matches (the web's
     *  pruneLater): their seat is free again, and never the computer's. */
    private fun pruneLater() {
        pruning?.cancel()
        pruning=scope.launch {
            delay(300)
            if(left || n!=0 || !mine)return@launch
            while(!canWrite) { if(left || !connected || n!=0)return@launch; delay(50) }
            val next=call("pruneTeams",obj("doc" to doc,"present" to JSONArray(members.objects().map { it.str("id") }))) as? JSONObject ?: return@launch
            if(mine && next.child("teams").toString()!=doc.child("teams").toString())
                write(obj("t" to "set","base" to version,"doc" to next))
        }
    }
    private var pruning:Job?=null
    /** What refused the last start, said until a seat empties. */
    private var startRefusal=""
    /** A start was refused and its seats are as they were: the host may try it again. */
    val startRefused get()=startRefusal.isNotEmpty() && status==startRefusal
    fun start(clock: JSONObject) {
        if (!mine || !canWrite) return
        // the pitch's engine: the match is made on it, by its own pitch calls (docs/PITCH.md
        // "Speaking down"), so an older client's rules are exactly its own
        val mm=nextEngine ?: return say(EngineWords.NO_SHARED_ENGINE)
        if(modePitch) {
            if(!modeAccess())return say(ModePitch.PAUSED)
            if(mm!=Supported.NEWEST || !mode.validDoc(doc))return say(ModePitch.UPDATE)
            // a seat with nobody of the pitch in it would be the computer's
            val people=members.objects().map { it.str("id") }
            if(if(many)ModePitch.racers(doc).any {it !in people} else listOf("A","B").any {ModePitch.seats(doc,it) !in people})return pruneLater()
        }
        val lua=engines.lua(mm)
        val lineup=callOn(lua,"lineup",obj("doc" to doc,"members" to members,"engine" to mm)) as? JSONObject
            ?: return say(CHOOSE_SIDE)
        val asPlayers=callOn(lua,"speakAs",obj("members" to members,"engine" to mm))
        val args=obj("doc" to doc,"players" to lineup.get("players"),"members" to asPlayers,"host" to member,"lenient" to false)
        val check=callOn(lua,"startCheck",args) as JSONObject
        if (!check.optBoolean("ok")) {startRefusal=check.str("text",EngineWords.NO_SHARED_ENGINE);return say(startRefusal)}
        val setup=callOn(lua,"matchOptions",obj("doc" to doc,"lineup" to lineup,"seed" to Random.nextInt(Int.MAX_VALUE),"start" to clock)) as JSONObject
        for(side in listOf("A","B")) {
            if(lineup.child("players").items(side).size>1){
                val team=lua.call("names.roll",obj("kind" to "team","seed" to Random.nextInt(Int.MAX_VALUE)))
                setup.child("teams").child(side).put("name",teamName(side) ?: team.getString("text"))
            }
        }
        if (modePitch || setup.str("togo")=="on" || setup.optBoolean("togo")) setup.put("togoBlind",true)
        if(modePitch && !mode.validSetup(setup))return say(ModePitch.UPDATE)
        lua.call("new",setup.put("mode","match"))
        matchEngine=lua
        val initial=lua.call("snapshotWithHash")
        speak(mm)
        val next=callOn(lua,"startMatch",args.put("setup",setup).put("cpu",lineup.opt("cpu"))
            .put("snap",initial.str("snap")).put("hash",initial.str("hash"))) as? JSONObject ?: return say("Cannot start yet.")
        val m=next.getJSONObject("match")
        val header=obj("n" to m.get("n"),"players" to m.get("players"),"cpu" to m.opt("cpu"),
            "host" to member,"engine" to m.get("engine"))
        val meta=obj("v" to 1,"setup" to setup,"engine" to m.get("engine"),"version" to lua.version,
            "players" to m.get("players"),"cpu" to m.opt("cpu"))
        write(obj("t" to "start","base" to version,"doc" to next.put("match",header),
            "n" to header.get("n"),"h" to initial.str("hash"),"snap" to initial.str("snap"),"meta" to meta).also {
            // each lane's member; a computer's is null, and the host's to throw for
            if(race)it.put("lanes",JSONObject().apply {
                val players=m.child("players")
                for(lane in ModePitch.sidesIn(players))put(lane,players.items(lane).first().let {p->if(p.optBoolean("cpu"))JSONObject.NULL else p.str("id")})
            })
        })
    }
    /** The computers that would fill Kubb 99's empty lanes now, as START names them. */
    fun computers():List<JSONObject> {
        if(!many || doc.length()==0)return emptyList()
        val players=(runCatching {call("lineup",obj("doc" to doc,"members" to members))}.getOrNull() as? JSONObject)?.child("players") ?: return emptyList()
        return ModePitch.sidesIn(players).flatMap(players::items).filter {it.optBoolean("cpu")}
    }
    /** START in Kubb 99: whoever has a place and is not here gives it up to a computer (the pitch starts a race only
     *  with every racer connected), and may be back for the next (the web's startHall). */
    suspend fun startMany(clock:()->JSONObject) {
        suspend fun answered()=withTimeoutOrNull(12_000) {while(!canWrite && connected)delay(30);true}==true
        startRefusal=""
        if(status==ModePitch.NOT_STARTED)say("")
        repeat(3) {
            if(!mine || n!=0 || !answered())return
            if(seatsAway().isNotEmpty()) {
                edit("pruneTeams",obj("present" to JSONArray(members.objects().filter {it.optBoolean("connected")}.map {it.str("id")})))
                if(!answered() || n!=0)return
            }
            start(clock())
            if(!answered() || n!=0 || seatsAway().isEmpty())return
        }
    }
    /** Kubb 99 puts out whoever has been away too long. The host says so for their lane, and the pitch judges it
     *  (PROTOCOL.md 5b "Away in a race"): when each was first seen gone, by the pitch's clock. */
    private val goneSince=mutableMapOf<String,Long>()
    private fun putOutAway() {
        if(!many || !mine || !canWrite || n==0 || raceEnded || !available() || inbound.isNotEmpty() || offset==Long.MIN_VALUE)return
        val engine=matchEngine ?: return
        val now=serverNow()
        val players=match.child("players")
        for(lane in ModePitch.sidesIn(players)) {
            val p=players.items(lane).firstOrNull() ?: continue
            val id=p.str("id")
            if(p.optBoolean("cpu") || id==member)continue
            val m=members.objects().find {it.str("id")==id}
            if(m?.optBoolean("connected")==true) {goneSince.remove(id);continue}
            val since=goneSince.getOrPut(id) {m?.optLong("since")?.takeIf {it>0} ?: now}
            if(now-since<Tunes.LANE_AWAY_MS)continue
            val need=engine.call("need")
            if(need.str("kind")=="over")return
            val at=need.child("variant").child("lanes").child(lane)
            if(at.length()==0 || !at.isNull("out") || !at.isNull("time"))continue
            // asked again only a little later, should the pitch say they are here
            goneSince[id]=now-Tunes.LANE_AWAY_MS+5000
            // the lane's own clock, when it last acted: whoever went out since came after them
            val leave=obj("type" to "variant","act" to "leave","lane" to lane,"t" to at.optLong("clock").coerceAtLeast(0))
            val result=engine.call("applyFrom",obj("a" to leave,"from" to member,"ctx" to context(),"check" to true))
            if(!result.optBoolean("ok"))continue
            sendLane(lane,leave)
            controls()
            onMove(result,leave)
        }
    }
    /** Whether the person whose lane it is has gone from the pitch, for their tile. */
    fun laneAway(lane:String):Boolean {
        val p=match.child("players").items(lane).firstOrNull() ?: return false
        return many && n>0 && !p.optBoolean("cpu") && members.objects().find {it.str("id")==p.str("id")}?.optBoolean("connected")!=true
    }
    private var watchingAway:Job?=null
    fun act(action: JSONObject,snapshot: JSONObject) {
        // the line dropped while the throw was computed: it waits in the outbox for the
        // reconnect already on its way, as one sent just before the drop does
        val waits=!connected && held && !observer && sent?.str("t")!="act"
        // otherwise the engine has an action the pitch will never get: unsent, the board is
        // ahead of the pitch, so the next join asks for the whole match rather than resuming
        if (!canWrite && !waits) { held=false; return connect() }
        val lane=action.str(if(action.str("type")=="resign")"side" else "lane")
        if(race && lane.isNotBlank()) {
            require(lane==playingSide || many && mine && match.child("players").items(lane).firstOrNull()?.optBoolean("cpu")==true)
            return sendLane(lane,action)
        }
        val message=obj("t" to "act","n" to n,"seq" to seq+1,"a" to action,"h" to snapshot.str("hash"),
            "snap" to snapshot.str("snap"),"c" to api.client)
        if (matchEngine?.call("need")?.str("kind")=="over") message.put("over",true)
        if (waits) { sent=message.put("id",UUID.randomUUID().toString()); unsent=true; update() } else write(message)
    }
    /** A lane's action goes out at once, whatever else waits for its answer: lanes commute, and the pitch counts each
     *  lane alone (PROTOCOL.md 5b). Several may be on their way, in order. */
    private val laneOut=mutableListOf<JSONObject>()
    /** How many of each lane's actions this device holds. */
    private val laneK=mutableMapOf<String,Int>()
    private fun sendLane(lane:String,action:JSONObject) {
        val k=(laneK[lane] ?: 0)+1
        laneK[lane]=k
        val message=obj("t" to "act","n" to n,"lane" to lane,"k" to k,"a" to action,"c" to api.client,"id" to UUID.randomUUID().toString())
        if(match.child("players").items(lane).firstOrNull()?.optBoolean("cpu")==true)mades["$lane:$k"]=action
        laneOut+=message
        send(message)
    }
    /** A lane's action the pitch did not take. */
    private fun laneRefused(message:JSONObject,f:JSONObject) {
        val why=f.str("why")
        val lane=message.str("lane")
        val before=laneOut.any {it!==message && it.str("lane")==lane && it.optInt("k")<message.optInt("k")}
        if(why=="full" || why=="lane" && before) {
            // past the pitch's budget, or behind one that was: the same again in a moment
            val epoch=generation
            scope.launch {delay(1000);if(epoch==generation && !left && message in laneOut)socket?.send(message.toString())}
            return
        }
        laneOut-=message
        // a computer's, which another host sent first: held to theirs as it comes (applyAct)
        if(why=="lane" && match.child("players").items(lane).firstOrNull()?.optBoolean("cpu")==true)return
        val resigned=message.child("a").str("type")=="resign" && why !in listOf("over","match","no-match")
        // the pitch does not have it and never will: the race as the pitch has it
        resync()
        if(resigned)resignRefused()
    }
    /**
     * The throw changed in Settings: told to the pitch with `me`, so every seat in the lobby
     * shows it. While a match this member plays runs the pitch keeps the seat's level (server
     * 40); the app does not offer the change then (PitchSocial.THROW_LOCKED).
     */
    fun setThrow(next: String) {
        if (next==level) return
        level=next
        if (connected) send(obj("t" to "me","me" to obj("throw" to if (next=="standard") JSONObject.NULL else next)))
    }
    private var nextCard=0L
    fun refreshCard() {
        if(connected && api.signedIn) {
            nextCard=System.currentTimeMillis()+10_000
            connect() // a join carries a fresh card with every purchase
        }
    }
    // The aim of whoever throws, seen by everybody on the pitch (PROTOCOL.md 5 "cast", the web's src/net/aim.js).
    private val aimOut=AimSender()
    private val aimIn=AimBuffer()
    /** Another player's aim came in. */
    var onAim: ()->Unit = {}
    /** Their aim as it is to be drawn now, and whether there is more of it to come. */
    fun aimNow()=aimIn.at(clock().toDouble())
    val aimComes get()=aimIn.moving(clock().toDouble())
    /** This player's aim to the others; [release]: as it stood when the throw went, which nobody misses. */
    fun castAim(state:JSONObject?,release:Boolean=false) {
        if(observer || race || !connected || rebuilding || n==0)return
        aimOut.sample(state,clock().toDouble(),release)?.let {
            socket?.send(obj("t" to "cast","d" to it).apply {if(release)put("all",true)}.toString())
        }
        if(release)aimOut.reset()
    }
    fun emote(id: String) { if (api.signedIn && connected) send(obj("t" to "emote","id" to id)) }
    /** Only the player's own committed side can lose a reveal. In particular
     * there is no "lost" decision while the opponent can still change a throw. */
    fun lostOpening(need:JSONObject):String? {
        val side=playingSide ?: return null
        if(!canWrite || inbound.isNotEmpty() || !needsReveal(need,side))return null
        return if(keptOpening(n,side,need.optInt("round"))==null)side else null
    }
    private fun keptOpening(number:Int,side:String,round:Int):JSONObject? {
        val raw=api.vault.read("$memberKey.$number.$side") ?: return null
        return runCatching {JSONObject(raw)}.getOrNull()?.takeIf {
            it.str("type")=="togoReveal" && it.str("side")==side && it.optInt("round")==round &&
                it.str("baton").isNotBlank() && it.str("salt").isNotBlank()
        }
    }
    fun remember(reveal: JSONObject) = api.vault.put("$memberKey.$n."+reveal.str("side"),reveal.toString())
    // An acknowledgement can arrive while the engine is still showing
    // the local throw. Re-evaluate the actor once playback releases the engine.
    private var controlsDue=false
    fun playbackFinished() {
        if (controlsDue && connected && !rebuilding && available()) {
            controls()
            controlChanged()
        }
        // the next action waiting behind the playback, at once rather than on the next poll
        if (inbound.isNotEmpty() && available()) drain()
    }
    private fun controls() {
        controlsDue=false
        if (n==0 || rebuilding || oldMatch) return
        val engine=matchEngine ?: return
        val need=engine.call("need")
        val control=if(race)obj("sides" to JSONArray(listOfNotNull(playingSide)),"cpu" to (mine && !observer)).also {if(many)it.put("me",member)}
            else if (observer) obj("sides" to JSONArray(),"cpu" to false) else
            call("controlFor",obj("ctx" to context(),"me" to member,"need" to need)) as JSONObject
        engine.call("setControl",control)
        controlsSomething=(control.optJSONArray("sides")?.length() ?: 0)>0 || control.optBoolean("cpu")
        shown=!observer && runCatching { permission() }.getOrDefault(false)
        away=runCatching { awayNow(need) }.getOrNull()
        turn=runCatching { turnNow(need) }.getOrNull()
        // Each racer has a pitch of their own and throws from A's end of it, on lane B too
        // (the web's applySideView takes the thrower's side).
        val side=if(race)"A" else viewSide(control,need,shown)
        engine.look(side,"tv")
        if (!canWrite || need.str("kind")!="togo") return
        val current=n
        val epoch=generation
        // Ordinary Kubb defers resignations to the player's turn. A lost seal
        // would otherwise leave the lobby waiting forever. Match the web's
        // host grace period and check the current head again after the wait.
        if(mine && openingStuck(need))scope.launch {
            delay(10_000)
            if(epoch==generation && current==n && mine && canWrite && available() &&
                inbound.isEmpty() && openingStuck(engine.call("need"))) {
                edit("backToLobby",obj("n" to current))
            }
        }
        scope.launch { try {
            // Let the frame that changed the controls finish installing. After a
            // rebuild Lua no longer holds the reveal, but the device still does.
            yield()
            for(side in listOf("A","B")) {
                val reveal=keptOpening(current,side,need.optInt("round")) ?: continue
                if(side=="B")delay(180)
                if(epoch!=generation || current!=n || !canWrite || !available())return@launch
                val now=engine.call("need")
                if(now.str("kind")!="togo" || now.optInt("round")!=reveal.optInt("round"))continue
                // The engine refuses a missing commitment or a wrong salt, without mutating the game.
                val result=engine.call("apply",reveal)
                if (result.optBoolean("ok")) {
                    act(reveal,engine.call("snapshotWithHash"))
                    onMove(result,reveal)
                    return@launch
                }
            }
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            // As [drain]: nothing else catches what this scope throws, and the app would close.
            problem(e)
            if(epoch==generation && !left)stop("This match is out of step.")
        } }
    }
    /** Another member's action at the next seq, an unanswered own one counted as held. False when
     *  it is not the next one: the whole pitch is asked for. Judged by the host there is now; one
     *  [missed] while away, or heard just after the host changed ([Tunes.HOST_LATE_MS]), by every
     *  host of the match: a throw made for a player who was away can reach the pitch after they
     *  came back, and the pitch keeps it (the web's `hostsNow`). */
    /** Every action of this match as this device saw it, for its replay (the web's replayHere). */
    private val played=mutableListOf<JSONObject>()
    private fun keep(f:JSONObject) {played+=obj("a" to f.opt("a"),"h" to f.opt("h"),"ts" to f.opt("ts"))}
    /** The finished match from its first action, or null when any of it is missing. */
    val replay:JSONObject? get() {
        val meta=start.child("meta")
        val engine=match.str("engine").ifEmpty {meta.str("engine")}
        if(race || oldMatch || n==0 || engine.isEmpty() || start.str("snap").isEmpty() || played.isEmpty() || played.size!=seq)return null
        return obj("engine" to engine,"start" to start.str("snap"),"h0" to start.opt("h0"),"log" to JSONArray(played),"names" to "check")
    }
    /** After a replay the board holds another state than the match: made again from the pitch's. */
    fun showAgain() {if(n>0 && connected)resync() else if(n>0)connect()}
    private fun applyAct(f: JSONObject, missed: Boolean=false): Boolean {
        if (f.optInt("n")!=n || f.optInt("seq")!=heldSeq()+1) { resync(); return false }
        val counted=if(race && !f.isNull("lane"))f.str("lane") else ""
        if(counted.isNotEmpty()) {
            if(f.optInt("k")<=(laneK[counted] ?: 0)) {
                // a computer's that this device made too, as another host does: a throw is the seed's, so the same
                seq=f.optInt("seq")
                val own=mades["$counted:${f.optInt("k")}"]
                keep(f)
                if(own!=null && !alike(own,f.child("a"))) {resync();return false}
                return true
            }
            laneK[counted]=f.optInt("k")
        }
        val any=missed || race || heardAt-hostAt<=Tunes.HOST_LATE_MS
        val ctx=context().also { if (any && hosts.isNotEmpty()) it.put("host",JSONArray(hosts)) }
        val engine=matchEngine ?: run { resync(); return false }
        val result=engine.call("applyFrom",obj("a" to f.getJSONObject("a"),"from" to f.str("m"),"ctx" to ctx,"check" to true))
        val lane=race && !f.isNull("lane")
        val taken=lane || result.optBoolean("ok") && engine.call("hash").str("hash")==f.str("h")
        if(race && !lane && taken)raceEnded=true
        // with an own action unanswered the board here may be on a branch the pitch never took
        // (the host stood in at that seq while this client was away): ask for the whole pitch
        if (!taken && sent?.str("t")=="act") { resync(); return false }
        require(taken)
        seq=f.optInt("seq"); keep(f); controls(); onMove(result,f.getJSONObject("a"))
        return true
    }
    /** The last action this client holds: the pitch's head as it has it, or its own sent action
     *  still unanswered when that is later (it was applied here before it was sent). */
    private fun heldSeq()=maxOf(seq,sent?.takeIf { it.str("t")=="act" }?.optInt("seq") ?: 0)
    /** [own] is the action after the head of the match on the board. */
    private fun next(own: JSONObject?)=own!=null && n>0 && own.optInt("n")==n && own.optInt("seq")==head.optInt("seq")+1
    /** The match was made again from the pitch's, without this member's action that never
     *  arrived there: applied here again and sent again, unchanged. One that no longer goes on
     *  from the head is given up, and the whole match asked for once more. */
    private fun again(engine: Lua) {
        if(race) {
            // the lanes' unanswered ones, each the next of its lane still; what the log has already is answered
            val waiting=laneOut.toList()
            laneOut.clear()
            for(own in waiting) {
                val lane=own.str("lane")
                if(own.optInt("n")!=n || own.optInt("k")!=(laneK[lane] ?: 0)+1)continue
                val result=engine.call("applyFrom",obj("a" to own.getJSONObject("a"),"from" to member,"ctx" to context(),"check" to true))
                if(!result.optBoolean("ok"))continue
                laneK[lane]=own.optInt("k")
                laneOut+=own
                send(own)
            }
            return
        }
        val own=sent?.takeIf { it.str("t")=="act" } ?: return
        if (!next(own)) { sent=null; return }
        val result=engine.call("applyFrom",obj("a" to own.getJSONObject("a"),"from" to member,"ctx" to context(),"check" to true))
        if (result.optBoolean("ok") && engine.call("hash").str("hash")==own.str("h")) {
            unsent=false; send(own)
        }
        else { sent=null; if (result.optBoolean("ok")) resync() }
    }
    private fun say(message: String) { status=message; update() }
    private fun rebuild() {
        // the match's own engine; one this build does not carry is shown, never played
        val mm=EngineCatalog.majorMinor(match.str("engine").ifEmpty { start.child("meta").str("engine") })
        if(modePitch && mm!=Supported.NEWEST)return stop(ModePitch.UPDATE)
        if (mm==null || mm !in engines.carries) {
            matchEngine=null; oldAt=n; rebuilding=false; held=false; sent=null
            status=EngineWords.OLD_MATCH
            return
        }
        val engine=engines.lua(mm)
        val meta=start.child("meta")
        if(modePitch) {
            val options=meta.child("setup")
            val valid=mode.validDoc(doc) && mode.validSetup(options) &&
                EngineCatalog.majorMinor(meta.str("engine"))==mm && EngineCatalog.majorMinor(meta.str("version"))==mm &&
                (mode!=KubbMode.BASEBALL || options.child("variantOptions").optInt("innings",6)==doc.child("variantOptions").optInt("innings",6)) &&
                (callOn(engine,"mayPlay",obj("engine" to mm,"match" to meta)) as? JSONObject)?.optBoolean("ok")==true
            if(!valid)return stop(ModePitch.UPDATE)
        }
        matchEngine=engine
        hosts.clear()
        hosts+=start.ids("hosts").ifEmpty { listOf(match.str("host")) }+host
        hosts-=""
        val players=match.child("players")
        val known=ModePitch.sidesIn(players).flatMap(players::items).map { it.str("name") }
        val initial=start.str("snap")
        if (initial.isNotEmpty()) {
            val report=engine.call("names.check",obj("snap" to initial))
            require(report.optBoolean("allowed") && report.items("names").all { !it.optBoolean("typed") || it.str("text") in known })
        }
        val args=obj("start" to initial.ifEmpty { null },"setup" to start.child("meta").opt("setup"),
            "h0" to start.str("h0"),"check" to true,"use" to true,"log" to log,
            "ctx" to obj("host" to (start.optJSONArray("hosts") ?: JSONArray(listOf(match.str("host")))),"players" to players),
            "head" to obj("h" to head.str("h"),"snap" to head.opt("snap")))
        if(race) {
            val lanes=head.child("lanes")
            if(lanes.length()==0 || ModePitch.sidesIn(players).any {l->players.items(l).firstOrNull().let {p->
                    p==null || lanes.str(l)!=if(p.optBoolean("cpu"))"" else p.str("id")}})return stop(ModePitch.UPDATE)
            laneK.clear();mades.clear()
            for(l in ModePitch.sidesIn(players))laneK[l]=head.child("k").optInt(l)
            raceAt=head.getLong("at")
            raceEnded=head.optBoolean("over")
            if(head.isNull("h"))args.remove("head")
        }
        val spare=if(race && log.length()>0)engines.spare(mm) else null
        if(spare==null)return rebuilt(engine,engine.call("rebuild",args))
        // A race has no snapshot until it ends, and every throw of it is thrown again: seconds, for one that has
        // run a while. That is done on another engine and another thread, and this one takes what came of it.
        // What the pitch says meanwhile waits in its order.
        remaking=true
        val epoch=generation
        update()
        scope.launch {
            try {
                val result=withContext(Dispatchers.Default) {spare.use {it.call("rebuild",args)}}
                if(epoch!=generation || left)return@launch
                remaking=false
                if(result.optBoolean("ok"))engine.call("restore",obj("snap" to result.str("snap"),"strict" to true))
                rebuilt(engine,result)
                drain()
                // it may have been over before anybody was here to say so
                finishRace()
            }
            catch(e:CancellationException) {throw e}
            catch(e:Exception) {
                if(epoch!=generation || left)return@launch
                remaking=false
                problem(e);stop("This match is out of step.")
            }
        }
    }
    /** A race being made again on another thread: nothing else is read until it is there. */
    private var remaking=false
    /** The match made again is the one on this engine: played on from here. */
    private fun rebuilt(engine:Lua,result:JSONObject) {
        require(result.optBoolean("ok") && (race && head.isNull("h") || result.str("hash")==head.str("h")))
        if(modePitch) {
            val state=engine.call("need").child("variant")
            if(!mode.validNeed(state,doc))return stop(ModePitch.UPDATE)
        }
        seq=head.optInt("seq"); played.clear(); log.objects().forEach(::keep); rebuilding=false; held=true; aimIn.clear(); aimOut.reset(); again(engine); controls(); installed()
        if(many) {
            goneSince.clear()
            watchingAway?.cancel()
            val match=n
            watchingAway=scope.launch {
                while(!left && n==match && !raceEnded) {
                    delay(1000)
                    try {putOutAway()} catch(e:CancellationException) {throw e}
                    catch(e:Exception) {problem(e);stop("This match is out of step.");break}
                }
            }
        }
    }
    /** The computers' actions this device made in the race, by lane and count. */
    private val mades=mutableMapOf<String,JSONObject>()
    private var raceEnded=false
    private var raceAt=0L
    private var offset=Long.MIN_VALUE
    private var dismissedClaim:TurnClaim?=null
    private fun settledTurn()=modePitch && !race && canWrite && !oldMatch && available() && inbound.isEmpty() && n>0
    private fun serverNow()=if(offset==Long.MIN_VALUE)0L else clock()+offset
    fun offeredClaim():TurnClaim? {
        if(!settledTurn())return null
        return TurnClaim.offered(mode,observer,playingSide,n,seq,head)?.takeUnless {it==dismissedClaim}
    }
    fun untilClaim(claim:TurnClaim)=(claim.at-serverNow()).coerceAtLeast(0)
    fun claimStillDue(claim:TurnClaim):Boolean {
        if(claim!=offeredClaim() || untilClaim(claim)>0)return false
        val engine=matchEngine ?: return false
        val need=engine.call("need")
        return claim.due(serverNow(),need) && claim.canEnd(need,serverNow(),engine.call("snapshotWithHash").str("snap"))
    }
    fun waitForTurn(claim:TurnClaim) { dismissedClaim=claim }
    fun checkTurn(number:Int,atSeq:Int) {
        if(settledTurn() && number==n && atSeq==seq && !observer && !head.has("claim"))resync()
    }
    fun endForAbsence(claim:TurnClaim):Boolean {
        if(claim!=offeredClaim())return false
        val engine=matchEngine ?: return false
        val packet=claim.packet(engines as? EngineCatalog ?: return false,engine,serverNow(),api.client) ?: return false
        dismissedClaim=claim
        write(packet)
        return true
    }

    fun raceMillis()=if(race && offset!=Long.MIN_VALUE && raceAt>0)clock()+offset-raceAt-3000 else -3000L

    private fun finishRace() {
        // a racer's to say, or in Kubb 99 the host's who only watches: the racers may all have gone
        if(!race || raceEnded || !canWrite || laneOut.isNotEmpty() || n==0 || sent?.str("t")=="end" ||
            playingSide==null && !(many && mine))return
        val engine=matchEngine ?: return
        if(engine.call("need").str("kind")!="over")return
        val snap=engine.call("snapshotWithHash")
        write(obj("t" to "end","n" to n,"seq" to seq,"h" to snap.str("hash"),"snap" to snap.str("snap")))
    }

    private fun receive(f: JSONObject) {
        val type=f.str("t")
        if(f.str("re")=="move" && type in listOf("ok","error")) {
            moveReply?.takeIf {it.first==f.str("id")}?.second?.complete(f.takeIf {type=="ok"})
            return
        }
        if(type=="move") {
            if(moves && connected && f.str("m")==host && host.isNotEmpty() && !mine && doc.isNull("house") && f.has("to")) {
                val moveTo=KubbMode.of(f.str("variant","kubb"),f.str("game"))
                onTransfer?.invoke(f.str("to"),moveTo)
            }
            return
        }
        if(modePitch && f.has("ts"))offset=maxOf(offset,f.getLong("ts")-heardAt)
        if (type in listOf("joined","state")) {
            if (type=="joined") {
                asksPin=null
                watchAttempts=0
                paymentMade=f.optLong("made").takeIf { it>0 }
                retriedCard=false
                // A running mode game restores the account's original seat even on another device.
                if(modePitch && !observer)f.str("you").takeIf { it.isNotBlank() && it!=member }?.let {
                    member=it
                    api.vault.put(memberKey,it)
                }
            }
            f.str("key").takeIf { it.isNotEmpty() }?.let { api.vault.put("$memberKey.key",it) }
            serial=f.optInt("s"); version=f.optInt("v",version); members=f.getJSONArray("members")
            host=f.str("host"); hostAt=heardAt; connected=true; retry=0; status=""; resyncing=false
            Crumbs.add("net","open")
            // the document comes only when the version this client holds is not the current one
            if (f.has("doc")) doc=f.optJSONObject("doc") ?: obj()
            if(!validRoom())return stop(ModePitch.UPDATE)
            val m=f.optJSONObject("match")
            m?.optInt("n")?.takeIf { it>0 }?.let { matchN=it }
            if(sent?.optBoolean("claim")==true) {
                // Claims were calculated separately. Rebuild from the server
                // rather than applying an unanswered claim optimistically.
                sent=null
                held=false
            }
            if (type=="joined" && held && m!=null && !m.optBoolean("full",true) && m.optInt("n")==n) {
                // a resume (PROTOCOL.md 7): the actions missed, then every action not yet answered again
                rebuilding=false; unsent=false
                head=m
                held=true
                // a missed action may come from a host of before (the computer's, a side stood in for)
                hosts+=m.ids("hosts")
                for (act in m.items("acts")) if (!applyAct(act,missed=true)) break
                if (!resyncing) sent?.let { send(it) }
                // the host or a seat may have changed while away, missed actions or none
                if (!resyncing) { controls(); controlChanged() }
            } else {
                // the whole pitch: an action not yet answered is in its log, or lost its place to
                // another's, or is the next one (it never arrived): that one goes again ([again])
                head=m ?: obj()
                if (sent?.str("t")!="act" || !next(sent)) sent=null
                if (n>0) {
                    rebuilding=true; page=0; log=JSONArray()
                    if (head.isNull("log")) scope.launch { delay(5100); if (rebuilding && !remaking) send(obj("t" to "resync")) }
                } else rebuilding=false
                held=!rebuilding
            }
            // a PLAY AGAIN asked while this host was away is answered on its return
            if (n==0) checkAgain()
            lobbyChanged()
            update()
            return
        }
        if (type in listOf("member","left","host","doc","start","act","ok","end") && f.has("s")) {
            // a resync is out: nothing stamped is taken until its state comes (PROTOCOL.md 5 resync)
            if (resyncing) return
            val stamp=f.optInt("s")
            if (stamp<=serial) {
                // only an answer to an action sent again (`dup`) comes stamped from before
                if (type!="ok") return
            } else if (stamp!=serial+1) return resync()
            else serial++
        }
        when(type) {
            "member","left","host" -> {
                val m=f.child("member")
                val id=if(type=="left") f.str("id") else m.str("id")
                host=f.str("host",host)
                members=JSONArray(members.objects().filter { it.str("id")!=id }+listOfNotNull(m.takeIf { type=="member" }))
                if (n>0 && !rebuilding) {controls();controlChanged()}
                // the host handed on while a PLAY AGAIN waits: the new host answers it
                if (n==0) checkAgain()
                if (type=="left") pruneLater()
            }
            "log" -> {
                // between matches the pitch still sends the last one's log to whoever joins: nothing to
                // make again here (the web keeps it only for its replay)
                if (n==0) return
                require(rebuilding && f.optInt("n")==n && f.getInt("i")==page++)
                if (page==1) start=f.getJSONObject("start")
                f.items("acts").forEach { log.put(it) }
                if (page==f.getInt("of")) rebuild()
            }
            "ok","start","doc" -> {
                val lane=laneOut.find {type=="ok" && it.str("id")==f.str("id")}
                if(lane!=null) {
                    laneOut-=lane
                    // the pitch's order on this one line: what came before it is here already
                    seq=maxOf(seq,f.optInt("seq"))
                    keep(lane)
                    finishRace()
                    update()
                    return
                }
                val packet=if (type=="ok") {
                    val msg=sent ?: return
                    if (msg.str("id")!=f.str("id")) return
                    sent=null; msg
                } else f
                version=f.optInt("v",version)
                if (packet.has("doc")) { doc=packet.getJSONObject("doc");if(status==CHOOSE_SIDE)status="" }
                if(!validRoom())return stop(ModePitch.UPDATE)
                if (packet.str("t")!="start" && packet.str("t")!="act") checkAgain()
                unready()
                if (packet.str("t")=="set") lastWrite=obj("landed" to true)
                if (packet.str("t")=="start") {
                    matchN=packet.optInt("n",matchN)
                    start=obj("snap" to packet.str("snap"),"h0" to packet.str("h"),"meta" to packet.child("meta"))
                    head=obj("h" to packet.str("h"),"seq" to 0,"at" to f.opt("ts"),"lanes" to f.opt("lanes"))
                    log=JSONArray()
                    status="" // what refused an earlier start is over
                    rebuild()
                } else if (packet.str("t")=="act") {
                    if(packet.optBoolean("claim")) {
                        val engine=matchEngine ?: return resync()
                        val action=packet.getJSONObject("a")
                        val result=engine.call("apply",action)
                        if(!result.optBoolean("ok") || engine.call("hash").str("hash")!=packet.str("h"))return resync()
                        seq=packet.getInt("seq")
                        keep(packet)
                        controls()
                        onMove(result,action)
                        update()
                        return
                    }
                    seq=maxOf(seq,if(race)f.getInt("seq") else packet.getInt("seq"))
                    keep(packet)
                    if(race && packet.optBoolean("over"))raceEnded=true
                    if (packet.child("a").str("type")=="togoReveal") api.vault.put("$memberKey.$n."+packet.child("a").str("side"),null)
                    if (available()) controls() else controlsDue=true
                } else if(packet.str("t")=="end")raceEnded=true
            }
            "no" -> { doc=f.child("doc"); version=f.optInt("v"); sent=null
                if(!validRoom())return stop(ModePitch.UPDATE)
                if(modePitch)startedFor=-1
                status="The pitch changed. Try again."
            }
            "refused" -> {
                laneOut.find {it.str("id")==f.str("id")}?.let {return laneRefused(it,f)}
                // somebody's last action is on its way, and the race's end goes again after it
                if(race && sent?.str("t")=="end" && sent?.str("id")==f.str("id") && f.str("why")=="seq") {sent=null;return}
                // someone else took this seq first, or the action was not this member's to send:
                // back to the head, and the whole pitch again (the web's onRefused)
                if (sent?.str("id")!=f.str("id")) return
                refused=obj("id" to f.str("id"),"why" to f.str("why"))
                // a match that ended meanwhile needs no word: its end is what the player sees
                val resigned=resignation() && f.str("why") !in listOf("over","match","no-match")
                sent=null
                resync()
                if(resigned)resignRefused()
                return
            }
            // a match this build does not carry: its actions are counted, never applied
            "act" -> if (oldMatch) seq=f.optInt("seq") else if (!applyAct(f)) return
            "end" -> {
                if(!race || f.optInt("seq")!=seq || matchEngine?.call("hash")?.str("hash")!=f.str("h"))return resync()
                raceEnded=true
            }
            "house" -> onHouse(f.str("go"))
            "emote" -> onEmote(f.str("id"),if(members.objects().find {it.str("id")==f.str("m")}?.str("role")=="observer") "spectator" else "opponent",f.str("m"))
            "error" -> {
                if(!connected && observer && watchAttempts>0 && f.str("code")=="no-pitch") {
                    // A watcher can arrive before the first player. The server
                    // refuses spectators on an empty pitch. Retry only this move.
                    watchAttempts--
                    val epoch=++generation
                    socket?.cancel();socket=null
                    inbound.clear()
                    status="Waiting for the others"
                    update()
                    scope.launch {delay(3000);if(!left && generation==epoch)connect()}
                    return
                }
                if(f.str("re")=="cast")return // too many at once: the next goes when it may
                val lane=laneOut.find {it.str("id")==f.str("id")}
                if(lane!=null && f.str("code") !in listOf("replaced","update"))
                    return laneRefused(lane,obj("why" to if(f.str("code")=="rate")"full" else f.str("code")))
                if(f.str("re")=="emote") {
                    if(f.str("code") in listOf("no-card","not-owned") && System.currentTimeMillis()>=nextCard)refreshCard()
                    return // never clear an unrelated throw in flight
                }
                if (f.str("code")=="bad-key" && !renewed) {
                    // the key this member was given is not the pitch's: a new member, joined again on this socket
                    renewed=true
                    member=UUID.randomUUID().toString()
                    api.vault.put(memberKey,member)
                    api.vault.put("$memberKey.key",null)
                    joinAgain()
                    return
                }
                if (f.str("code")=="elsewhere") {
                    // the account went to another device: a watcher keeps watching without the card
                    if (observer && connected) return
                    sent=null
                    return inUseElsewhere()
                }
                // a start the pitch refused leaves everyone in the lobby, which says why
                val unstarted=when {
                    !connected || f.str("re")!="start" || f.str("code") in listOf("replaced","fixed","update") -> null
                    else -> (if(modePitch)ModePitch.startRefused(f.str("code")) else null) ?: ModePitch.NOT_STARTED
                }
                if(unstarted!=null) {
                    sent=null
                    // a racer went as it started: once they are back it begins by itself
                    if(f.str("code")=="away")startedFor=-1
                    return say(unstarted)
                }
                asksPin=f.takeIf {it.str("code")=="pin" && !connected}
                if(asksPin!=null) {
                    pinWait=if(f.str("why")=="wait")clock()+f.optLong("retry",600_000L) else 0
                    return stop(ModePitch.PIN)
                }
                if(modePitch)when(f.str("code")) {
                    "variant" -> {
                        if(f.str("why")=="other")return stop(ModePitch.UPDATE)
                        if(!retriedCard && !connected && f.str("why") in listOf("expired","invalid","off")) {
                            retriedCard=true
                            return connect()
                        }
                        return stop(if(f.str("why")=="account")ModePitch.PAUSED else ModePitch.NO_CARD)
                    }
                    "fixed","update","options" -> return stop(ModePitch.UPDATE)
                    "pin" -> return stop(ModePitch.PIN)
                    "no-pitch" -> return stop("This pitch is gone.")
                    "full" -> return stop("This pitch is full")
                }
                if (sent?.str("t")=="set") lastWrite=obj("landed" to false,"error" to f.str("code"))
                val resigned=resignation() && f.str("re")=="act"
                sent=null
                if (f.str("re")=="join" || !connected || f.str("code") in listOf("replaced","update"))
                    return stop(f.str("code"),f.str("why"),refusal(f.str("code"),f.str("why")))
                if(resigned) {
                    // the board here has already given up: back to the pitch's, as for a refusal
                    resync()
                    return resignRefused()
                }
                status=refusal(f.str("code"),f.str("why"))
            }
        }
        finishRace()
        lobbyChanged()
        update()
    }
    /** What a refusal says to the player, in the web's words: never the server's code. */
    private fun refusal(code:String,why:String)=when(code) {
        "pin" -> ModePitch.PIN
        "no-pitch","faded","bad-pitch" -> "This pitch is gone."
        "full" -> "This pitch is full"
        "replaced" -> if(why=="kicked")"The host took you off this pitch." else "Open somewhere else"
        "update" -> ModePitch.UPDATE
        "rate" -> "Too many sent at once. Try again in a moment."
        else -> "That did not work. Try again in a moment."
    }
    private fun validRoom()=if(modePitch)mode.validDoc(doc) else doc.isNull("variant")

    /** The same automatic seating as the web. A new owner sets the innings and
     * takes a seat in a single write. A lost race to sit retries on the new doc. */
    private fun fillSeats() {
        val settings=invite ?: return
        if(!canWrite || n!=0 || welcoming())return
        if(modePitch && !modeAccess()) { status=ModePitch.PAUSED;return }
        val lobby=call("lobbyOf",obj("doc" to doc)) as JSONObject
        val sides=listOf("A","B")
        if(many)return fillMany(lobby)
        val seats=sides.map {ModePitch.seats(lobby,it)}
        val empty=seats.indexOfFirst {it.isBlank()}
        if(member !in seats && empty>=0) {
            if(waitsToSit())return
            var next=call("joinTeam",obj("doc" to doc,"id" to member,"side" to sides[empty])) as? JSONObject ?: return
            if(mode==KubbMode.BASEBALL && make && mine && lobby.optInt("n")==0 && settings.innings!=6)
                next=call("setOptions",ModePitch.options(settings.innings).put("doc",next)) as? JSONObject ?: next
            write(obj("t" to "set","base" to version,"doc" to next))
            return
        }
        if(empty>=0 && startRefused) {status="";startRefusal=""}
        val round=lobby.optInt("n",0)
        if(!mine || empty>=0 || startedFor==round)return
        // a race needs both at once: it starts by itself when the other is back
        if(race && seatsAway().isNotEmpty())return
        startedFor=round
        scope.launch { yield(); if(!left && n==0 && mine && canWrite)startAgain() }
    }

    /** Kubb 99's place for whoever comes: on the side with fewer people, the first when level. It begins with the
     *  host's START alone. */
    private fun fillMany(lobby:JSONObject) {
        val teams=lobby.child("teams")
        val a=teams.ids("A");val b=teams.ids("B")
        if(member in a || member in b)return
        val side=if(b.size<a.size)"B" else "A"
        if((if(side=="A")a else b).size>=mode.seats || waitsToSit())return
        var next=call("joinTeam",obj("doc" to doc,"id" to member,"side" to side)) as? JSONObject ?: return
        val level=invite?.level.orEmpty()
        if(make && mine && lobby.optInt("n")==0 && level in KubbMode.LEVELS.drop(1))
            next=call("setOptions",ModePitch.computers(level).put("doc",next)) as? JSONObject ?: next
        write(obj("t" to "set","base" to version,"doc" to next))
    }

    /** In the lobby: the pitch's engine said again when it changed; an old match's words cleared. */
    private fun lobbyChanged() {
        if (n!=0) return
        if (status==EngineWords.OLD_MATCH) status=""
        if (several && connected) speak(roomEngine().str("speak").ifEmpty { null })
        if(invite!=null)fillSeats()
    }
}

/** The web's pitch-checked.js resignedStuck and missingSeal conditions. */
internal fun needsReveal(need:JSONObject,side:String):Boolean {
    if(need.str("kind")!="togo" || !need.isNull("resignPending"))return false
    val thrown=need.child("thrown")
    val committed=need.child("blind").child("committed")
    val people=listOf("A","B").filterNot {need.child("throwers").child(it).optBoolean("cpu")}
    return side in people && !thrown.optBoolean(side) && committed.optBoolean(side) &&
        people.all {thrown.optBoolean(it) || committed.optBoolean(it)}
}
private fun openingStuck(need:JSONObject):Boolean {
    if(need.isNull("resignPending") || need.str("kind")!="togo")return false
    val check=JSONObject(need.toString()).apply {remove("resignPending")}
    return listOf("A","B").any { needsReveal(check,it) }
}

/** Two JSON values that say the same: Android's org.json has no `similar`. 1 and 1.0 are one number. */
internal fun alike(a:Any?,b:Any?):Boolean = when {
    a is JSONObject && b is JSONObject -> a.length()==b.length() && a.keys().asSequence().all {b.has(it) && alike(a.opt(it),b.opt(it))}
    a is JSONArray && b is JSONArray -> a.length()==b.length() && (0 until a.length()).all {alike(a.opt(it),b.opt(it))}
    a is Number && b is Number -> a.toDouble()==b.toDouble()
    else -> a==b
}
