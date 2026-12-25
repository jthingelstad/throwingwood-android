package com.throwingwood.desktop

import com.throwingwood.app.*
import com.throwingwood.engine.*
import com.throwingwood.pitch.*
import com.throwingwood.renderer.*
import kotlinx.coroutines.*
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.nio.file.Files
import kotlin.system.exitProcess

/** A test player on the desktop UI dispatcher. No live endpoints, stored logins,
 * test protocol fields on the pitch socket or bypass of any game's controls. */
private class MixedPitch:AutoCloseable {
    private var dir:File?=null
    private var game:Game?=null
    private val g get()=checkNotNull(game)
    private val r get()=checkNotNull(g.pitch)
    private val s get()=g.session
    private var tick:Job?=null
    private var problem:String?=null
    private var time=0.0

    override fun close() {
        tick?.cancel()
        game?.close()
        game=null
        dir?.deleteRecursively()
        dir=null
        problem=null
    }

    private suspend fun waitFor(test:()->Boolean)=withTimeout(16000) {
        while(!test()) {
            check(g.error.isEmpty()){g.error}
            problem?.let {error(it)}
            check(r.connected || r.status in listOf("Connecting…","Reconnecting…")){r.status}
            delay(10)
        }
    }

    private suspend fun join(c:JSONObject,action:String):JSONObject {
        close()
        val api=c.getString("apiUrl").removeSuffix("/api")
        val endpoints=Endpoints(api,c.getString("pitchUrl"),api,true)
        val folder=Files.createTempDirectory("mixed-pitch").toFile()
        dir=folder
        val vault=object:Credentials {
            private val values=mutableMapOf<String,String?>("account" to c.getString("cookie"))
            @Synchronized override fun read(key:String)=values[key]
            @Synchronized override fun put(key:String,value:String?) {values[key]=value}
        }
        Checkpoints(folder,"preferences").save(Preferences(Backyard(level="easy"),c.getString("name")).json())
        game=Game(folder,endpoints,carried=EngineCatalog(),localCredentials=vault)
        g.language.deviceChanged(listOf(c.str("locale","en")))
        g.setAccount(g.api.send("account").getJSONObject("account"))
        val watch=action=="watch"
        val hosting=action=="host"
        val innings=c.optInt("innings",9)
        val mode=requireNotNull(KubbMode.of(c.str("variant","baseball"),c.str("game")))
        if(hosting)g.createPitch(mode,innings)
        else g.openInvitation(c.getString("code"),watch,requireMode=mode)
        check(g.error.isBlank()){g.error}
        val p=r
        p.problem={problem=it.message ?: it.javaClass.simpleName}
        tick=CoroutineScope(Dispatchers.Main).launch {
            try {
                while(isActive) {
                    g.pitch?.problem={problem=it.message ?: it.javaClass.simpleName}
                    if(g.page==Page.LOBBY)chooseKubbSeat()
                    if(g.page==Page.BOARD && s.wantsFrame)s.tick(1.0/20)
                    if(s.busy)yield() else delay(10)
                }
            }catch(e:CancellationException){throw e}
            catch(e:Exception){problem=e.message ?: e.javaClass.simpleName}
        }
        waitFor {p.live && (!hosting || ModePitch.seats(p.doc,"A")==p.you &&
            (mode!=KubbMode.BASEBALL || p.doc.child("variantOptions").optInt("innings",6)==innings))}
        return obj("code" to p.code)
    }

    /** Simulate Join Team and Play in an ordinary Kubb lobby after a
     * move. A real group can be larger than the driver's two players. */
    private fun chooseKubbSeat() {
        val room=g.pitch ?: return
        if(room.invite!=null || room.n!=0 || !room.canWrite || room.modePitch)return
        val sides=listOf("A","B")
        val teams=room.doc.child("teams")
        if(sides.none {room.you in teams.strings(it)}) {
            val side=sides.firstOrNull {teams.strings(it).isEmpty()} ?: return
            room.edit("joinTeam",obj("id" to room.you,"side" to side))
        } else if(room.mine && sides.all {teams.strings(it).isNotEmpty()} && !room.doc.optBoolean("again"))
            room.start(stamp())
    }

    private fun canAct()=g.page==Page.BOARD && r.live && !s.busy && s.local &&
        !r.observer && r.playingSide!=null && r.permission() && (!r.race || s.ready)

    private fun state():JSONObject {
        problem?.let {error(it)}
        check(g.error.isEmpty()){g.error}
        val active=r.n>0 && s.mode==Session.Mode.ONLINE && !r.oldMatch && g.page in listOf(Page.END,Page.BOARD)
        val response=obj("mode" to if(active)"match" else "lobby","connected" to r.connected,
            "code" to r.code,"variant" to r.mode.id,"observing" to r.observer,
            "locale" to g.language.effective,"status" to r.status,"n" to r.n,
            "engine" to s.engine.version,"mayAct" to false,"side" to (r.playingSide ?: JSONObject.NULL))
        if(!active || s.busy || !r.live)return response
        val need=s.need
        val v=need.child("variant")
        val lines=v.child("line")
        val phase=v.str("phase",when(s.kind){"over"->"over";"togo"->"lag";else->"play"})
        response.put("mayClaim",r.offeredClaim()?.let(r::claimStillDue)==true)
        response.put("lanes",v.child("lanes"))
        response.put("moves",org.json.JSONArray(v.items("moves").filter {it.optBoolean("ok")}.map {it.str("id")}))
        return response.put("seq",r.seq).put("hash",s.engine.call("hash").str("hash"))
            .put("turn",need.str("side")).put("phase",phase).put("kind",s.kind).put("mayAct",canAct())
            .put("inning",v.optInt("inning")).put("innings",v.optInt("innings")).put("half",v.str("half"))
            .put("runsA",lines.child("A").optInt("R")).put("runsB",lines.child("B").optInt("R"))
            .put("winner",s.winner).put("hand",s.usesHand).put("projectile",need.child("setup").str("projectile"))
    }

    suspend fun command(c:JSONObject):JSONObject {
        when(val op=c.getString("op")) {
            "host","join","watch" -> return join(c,op)
            "state" -> return state()
            "move" -> {
                val target=checkNotNull(KubbMode.of(c.getString("variant"),c.str("game")))
                val code=checkNotNull(g.moveEveryone(target)){"Cannot move this room: "+g.toast}
                waitFor {r.code==code && r.live}
                return obj("code" to code)
            }
            "ready" -> check(r.race)
            "claim" -> {
                val claim=checkNotNull(r.offeredClaim()){"claim unavailable"}
                check(g.page==Page.BOARD && r.claimStillDue(claim)){"claim not due"}
                check(r.endForAbsence(claim)){"claim refused"}
            }
            "buy" -> {
                check(canAct())
                s.act(obj("type" to "variant","act" to "buy","move" to c.getString("move")))
            }
            "throw" -> {
                check(canAct() && s.ready){"not ready for a throw"}
                val dial=s.state.child("dial")
                // Negotiate before sampling: a 3.x peer plays against the carried
                // 3.x dial and the exact same touch-sample fallback as the UI.
                val t=if(s.engine.minor=="4.1")dial.getJSONObject("timing") else {
                    check(!s.usesHand && s.engine.minor in Supported.older)
                    obj()
                }
                val back=t.num("back",(dial.num("powerHi")+dial.num("powerLo"))/2)
                val aim=t.num("stop",(dial.num("releaseHi")+dial.num("releaseLo"))/2)
                val sweep=t.num("sweep",if(s.stroke.level=="easy")240.0 else 400.0)
                val down=t.num("descent",if(s.stroke.level=="easy")54.0 else 90.0)
                val stop=if(c.optBoolean("miss"))(aim-sweep*.2).coerceAtLeast(2.0) else aim
                time+=10.0
                val power=time+back/down
                g.pressed(time)
                if(r.race)delay((back/down*1000).toLong())
                g.pressed(power)
                if(r.race)delay(((back+stop)/sweep*1000).toLong())
                g.pressed(power+(back+stop)/sweep)
            }
            "choose" -> {
                check(canAct() && s.kind=="variant" && s.need.child("variant").str("phase")=="choose")
                s.act(obj("type" to "variant","act" to "choose","bat" to "first"))
            }
            "place" -> {
                check(canAct() && s.placing && s.need.child("variant").str("phase")=="place")
                s.putDown()
            }
            "raise" -> {
                check(canAct() && s.kind=="raise")
                s.act(obj("type" to "raise","at" to stamp()))
            }
            "punish" -> {
                check(canAct() && s.kind=="punish")
                val at=checkNotNull(s.cursor)
                s.act(obj("type" to "punish","x" to at.num("x"),"y" to at.num("y"),
                    "frame" to s.need.opt("frame"),"at" to stamp()))
            }
            "resign" -> {
                check(!r.observer && r.canWrite && !s.busy && r.playingSide!=null)
                s.act(obj("type" to "resign","side" to r.playingSide))
            }
            "rematch" -> {
                check(g.page==Page.END && r.playingSide!=null && r.canWrite)
                if(r.invite==null)r.edit("backToLobby",obj("n" to r.n,"win" to s.winner,"again" to true))
                else g.baseballAgain()
            }
            "reconnect" -> { r.connect(); waitFor {r.live} }
            "close","stop" -> close()
            else -> error("unknown command")
        }
        return obj()
    }
}

private fun exchange(uri:URI,reply:JSONObject?=null):JSONObject? {
    val c=uri.toURL().openConnection() as HttpURLConnection
    c.instanceFollowRedirects=false
    c.connectTimeout=3000
    c.readTimeout=30000
    try {
        if(reply!=null) {
            c.requestMethod="POST"
            c.setRequestProperty("Content-Type","application/json")
            c.doOutput=true
            c.outputStream.use {it.write(reply.toString().encodeToByteArray())}
        }
        if(c.responseCode==204)return null
        require(c.responseCode==200){"controller returned ${c.responseCode}"}
        val text=c.inputStream.bufferedReader().use {it.readText()}
        return if(reply==null)JSONObject(text) else null
    }finally{c.disconnect()}
}

fun main() {
    val uri=URI(System.getenv("TW_SHARED_URL"))
    require(uri.scheme=="http" && uri.host=="127.0.0.1" && uri.port>0 && uri.path=="/kotlin" && uri.userInfo==null)
    runBlocking {
        val player=MixedPitch()
        try {
            while(true) {
                val command=exchange(uri)
                if(command==null){delay(100);continue}
                val reply=try {
                    withContext(Dispatchers.Main){player.command(command)}.put("ok",true)
                }catch(e:Exception){obj("ok" to false,"error" to (e.message ?: e.javaClass.simpleName))}
                exchange(uri,reply)
                if(command.str("op")=="stop")break
            }
        }finally{withContext(Dispatchers.Main){player.close()}}
    }
    exitProcess(0)
}
