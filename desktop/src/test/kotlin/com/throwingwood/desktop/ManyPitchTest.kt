package com.throwingwood.desktop

import com.throwingwood.app.*
import com.throwingwood.engine.*
import com.throwingwood.pitch.*
import com.throwingwood.renderer.*
import kotlinx.coroutines.*
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.*
import org.json.JSONArray
import org.json.JSONObject
import java.net.InetAddress
import java.nio.file.Files
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.test.*

/** Kubb 99 shared: people in the first lanes, computers in the rest, every lane its own order (the pitch's lanes rule). */
class ManyPitchTest {
    /** The pitch, with no rules of the game: it numbers what comes and counts each lane. */
    private class Relay:WebSocketListener() {
        val starts=ConcurrentLinkedQueue<JSONObject>()
        val acts=ConcurrentLinkedQueue<JSONObject>()
        val joins=ConcurrentLinkedQueue<JSONObject>()
        val ends=ConcurrentLinkedQueue<JSONObject>()
        private val sockets=linkedMapOf<WebSocket,String>()
        private val members=linkedMapOf<String,JSONObject>()
        private val counts=mutableMapOf<String,Int>()
        private var s=0;private var seq=0;private var startAt=0L
        private var hosts=emptyList<String>()
        private var doc=obj("variant" to "speed","game" to "many","settings" to obj("scene" to "speedway"))
        private fun WebSocket.say(f:JSONObject)=send(f.put("ts",System.currentTimeMillis()).toString())
        private fun others(ws:WebSocket?,f:JSONObject) {for(o in sockets.keys)if(o!==ws)o.say(JSONObject(f.toString()))}
        private fun WebSocket.whole(type:String,id:String) {
            val joined=obj("t" to type,"you" to id,"key" to "local","host" to members.keys.first(),"doc" to doc,
                "s" to s,"v" to s,"members" to JSONArray(members.values),"limits" to obj("lanes" to 16))
            // a race is on: its start and every action, no snapshot
            starts.lastOrNull()?.let {
                joined.put("match",obj("n" to it.optInt("n"),"seq" to seq,"full" to true,"at" to startAt,"lanes" to it.child("lanes"),
                    "k" to JSONObject(counts as Map<*,*>),"log" to 1,"over" to false))
            }
            say(joined)
            starts.lastOrNull()?.let {
                say(obj("t" to "log","n" to it.optInt("n"),"i" to 0,"of" to 1,"acts" to JSONArray(acts.toList()),
                    "start" to obj("snap" to it.str("snap"),"h0" to it.str("h"),"meta" to it.child("meta"),"at" to startAt,"hosts" to JSONArray(hosts+members.keys.first()))))
            }
        }
        @Synchronized override fun onMessage(webSocket:WebSocket,text:String) {
            val f=JSONObject(text)
            when(val type=f.str("t")) {
                "join" -> {
                    joins.add(f)
                    val id=f.str("member")
                    val entry=obj("id" to id,"role" to f.str("role"),"me" to f.child("me"),"connected" to true)
                    members[id]=entry
                    others(null,obj("t" to "member","member" to entry,"s" to ++s))
                    sockets[webSocket]=id
                    webSocket.whole("joined",id)
                }
                "resync" -> webSocket.whole("state",sockets.getValue(webSocket))
                "start","set" -> {
                    if(type=="start") {starts.add(f);acts.clear();seq=0;counts.clear();startAt=System.currentTimeMillis()}
                    if(f.has("doc"))doc=f.getJSONObject("doc")
                    s++
                    val ok=obj("t" to "ok","re" to type,"id" to f.str("id"),"n" to f.optInt("n"),"s" to s,"v" to s)
                    if(f.has("lanes"))ok.put("lanes",f.child("lanes"))
                    webSocket.say(ok)
                    others(webSocket,JSONObject(text).put("t",if(type=="set")"doc" else type).put("m",sockets[webSocket]).put("s",s).put("v",s))
                }
                "end" -> {
                    ends.add(f);s++
                    webSocket.say(obj("t" to "ok","re" to "end","id" to f.str("id"),"n" to f.optInt("n"),"s" to s))
                    others(webSocket,obj("t" to "end","n" to f.optInt("n"),"seq" to f.optInt("seq"),"h" to f.str("h"),"s" to s))
                }
                "act" -> {
                    val lane=f.str("lane")
                    if(f.optInt("k")!=(counts[lane] ?: 0)+1) {
                        webSocket.say(obj("t" to "refused","id" to f.str("id"),"n" to f.optInt("n"),"lane" to lane,"k" to f.optInt("k"),"why" to "lane"))
                        return
                    }
                    counts[lane]=f.optInt("k");seq++;s++;acts.add(JSONObject(text).put("m",sockets[webSocket]).put("seq",seq))
                    webSocket.say(obj("t" to "ok","re" to "act","id" to f.str("id"),"n" to f.optInt("n"),"seq" to seq,"lane" to lane,"k" to f.optInt("k"),"s" to s))
                    others(webSocket,JSONObject(text).put("m",sockets[webSocket]).put("seq",seq).put("s",s))
                }
            }
        }
        /** The race went on without a word to anybody here: [actions] are all of it, and everybody has gone. */
        @Synchronized fun played(actions:List<JSONObject>) {
            hosts=listOf(members.keys.first())
            members.clear();sockets.clear();acts.clear();counts.clear()
            startAt=System.currentTimeMillis()-620_000
            for(a in actions) {
                val lane=a.str("lane")
                counts[lane]=(counts[lane] ?: 0)+1;seq=acts.size+1
                acts.add(obj("t" to "act","n" to starts.last().optInt("n"),"lane" to lane,"k" to counts[lane],"seq" to seq,
                    "id" to "played-$seq","m" to hosts.first(),"a" to a))
            }
        }
        /** Somebody's connection went [ago] ms back. */
        @Synchronized fun gone(id:String,ago:Long) {
            val entry=members.getValue(id).put("connected",false).put("since",System.currentTimeMillis()-ago)
            others(sockets.entries.first {it.value==id}.key,obj("t" to "member","member" to entry,"s" to ++s))
        }
        override fun onClosing(webSocket:WebSocket,code:Int,reason:String) {webSocket.close(1000,null)}
    }

    /** A pitch on this machine and the players who come to it. */
    private class Local {
        private val dir=Files.createTempDirectory("many-pitch").toFile()
        private val server=MockWebServer()
        init {server.start(InetAddress.getByName("127.0.0.1"),0)}
        private val http="http://127.0.0.1:${server.port}"
        val code="abcdefgh"
        private val record=obj("variant" to "speed","game" to "many","code" to code,"mode" to "invite","scene" to "speedway")
        val relay=Relay()
        init {server.dispatcher=object:Dispatcher() {
            override fun dispatch(request:RecordedRequest)=when(request.path) {
                "/api/modes" -> MockResponse().setBody("""{"engine":"4.1","disabled":[]}""")
                "/api/pitch/$code?variant=any" -> MockResponse().setBody(obj("pitch" to record).toString())
                "/api/account/card-token" -> MockResponse().setBody("""{"card":"local"}""")
                "/ws?pitch=$code" -> MockResponse().withWebSocketUpgrade(relay)
                else -> MockResponse().setBody("{}")
            }
        }}
        fun game(id:String):Game {
            val credentials=object:Credentials {
                private val values=mutableMapOf<String,String?>("account" to "tw_session=$id")
                @Synchronized override fun read(key:String)=values[key]
                @Synchronized override fun put(key:String,value:String?) {values[key]=value}
            }
            Checkpoints(dir.resolve(id),"hand-progress").save(obj("returning" to true))
            return Game(dir.resolve(id),Endpoints(http,http.replace("http","ws"),http,true),carried=EngineCatalog(),localCredentials=credentials)
                // two of one name
                .apply {setAccount(obj("id" to id,"card" to obj("name" to if(id=="fan")"Kind Kapok" else "Lucky Larch")))}
        }
        val games=mutableListOf<Game>()
        suspend fun until(label:String,done:()->Boolean) {
            val end=System.nanoTime()+40_000_000_000
            while(System.nanoTime()<end) {
                games.forEach {if(it.page==Page.BOARD)it.session.tick(.016)}
                if(done())return
                delay(16)
            }
            error(label+" "+games.joinToString {"${it.page}/${it.pitch?.seq}/${it.pitch?.status}/${it.session.kind}/${it.error}"})
        }
        fun close() {server.shutdown();dir.deleteRecursively()}
    }

    @Test fun peopleRaceWithComputersInTheRest() {with(Local()) {
        try {
            runBlocking(Dispatchers.Main) {
                val a=game("a");val b=game("b");val fan=game("fan");val late=game("late")
                games+=listOf(a,b,fan)
                try {
                    a.openInvitation(code)
                    until("host") {a.pitch?.canWrite==true && a.pitch!!.doc.length()>0}
                    b.openInvitation(code)
                    until("two") {ModePitch.racers(a.pitch!!.doc).size==2 && b.pitch?.live==true}
                    fan.openInvitation(code,watch=true)
                    until("watching") {fan.pitch?.live==true && a.pitch!!.canWrite}
                    assertTrue(relay.joins.all {it.optInt("lanes")==1})
                    // six computers would fill it, at the level the host picks
                    assertEquals(6,a.pitch!!.computers().size)
                    a.pitch!!.edit("setOptions",ModePitch.computers("pro"))
                    until("level") {b.pitch!!.doc.child("variantOptions").str("level")=="pro" && a.pitch!!.canWrite}
                    assertTrue(b.pitch!!.computers().all {it.str("level")=="pro"})

                    a.pitch!!.startMany {stamp()}
                    until("start") {games.all {it.page==Page.BOARD && it.pitch!!.n==1}}
                    val lanes=relay.starts.single().child("lanes")
                    assertEquals(('A'..'H').map(Char::toString).toSet(),lanes.keySet())
                    assertEquals(2,lanes.keySet().count {!lanes.isNull(it)})
                    assertEquals(setOf("A","B"),setOf(a.pitch!!.playingSide,b.pitch!!.playingSide))
                    assertNull(fan.pitch!!.playingSide)
                    for(g in games) {
                        val names=listOf("A","B").map {g.session.variant.lane(it).str("name")}
                        assertEquals(listOf("Lucky Larch","Lucky Larch II"),names)
                    }

                    // the host throws for the computers, and everybody sees it
                    until("computers throw") {relay.acts.any {it.str("lane") !in setOf("A","B")} && games.all {it.pitch!!.seq>0}}
                    val computers=relay.acts.toList()
                    assertTrue(computers.all {it.has("k") && !it.has("h")})

                    // somebody who comes in the middle has every throw made again, away from the screen: it still draws
                    until("a while") {relay.acts.size>12}
                    games+=late
                    late.openInvitation(code)
                    var drawn=0
                    until("settled") {if(late.pitch?.settingOut==true)drawn++;late.page==Page.BOARD && late.pitch!!.live}
                    assertTrue(drawn>0)
                    assertNull(late.pitch!!.playingSide)
                    until("the same race") {a.pitch!!.seq>14 && games.map {it.pitch!!.seq}.toSet().size==1}
                    fun lanesOf(g:Game)=('A'..'H').map(Char::toString).map {l->g.session.engine.call("need").child("variant").lane(l).let {listOf(it.optInt("left"),it.optInt("batons"),it.optInt("cracks"),it.items("field").size)}}
                    assertEquals(lanesOf(fan),lanesOf(late))

                    // somebody away less than the time keeps the lane; after it the host puts them out
                    val lane=b.pitch!!.playingSide!!
                    relay.gone(b.pitch!!.you,5_000)
                    until("away") {a.pitch!!.laneAway(lane) && fan.pitch!!.laneAway(lane)}
                    assertTrue(relay.acts.none {it.child("a").str("act")=="leave"})
                    relay.gone(b.pitch!!.you,40_000)
                    until("out") {listOf(a,fan).all {!it.session.variant.lane(lane).isNull("out")}}
                    assertEquals(lane,relay.acts.single {it.child("a").str("act")=="leave"}.str("lane"))
                    assertTrue(fan.session.variant.lane("A").isIn)
                } finally {(games+late).distinct().forEach {it.close()}}
            }
        } finally {close()}
    }}

    /** Every racer has gone without a word: whoever comes later is the host, throws nothing, and closes the race. */
    @Test fun aHostWhoOnlyWatchesGivesTheEnd() {with(Local()) {
        try {
            runBlocking(Dispatchers.Main) {
                val a=game("a");val late=game("late")
                try {
                    games+=a
                    a.openInvitation(code)
                    until("host") {a.pitch?.canWrite==true && ModePitch.racers(a.pitch!!.doc).size==1}
                    a.pitch!!.startMany {stamp()}
                    until("start") {a.page==Page.BOARD && a.pitch!!.n==1}
                    // its one person leaves, and the computers play it out
                    val leave=obj("type" to "variant","act" to "leave","lane" to a.pitch!!.playingSide,"t" to 0)
                    val engine=a.session.engine
                    assertTrue(engine.call("apply",leave).optBoolean("ok"))
                    val actions=listOf(leave)+engine.call("cpuPlay").items("steps").map {it.child("a")}
                    assertEquals("over",engine.call("need").str("kind"))
                    games-=a;a.close()
                    relay.played(actions)
                    games+=late
                    late.openInvitation(code)
                    until("the end") {relay.ends.isNotEmpty()}
                    assertTrue(late.pitch!!.mine)
                    assertNull(late.pitch!!.playingSide)
                    assertEquals("over",late.session.engine.call("need").str("kind"))
                    assertEquals(actions.size,relay.ends.first().optInt("seq"))
                } finally {listOf(a,late).forEach {it.close()}}
            }
        } finally {close()}
    }}

    @Test fun aRaceOfEightIsReadInLaneOrder() {
        assertEquals(listOf("a","b","c"),ModePitch.racers(obj("teams" to obj("A" to JSONArray(listOf("a","c")),"B" to JSONArray(listOf("b"))))))
        assertEquals(listOf("A","B","E"),ModePitch.sidesIn(obj("E" to 1,"B" to 1,"A" to 1,"note" to 1)))
    }
}
