package com.throwingwood.renderer

import com.throwingwood.engine.*
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import java.time.ZonedDateTime
import kotlin.math.*
import kotlin.random.Random

fun stamp(): JSONObject = ZonedDateTime.now().run {
    obj("year" to year, "month" to monthValue, "day" to dayOfMonth, "hour" to hour, "min" to minute)
}

data class Backyard(
    val scene: String = "day", val level: String = "standard",
    val opening: String = "2-4-6", val raising: String = "hand",
    val wind: String = "off", val togo: Boolean = true,
    val a: List<String> = emptyList(), val b: List<String> = listOf("club"),
    // Kubb Stacking (engine 3.3.0): off unless the player turns it on
    val stacking: Boolean = false
) {
    /** [n] a side: the teams cut to it, or filled with more of the last bot. */
    fun withSides(n:Int):Backyard {
        fun fill(list:List<String>,to:Int,first:String)=list.take(to).let {it+List(to-it.size) {_->list.lastOrNull() ?: first}}
        val them=fill(b,n,"club")
        return copy(a=fill(a,n-1,them.first()),b=them)
    }
    /** One bot more, on their side while it is the shorter one. */
    fun withBot(rank:String)=if(b.size<a.size+1)copy(b=b+rank) else copy(a=a+rank)
    fun withLevel(ours:Boolean,i:Int,rank:String):Backyard {
        val next=(if(ours)a else b).toMutableList().also {it[i]=rank}
        return if(ours)copy(a=next) else copy(b=next)
    }
    companion object { /** Players on a side. */ const val MOST=6 }

    fun options(player: String, seed: Int = Random.nextInt(Int.MAX_VALUE)): JSONObject {
        val person = obj("name" to player, "throw" to level.takeUnless { it=="standard" })
        val single = a.isEmpty() && b.size == 1
        val counts = mutableMapOf<String, Int>()
        fun bots(levels: List<String>) = levels.map { rank ->
            val n = counts.getOrDefault(rank,0)+1
            counts[rank] = n
            obj("level" to rank,"cpu" to true, "name" to rank.replaceFirstChar { it.uppercase() }+
                " Bot"+if (n>1) " $n" else "")
        }
        val teams = if (single) obj(
            "A" to obj("name" to player,"players" to JSONArray(listOf(person))),
            "B" to obj("name" to "Computer","players" to JSONArray(listOf(obj("name" to "Computer")))))
        else obj("A" to obj("players" to JSONArray(listOf(person)+bots(a))),
            "B" to obj("players" to JSONArray(bots(b))))
        return obj("mode" to "match", "scene" to scene, "seed" to seed, "teams" to teams,
            "opening" to opening,"raising" to raising,"wind" to wind,"togo" to togo,
            // passed to newMatch only when on (the engine's snapshot keeps it only then)
            "stacking" to true.takeIf { stacking },
            "first" to "A", "computer" to b.first(), "cpu" to "B".takeIf { single }, "start" to stamp())
    }
}

/** Owned and advanced by the board's UI thread. Lua is never called while drawing. */
class Session(engine: Engine) {
    /** The engine the board plays and draws from: the newest, or a match's own (docs/ENGINES.md). */
    var engine = engine
        private set
    init { engine.call("setImpacts",obj("on" to true)) }
    /** Play and draw from [next] from the next [open] on: a pitch's match engine, a kept
     *  match's or a replay's. Each engine is its own Lua state; the old one is left as it is. */
    fun use(next: Engine) {
        if (next===engine) return
        abandon()
        next.call("setImpacts",obj("on" to true))
        engine=next
    }
    internal val playback=PlaybackArt()
    /** Power Kubb's moves on the pitch. */
    val fx=PowerFx()
    /** Power Kubb's view as the last throw shown left it, and how many actions' [events] it has told of:
     *  its page shows what a throw earned once that throw has been seen. */
    var powerView=JSONObject()
        private set
    var paid=0
        private set
    private var owed=false
    private fun settle(need:JSONObject) {
        val view=need.child("variant")
        if(view.str("id")=="baseball") {
            if(owed && view.items("events").isNotEmpty() && mode!=Mode.REPLAY && !(mode==Mode.ONLINE && hurry()))telling=tell(view)
            owed=false
            return
        }
        if(view.str("id")!="power")return
        powerView=view
        fx.sync(view,need.optInt("turn"))
        if(owed) {owed=false;fx.caused(view);paid++}
    }
    /** Baseball's page says what a throw did: a word over the pitch, the card between halves. It returns
     *  true when it has something to say, and the game waits until it calls [told] (the web's mode host). */
    var tell:(JSONObject)->Boolean={false}
    /** Ends what is being said early. */
    var hush:()->Unit={}
    var telling=false
        private set
    fun told() {if(telling) {telling=false;changed()}}
    var viewer:String?=null
        private set
    /** The side this device plays (the Backyard's A; online its seat's), or null. */
    val viewerSide get()=viewer
    var kingMoment=0
        private set
    /** WATCH: the bots play each other. Nothing is kept, and nobody here throws. */
    enum class Mode { PRACTICE, BACKYARD, WATCH, ONLINE, REPLAY }
    var mode = Mode.PRACTICE
        private set
    val stroke = TimedThrow()
    /** The engine takes the hand's two angles (4.x). The hand is drawn whatever the engine takes. */
    val usesHand get()=state.optJSONObject("dial")?.optJSONObject("timing")!=null
    var lesson=false
        private set
    var lessonResult:Boolean?=null
        private set
    var guided=false
        private set
    var state = JSONObject()
        private set
    var picture = JSONObject()
        private set
    val need get() = state.child("need")
    val kind get() = need.str("kind")
    val scene get() = state.str("scene","day")
    val parkAway get()=if(scene!="ballpark")null else need.child("variant").let {
        if(it.str("phase") in listOf("lag","choose"))null else it.str("away")
    }
    val isCpu get() = need.optBoolean("cpu")
    /** This device acts now: the engine's control (every side the host may stand in for)
     *  and, online, the pitch's own say ([allowed]), as the web's mayAct decides. */
    val local get() = mode != Mode.REPLAY && !isCpu && need.optBoolean("local",true) && (mode != Mode.ONLINE || allowed())
    val variant get()=need.child("variant")
    val winner get()=need.optJSONObject("winner")?.str("winner") ?: need.str("winner")
    val racing get()=variant.str("id")=="speed" && mode!=Mode.REPLAY
    var onlineClock:()->Long={-3000L}
    private var localClock=-3000.0
    val raceTime get()=if(mode==Mode.ONLINE)onlineClock() else localClock.toLong()
    /** The lane this device races in, or null for somebody watching. */
    val ownLane get()=need.str("lane").ifEmpty {variant.str("lane")}.ifEmpty {viewer}
    /** The lane whose pieces the engine gives as this pitch's own: the first for somebody with none. */
    private val mainLane get()=ownLane ?: "A"
    private var watch:RaceWatch?=null
    /** The lane on this pitch: this device's own, or in Kubb 99 the one watched, where something happens. */
    var watched:String?=null
        private set
    val lane get()=watched ?: mainLane
    val laneState get()=variant.child("lanes").child(mainLane)
    /** Whether the person of a lane has gone from the pitch; and whether this device throws for the computers there. */
    var laneAway:(String)->Boolean={false}
    var drives:()->Boolean={false}
    /** Turns a watcher of Kubb 99, or a player out of a shared one, to where something happens. */
    private fun look() {
        val v=variant
        val own=ownLane
        val watching=racing && v.isMany && (own==null || mode==Mode.ONLINE && !v.lane(own).isNull("out"))
        if(!watching) {watch=null;watched=null;return}
        val now=FrameClock.millis()
        // (your own pitch a moment more, as you went out)
        val w=watch ?: RaceWatch(own,now).also {watch=it}
        watched=w.at(v,raceTime,now,laneAway)
    }
    val ready get() = local && !moving && (kind=="throw" || kind=="togo") &&
        (!racing || !paused && (counting || raceTime>=laneState.optLong("known",0) && variant.str("phase") in listOf("race","photo")))
    /** A racer's own baton is down the lane and the next throw is a moment off: the hand is theirs still, no menu's. */
    val between get()=racing && local && kind=="throw" && !ready && !raceHeld
    /** The count to a race's GO: the aim may be set, and nothing is thrown yet. */
    private val counting get()=racing && variant.str("phase")=="countdown"
    /** A mode's kubb this player puts down by hand now (see [Placement]), or null. */
    val hand get() = if(local && !busy)Placement.of(need) else null
    /** A kubb waits for this player to place it: Kubb's punishment kubb, or a mode's. */
    val placing get() = local && !busy && (kind=="punish" || Placement.of(need)!=null)
    /** Someone is about to throw, a bot or another player too: the ring shows where they stand. */
    private val stands get() = (kind=="throw" || kind=="togo" && ready) && !playing && !telling && !raise.lifting
    val marks get() = Marks(hand,mustFallFirst(need),raise.scene,stands)
    /** The ring, the arc and the cross are the thrower's, whoever throws: seen before every throw, as on the web. */
    /** Somebody else's throw, or the computer's, seen from behind them: WATCH stands in THROW's place. */
    val watchesThrow get()=mode!=Mode.REPLAY && !racing && !local && !moving && !busy && (kind=="throw" || kind=="togo") && free.lens==null
    val showsAim get()=ready || kind=="punish" || mode!=Mode.REPLAY && !racing && kind=="throw" && !moving
    /** Another player's aim as it comes in, online, and whether there is more of it to draw (Pitch.aimNow). */
    var theirAim:()->JSONObject?={null}
    var aimComes:()->Boolean={false}
    /** This player's aim, just before a throw of theirs went. */
    var letGo:(JSONObject)->Unit={}
    private var followed:JSONObject?=null
    private val follows get()=mode==Mode.ONLINE && !racing && !local && !isCpu && !busy && kind=="throw"
    private fun follow() {
        val at=theirAim() ?: return
        if(at===followed)return
        followed=at
        val shown=engine.call("showAim",at)
        if(!shown.has("aim"))return
        for(k in listOf("aim","camera","dial"))if(shown.has(k))state.put(k,shown.get(k))
        picture=state
        changed()
    }
    /** The aim the others see while this player is up on a shared pitch, or null. [t]: seconds, the stroke's clock. */
    fun aimState(t:Double):JSONObject? {
        if(mode!=Mode.ONLINE || racing || !ready || kind!="throw")return null
        val at=engine.call("aimState")
        if(stroke.phase!=TimedThrow.Phase.THROW) {
            val arm=stroke.arm(t)
            val winding=stroke.phase==TimedThrow.Phase.POWER
            at.put("arm",arm).put("phase",if(winding)"winding" else "swinging")
                .put("back",if(winding)-arm else stroke.back)
        }
        return at
    }
    /** The card at the start of a turn (the engine's need.card, and the throw for first's own baton): each said once. */
    var cue:JSONObject?=null
        private set
    private val cued=mutableSetOf<String>()
    fun dropCue() {if(cue!=null) {cue=null;changed()}}
    private fun cueUp() {
        val key=when {
            mode==Mode.PRACTICE || mode==Mode.REPLAY || racing || busy || verdict!=null -> return
            kind=="togo" -> if(need.str("side").isEmpty() || !ready)return else "togo:${need.optInt("round")}:${need.str("side")}"
            else -> "${need.optInt("turn")}:${need.optInt("throws")}:$kind:"+(need.optJSONObject("card") ?: return).str("kind")
        }
        if(cued.add(key))cue=need
    }
    val raise=Raise(this,::act)
    val moving get() = pending || playing || pause > 0 || skipping || raise.lifting
    val busy get() = moving || telling
    /** SKIP's computer turn, played in the engine a slice a frame (the web's sliced cpuPlay). */
    private var skipping = false
    var planning=false
    private val movingCamera get()=ready && stroke.phase==TimedThrow.Phase.THROW &&
        (if(planning)state.child("aim").num("mix")<.9999 else state.child("aim").num("mix")>.0001)
    private val turnsPaused get()=mode==Mode.REPLAY && !busy && movingCamera
    val wantsFrame get() = if(frozen)free.easing || view.easing(planning) || turnsPaused else raise.moving || free.easing || view.easing(planning) || racing && kind!="over" && !paused || movingCamera || follows && aimComes() || busy || isCpu && mode != Mode.ONLINE ||
        mode == Mode.ONLINE && isCpu && need.optBoolean("local") ||
        mode == Mode.REPLAY && !replayDone && !frozen
    var paused = false
    /** A paused replay stands still but for the one throw NEXT THROW asked for. */
    private var single=false
    private val frozen get()=paused && !single
    /** Where a replay is: its turn, its throws and how many have been thrown. */
    var replayed=JSONObject()
        private set
    /** A race against the computer, stopped while the app was away: it goes on when the player says
     *  so, not mid-swing the moment they are back (the web's pausedCard). A shared one never stops. */
    val raceHeld get()=racing && paused
    fun holdRace() {
        if(!racing || mode==Mode.ONLINE || kind=="over" || paused)return
        stroke.cancel();paused=true;changed()
    }
    /** The player is out of a race against the computer: its lanes run on to the end faster than the clock
     *  (the web's raceRush). A shared pitch's race keeps its clock. */
    fun rush() {if(racing && mode!=Mode.ONLINE && kind!="over") {rushing=true;paused=false}}
    private var rushing=false
    fun goOn() { if(raceHeld) {paused=false;changed()} }
    var speed = 1
    /** The computer's 1x, 2x or 4x as the player left it, kept on the device: each match against it starts so. */
    var pace = 1
    /** The throw is shown slower than it flew. */
    var slow = false
        private set
    var replayDone = false
    var reduced = false
    var openedAt=0L
        private set
    var sceneryTime=0.0
        internal set
    private var dressedAt=0.0
    private var dressed=JSONObject()
    private var raceBoard:RaceBoard?=null
    private var raceOf=-1
    /** The colour a sent kubb wears in Kubb 99, for the map. */
    fun sentColour(id:String)=raceBoard?.takeIf {racing && raceOf==matchKey() && it.many}?.sentColour(id)
    /** Tells the mode's own place what stands on the board now: the fires, the clock, the crowd. */
    internal fun dress(stage:Stage) {
        val dt=(sceneryTime-dressedAt).coerceIn(0.0,.1)
        dressedAt=sceneryTime
        look()
        val v=variant
        stage.variant=v
        stage.terrain=terrain
        stage.lane=lane
        stage.clock=if(v.str("id")=="speed" && mode!=Mode.REPLAY)laneState.optLong("time",raceTime) else null
        stage.board=if(racing) {
            val key=matchKey()
            val b=raceBoard?.takeIf {raceOf==key} ?: RaceBoard {id,s->engine.call("showAt",obj("t" to s,"lane" to id))}.also {raceBoard=it;raceOf=key}
            b.frame(v,state,lane,if(mode==Mode.REPLAY)v.optLong("at") else raceTime,reduced,ownLane,mainLane,watched!=null)
            b
        } else null
        val power=v.optJSONObject("power")
        for((side,fire) in stage.fires) {
            if(power==null) {fire.burn(0.0,dt);continue}
            val had=dressed.optJSONObject("power")
            val got=power.num(side)-(had?.num(side) ?: power.num(side))
            if(!reduced && had!=null) {
                if(got>0)fire.flare=max(fire.flare,if(got>=100)1.0 else .35)
                if(got<0)fire.roar=min(1.0,-got/200)
            }
            val full=power.num(side)/v.num("cap",600.0)
            fire.burn(if(reduced)full else fire.level+(full-fire.level)*(1-exp(-dt*5)),dt)
        }
        fun runs(of:JSONObject)=listOf("A","B").sumOf {of.child("line").child(it).optInt("R")}
        if(!reduced && dressed.has("line") && runs(v)>runs(dressed))stage.cheeredAt=sceneryTime
        dressed=v
    }
    var gate: () -> Boolean = { true }
    /** Online: may this device act on the current need, as last decided (cheap, read each frame). */
    var allowed: () -> Boolean = { true }
    /** Nobody of this device plays in the shared match that is on. */
    var observes:()->Boolean={false}
    /** A shared match is watched here: the whole pitch, and the watcher's own camera. */
    val observed get()=mode==Mode.ONLINE && observes()
    var changed: () -> Unit = {}
    /** Online: a watcher with actions waiting behind this one (Pitch.behind). Its playback
     *  and the rest after it end at once; a player is never hurried. */
    var hurry: () -> Boolean = { false }
    var commit: (JSONObject, JSONObject) -> Unit = { _,_ -> }
    var save: (JSONObject) -> Unit = {}
    var held: (JSONObject) -> Unit = {}
    var feedback: (String, Double) -> Unit = { _,_ -> }
    var notice = ""
    var cursor: JSONObject? = null
    var track = JSONObject()
        private set
    /** The computer's level, from a new solo match's options (its snapshot does not keep it). */
    var computer: String? = null
        private set
    /** Each action the engine applies, by its type: an error report's breadcrumb. */
    var acted: (String) -> Unit = {}
    /** Online and practice: what an error report replays from (see [trail]). */
    private var reportTrail: JSONObject? = null
    /**
     * What an error report replays from, as the web's game.trail: a match's { kind: "match",
     * start, actions, now } (solo from [track]; online from the snapshot when the match was
     * installed here, with every action since) or practice's { kind: "practice", opts, ops }.
     * Null for a replay. The snapshots are the ones already taken: reading it calls no Lua.
     */
    fun trail(): JSONObject? = when (mode) {
        Mode.BACKYARD -> if (!track.has("start")) null else obj("kind" to "match", "start" to track.str("start"),
            "actions" to JSONArray(track.optJSONArray("log")?.objects()?.map { it.opt("a") }.orEmpty()),
            "now" to track.str("snap").ifEmpty { null })
        Mode.ONLINE, Mode.PRACTICE, Mode.WATCH -> reportTrail
        Mode.REPLAY -> null
    }
    /** The snapshot before the last action: feedback about a throw plays that throw again from it. */
    var beforeLast: String? = null
        private set
    private fun keepBefore() { beforeLast=if (mode==Mode.BACKYARD) track.str("snap").ifEmpty { null } else reportTrail?.opt("now") as? String }
    /** The board's phase, as the web's: aim, play, raise, punish, over, wait or idle. */
    val phase get() = when {
        skipping || pending || playing || raise.lifting -> "play"
        pause > 0 -> "wait"
        kind == "over" || kind == "raise" || kind == "punish" -> kind
        Placement.of(need) != null -> "punish"
        kind == "throw" || kind == "togo" -> "aim"
        else -> "idle"
    }
    /** Actions applied in this match: the bots' emotes ask the engine once each ([banter]). */
    private var applied = 0
    private var banterAt = -1
    private var opened = 0
    /** Which opening of the session this is: a bot's delayed emote shows only in the match that asked. */
    fun matchKey(): Int = opened
    /**
     * The bots' emotes (engine 3.2.1 `banter`, kubb-engine docs/SESSION.md "Banter"; the web's
     * docs/EMOTES.md "Bots"): once each action has played, whether a bot reacts, as
     * { side, withPerson, id, name, delay, moment }; null otherwise, in practice and in a
     * replay, or on an engine without it. The draws are the engine's, so every client agrees.
     */
    fun banter(): JSONObject? {
        if ((mode != Mode.BACKYARD && mode != Mode.WATCH && mode != Mode.ONLINE) || busy || applied == banterAt) return null
        banterAt = applied
        return runCatching { engine.call("banter", obj()) }.getOrNull()?.optJSONObject("emote")
    }
    /** A person's emote `id` (from `side`, or null for the side with a person): a bot's answer, or null. */
    fun banterAnswer(id: String, side: String? = null, now: Long = System.currentTimeMillis()): JSONObject? {
        if ((mode != Mode.BACKYARD && mode != Mode.WATCH && mode != Mode.ONLINE) || pending || skipping) return null
        val args = obj("emote" to id, "now" to now)
        if (side == "A" || side == "B") args.put("side", side)
        return runCatching { engine.call("banter", args) }.getOrNull()?.optJSONObject("emote")
    }
    /** Where a bot's emote plays: "you" (the near place) for a bot on this device's side, else "opponent". */
    fun botRole(e: JSONObject): String {
        val mine = viewer
        val near = if (mine != null) e.str("side") == mine else e.optBoolean("withPerson")
        return if (near) "you" else "opponent"
    }
    private fun tracked(action: JSONObject, snap: String?) {
        applied++
        acted(action.str("type"))
        val t = reportTrail ?: return
        if (t.str("kind") == "practice") {
            val ops = t.getJSONArray("ops").put(action)
            // one more than an error report keeps, so it says the oldest were left out
            if (ops.length() > OPS_KEPT) ops.remove(0)
        } else {
            t.getJSONArray("actions").put(action)
            t.put("now", snap)
        }
    }
    private var pause = 0.0
    private var elapsed = 0.0
    private var replayLane:String?=null
    private var pending = false
    private var playing = false
    private var recording = JSONObject()
    private var hits = listOf<JSONObject>()
    internal var bursts=listOf<JSONObject>()
        private set(v) {field=v;waiting=v}
    /** The bursts not started yet. */
    private var waiting=listOf<JSONObject>()
    var verdict:Verdict?=null
        private set
    fun dismissVerdict() {
        if(verdict==null)return
        verdict=null;notice="";cueUp();changed()
    }
    private var previousTime = -1.0
    private var completed = false
    private var own=false

    fun open(mode: Mode, args: JSONObject = obj(), level: String = "standard",viewerSide:String?=null,guided:Boolean=false) {
        viewer=when(mode) {
            Mode.BACKYARD -> "A"
            Mode.ONLINE -> viewerSide
            else -> null
        }
        cue=null;cued.clear();followed=null;watch=null;watched=null
        raise.clear();settling=false;telling=false
        playback.clear();fx.clear();powerView=JSONObject();owed=false
        openedAt=FrameClock.millis();sceneryTime=0.0
        localClock=args.optDouble("raceMS",-3000.0)
        rushing=false
        replayLane=null
        this.mode = mode;verdict=null;bursts=emptyList();planning=false
        speed=if(mode==Mode.REPLAY || mode==Mode.ONLINE)1 else pace
        single=false;replayed=JSONObject()
        pending=false; playing=false; skipping=false; paused=false; pause=0.0; completed=false; replayDone=false
        notice=""; cursor=null; stroke.cancel(); stroke.level=level
        lesson=mode==Mode.PRACTICE && args.str("lesson")=="field"
        lessonResult=null
        this.guided=guided && mode==Mode.PRACTICE
        reportTrail=null
        beforeLast=null
        applied=0; banterAt=-1; opened++
        stand=0.0; stoodAt=-1; stoodFor=null
        computer=args.str("computer").ifEmpty { null }
        when (mode) {
            Mode.REPLAY -> {track=args;replayed=engine.call("replayLoad",args).child("replay")}
            Mode.ONLINE -> Unit
            Mode.WATCH -> engine.call("new",args)
            Mode.BACKYARD -> {
                if (args.has("snap")) {
                    // the kept match's own engine (a patch of it reads the same snapshot)
                    require(EngineCatalog.majorMinor(args.str("engine"))==engine.minor)
                    engine.call("restore",obj("snap" to args.getString("snap"),"strict" to true,"names" to "check"))
                    require(engine.call("hash").str("hash")==args.str("hash"))
                    track=args
                } else {
                    engine.call("new",args)
                    val start=engine.call("snapshotWithHash")
                    track=obj("engine" to engine.version,"start" to start.str("snap"),
                        "h0" to start.str("hash"),"log" to JSONArray())
                    checkpoint(null,start)
                }
            }
            Mode.PRACTICE -> {
                engine.call("new",args.put("mode","practice").apply {
                    if (level!="standard") put("throw",level)
                })
                // an end kubb first, never the middle one behind the king (the web's startPractice)
                if(!lesson)engine.call("setTarget",obj("x" to 2,"y" to 8,"snap" to true))
                reportTrail=obj("kind" to "practice","opts" to JSONObject(args.toString()),"ops" to JSONArray())
            }
        }
        if (mode == Mode.ONLINE || mode == Mode.WATCH) runCatching { engine.call("snapshotWithHash").str("snap") }.getOrNull()?.let {
            reportTrail=obj("kind" to "match","start" to it,"actions" to JSONArray(),"now" to it)
        }
        // a watcher's camera ends with the match it watched, whatever opens next
        free.lens=null
        engine.call("setWide",obj())
        if (mode != Mode.ONLINE) {
            engine.box=room
            engine.look("A".takeUnless { mode==Mode.PRACTICE },"tv".takeUnless { reduced })
        }
        refresh()
    }
    private var room:JSONObject?=null
    /** The window, dp, and what its edges keep clear: an end's camera and the raise's are fitted to the
     *  rest of it (the web's wideBox). */
    fun frame(w:Double,h:Double,left:Double=0.0,top:Double=0.0,right:Double=0.0,bottom:Double=0.0) {
        if(w<=0 || h<=0)return
        val k=min(w/400,h/240)
        val ox=(w-400*k)/2;val oy=(h-240*k)/2
        fun at(v:Double)=(v*100).roundToInt()/100.0
        fun box(foot:Double)=obj("left" to at((left+16-ox)/k),"right" to at((w-right-16-ox)/k),
            "top" to at(((if(h>1.05*w)132 else 70)+top-oy)/k),"bottom" to at((h-foot-16-oy)/k))
        boxOver=::box
        room=box(bottom)
        fit()
    }
    private var boxOver:((Double)->JSONObject)?=null
    private var covered=0.0
    /** The raise's panel reaches this far up the window, dp: its kubbs are shown above it. */
    fun cover(foot:Double) {
        if(covered==foot)return
        covered=foot
        fit()
    }
    private fun fit() {
        val next=if(kind=="raise" && covered>0)boxOver?.invoke(covered) else room
        if(next==null || engine.box?.toString()==next.toString())return
        engine.box=next
        if(!busy && (kind=="raise" || isCpu))refresh()
    }
    /** After a throw: the kubbs the engine stood up itself before the next are seen being raised. */
    private var settling=false
    /** Why the penalty kubb may not stand where it is shown, the engine's words, or nothing. */
    var blocked=""
        private set
    private fun checkSpot() {
        blocked=if(kind!="punish" || !local)"" else cursor?.let {
            engine.call("checkPunish",obj("x" to it.num("x"),"y" to it.num("y"),"frame" to need.opt("frame")))
        }?.takeIf {!it.optBoolean("ok",true)}?.let {it.str("label").ifEmpty {it.str("why","NOT THERE")}}.orEmpty()
    }
    private var terrain:Terrain?=null
    private var groundOf:List<Any?>?=null
    /** The match's ground is made from its seed, scene and surface, so it is read once for each. */
    private fun readGround() {
        val of=listOf(engine,opened,scene,state.str("tag"),state.opt("seed"))
        if(of==groundOf)return
        groundOf=of
        terrain=runCatching {Terrain.of(engine.call("ground"))}.getOrNull()
    }
    fun refresh() {
        state=engine.call("view")
        Races.tellApart(variant)
        readGround()
        picture=state
        cursor=need.optJSONObject("cursor") ?: Placement.of(need)?.at
        raise.entered(need)
        if(kind!="raise") {covered=0.0;engine.box=room}
        checkSpot()
        if(settling && !playing && !pending && pause<=0) {
            settling=false
            if(kind=="throw" && !racing)raise.settled(need)
        }
        // The bands are the current thrower's (the web's activeThrowLevel), so the arm's speed is too.
        // A player with no `throw` throws Standard, whatever this device is set to.
        val thrower=need.child("setup").child("thrower")
        if(mode==Mode.ONLINE && !isCpu && !thrower.optBoolean("cpu") && thrower.length()>0 && stroke.phase==TimedThrow.Phase.THROW)
            stroke.level=thrower.str("throw").ifBlank { "standard" }
        if (kind=="over" && !completed && mode==Mode.BACKYARD && !track.optBoolean("done")) {
            completed=true
            track.put("winner",winner).put("done",true)
            save(track)
        }
        if(!playing && !pending)settle(need)
        if(kind=="over")cue=null
        cueUp()
        changed()
    }
    private fun checkpoint(action: JSONObject?, snap: JSONObject) {
        if (action!=null) track.getJSONArray("log").put(obj("a" to action,"h" to snap.str("hash")))
        track.put("snap",snap.str("snap")).put("hash",snap.str("hash"))
        save(track)
    }
    fun aim(method: String, args: JSONObject = obj()) {
        if (lesson || !ready || telling || stroke.phase!=TimedThrow.Phase.THROW) return
        dismissVerdict()
        cue=null
        engine.call(method,args)
        // the pitch set out again, or batons again: an end kubb first, as at the start
        if(mode==Mode.PRACTICE && (method=="reset" || method=="setDrill" && !args.optBoolean("on")))
            engine.call("setTarget",obj("x" to 2,"y" to 8,"snap" to true))
        refresh()
    }
    var releasedBaton:(Boolean)->Unit={}
    var letDown:()->Unit={}
    private val liveHand get()=usesHand && !lesson && !racing && !isCpu && mode!=Mode.REPLAY
    fun expire(t:Double,now:Double=t):Boolean {
        val missed=stroke.expire(t,now)
        if(missed && liveHand)letDown()
        return missed
    }
    fun tap(seconds: Double, lag: Double = 0.0) {
        // a word or a card over the pitch: the press ends it, and the next one throws
        if(telling)return hush()
        if (!ready || counting || lesson && (lessonResult==true || guided && lessonResult!=null) || !gate()) return
        dismissVerdict()
        cue=null
        planning=false
        val before=stroke.phase
        val aimed=if(before==TimedThrow.Phase.RELEASE)aimState(seconds) else null
        val frame=stroke.frame(seconds,state.child("dial"),lag,guided)
        if(liveHand && frame==null && before!=TimedThrow.Phase.THROW && stroke.phase==TimedThrow.Phase.THROW)letDown()
        notice=""
        if(frame!=null && aimed!=null)letGo(aimed)
        if(frame==null)changed() else if(racing)raceFrame(frame) else begin("frame",frame)
    }
    var canResign:()->Boolean={false}
    /** Where a penalty kubb would stand, kept to where one may (the web's punishMove). [step]: it
     *  came from the arrows or a stick, which go on past a taken stretch of a line. */
    fun place(x:Double,y:Double,step:Boolean=false) {
        hand?.let {
            cursor=onLine(it.free,x,if(step)cursor?.num("x") else null)
            return changed()
        }
        val b=need.optJSONObject("bounds")
        cursor=if(b==null)obj("x" to x,"y" to y) else obj("x" to x.coerceIn(b.num("xMin"),b.num("xMax")),
            "y" to y.coerceIn(b.num("yMin"),b.num("yMax")))
        checkSpot()
        changed()
    }
    /** Puts the kubb in hand down where it is shown. */
    fun putDown() {
        if(!placing || blocked.isNotEmpty())return
        val at=cursor ?: return
        val hand=hand
        act(if(hand!=null)obj("type" to "variant","act" to "place","x" to at.num("x"),"kubb" to hand.kubb,
            "frame" to variant.str("frame","A"))
        else obj("type" to "punish","x" to at.num("x"),"y" to at.num("y"),"frame" to need.opt("frame"),"at" to stamp()))
    }
    /** Why the engine refused the last action (its word, not the player's). */
    var refusal=""
        private set
    /** False when the action was refused, or this is no moment for one. [watch]: a raise the player did
     *  not make by hand is seen being made. */
    fun act(action: JSONObject,watch:Boolean=false):Boolean {
        refusal=""
        val leaving=action.str("type")=="resign" && mode==Mode.ONLINE && action.str("side")==viewer && canResign()
        if (busy || !gate() && !leaving) return false
        if(action.str("type")=="resign" && variant.has("id") && !racing)action.put("now",true)
        val result = engine.call("apply",action)
        if (!result.optBoolean("ok",true)) {
            refusal=result.str("why");notice=result.str("label",refusal);changed()
            return false
        }
        // what the last one was refused for is answered now
        notice=""
        accept(result,action,watch=watch)
        return true
    }
    /** Against the computer a resignation ends the match at once (the web's Game.resign): what plays is
     *  cut, and what stands between it and this side's own turn is made with nothing to watch. */
    fun resign(side:String) {
        if(mode==Mode.BACKYARD && !racing) {
            stroke.cancel()
            if(skipping)skipped(engine.call("finish"))
            if(pending)accept(engine.call("finish"))
            still()
            refresh()
            still()
        }
        if(act(obj("type" to "resign","side" to side)))resignOn()
    }
    private fun still() {
        playing=false;slow=false;pause=0.0;stand=0.0;telling=false;settling=false
        if(raise.lifting)raise.finish()
        dismissVerdict()
    }
    private fun resignOn() {
        if(mode!=Mode.BACKYARD || racing)return
        for(i in 0 until 200) {
            if(kind=="over" || kind=="togo" || need.str("resignPending").isEmpty())return
            still()
            val made=when {
                kind=="throw" && isCpu -> {
                    val f=engine.call("cpuPlay",obj("slice" to obj("budgetMs" to 12)))
                    if(f.optBoolean("inFlight")) {skipping=true;changed();return}
                    val steps=f.items("steps").isNotEmpty()
                    skipped(f)
                    return if(steps)resignOn() else Unit
                }
                kind=="raise" -> act(obj("type" to "raise","kubb" to need.opt("kubb").takeIf {need.has("lying")}))
                kind=="punish" -> need.optJSONObject("cursor")?.let {
                    act(obj("type" to "punish","x" to it.num("x"),"y" to it.num("y"),"frame" to need.str("frame").ifEmpty {null}))
                } ?: false
                else -> false
            }
            if(!made)return
        }
    }
    private fun begin(method: String, args: JSONObject) {
        val f = engine.call(method,args.put("slice",obj("budgetMs" to 4)))
        if (f.has("action") || f.has("held") || f.has("recording") || f.optBoolean("inFlight") || method=="replayStep") {
            elapsed=0.0
            previousTime=-1.0
            playback.clear()
            recording=obj();hits=emptyList();bursts=emptyList();verdict=null
            pending=f.optBoolean("inFlight")
            if (pending) { playing=true; changed() } else accept(f)
        } else {
            for (k in listOf("aim","dial","camera","need")) if (f.has(k)) state.put(k,f.get(k))
            picture=state
            if (isCpu) changed()
        }
    }
    /** Another device's action, applied: its result, and the action for the report's trail. */
    fun remote(f: JSONObject, action: JSONObject? = null) {
        playback.clear()
        elapsed=0.0; previousTime=-1.0
        accept(f, action, remote=true)
    }
    private fun accept(f: JSONObject, action: JSONObject?=null, remote: Boolean=false,watch:Boolean=false) {
        pending=false
        val before=need
        if (f.has("held")) {
            val salt=ByteArray(24).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
            val seal=engine.call("togoSeal",obj("salt" to salt))
            check(seal.optBoolean("ok"))
            held(seal.getJSONObject("reveal"))
            accept(seal)
            return
        }
        val a=f.optJSONObject("action") ?: action
        if (a!=null && mode!=Mode.REPLAY) {
            keepBefore()
            val snap=if (mode==Mode.BACKYARD && !remote || mode==Mode.ONLINE || mode==Mode.WATCH) engine.call("snapshotWithHash") else null
            if (!remote) when(mode) {
                Mode.BACKYARD -> checkpoint(a,snap!!)
                Mode.ONLINE -> commit(a,snap!!)
                else -> Unit
            }
            tracked(a,snap?.str("snap"))
        } else if (a!=null) acted(a.str("type"))
        if (mode==Mode.REPLAY) {
            replayLane=a?.str("lane")?.ifBlank {null}
            val replay=f.child("replay")
            replayed=replay
            replayDone=replay.optBoolean("done")
        }
        verdict=null;cue=null
        recording=f.child("recording")
        // a word on how it was thrown is for whoever threw it
        own=!remote && a?.optBoolean("cpu")!=true && !isCpu && mode!=Mode.REPLAY && mode!=Mode.WATCH
        if(!remote && liveHand && a?.str("type")=="throw" && a.str("how")=="baton" &&
            !a.optBoolean("cpu") && !a.optBoolean("scripted")) {
            val result=recording.child("result")
            releasedBaton(result.optBoolean("legal") && result.optInt("down")>0)
        }
        if(lesson && recording.has("result"))lessonResult=recording.child("result").optInt("down")>0
        playback.watch(recording.child("timeline"))
        owed=true
        if(recording.length()>0)fx.watch(recording)
        bursts=recording.child("timeline").items("bursts")
        playing=recording.length()>0
        hits=recording.child("timeline").items("contacts")
        if(playing)settling=true
        else if(a?.str("type")=="raise" && (watch || remote || mode==Mode.REPLAY) && !(mode==Mode.ONLINE && hurry()))raise.watch(before,a)
        if (!playing) refresh() else changed()
    }
    // Race frames advance on the agreed GO, including while another lane throws.
    // An action carries only the lane's clock. A solo checkpoint stores the elapsed
    // time too, so a suspended game doesn't spend its time limit in the background.
    private var hudClock=-1L
    private fun raceFrame(input:JSONObject) {
        val at=raceTime
        // An answer still due, or a dropped line: this device makes no action of its own (nor may
        // the engine, a missed mark), but the clock and the baton in the air go on, as the web's do.
        if(mode==Mode.ONLINE && (viewer!=null || drives()) && !gate()) {
            if(at/100!=hudClock) {hudClock=at/100;changed()}
            return showRace(at)
        }
        val f=engine.call("frame",input.put("now",at).put("plan",planning))
        val actions=f.items("actions")
        if(actions.isNotEmpty()) {
            keepBefore()
            val snap=engine.call("snapshotWithHash")
            for((i,action) in actions.withIndex()) {
                if(mode==Mode.ONLINE)commit(action,snap) else {
                    track.getJSONArray("log").put(obj("a" to action,"h" to f.getJSONArray("hashes").getString(i)))
                }
            }
            if(mode==Mode.BACKYARD) {
                track.put("raceMS",at)
                checkpoint(null,snap)
            }
            refresh()
        } else {
            val phase=variant.str("phase")
            for(k in listOf("aim","dial","camera","need"))if(f.has(k))state.put(k,f.get(k))
            if(variant.str("phase")!=phase || at/100!=hudClock) {hudClock=at/100;changed()}
        }
        showRace(at)
    }
    /** This lane's last throw as it is by [at], or the pitch. */
    private fun showRace(at:Long) {
        Races.tellApart(variant)
        val last=laneState.child("last").optLong("t",-1)
        picture=if(last>=0 && at>=last && at<laneState.optLong("known"))
            engine.call("showAt",obj("t" to (at-last)/1000.0,"lane" to mainLane)).takeIf {it.has("items")} ?: state
        else state
    }

    fun tick(seconds: Double) {
        free.tick(seconds)
        view.tick(if(reduced) .4 else seconds,planning)
        if (skipping) {
            // a frame's slice, never the whole turn on the main thread: a long computer
            // turn would stop the app answering touches (an ANR) in one call
            val f=engine.call("advance",obj("budgetMs" to 12))
            if (!f.optBoolean("inFlight")) {skipped(f);resignOn()}
            return
        }
        if (frozen && !turnsPaused) return
        if(racing) {
            if(kind=="over")return
            if(rushing && variant.optBoolean("computersOnly") && raceTime>=laneState.optLong("known")) {
                localClock+=RUSH
                track.put("raceMS",raceTime)
                val f=engine.call("cpuPlay",obj("now" to raceTime,"slice" to obj("budgetMs" to 12)))
                if(f.optBoolean("inFlight"))skipping=true else skipped(f)
                return
            }
            localClock+=seconds*1000
            raceFrame(obj("dt" to seconds))
            return
        }
        if(raise.lifting) {
            if(mode==Mode.ONLINE && hurry())raise.finish()
            else raise.tick(seconds*if(mode==Mode.REPLAY)speed else 1)
            return
        }
        raise.tick(seconds)
        if (mode==Mode.ONLINE && !pending && (playing || pause>0) && hurry()) {
            // behind: the throw on screen goes to its end with no knocks, bursts or rest
            playing=false; pause=0.0; settling=false
            playback.clear(); bursts=emptyList(); hits=emptyList()
            refresh()
            return
        }
        if(playing || pause>0)playback.hits.tick(seconds)
        if(follows)follow()
        if (movingCamera) {
            begin("frame",obj("dt" to if(reduced) .4 else seconds,"plan" to planning))
            return
        }
        if (pause>0) {
            playback.rest(seconds)
            pause-=seconds
            // resigned at the throw for first: once both batons are out the match ends as it would have
            if (pause<=0) {refresh();resignOn()}
            return
        }
        if (pending) {
            val f=engine.call("advance",obj("budgetMs" to 4))
            if (!f.optBoolean("inFlight")) { accept(f); if (!playing) return }
            else if (kind=="togo") return
        }
        if (playing) {
            val shown=engine.call("showAt",obj("t" to elapsed,"lane" to replayLane))
            if (!shown.optBoolean("pending")) {
                val time=shown.num("t",elapsed)
                if (shown.has("items")) {picture=shown;playback.observe(shown,scene,reduced);fx.observe(shown)}
                // The recording can come after the baton has hit (a slow device). As the
                // web's fillPlayback: of the knocks already shown the last sounds now, and
                // a burst whose start is past starts now.
                val (struck,ahead)=hits.partition {it.num("t")<=time}
                val (late,due)=struck.partition {it.num("t")<=previousTime}
                hits=ahead
                (late.takeLast(1)+due).forEach { feedback("knock",it.num("strength",1.0)) }
                val (begun,later)=waiting.partition {it.num("start")<=time}
                waiting=later
                for (burst in begun) {
                    if(!reduced)playback.hits.add(burst)
                    if (burst.str("kind")=="king" && !burst.optBoolean("takenBack") && kind!="togo") {
                        kingMoment++; feedback("king",1.0); changed()
                    }
                }
                val slower=!racing && shown.num("speed",1.0)<.99
                if(slower!=slow) {slow=slower;changed()}
                previousTime=time
                elapsed=time + seconds*shown.num("speed",1.0)*if (isCpu || mode==Mode.REPLAY) speed else 1
                if (!pending && (shown.optBoolean("done") || elapsed>recording.num("duration",60.0)+.1)) {
                    playing=false;slow=false
                    pause=(if(mode==Mode.WATCH)2.4 else .8)/speed
                    val after=engine.call("need")
                    notice=after.child("last").str("short")
                    fx.landed();settle(after)
                    verdict=Verdict.from(recording.child("result"),notice,viewer,own)?.copy(mode=after.optJSONObject("variant"))
                    changed()
                }
            }
        } else if (mode==Mode.REPLAY && !replayDone) {
            if(single && paused) {single=false;changed()} else if(!waits(seconds))begin("replayStep",obj())
        }
        else if (mode==Mode.WATCH && standing(seconds)) return
        else if (telling) return
        else if (isCpu && gate() && (mode!=Mode.ONLINE || need.optBoolean("local")))
            begin("frame", obj("dt" to seconds,"speed" to speed))
    }
    // Watching the bots has a calm pace (the web's watchTune.zen): each stands before its throw,
    // longer when the other side steps up or the batons come out.
    private var stand=0.0
    private var stoodAt=-1
    private var stoodFor:Pair<String,String>?=null
    private fun standing(seconds:Double):Boolean {
        if(!isCpu)return false
        if(stoodAt!=applied) {
            stoodAt=applied
            val now=need.str("side") to need.child("setup").str("projectile")
            val last=stoodFor
            stoodFor=now
            stand=Random.nextDouble(1.5,4.0)+when {
                last?.first!=now.first -> Random.nextDouble(4.0,7.0)
                last.second!=now.second -> Random.nextDouble(2.0,4.0)
                else -> 0.0
            }
        }
        if(stand<=0)return false
        stand-=seconds*speed
        return true
    }
    /** A watcher's own camera, over the wide view. */
    val free=FreeCam()
    /** The whole pitch in place of the thrower's camera. */
    val view=PitchView()
    /** Watching: the whole pitch in [box] (frame px), or the thrower's view (null). */
    fun look(box:JSONObject?) {
        free.lens=engine.call("setWide",if(box==null)obj() else obj("box" to box)).optJSONObject("camera")
        if(!busy)refresh()
        // a throw stopped in the air is seen from the new place too
        else if(frozen && recording.length()>0 && !pending) {
            val shown=engine.call("showAt",obj("t" to (if(playing)previousTime else elapsed).coerceAtLeast(0.0),"lane" to replayLane))
            if(shown.has("items"))picture=shown
            changed()
        }
    }
    /** The kind of the replay's next action, or "" at its end. */
    private val nextUp get()=track.items("log").getOrNull(replayed.optInt("i"))?.child("a")?.str("type").orEmpty()
    // The web's replay player: a person stands a moment before each throw, the computer aims as it
    // did, and a raise or a kubb to place comes sooner.
    private var waitedFor=-1
    private var wait=0.0
    private fun waits(seconds:Double):Boolean {
        val i=replayed.optInt("i")
        val swings=need.optBoolean("cpu") && nextUp=="throw"
        if(waitedFor!=i) {waitedFor=i;wait=if(swings)6.0 else if(nextUp in listOf("throw","togo"))1.2 else .8}
        if(wait<=0)return false
        wait-=seconds*speed
        if(!swings || engine.call("replayInfo").optBoolean("held")) {if(swings)wait=0.0;return wait>0}
        begin("frame",obj("dt" to seconds,"speed" to speed))
        return true
    }
    /** Back to the start of the turn before, or of the match. */
    fun replayBack(){
        if(mode!=Mode.REPLAY)return
        if(busy)skip()
        if(raise.lifting)raise.finish()
        single=false;verdict=null;notice="";waitedFor=-1
        replayed=engine.call("replayBack").child("replay")
        replayDone=false
        refresh()
    }
    /** What plays now goes to its end and the next throw is thrown, with no raise watched on the way.
     *  Paused, that one throw plays and the replay stands again. */
    fun replayNext(){
        if(mode!=Mode.REPLAY)return
        if(busy)skip()
        if(raise.lifting)raise.finish()
        while(!replayDone) {
            val up=nextUp
            begin("replayStep",obj())
            if(up=="throw" || pending || playing)break
            if(raise.lifting)raise.finish() else if(busy)skip()
        }
        single=paused && busy
        changed()
    }
    fun replayPause() {single=false;paused=!paused;changed()}
    /** The last action has played. A replay that went another way ends as the match did. */
    fun replayEnds() {
        if(mode!=Mode.REPLAY || !replayDone || !replayed.optBoolean("differs") && kind=="over" || track.str("snap").isEmpty())return
        engine.call("replayEnd")
        engine.call("restore",obj("snap" to track.str("snap"),"strict" to true,"names" to "check"))
        refresh()
    }
    fun abandon() { telling=false;skipping=false;pending=false;playing=false;pause=0.0;stroke.cancel();opened++ }
    fun skip() {
        if (skipping) return
        dismissVerdict()
        if(raise.lifting)return raise.skip()
        if(telling)return hush()
        if (pending) accept(engine.call("finish"))
        playing=false; slow=false; pause=0.0; stand=0.0
        if (isCpu && mode==Mode.BACKYARD) {
            val r=engine.call("cpuPlay",obj("slice" to obj("budgetMs" to 12)))
            if (r.optBoolean("inFlight")) { skipping=true; changed(); return }
            skipped(r)
            return
        }
        refresh()
    }
    private fun skipped(r: JSONObject) {
        skipping=false
        beforeLast=null // several actions at once: none has its own
        for (step in r.items("steps")) {
            track.getJSONArray("log").put(obj("a" to step.getJSONObject("a"),"h" to step.str("h")))
            acted(step.getJSONObject("a").str("type"))
            applied++
        }
        checkpoint(null,engine.call("snapshotWithHash"))
        owed=true;settling=false
        refresh()
    }

    companion object {
        /** Practice steps kept for a report: one more than it carries (ErrorDetail.OPS). */
        const val OPS_KEPT = 2001
        /** More of a race at a time, ms, once only the computer is in it. */
        private const val RUSH = 1000.0
    }
}
