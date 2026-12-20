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

class Pitch(private val api: Transport, private val engine: Lua, private val scope: CoroutineScope,
            val code: String, val observer: Boolean, private val name: String,
            level: String, private val pin: String, private val make: Boolean) {
    var update: () -> Unit = {}
    var installed: () -> Unit = {}
    /** Another device's action, applied here: the engine's result and the action. */
    var onMove: (JSONObject, JSONObject) -> Unit = { _,_ -> }
    var controlChanged: ()->Unit = {}
    /** An emote another member sent: its id, the place (`spectator` for a watcher's, else
     *  `opponent`) and the member who sent it. */
    var onEmote: (String, String, String) -> Unit = { _,_,_ -> }
    var onHouse: (String) -> Unit = {}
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
    private val memberKey = "pitch.$code." + if (observer) "observer" else "player"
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
        private set
    val mine get()=host==member
    val you get()=member
    val match get()=doc.child("match")
    // The host can drive both sides. Only a player in the lineup has a grade.
    val playingSide:String? get()=if(observer)null else listOf("A","B").firstOrNull { side->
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
    internal var ended: JSONObject?=null
        private set
    /** The last lobby write: `landed`, and the error code when it was refused. */
    internal var lastWrite: JSONObject?=null
        private set
    private var sent: JSONObject?=null
    private var rebuilding=false
    internal var head=obj()
        private set
    internal var start=obj()
        private set
    internal var log=JSONArray()
        private set
    private var page=0
    private var waiting=false
    private val inbound=ArrayDeque<JSONObject>()
    /** The ids of this member's writes not yet answered: one at most. */
    internal val outbox get()=listOfNotNull(sent?.str("id"))
    val canWrite get()=connected && !rebuilding && !resyncing && sent==null && !observer
    /** Actions received and not yet shown: what a watcher is behind by. */
    val backlog get()=inbound.count { it.str("t")=="act" }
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
    fun call(method: String,args: JSONObject=obj())=engine.call("pitch.$method",args).opt("value")
    private fun context()=obj("players" to match.opt("players"),"cpu" to match.opt("cpu"),"host" to host,
        "connected" to JSONArray(members.objects().filter { it.optBoolean("connected") }.map { it.str("id") }))
    fun permission(): Boolean {
        if (!canWrite || n==0) return false
        val need=engine.call("need")
        return if (need.optBoolean("cpu")) mine else call("mayAct",obj("ctx" to context(),"need" to need,"me" to member))==true
    }
    /** [permission] as of the last change to the match or its members: what the board shows.
     *  A side the host may stand in for is shown only while its player is away. */
    @Volatile var shown=false
        private set
    fun connect() {
        // in use on another device: only USE HERE connects again (a pending resync or send must not)
        if (left || elsewhere) return
        generation++
        val epoch=generation
        socket?.cancel()
        inbound.clear()
        // an action not yet answered is sent again after the join, unchanged (PROTOCOL.md 7);
        // a lobby write is not: its base may be gone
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
            val me=(call("announce",obj("carries" to JSONArray(listOf("3.2")))) as JSONObject)
                .put("name",name).put("level","club")
            if (level!="standard") me.put("throw",level)
            fun hello()=obj("t" to "join","member" to member,"me" to me,
                "role" to if(observer)"observer" else "player","create" to make,"rev" to 3,
                "key" to api.vault.read("$memberKey.key"),"card" to card,"emotes" to 1,"pin" to pin.ifEmpty { null }).also {
                    // resume: the document version and the last action held, an unanswered own one included
                    if (held) it.put("v",version).put("n",n).put("seq",heldSeq())
                }
            joinAgain={ socket?.send(hello().toString()) }
            socket=open(code,object: WebSocketListener(){
                override fun onOpen(webSocket: WebSocket,response: Response) { webSocket.send(hello().toString()) }
                override fun onMessage(webSocket: WebSocket,text: String) {
                    scope.launch {
                        if (epoch==generation && !left && text!="pong") runCatching {
                            require(text.length<1024*1024)
                            inbound.addLast(JSONObject(text))
                            require(inbound.size<512)
                            drain()
                        }.onFailure { problem(it); stop("This match is out of step.") }
                    }
                }
                override fun onFailure(webSocket: WebSocket,t: Throwable,response: Response?)=dropped(epoch)
                override fun onClosed(webSocket: WebSocket,code: Int,reason: String)=dropped(epoch)
            })
        }
    }
    private var joinAgain: () -> Unit = {}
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
            connected=false; status="Reconnecting…"; Crumbs.add("net","reconnecting"); update()
            delay(500L shl minOf(retry++,5))
            if (epoch==generation && !left) connect()
        }
    }
    private fun stop(message: String, why: String="") {
        ended=obj("code" to message,"why" to why.ifEmpty { null })
        generation++; socket?.cancel(); socket=null; connected=false
        Crumbs.add("net",if (message=="replaced") "replaced" else "closed")
        // the app leaves the board: a join after this (USE HERE) installs the whole match again
        held=false
        status=message; sent=null; inbound.clear(); update()
    }
    fun leave() {
        inbound.clear()
        left=true; generation++; wsJob?.cancel(); renewal?.cancel()
        socket?.send("""{"t":"leave"}""")
        socket?.close(1000,null)
        socket=null; connected=false
        Crumbs.add("net","closed")
    }
    fun drain() {
        if (waiting) return
        waiting=true
        try {
            while(inbound.isNotEmpty()) {
                val f=inbound.first()
                if (!available() && f.str("t") !in listOf("emote","cast","ok","pong")) {
                    scope.launch { delay(35); drain() }
                    break
                }
                inbound.removeFirst()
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
        send(message)
        update()
    }
    fun edit(method: String,args: JSONObject) {
        if (!canWrite) return
        val next=call(method,args.put("doc",doc)) as? JSONObject ?: return
        write(obj("t" to "set","base" to version,"doc" to next))
    }
    /** The host starts the next match: set by the app (it holds the clock). */
    var startAgain: () -> Unit = {}
    private var againFor=-1
    /** PLAY AGAIN pressed by any player (engine 1.13.1, the document's `again`): the host
     *  starts the next match with the same teams and options, once a match number, as the
     *  web's startAgain and the iPhone's do. */
    private fun checkAgain() {
        if (!mine || observer || !canWrite) return
        val l=call("lobbyOf",obj("doc" to doc)) as? JSONObject ?: return
        if (!l.optBoolean("again") || l.optBoolean("started")) return
        val ln=l.optInt("n",-1)
        if (ln==againFor) return
        againFor=ln
        scope.launch { startAgain() }
    }
    fun start(clock: JSONObject) {
        if (!mine || !canWrite) return
        val lineup=call("lineup",obj("doc" to doc,"members" to members,"engine" to "3.2")) as? JSONObject
            ?: return say("Choose a side first.")
        val asPlayers=call("speakAs",obj("members" to members,"engine" to "3.2"))
        val args=obj("doc" to doc,"players" to lineup.get("players"),"members" to asPlayers,"host" to member,"lenient" to false)
        val check=call("startCheck",args) as JSONObject
        if (!check.optBoolean("ok")) return say(check.str("text","Everyone needs the current game."))
        val setup=call("matchOptions",obj("doc" to doc,"lineup" to lineup,"seed" to Random.nextInt(Int.MAX_VALUE),"start" to clock)) as JSONObject
        for(side in listOf("A","B")) {
            if(lineup.child("players").items(side).size>1){
                val team=engine.call("names.roll",obj("kind" to "team","seed" to Random.nextInt(Int.MAX_VALUE)))
                setup.child("teams").child(side).put("name",team.getString("text"))
            }
        }
        if (setup.str("togo")=="on" || setup.optBoolean("togo")) setup.put("togoBlind",true)
        engine.call("new",setup.put("mode","match"))
        val initial=engine.call("snapshotWithHash")
        val next=call("startMatch",args.put("setup",setup).put("cpu",lineup.opt("cpu"))
            .put("snap",initial.str("snap")).put("hash",initial.str("hash"))) as? JSONObject ?: return say("Cannot start yet.")
        val m=next.getJSONObject("match")
        val header=obj("n" to m.get("n"),"players" to m.get("players"),"cpu" to m.opt("cpu"),
            "host" to member,"engine" to m.get("engine"))
        val meta=obj("v" to 1,"setup" to setup,"engine" to m.get("engine"),"version" to engine.version,
            "players" to m.get("players"),"cpu" to m.opt("cpu"))
        write(obj("t" to "start","base" to version,"doc" to next.put("match",header),
            "n" to header.get("n"),"h" to initial.str("hash"),"snap" to initial.str("snap"),"meta" to meta))
    }
    fun act(action: JSONObject,snapshot: JSONObject) {
        // the engine has this action already: unsent, the board is ahead of the pitch, so the
        // next join asks for the whole match rather than resuming
        if (!canWrite) { held=false; return connect() }
        val message=obj("t" to "act","n" to n,"seq" to seq+1,"a" to action,"h" to snapshot.str("hash"),
            "snap" to snapshot.str("snap"),"c" to api.client)
        if (engine.call("need").str("kind")=="over") message.put("over",true)
        write(message)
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
    fun emote(id: String) { if (api.signedIn && connected) send(obj("t" to "emote","id" to id)) }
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
        if (n==0 || rebuilding) return
        val need=engine.call("need")
        val control=if (observer) obj("sides" to JSONArray(),"cpu" to false) else
            call("controlFor",obj("ctx" to context(),"me" to member,"need" to need)) as JSONObject
        engine.call("setControl",control)
        controlsSomething=(control.optJSONArray("sides")?.length() ?: 0)>0 || control.optBoolean("cpu")
        shown=!observer && runCatching { permission() }.getOrDefault(false)
        engine.call("setView",obj("side" to (control.optJSONArray("sides")?.optString(0)?.takeIf { it in listOf("A","B") }?:"A"),"watch" to "tv"))
        if (!canWrite || need.str("kind")!="togo") return
        val current=n
        val epoch=generation
        scope.launch {
            // Let the frame that changed the controls finish installing. After a
            // rebuild Lua no longer holds the reveal, but the device still does.
            yield()
            for(side in listOf("A","B")) {
                val key="$memberKey.$current.$side"
                val reveal=api.vault.read(key)?.let { JSONObject(it) } ?: continue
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
        }
    }
    /** Another member's action at the next seq, an unanswered own one counted as held. False when
     *  it is not the next one: the whole pitch is asked for. */
    private fun applyAct(f: JSONObject, hosts: JSONArray?=null): Boolean {
        if (f.optInt("n")!=n || f.optInt("seq")!=heldSeq()+1) { resync(); return false }
        val ctx=context().also { if (hosts!=null && hosts.length()>0) it.put("host",hosts) }
        val result=engine.call("applyFrom",obj("a" to f.getJSONObject("a"),"from" to f.str("m"),"ctx" to ctx,"check" to true))
        val taken=result.optBoolean("ok") && engine.call("hash").str("hash")==f.str("h")
        // with an own action unanswered the board here may be on a branch the pitch never took
        // (the host stood in at that seq while this client was away): ask for the whole pitch
        if (!taken && sent?.str("t")=="act") { resync(); return false }
        require(taken)
        seq=f.optInt("seq"); controls(); onMove(result,f.getJSONObject("a"))
        return true
    }
    /** The last action this client holds: the pitch's head as it has it, or its own sent action
     *  still unanswered when that is later (it was applied here before it was sent). */
    private fun heldSeq()=maxOf(seq,sent?.takeIf { it.str("t")=="act" }?.optInt("seq") ?: 0)
    private fun say(message: String) { status=message; update() }
    private fun rebuild() {
        require(match.str("engine").ifEmpty { start.child("meta").str("engine") }.substringBefore("+")=="3.2")
        val players=match.child("players")
        val known=(players.items("A")+players.items("B")).map { it.str("name") }
        val initial=start.str("snap")
        if (initial.isNotEmpty()) {
            val report=engine.call("names.check",obj("snap" to initial))
            require(report.optBoolean("allowed") && report.items("names").all { !it.optBoolean("typed") || it.str("text") in known })
        }
        val args=obj("start" to initial.ifEmpty { null },"setup" to start.child("meta").opt("setup"),
            "h0" to start.str("h0"),"check" to true,"use" to true,"log" to log,
            "ctx" to obj("host" to (start.optJSONArray("hosts") ?: JSONArray(listOf(match.str("host")))),"players" to players),
            "head" to obj("h" to head.str("h"),"snap" to head.opt("snap")))
        val result=engine.call("rebuild",args)
        require(result.optBoolean("ok") && result.str("hash")==head.str("h"))
        seq=head.optInt("seq"); rebuilding=false; held=true; controls(); installed()
    }
    private fun receive(f: JSONObject) {
        val type=f.str("t")
        if (type in listOf("joined","state")) {
            f.str("key").takeIf { it.isNotEmpty() }?.let { api.vault.put("$memberKey.key",it) }
            serial=f.optInt("s"); version=f.optInt("v",version); members=f.getJSONArray("members")
            host=f.str("host"); connected=true; retry=0; status=""; resyncing=false
            Crumbs.add("net","open")
            // the document comes only when the version this client holds is not the current one
            if (f.has("doc")) doc=f.optJSONObject("doc") ?: obj()
            val m=f.optJSONObject("match")
            m?.optInt("n")?.takeIf { it>0 }?.let { matchN=it }
            if (type=="joined" && held && m!=null && !m.optBoolean("full",true) && m.optInt("n")==n) {
                // a resume (PROTOCOL.md 7): the actions missed, then every action not yet answered again
                rebuilding=false
                head=m
                held=true
                // a missed action may come from a host of before (the computer's, a side stood in for)
                val hosts=m.optJSONArray("hosts")
                for (act in m.items("acts")) if (!applyAct(act,hosts)) break
                if (!resyncing) sent?.let { send(it) }
                // the host or a seat may have changed while away, missed actions or none
                if (!resyncing) { controls(); controlChanged() }
            } else {
                // the whole pitch: an action not yet answered is in its log or lost with the match
                sent=null
                head=m ?: obj()
                if (n>0) {
                    rebuilding=true; page=0; log=JSONArray()
                    if (head.isNull("log")) scope.launch { delay(5100); if (rebuilding) send(obj("t" to "resync")) }
                } else rebuilding=false
                held=!rebuilding
            }
            // a PLAY AGAIN asked while this host was away is answered on its return
            if (n==0) checkAgain()
            update()
            return
        }
        if (type in listOf("member","left","host","doc","start","act","ok") && f.has("s")) {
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
            }
            "log" -> {
                require(rebuilding && f.optInt("n")==n && f.getInt("i")==page++)
                if (page==1) start=f.getJSONObject("start")
                f.items("acts").forEach { log.put(it) }
                if (page==f.getInt("of")) rebuild()
            }
            "ok","start","doc" -> {
                val packet=if (type=="ok") {
                    val msg=sent ?: return
                    if (msg.str("id")!=f.str("id")) return
                    sent=null; msg
                } else f
                version=f.optInt("v",version)
                if (packet.has("doc")) doc=packet.getJSONObject("doc")
                if (packet.str("t")!="start" && packet.str("t")!="act") checkAgain()
                if (packet.str("t")=="set") lastWrite=obj("landed" to true)
                if (packet.str("t")=="start") {
                    matchN=packet.optInt("n",matchN)
                    start=obj("snap" to packet.str("snap"),"h0" to packet.str("h"),"meta" to packet.child("meta"))
                    head=obj("h" to packet.str("h"),"seq" to 0)
                    log=JSONArray()
                    rebuild()
                } else if (packet.str("t")=="act") {
                    seq=maxOf(seq,packet.getInt("seq"))
                    if (packet.child("a").str("type")=="togoReveal") api.vault.put("$memberKey.$n."+packet.child("a").str("side"),null)
                    if (available()) controls() else controlsDue=true
                }
            }
            "no" -> { doc=f.child("doc"); version=f.optInt("v"); sent=null; status="The pitch changed. Try again." }
            "refused" -> {
                // someone else took this seq first, or the action was not this member's to send:
                // back to the head, and the whole pitch again (the web's onRefused)
                if (sent?.str("id")!=f.str("id")) return
                refused=obj("id" to f.str("id"),"why" to f.str("why"))
                sent=null
                return resync()
            }
            "act" -> if (!applyAct(f)) return
            "house" -> onHouse(f.str("go"))
            "emote" -> onEmote(f.str("id"),if(members.objects().find {it.str("id")==f.str("m")}?.str("role")=="observer") "spectator" else "opponent",f.str("m"))
            "error" -> {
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
                if (sent?.str("t")=="set") lastWrite=obj("landed" to false,"error" to f.str("code"))
                sent=null
                if (f.str("re")=="join" || !connected || f.str("code") in listOf("replaced","update"))
                    return stop(f.str("code"),f.str("why"))
                status=f.str("code")
            }
        }
        update()
    }
}
