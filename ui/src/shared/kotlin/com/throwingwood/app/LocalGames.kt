package com.throwingwood.app

import androidx.compose.runtime.*
import com.throwingwood.engine.*
import com.throwingwood.pitch.Checkpoints
import com.throwingwood.renderer.*
import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import kotlin.random.Random

/** Only local launches opt in. The release's Kubb checkpoint and the mode's own
 * checkpoint can coexist. No staged result enters the production payment queue. */
internal class LocalGames(root:File) {
    enum class Target { KUBB, BASEBALL, PRACTICE }
    enum class Lesson { GUIDED, LIVE }

    val kubb=Checkpoints(root,"backyard-4")
    val baseball=Checkpoints(root,"baseball-4")
    private val taught=Checkpoints(root,"hand-taught")
    var hasBaseball by mutableStateOf(baseball.exists)
    var innings by mutableIntStateOf(6)
    var bot by mutableStateOf("beginner")
    var target by mutableStateOf(Target.KUBB)
        private set
    var lesson by mutableStateOf<Lesson?>(null)
        private set
    private var scene="day"

    fun abandon() {
        lesson=null
    }

    fun start(game:Game,which:Target,resume:Boolean,scene:String,teach:Boolean=false) {
        this.scene=scene
        target=which
        if(!resume && (teach || !taught.exists)) field(game,Lesson.GUIDED)
        else open(game,resume)
    }

    fun field(game:Game,step:Lesson) {
        lesson=step
        game.session.open(Session.Mode.PRACTICE,obj("scene" to "day","lesson" to "field"),"easy",
            guided=step==Lesson.GUIDED)
    }

    fun finishLesson(game:Game) {
        if(lesson==null || game.session.busy)return
        taught.save(obj("handTaught" to true))
        lesson=null
        open(game,false)
    }

    private fun open(game:Game,resume:Boolean) {
        val s=game.session
        if(target==Target.PRACTICE) {
            s.open(Session.Mode.PRACTICE,obj("scene" to scene),game.backyard.level)
            return
        }
        val options=when {
            resume -> (if(target==Target.BASEBALL) baseball else kubb).read()
            target==Target.BASEBALL -> baseballOptions(game.name,game.backyard.level,bot,innings)
            else -> game.backyard.options(game.name)
        }
        if(resume) {
            require(EngineCatalog.majorMinor(options.str("engine"))==Supported.DEVELOPMENT)
            require(options.str("variant") == if(target==Target.BASEBALL)"baseball" else "")
            game.useEngine(game.engines.engineFor(options.str("engine")))
        }
        s.open(Session.Mode.BACKYARD,options,options.str("level",game.backyard.level))
        check((s.need.child("variant").str("id")=="baseball")==(target==Target.BASEBALL))
        if(target==Target.BASEBALL) {
            innings=s.need.child("variant").optInt("innings",6)
            bot=options.str("computer",bot)
        }
    }

    fun save(track:JSONObject,level:String) {
        val mode=target==Target.BASEBALL
        val file=if(mode)baseball else kubb
        if(track.optBoolean("done")) file.clear()
        else {
            if(mode) track.put("variant","baseball").put("computer",bot)
            file.save(track.put("level",level))
        }
        if(mode)hasBaseball=file.exists
    }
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

fun Game.startBaseball(resume:Boolean=false)=startLocal(LocalGames.Target.BASEBALL,resume)

internal val Session.baseball get()=need.child("variant").str("id")=="baseball"

internal fun Game.startLocal(which:LocalGames.Target,resume:Boolean=false,scene:String=backyard.scene,
                            teach:Boolean=false) {
    val stage=checkNotNull(localGames)
    home()
    runTask {
        stage.start(this,which,resume,scene,teach)
        page=if(session.kind=="over")Page.END else Page.BOARD
    }
}
