package com.throwingwood.app

import androidx.compose.runtime.*
import com.throwingwood.engine.*
import com.throwingwood.pitch.*
import com.throwingwood.renderer.*
import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import kotlin.random.Random

/** One checkpoint per game, beside any pre-4.0 Backyard game. Metadata for
 * the UI never enters a rules snapshot or the game's action log. */
internal class LocalGames(private val root:File,count:(Counts.Event)->Unit,canTrack:()->Boolean,private val actor:()->String) {
    enum class Target(val mode:KubbMode) {
        KUBB(KubbMode.KUBB), PRACTICE(KubbMode.KUBB), BASEBALL(KubbMode.BASEBALL),
        POWER(KubbMode.POWER), SPEED(KubbMode.SPEED), MANY(KubbMode.MANY)
    }
    enum class Lesson { GUIDED, LIVE }
    val public=PublicModes(root)
    val progress=HandProgress(root,canTrack,count)
    var selection by mutableStateOf(KubbMode.BASEBALL)
    // A player signing out must neither expose their game to the next
    // account nor adopt a guest result. The bare paths are guest-only.
    private fun file(mode:KubbMode,owner:String=actor()):Checkpoints {
        val base=when(mode) {
            KubbMode.KUBB -> "backyard-4"
            KubbMode.MANY -> "many-4"
            else -> "${mode.id}-4"
        }
        return Checkpoints(root,if(owner.isEmpty())base else base+"-"+owner.encodeToByteArray().sha())
    }
    private val taught=Checkpoints(root,"hand-taught")
    var revision by mutableIntStateOf(0)
        private set
    val hasBaseball get()=saved(KubbMode.BASEBALL)
    fun saved(mode:KubbMode):Boolean { revision; return file(mode).exists }
    // What Home remembers: the mode it was left on, and in each game the computer's level and
    // the innings picked last (the web's `mode`, `modeLevels` and `modeOptions`).
    private val choices=Checkpoints(root,"home-modes")
    private val chosen=if(choices.exists)runCatching {choices.read()}.getOrNull() ?: obj() else obj()
    private fun choose(key:String,value:Any) {choices.save(chosen.put(key,value))}
    var home by mutableStateOf(HomeMode.entries.find {it.id==chosen.str("mode")} ?: HomeMode.KUBB)
        private set
    /** [keep] is for one the player may open: a locked one is only looked at. */
    fun show(mode:HomeMode,keep:Boolean) {
        home=mode
        if(keep && chosen.str("mode")!=mode.id)choose("mode",mode.id)
    }
    private val levels=mutableStateMapOf<KubbMode,String>().apply {
        val kept=chosen.child("levels")
        for(mode in KubbMode.entries)kept.str(mode.name).takeIf {it in ranks}?.let {put(mode,it)}
    }
    fun level(mode:KubbMode)=levels[mode] ?: "beginner"
    fun setLevel(mode:KubbMode,level:String) {
        require(level in ranks)
        levels[mode]=level
        choose("levels",obj(*levels.map {(m,l)->m.name to l}.toTypedArray()))
    }
    var innings by mutableIntStateOf(chosen.optInt("innings",6).coerceIn(6,9))
    fun pickInnings(n:Int) {innings=n;choose("innings",n)}
    /** How well the computers play in Kubb 99 with other people: the host's last pick. */
    var computers by mutableStateOf(chosen.str("computers").takeIf {it in KubbMode.LEVELS} ?: KubbMode.LEVELS.first())
    fun pickComputers(level:String) {computers=level;choose("computers",level)}
    /** The best time in one of Speed Kubb's games on this device, ms, and the words its hints have said. */
    fun raceBest(game:String)=chosen.child("raceBest").optLong(game).takeIf {it>0}
    fun keepRaceBest(game:String,ms:Long) {choose("raceBest",chosen.child("raceBest").put(game,ms))}
    var raceTips:List<String>
        get()=chosen.optJSONArray("raceTips")?.let {a->List(a.length()) {a.optString(it)}}.orEmpty()
        set(v) {choose("raceTips",JSONArray(v))}
    var bot by mutableStateOf("beginner")
    var target by mutableStateOf(Target.KUBB)
        private set
    var lesson by mutableStateOf<Lesson?>(null)
        private set
    private var scene="day"
    private fun history(mode:KubbMode,owner:String)=Checkpoints(root,"history-${mode.name}-"+owner.encodeToByteArray().sha())
    /** The game under way in [mode], or null. */
    fun kept(mode:KubbMode,owner:String):JSONObject? {
        val file=file(mode,owner)
        return if(file.exists)runCatching {file.read()}.getOrNull() else null
    }
    /** The revision of the rules of the game waiting in [mode], where it is no longer the one played:
     *  that game cannot go on (the web's solo.js `changed`). Null when it can. */
    fun oldRules(mode:KubbMode,owner:String):Int? {
        revision
        if(mode==KubbMode.KUBB)return null
        return kept(mode,owner)?.optInt("variantRev",mode.revision)?.takeIf {it!=mode.revision}
    }
    fun recent(mode:KubbMode,owner:String):List<JSONObject> {
        val h=history(mode,owner)
        return if(h.exists)runCatching {h.read().items("games")}.getOrDefault(emptyList()) else emptyList()
    }

    /** A guest's finished game goes with the account that signed in, out of the guest's list. */
    fun adopt(mode:KubbMode,owner:String,uuid:String) {
        if(owner.isBlank())return
        val guests=recent(mode,"")
        val game=guests.find {it.str("uuid")==uuid} ?: return
        history(mode,owner).save(obj("games" to JSONArray((listOf(game.put("owner",owner))+recent(mode,owner)).take(6))))
        history(mode,"").save(obj("games" to JSONArray(guests-game)))
        revision++
    }

    /** Every game kept under [from] is [owner]'s: the matches in play and the finished ones. */
    fun claim(from:String,owner:String) {
        for(mode in KubbMode.entries) {
            val saved=file(mode,from)
            if(saved.exists) {
                // one that cannot be read is nobody's; one that cannot be written stays to be claimed
                runCatching {saved.read()}.getOrNull()?.let {file(mode,owner).save(it.put("owner",owner))}
                saved.clear()
            }
            val played=recent(mode,from)
            if(played.isEmpty())continue
            history(mode,owner).save(obj("games" to JSONArray((played.map {it.put("owner",owner)}+recent(mode,owner)).take(6))))
            history(mode,from).clear()
        }
        revision++
    }

    // Link a finished local replay to its personal server row in the local
    // envelope, outside the engine snapshot and recorded action list.
    fun submitted(mode:KubbMode,owner:String,uuid:String,id:String?) {
        if(owner.isBlank() || uuid.isBlank() || mode==KubbMode.KUBB)return
        val games=recent(mode,owner)
        val game=games.find {it.str("uuid")==uuid && it.str("owner")==owner} ?: return
        if(id==null)game.put("refused",true) else {
            require(ModeLedger.gameId.matches(id))
            game.put("modeGameId",id)
        }
        history(mode,owner).save(obj("games" to JSONArray(games)))
        revision++
    }

    // Only an explicit Host action defers a request. Leaving the lesson
    // discards the draft without ever creating a pitch on the server.
    private var host:(()->Unit)?=null
    val hosting get()=host!=null
    val needsLesson get()=!taught.exists
    fun abandon() { lesson=null; host=null }

    fun teachHost(game:Game,mode:KubbMode,create:()->Unit) {
        target=Target.valueOf(mode.name)
        host=create
        field(game,Lesson.GUIDED)
    }

    fun start(game:Game,which:Target,resume:Boolean,scene:String,teach:Boolean=false) {
        this.scene=scene
        target=which
        if(!resume && !game.mayStart(which.mode)) {
            game.error=ModePitch.PAUSED
            return
        }
        if(!resume && (teach || !taught.exists)) field(game,Lesson.GUIDED)
        else open(game,resume)
    }

    fun field(game:Game,step:Lesson) {
        lesson=step
        game.session.open(Session.Mode.PRACTICE,obj("scene" to "day","lesson" to "field"),"easy",
            guided=step==Lesson.GUIDED)
    }

    fun finishLesson(game:Game,skip:Boolean=false) {
        if(lesson==null || game.session.busy)return
        if(!taught.exists) progress.decision(skip)
        taught.save(obj("handTaught" to true))
        lesson=null
        host?.let { create ->
            game.home()
            create()
            return
        }
        if(!game.mayStart(target.mode)) {
            game.home()
            game.error=ModePitch.PAUSED
            return
        }
        open(game,false)
    }

    private fun open(game:Game,resume:Boolean) {
        val s=game.session
        val mode=target.mode
        if(target==Target.PRACTICE) {
            s.open(Session.Mode.PRACTICE,obj("scene" to scene),game.backyard.level)
            game.counts.add(Counts.Event.START_PRACTICE)
            return
        }
        val options=when {
            resume -> file(mode).read()
            mode==KubbMode.KUBB -> game.yard.options(game.name)
            else -> modeOptions(game.engine,mode,game.name,game.backyard.level,bot,innings)
        }
        if(resume) {
            require(options.str("owner")==game.gameOwner)
            require(EngineCatalog.majorMinor(options.str("engine"))==Supported.NEWEST)
            require(options.str("variant")==mode.variant.orEmpty() && options.str("game")==mode.game.orEmpty())
            require(options.optInt("variantRev",mode.revision)==mode.revision)
            require(mode!=KubbMode.MANY || options.optInt("rules")==3)
            game.useEngine(game.engines.engineFor(options.str("engine")))
            bot=options.str("computer",bot)
        }
        s.open(Session.Mode.BACKYARD,options,if(mode.race)"standard" else options.str("level",if(mode==KubbMode.KUBB)game.yard.level else game.backyard.level))
        check(s.variant.str("id")==mode.variant.orEmpty() && s.variant.str("game")==mode.game.orEmpty())
        if(mode==KubbMode.BASEBALL) innings=s.variant.optInt("innings",6)
        if(!resume) {
            game.counts.add(Counts.Event.START_SOLO)
            game.counts.scene(s.scene)
            game.counts.opponent(if(mode==KubbMode.KUBB)game.backyard.b.first() else bot)
        }
    }

    fun save(track:JSONObject,level:String) {
        val mode=target.mode
        val file=file(mode,track.str("owner"))
        if(mode!=KubbMode.KUBB)track.put("computer",bot).put("played",System.currentTimeMillis())
        if(track.optBoolean("done")) {
            val owner=track.str("owner")
            val list=listOf(track)+recent(mode,owner).filterNot {it.str("uuid")==track.str("uuid")}
            history(mode,owner).save(obj("games" to JSONArray(list.take(6))))
            file.clear()
        } else {
            if(mode!=KubbMode.KUBB) track.put("variant",mode.id).put("variantRev",mode.revision)
            mode.game?.let {track.put("game",it)}
            if(mode==KubbMode.MANY)track.put("rules",3)
            file.save(track.put("level",level))
        }
        revision++
    }
}

fun modeOptions(engine:Engine,mode:KubbMode,name:String,level:String,rank:String,innings:Int=6):JSONObject {
    require(mode!=KubbMode.KUBB)
    val base=baseballOptions(name,if(mode.race)"standard" else level,rank,innings)
    if(mode==KubbMode.BASEBALL)return base
    base.remove("variantOptions")
    base.put("variant",mode.id).put("scene",mode.scene).put("first","A")
    mode.game?.let {game ->
        val options=obj("game" to game)
        if(mode==KubbMode.MANY) {
            val people=JSONArray().put(obj("name" to name))
            for(n in 1..7) {
                val cpu=engine.call("names.botName",obj("level" to rank,"n" to n)).getString("name")
                people.put(obj("name" to cpu,"level" to rank,"cpu" to true))
            }
            options.put("players",people)
        }
        base.put("game",game).put("variantOptions",options)
    }
    return base
}

/** All variant IDs, ranks and bot names are canonical. Translate at display time. */
fun baseballOptions(player:String,level:String,rank:String,innings:Int):JSONObject {
    require(rank in ranks && innings in 6..9)
    val bot=rank.title()+" Bot"
    fun side(name:String,who:JSONObject)=obj("name" to name,"players" to JSONArray(listOf(who)))
    return obj("mode" to "match","variant" to "baseball","variantOptions" to obj("innings" to innings),
        "seed" to Random.nextInt(Int.MAX_VALUE),"first" to "B","cpu" to "B",
        "computer" to rank,"start" to stamp(),"teams" to obj(
            "A" to side(player,obj("name" to player,"throw" to level)),
            "B" to side(bot,obj("name" to bot,"level" to rank))))
}

/** Guide new hosts before reserving a room. Joins, watches, group moves
 * and resumptions never detour to a lesson while a peer may be waiting. */
internal fun Game.beforeHosting(mode:KubbMode=KubbMode.KUBB,create:()->Unit) {
    onlineRefusal()?.let {error=it;return}
    if(mode!=KubbMode.KUBB && !modeAccess(mode)) {error=ModePitch.PAUSED;return}
    val stage=localGames
    if(stage==null || !stage.needsLesson)return create()
    val owner=accountId
    val from=page
    home()
    openLocal {
        stage.teachHost(this,mode) {
            if(owner==accountId) {
                page=from
                val refusal=onlineRefusal()
                if(refusal==null)create() else error=refusal
            }
        }
        page=Page.BOARD
    }
}

fun Game.startMode(mode:KubbMode,resume:Boolean=false)=startLocal(LocalGames.Target.valueOf(mode.name),resume)
fun Game.startBaseball(resume:Boolean=false)=startMode(KubbMode.BASEBALL,resume)

internal val Session.baseball get()=need.child("variant").str("id")=="baseball"

internal fun Game.startLocal(which:LocalGames.Target,resume:Boolean=false,scene:String=backyard.scene,
                            teach:Boolean=false) {
    val stage=checkNotNull(localGames)
    home()
    if(resume && stage.oldRules(which.mode,gameOwner)!=null) {
        // said on the mode's own card, which offers a new one
        stage.selection=which.mode
        push(Page.BASEBALL)
        return
    }
    openLocal {
        stage.start(this,which,resume,scene,teach)
        if(error.isNotBlank())return@openLocal
        page=if(session.kind=="over")Page.END else Page.BOARD
    }
}
