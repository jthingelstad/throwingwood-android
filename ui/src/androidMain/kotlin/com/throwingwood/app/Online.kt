package com.throwingwood.app

import androidx.compose.ui.text.input.KeyboardType
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*
import com.throwingwood.engine.*
import com.throwingwood.renderer.*
import org.json.JSONArray
import org.json.JSONObject

import android.Manifest
import android.annotation.SuppressLint
import android.location.LocationManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.throwingwood.pitch.*
import kotlin.random.Random

@Composable fun Online(g:Game) {
    val tx=LocalPhrases.current
    when(g.page) {
        Page.MAKE->Make(g)
        Page.PITCH->PitchPage(g,g.detail)
        Page.LOBBY->Lobby(g)
        Page.LOOKUP->Lookup(g)
        else->Unit
    }
}
@SuppressLint("MissingPermission")
@Composable fun Nearby(g:Game,got:(JSONObject)->Unit) {
    val tx=LocalPhrases.current
    val location=g.context.getSystemService(LocationManager::class.java)
    val ask=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){allowed->
        if(allowed) {
            val fix=location.getProviders(true).mapNotNull {runCatching {location.getLastKnownLocation(it)}.getOrNull()}.maxByOrNull{it.time}
            if(fix!=null) got(obj("lat" to fix.latitude,"lon" to fix.longitude)) else g.error=tx("No location yet. Try setting your city on your player card.")
        } else g.error=tx("Allow approximate location or set a city on your player card.")
    }
    Act(tx("Use approximate location"),id="use-approximate-location"){ask.launch(Manifest.permission.ACCESS_COARSE_LOCATION)}
}
/** Pitches as the web has them: a field, three filters and MORE's card with the rest, and a card for each pitch. */
@Composable internal fun PitchesTab(g:Game,wide:Boolean) {
    val tx=LocalPhrases.current
    var query by remember {mutableStateOf("")}
    var filter by remember {mutableStateOf("all")}
    var coords by remember {mutableStateOf("")}
    fun load(cursor:String=""){g.listPitches(filter,query.trim(),cursor,if(filter=="near")coords else "")}
    fun choose(key:String) {
        filter=key
        if(!g.signed && key in signedFilters)return
        if(key!="near" || coords.isNotBlank() || g.card.has("city") && !g.card.isNull("city"))load()
    }
    TabPage(g,tx("Pitches"),wide,action={Act(tx("New pitch"),"new-pitch",Modifier,if(wide)Gold else LocalSkin.current.field) {g.push(Page.MAKE)}}) {
        val find:@Composable (Modifier)->Unit={modifier->
            Field(tx("Name, code or #tag"),query,modifier=modifier,done={g.findPitch(query,filter,if(filter=="near")coords else "")}) {query=it.take(40)}
        }
        val sort:@Composable (Modifier)->Unit={modifier->
            Row(modifier,Arrangement.spacedBy(10.dp),Alignment.CenterVertically) {
                Segments(listOf("all","playing","yours"),filter,Modifier.weight(1f)) {choose(it)}
                val more=tx("More filters")
                val on=moreFilters.any {it.first==filter}
                Box(Modifier.heightIn(min=48.dp).press(id="more-filters") {
                    g.show(more,more) {
                        FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                            for((key,name) in moreFilters)Box(Modifier.heightIn(min=48.dp).press(id="filter-$key") {g.over=null;choose(key)}
                                .outline(if(key==filter)Ink else LocalSkin.current.field,24).padding(14.dp,8.dp),Alignment.Center) {
                                Strong(tx(name),color=if(key==filter)Paper else Ink)
                            }
                        }
                    }
                }.outline(if(on)Ink else LocalSkin.current.field,6).padding(12.dp,8.dp),Alignment.Center) {
                    Text(tx("More").uppercase(),fontFamily=Head,fontSize=17.sp,color=if(on)Paper else Ink)
                }
            }
        }
        if(wide)Row(Modifier.fillMaxWidth(),Arrangement.spacedBy(16.dp),Alignment.CenterVertically) {find(Modifier.weight(1f));sort(Modifier.weight(1f))}
        else {find(Modifier);sort(Modifier.fillMaxWidth())}
        val ask=!g.signed && filter in signedFilters
        if(filter=="near") Nearby(g){coords="&lat=${it.num("lat")}&lon=${it.num("lon")}";load()}
        val rows=if(ask)emptyList() else g.pitches.items("pitches").filter {Transport.validCode(it.str("code"))}
        val cards=buildList<@Composable (Modifier)->Unit> {
            if(filter=="all" && query.isEmpty())add {modifier->
                PitchRow(g.backyard.scene,tx("Backyard"),g.sceneName(g.backyard.scene)+tx(" · you vs ")+tx.bot(g.backyard.b.first()),tx("PLAY"),wide,modifier) {g.play()}
            }
            for(p in rows)add {modifier->
                val scene=p.str("scene","day")
                val line=listOfNotNull(g.sceneName(scene),"PIN".takeIf{p.optBoolean("pin")},tx("House").takeIf{p.optBoolean("house")},
                    tx(p.str("level").title()).ifEmpty{null},if(p.optInt("players")>0)tx("{0} playing",p.optInt("players")) else null).joinToString(" · ")
                val action=directoryAction(p)
                fun enter(watch:Boolean) {
                    g.detail=p
                    if(!p.isNull("variant")) {
                        val mode=KubbMode.of(p.str("variant"),p.str("game"))
                        if(mode==null)g.error=ModePitch.UPDATE else g.enterBaseball(p,watch,mode=mode)
                    } else g.join(p.str("code"),watch)
                }
                val open={ if(p.optBoolean("house")) enter(false) else g.pitchCard(p.str("code")) }
                PitchRow(scene,p.label(tx),line,if(action==PitchList.OPEN)null else tx(action),wide,modifier,open) {
                    if(action==PitchList.OPEN) open() else enter(action=="WATCH")
                }
            }
        }
        if(ask) {
            Copy(tx(when(filter){"yours"->"Sign in to keep pitches.";"following"->"Sign in to follow pitches.";else->"Sign in to see where you played."}),size=17)
            Act(tx("Sign in"),"sign-in",Modifier.widthIn(min=180.dp),Gold) {g.push(Page.ACCOUNT)}
        } else if(rows.isEmpty() && !g.busy) Copy(tx("No pitches found."),color=Muted)
        Cells(cards,if(wide)4 else 1,14.dp,10.dp,even=wide) {card,modifier->card(modifier)}
        if(!ask && g.pitches.str("next")!="") Act(tx("Show 20 more"),id="more"){load(g.pitches.str("next"))}
        Row(Modifier.fillMaxWidth().padding(top=16.dp),Arrangement.spacedBy(16.dp),Alignment.CenterVertically) {
            if(g.signed)Quiet(tx("Your games"),"your-games") {g.push(Page.GAMES)}
            Quiet(tx("Refresh"),"refresh") {load()}
            Spacer(Modifier.weight(1f))
            VersionLine(g)
        }
    }
}
private val signedFilters=setOf("yours","following","played")
private val moreFilters=listOf("need" to "Need players","following" to "Following","played" to "Played on","house" to "House","near" to "Near me","new" to "New")
// The iPhone directory separates the row (pitch card) from its live action.
// A House is a socket lobby without a corresponding pitch card.
fun directoryAction(p:JSONObject)=PitchList.action(p)
/** One pitch: its scene, its name and what is there, and the way in; [action] null opens its card, as the whole row does. */
@Composable fun PitchRow(scene:String,title:String,line:String,action:String?,wide:Boolean=false,modifier:Modifier=Modifier,open:(()->Unit)?=null,tap:()->Unit) {
    val go:@Composable ()->Unit={
        if(action==null)Drawing(listOf("M9 18l6-6-6-6"),26.dp)
        else Box(Modifier.heightIn(min=48.dp).woodClick(onClick=tap),Alignment.Center) {
            Box(Modifier.outline(LocalSkin.current.header,6,2).padding(10.dp,7.dp)) {Text(action.uppercase(),fontFamily=Head,fontSize=17.sp,color=Ink)}
        }
    }
    val card=modifier.fillMaxWidth().woodClick(onClick=open ?: tap)
    if(wide)Column(card.plateShadow(8,3).outline(LocalSkin.current.field,8,2).padding(10.dp),Arrangement.spacedBy(6.dp)) {
        SceneArt(scene,Modifier.fillMaxWidth().aspectRatio(2f).outline(Mint,6,2))
        Heading(title,20)
        Copy(line,Modifier.weight(1f),size=14)
        Box(Modifier.align(Alignment.End)) {go()}
    } else Row(card.outline(LocalSkin.current.field,8,2).padding(10.dp,8.dp),Arrangement.spacedBy(12.dp),Alignment.CenterVertically) {
        SceneArt(scene,Modifier.size(50.dp).outline(Mint,6,2))
        Column(Modifier.weight(1f)){Heading(title,20);Copy(line,color=Muted,size=14)}
        go()
    }
}
@Composable fun Make(g:Game){
    val tx=LocalPhrases.current
    var title by g::draftName
    val scene=g.draftScene
    var mode by g::draftMode
    var pin by g::draftPin
    var point by remember {mutableStateOf(g.card.child("city"))}
    Banner(scene,g.sceneName(scene))
    Act(tx(LobbyWords.CHANGE_SCENE),id="change-scene"){g.chooseScene {g.draftScene=it}}
    CardBox {
        Field(tx("Pitch name (optional)"),title){title=it.take(40)}
        if(g.signed) Choice(tx("Who can join?"),mode,listOf("open","invite","nearby","quick")){mode=it}
        if(mode=="nearby") {
            Copy(tx("This pitch appears on the map. Pick a city or use your approximate location."))
            if(point.has("lat")) Copy(point.str("name",tx("Location selected")))
            Nearby(g){point=it}
        }
        if(mode=="quick") Copy(tx("{0} · {1}. Send friends the link to play.",tx(LobbyWords.QUICK),tx(LobbyWords.QUICK_LINE)))
        else Field(tx("Four-digit PIN (optional)"),pin,type=KeyboardType.NumberPassword){pin=it.filter(Char::isDigit).take(4)}
        Act(tx("Make pitch"),id="make-pitch",color=Gold,enabled=!g.busy && (mode!="nearby" || point.has("lat")) && (mode=="quick" || pin.isEmpty() || pin.length==4)){
            val quick=mode=="quick"
            val accessPin=pin
            val data=obj("name" to if(title.isBlank())JSONObject.NULL else title.trim(),"scene" to scene,
                "mode" to mode.takeUnless{quick},"quick" to true.takeIf{quick},"pin" to pin.takeIf{!quick && it.isNotEmpty()},
                "point" to obj("lat" to point.num("lat"),"lon" to point.num("lon")).takeIf{mode=="nearby"})
            g.beforeHosting {
                g.runTask {
                    val p=g.api.send("pitches","POST",data).getJSONObject("pitch")
                    g.detail=p;g.join(p.getString("code"),pin=accessPin,make=true)
                }
            }
        }
    }
}
@Composable fun PitchPage(g:Game,p:JSONObject){
    val tx=LocalPhrases.current
    val ctx=LocalContext.current
    val code=p.str("code")
    if(!p.isNull("variant")) {
        CardBox {
            BaseballInvitation(g,p) {
                if(g.api.signedIn) {
                    // signed in, and the account is still to be read
                    Copy(tx("Connecting…"))
                    Act(tx("Try again"),id="invite-again"){g.findAccount()}
                } else {
                    Copy(tx("Sign in to play with a friend."))
                    if(g.accounts)Act(tx("Sign in"),id="invite-sign-in",color=Gold){g.push(Page.ACCOUNT)}
                }
            }
        }
        return
    }
    val owner=p.optBoolean("mine")
    val scene=p.str("scene","day")
    var pin by remember(code){mutableStateOf(p.str("pinCode"))}
    var follow by remember(code){mutableStateOf(p.optBoolean("followed"))}
    LaunchedEffect(code,g.signed){
        if(g.signed && code.isNotBlank())g.runTask(false){
            follow=g.api.send("account/watch").items("watching").any{it.str("code")==code && !it.optBoolean("auto")}
        }
    }
    var remove by remember {mutableStateOf(false)}
    var players by remember {mutableStateOf(obj())}
    Banner(scene,p.label(tx))
    CardBox {
        Copy("${g.sceneName(scene)} · ${tx(p.str("mode").title())} · ${tx.games(p.optInt("games"))}  ${p.str("tag")}")
        if(code.isBlank()) { Copy(tx("An invitation is needed to join this pitch."));return@CardBox }
        if(p.optBoolean("pin")) Field(tx("Pitch PIN"),pin,type=KeyboardType.NumberPassword){pin=it.take(4)}
        if(p.isNull("faded") || p.opt("faded")==false || p.optBoolean("house")) Line {
            Act(tx("Join"),id="join",Modifier.weight(1f),Gold){g.join(code,pin=pin)}
            Act(tx("Watch"),id="watch",Modifier.weight(1f)){g.join(code,true,pin)}
        }
        Act(tx("Invite"),id="invite"){ctx.share("https://play.throwingwood.com/p/$code")}
        if(PitchSocial.cardFollowShown(g.signed,p)) {
            // a PIN that has not let this player in: the api refuses the follow, so the card says why
            if(!follow && (p.optBoolean("playersHidden") || players.optBoolean("hidden"))) Copy(tx(PitchSocial.FOLLOW_PIN))
            else Act(if(follow)tx("Unfollow") else tx("Follow")){g.runTask{
                try {g.api.send("account/watch/$code",if(follow)"DELETE" else "PUT");follow=!follow}
                catch(e:Refusal) {if(e.status==401)throw e;g.toast=PitchSocial.followRefused(e.payload.str("error"))}
            }}
        }
        Act(tx("Who played here"),id="who-played-here"){g.runTask {players=g.api.send("pitch/$code/players?sort=games")}}
        if(players.optBoolean("hidden")) Copy(tx(PitchSocial.PLAYED_HIDDEN))
        else if(players.has("total")) Copy(tx(if(players.optInt("total")==1)"1 player" else "{0} players",players.optInt("total")))
        players.items("players").forEach {u->Act(u.label(tx)+" · "+u.optInt("games"),enabled=u.str("tag").isNotBlank()){g.byTag(u.str("tag"))}}
        if(p.optInt("games")>0) Act(tx("Watch last game"),id="watch-last-game"){g.fetchReplay(code)}
        if(owner) {
            if(!p.isNull("faded"))Act(tx("Open again"),id="open-again"){g.runTask{g.detail=g.api.send("pitch/$code/open-again","POST").child("pitch")}}
            Act(tx(LobbyWords.CHANGE_SCENE),id="change-scene"){g.chooseScene {id->g.runTask{g.detail=g.api.send("pitch/$code/scene","PUT",obj("scene" to id)).child("pitch")}}}
            Act(tx("Pull up stakes"),id="pull-up-stakes",color=Red){remove=true}
        }
    }
    if(remove)Confirm(tx("Pull up stakes?"),tx("This removes the pitch from the directory."),tx("Remove"),{remove=false}){
        g.runTask {g.api.send("pitch/$code","DELETE");g.tab(Page.PITCHES)}
    }
}
@Composable fun Lobby(g:Game) {
    val tx=LocalPhrases.current
    val r=g.pitch ?: return
    g.revision
    val ctx=LocalContext.current
    if(r.modePitch) {
        CardBox { BaseballLobby(g,r) {ctx.share(it)} }
        return
    }
    val doc=r.doc
    val info=g.detail
    val teams=doc.child("teams")
    val seats=doc.child("computers")
    val houseLevel=doc.child("house").str("level",info.str("level").takeIf {info.optBoolean("house")}.orEmpty())
    val opts=doc.child("settings")
    val people=r.members.objects()
    val scene=r.sceneOf(g.lobbyFallback)
    PopTitle(info.label(tx),39,Modifier.fillMaxWidth().padding(horizontal=4.dp))
    val facts=listOfNotNull(g.sceneName(scene),tx(info.str("mode").title()).ifBlank {null},
        "PIN".takeIf{info.optBoolean("pin")},info.str("tag").ifBlank {null})
    Strong(facts.joinToString(" · "),Modifier.outline(Paper,20).padding(13.dp,7.dp))
    // the pitch's record, for FOLLOW, when the lobby was reached without its card
    LaunchedEffect(r.code,g.signed) {
        if(g.signed && info.str("code")!=r.code) g.runTask(false) {
            val record=g.api.send("pitch/${r.code}").getJSONObject("pitch")
            if(g.pitch===r) g.detail=record
        }
    }
    if(r.elsewhere) {
        // one device in use (API.md "The device in use"): this one may take it back
        CardBox {
            Title(tx(ACTIVE_TITLE))
            Copy(tx(if(r.status==ACTIVE_FAILED) ACTIVE_FAILED else ACTIVE_LINE))
            Act(tx(ACTIVE_USE_HERE),id="use-here",color=Gold,enabled=!g.busy) { g.runTask { r.useHere() } }
            Act(tx(ACTIVE_HOME),id="home") { g.home() }
        }
        return
    }
    if(PitchSocial.followShown(g.signed,info,r.code)) FollowButton(g,r.code)
    if(r.status.isNotBlank()) Copy(tx(r.status))
    if(r.status==ModePitch.PIN) return CardBox { PinAgain(g,r) }
    if(!r.connected) { Act(tx("Reconnect"),id="reconnect"){r.connect()};return }

    AgainWaits(r)
    val play=r.canWrite && !r.settingOut
    CardBox {
        Line {
            Copy(tx("{0} · {1} here",g.sceneName(scene),r.here),Modifier.weight(1f))
            Act(tx("Invite"),id="invite",Modifier){ctx.share("https://play.throwingwood.com/p/${r.code}")}
        }
        if(!r.observer) LobbyWords.tapSeat(r.you,teams.strings("A")+teams.strings("B"))?.let { Copy(tx(it)) }
        for(side in listOf("A","B")){
            HorizontalDivider(thickness=2.dp,color=Ink.copy(.2f))
            val mine=if(r.you in teams.strings("B"))"B" else "A"
            Heading(tx(if(side==mine)LobbyWords.US else LobbyWords.THEM),24)
            teams.strings(side).forEach {id->
                val bot=seats.child(id)
                val member=people.find{it.str("id")==id}
                val who=member?.child("me")
                val level=bot.str("level","club")
                val name=who?.str("name") ?: tx.botName(bot.str("name"),level)
                Line {
                    Art(if(bot.length()>0)"Art/bots/bot-$level-256.png" else memberFace(member),Modifier.size(40.dp))
                    Column(Modifier.weight(1f)) {
                        Strong(name+if(id==r.you)" · "+tx("you") else if(id==r.host)" · "+tx("host") else "")
                        // each person's throw on a line of its own, live with each `member`
                        if(who!=null) Copy(tx(PitchSocial.throwLine(who.str("throw"))),color=Muted,size=13)
                    }
                    if(bot.length()>0 && r.mine) {
                        if(houseLevel.isEmpty()) Act(tx(level),"computer-level",Modifier,enabled=play){r.edit("setComputerLevel",obj("id" to id,"level" to ranks[(ranks.indexOf(level)+1)%3]))}
                        Act("−","remove-computer",Modifier,enabled=play){r.edit("removeComputer",obj("id" to id))}
                    }
                }
            }
            if(!r.observer) Line {
                if(r.you !in teams.strings(side))Act(tx(LobbyWords.SIT),id="tap-to-sit",Modifier.weight(1f),Mint,play){r.edit("joinTeam",obj("id" to r.you,"side" to side))}
                if(r.mine && g.enabled("bots"))Act(tx("+ Bot"),id="bot",Modifier.weight(1f),Paper,play){
                    r.edit("addComputer",obj("side" to side,"level" to houseLevel.ifEmpty{"club"},"seed" to Random.nextInt(Int.MAX_VALUE)))
                }
            }
        }
    }
    if(!r.observer) CardBox { ThrowRow(g.backyard.level,g.throwLocked){g.chooseThrow(it)} }
    // a newer setting this game cannot play, and why (docs/ENGINES.md)
    NewerOff(r)
    NewerSettings(r)
    if(r.settingOut) Strong(tx("Setting out the pitch..."),Modifier.outline(Paper,20).padding(12.dp))
    else if(r.mine) {
        Act(tx("Play"),id="play",color=Gold,enabled=play){g.runTask{r.start(stamp())}}
        val options=r.call("optionsOf",obj("doc" to doc)) as JSONObject
        CardBox {
            val choices=mapOf("opening" to listOf("2-4-6","six"),"raising" to listOf("hand","auto"),
                "wind" to listOf("off","light","strong"),"togo" to listOf("on","off"),"stacking" to listOf("off","on"))
            // in the web's lobby order; Kubb Stacking (engine 3.3.0) only while the next game's
            // engine has it (otherwise NewerSettings says it is not on this pitch)
            for(key in LobbyWords.ORDER.filter { it in choices && (it!="stacking" || r.unavailable(it,r.sceneOf())==null) }){
                val values=choices.getValue(key)
                // no Games row: every start is one game, as on the web and the iPhone
                // (their HIDDEN_ROWS, since 2.1.2)
                Label(tx(LobbyWords.ROWS[key] ?: key))
                Segments(values,options.str(key),Modifier.fillMaxWidth()){v->
                    r.edit("setOptions",obj("options" to JSONObject(options.toString()).put(key,v)))
                }
                LobbyWords.NOTES[key]?.get(options.str(key))?.let { Copy(tx(it),color=Muted,size=13) }
            }
        }
    } else Strong(tx(LobbyWords.HOST_STARTS),Modifier.outline(Paper,20).padding(12.dp))
    TransferPicker(g,r)
    Act(tx(if(r.observer)"Leave pitch" else "Home"),id="leave-pitch"){g.home()}
}
@Composable fun Lookup(g:Game) {
    val tx=LocalPhrases.current
    val result=g.lookup
    val kind=result.str("kind")
    val p=result.child(kind)
    val ctx=LocalContext.current
    if(kind=="pitch") PitchPage(g,p)
    else CardBox {
        Title(p.str("name",result.str("tag")))
        if(kind=="player") {
            Art("Art/avatars/"+p.str("king","day-king")+"-256.png",Modifier.size(96.dp))
            PitchSocial.place(p.child("city").str("name"),p.str("country")).ifEmpty { null }?.let { Copy(tx(it)) }
            if(p.has("withYou"))Copy(tx(if(p.optInt("withYou")==1)"1 game with you" else "{0} games with you",p.optInt("withYou")))
            p.items("pitchList").forEach {q->Act(q.label(tx)){g.pitchCard(q.str("code"))}}
            FlowRow {com.throwingwood.pitch.ApiReaders.earnedBadges(p).forEach {(id,rank)->
                val single=g.definitions.items("badges").find {it.str("id")==id}?.child("levels")?.has("one") ?: carriesBadge(id,"one")
                BadgeImage(g,id,com.throwingwood.pitch.Catalogs.level(rank,single))
            }}
        } else {
            Copy(p.child("pitch").label(tx))
            p.items("players").forEach {u->Act(u.str("side")+" · "+u.label(tx),enabled=u.str("tag").isNotBlank()){g.byTag(u.str("tag"))}}
            if(result.isNull("replay")) Copy(tx("Replay unavailable")) else Act(tx("Watch replay"),id="watch-replay",color=Gold){g.runTask{g.watch(result.child("replay"))}}
        }
        Act(tx("Share"),id="share"){ctx.share(g.tagLink(result.str("tag")))}
    }
}
fun Game.watch(r:JSONObject) {
    if(!r.has("start") && !r.has("setup")){error="Replay unavailable.";return}
    replay(r.put("names","check"))
}
fun Game.fetchReplay(code:String,n:Int?=null)=runTask {
    val data=api.replay(code,n,"any")
    watch(data.child("replay"))
}

/**
 * Who is watching, over a match (web 3.2.22, PROTOCOL.md section 12 item 20a): the
 * connected observers' faces under the header, at most four then how many more, each
 * opening that member's player card (a guest, who has none, says who it is).
 */
@Composable fun WatchersRow(g:Game,r:Pitch,mod:Modifier) {
    val tx=LocalPhrases.current
    val list=PitchSocial.watchers(r.members,r.you)
    if(list.isEmpty()) return
    fun open(w:JSONObject) {
        val tag=w.child("card").str("tag")
        if(tag.isNotBlank()) g.byTag(tag) else g.toast=tx("{0}, watching",w.str("name"))
    }
    Row(mod.boxed(Paper).padding(8.dp,4.dp),Arrangement.spacedBy(4.dp),Alignment.CenterVertically) {
        Copy(tx(PitchSocial.WATCHING),size=13)
        for(w in list.take(PitchSocial.FACES)) {
            val king=w.child("card").str("king")
            val face=if(king.isEmpty()) "day-king" else if('-' in king) king else "$king-king"
            Art("Art/avatars/$face-256.png",Modifier.size(30.dp).alpha(if(king.isEmpty()) .5f else 1f)
                .border(2.dp,if(w.optBoolean("you")) Gold else Ink,CircleShape).woodClick { open(w) },tx("{0}, watching",w.str("name")))
        }
        val rest=list.drop(PitchSocial.FACES)
        if(rest.isNotEmpty()) Box(Modifier.size(30.dp).border(2.dp,Ink,CircleShape).woodClick { open(rest.first()) },Alignment.Center) {
            Copy("+${rest.size}",size=13)
        }
    }
}
