package com.throwingwood.app

import com.throwingwood.renderer.apart
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import com.throwingwood.engine.*
import com.throwingwood.pitch.*
import com.throwingwood.renderer.stamp
import kotlinx.coroutines.delay
import org.json.JSONObject

/** How long a full lobby is about to start before its host is given START (the web's LATE_START_MS). */
private const val LATE_START_MS=5_000L

/**
 * A mode's pitch between games (the web's src/modes/lobby.js): one card with who is on it and the link to
 * send. One a side, so there is no team to pick: the first two to come play each other, and the game begins
 * when both are here. [share] hands the link on, and says whether it was only copied.
 */
@Composable internal fun ModeLobby(g:Game,r:Pitch,share:(String)->Boolean) {
    // Pitch mutates in place: its revision is read here, where it is drawn.
    g.revision
    if(r.asksPin!=null && !r.connected)return Door(LocalPhrases.current("A pitch with a PIN")) {PinGate(g,r)}
    val tx=LocalPhrases.current
    val m=messages()
    val mode=r.mode
    val home=HomeMode.of(mode)
    val open=g.modeAccess(mode)
    // Kubb 99's eight places (the web's hall-lobby.js), in the order they take their lanes
    val hall=mode==KubbMode.MANY
    val known=r.members.objects().map {it.str("id")}
    val ids=if(hall)ModePitch.racers(r.doc).filter {it in known} else listOf("A","B").map {ModePitch.seats(r.doc,it)}
    val full=if(hall)ids.size>=KubbMode.LANES else ids.all {it.isNotBlank()}
    val mine=!r.observer && r.you in ids
    val host0=r.mine && open && mine && !r.settingOut
    val host=r.mine && r.canWrite && open
    // until the pitch answers nobody is told to send its link: a running game may be on it
    // (nor is a friend told that they watch while the place that is free is being given to them)
    val opening=!r.observer && !mine && !r.stopped && (!r.connected || open && r.n==0 && !full)
    // a race starts with both there: who is missing, and the link to send them again
    val away=r.waitingFor
    var late by remember(r,full,away) {mutableStateOf(false)}
    LaunchedEffect(r,full,away) {if(full && !hall && away==null) {delay(LATE_START_MS);late=true}}
    var copied by remember(r) {mutableStateOf(false)}
    val shut=!open && r.connected && r.n==0
    // whoever made it, or has a place on it, is no visitor
    LaunchedEffect(r.connected,r.mine,mine,g.arriving) {if(g.arriving!=null && r.connected && (r.mine || mine)) g.enter()}
    val hello=g.arriving?.takeIf {it.code==r.code && !r.elsewhere && !r.stopped && !r.observer && !shut}
    if(hello!=null)return Door(tx("Jump in as a guest?")) {
        val record=g.detail.takeIf {it.str("code")==r.code} ?: JSONObject()
        Welcome(g,r,hello,DoorPitchView(tx.title(mode,false),"",mode.scene,record.optBoolean("pin") || r.pin.isNotEmpty(),
            ids.filter {it.isNotBlank() && it!=r.you}.map(r::nameOf),r.nameOf(r.host).takeIf {it.isNotBlank() && !r.mine},home))
    }
    // a guest's pitch, and a Quick Pitch, is in nobody's Games
    val listed=g.signed && !(g.detail.str("code")==r.code && g.detail.optBoolean("quick"))
    Door(g.title(mode)) {
        Column(Modifier.padding(top=6.dp),Arrangement.spacedBy(6.dp)) {
            val beta=g.beta(home)
            Text((home.title+(if(hall)" · "+tx.title(mode) else "")+if(beta)" · "+tx("Preview") else "").uppercase(),fontFamily=Body,fontWeight=FontWeight.ExtraBold,fontSize=14.sp,lineHeight=18.sp,
                letterSpacing=1.12.sp,color=Muted)
            if(beta)Copy(tx("Moves and balance may change."),size=15)
            Heading(when {
                r.elsewhere->tx(ACTIVE_TITLE)
                shut->tx(ModePitch.PAUSED)
                r.settingOut->tx("Setting out the pitch...")
                away!=null->tx("Waiting for {0}",away)
                hall && mine->if(r.mine)tx("Start when everyone is here") else tx("Waiting for {0} to start",r.nameOf(r.host))
                hall && full && !opening && r.connected->tx("All the places are taken")
                full && !hall->tx("Here we go")
                opening->tx("Opening pitch…")
                !hall && (mine || !r.connected && !r.observer)->tx("Send the link to a friend")
                else->tx("You are watching")
            },31,Modifier.semantics {heading()})
            val line=when {
                r.elsewhere->ACTIVE_LINE
                shut || r.settingOut->""
                r.status==ModePitch.NO_CARD->"Check your connection, then try again."
                r.status=="Reconnecting…"->"Connecting again…"
                opening->""
                away!=null->"The race starts when you are both here."
                hall && mine->"Computers take the empty places."
                hall && full && r.connected->"You watch this one."
                hall->"The game shows here when it starts."
                full->"The game is about to start."
                mine || !r.connected && !r.observer->if(listed)"The game starts when they open it. Leave any time: it waits in Games."
                    else "The game starts when they open it. The link ends a day after everyone leaves."
                else->"The game shows here when it starts."
            }
            // (the names of the computers say it on a phone held sideways)
            if(line.isNotEmpty() && !(hall && mine && lowWindow()))Copy(tx(line))
        }
        if(!r.elsewhere) {
            if(!opening && hall)HallPlaces(g,r,ids)
            else if(!opening)Column(Modifier.padding(vertical=2.dp),Arrangement.spacedBy(8.dp)) {for(id in ids)Place(g,r,id)}
            if(hall && r.doc.length()>0) {
                val level=r.doc.child("variantOptions").str("level").takeIf {it in KubbMode.LEVELS} ?: KubbMode.LEVELS.first()
                if(host0)Row(Modifier.fillMaxWidth(),Arrangement.spacedBy(10.dp),Alignment.CenterVertically) {
                    Strong(tx("Computers"),size=15)
                    Segments(KubbMode.LEVELS,level,Modifier.weight(1f)) {
                        if(r.n==0 && r.mine && r.canWrite) {
                            g.localGames?.pickComputers(it)
                            r.edit("setOptions",ModePitch.computers(it))
                        }
                    }
                } else Strong(tx(level.replaceFirstChar(Char::uppercase)+" computers"))
            }
            if(mode==KubbMode.BASEBALL && r.doc.length()>0) {
                val count=r.doc.child("variantOptions").optInt("innings",6)
                if(host && !full)Row(Modifier.fillMaxWidth(),Arrangement.spacedBy(10.dp),Alignment.CenterVertically) {
                    Strong(tx("Innings"),size=15)
                    Segments((6..9).map {it.toString()},count.toString(),Modifier.weight(1f)) {
                        if(r.n==0 && r.mine && r.canWrite) {
                            // the next pitch this account makes begins with it
                            g.localGames?.innings=it.toInt()
                            r.edit("setOptions",ModePitch.options(it.toInt()))
                        }
                    }
                } else Strong(tx("Innings")+" · "+tx.count(count))
            }
        }
        val note=when {
            copied->m("sharePitch.copied")
            g.moving===r->tx("Taking everyone there…")
            r.status.isBlank() || r.status in listOf("Connecting…","Reconnecting…",ACTIVE_TITLE)->""
            else->tx(r.status)
        }
        if(note.isNotEmpty())Strong(note,Modifier.semantics {liveRegion=LiveRegionMode.Polite},size=15)
        val links:@Composable ()->Unit={
            if((hall || !full) && g.moving!==r && g.transferChoices(r).isNotEmpty())Quiet(tx("Play something else"),"take-everyone",enabled=!g.busy) {g.elseCard(r)}
            // a player keeps their seat: only a watcher leaves
            Quiet(tx("HOME"),"mode-home") {g.home()}
        }
        FlowRow(horizontalArrangement=Arrangement.spacedBy(10.dp),verticalArrangement=Arrangement.spacedBy(10.dp),itemVerticalAlignment=Alignment.CenterVertically) {
            when {
                r.elsewhere->LobbyButton(tx(ACTIVE_USE_HERE),"use-here",enabled=!g.busy) {g.runTask {r.useHere()}}
                r.stopped->LobbyButton(tx("Reconnect"),"reconnect") {r.connect()}
                shut || !mine || hall && r.settingOut->{}
                hall->{
                    if(!full)LobbyButton(m("sharePitch.modeShare"),"mode-share",go=!host0,enabled=r.live) {copied=share(g.baseballInvite(r.code))}
                    if(host0)LobbyButton(tx("START THE GAME"),"mode-start",enabled=!g.busy) {g.runTask(false) {r.startMany {stamp()}}}
                }
                !full || away!=null->LobbyButton(m("sharePitch.modeShare"),"mode-share",enabled=r.live) {copied=share(g.baseballInvite(r.code))}
                (late || r.startRefused) && host->LobbyButton(tx("START THE GAME"),"mode-start") {g.runTask {r.start(stamp())}}
            }
            if(!r.elsewhere)LobbyButton(tx("GAMES"),"mode-games",go=false) {g.modeGames(home)}
            if(hall)links()
        }
        if(!hall)FlowRow(horizontalArrangement=Arrangement.spacedBy(24.dp)) {links()}
    }
}
/** The eight places of Kubb 99: the people in the order they take their lanes, then the computers in the rest, as
 *  the engine names them at START. Two columns where the window has room. */
@Composable private fun HallPlaces(g:Game,r:Pitch,ids:List<String>) {
    val tx=LocalPhrases.current
    val bots=remember(r.doc.toString(),r.members.toString()) {r.computers()}
    val names=apart(ids.map(r::nameOf))
    val people=ids.mapIndexed<String,@Composable ()->Unit> {i,id->@Composable {
        val gone=r.members.objects().find {it.str("id")==id}?.optBoolean("connected")==false
        val name=names[i].ifBlank {tx("A friend")}
        HallPlace(g.memberWho(r,id),if(id==r.you)tx("{0} (you)",name) else if(gone)tx("{0} (away)",name) else name,gone)
    }}
    val places=people+bots.take(KubbMode.LANES-ids.size).map<JSONObject,@Composable ()->Unit> {b->@Composable {HallPlace(Who.bot(b.str("level","beginner")),tx.botName(b.str("name"),b.str("level","beginner")),true,true)}}
    // closer on a phone held sideways, so that START is on the screen with them
    val gap=if(lowWindow())0.dp else 2.dp
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if(maxWidth<380.dp)Column(verticalArrangement=Arrangement.spacedBy(2.dp)) {for(p in places)p()}
        else Row(horizontalArrangement=Arrangement.spacedBy(16.dp)) {
            for(side in places.chunked(4))Column(Modifier.weight(1f),Arrangement.spacedBy(gap)) {for(p in side)p()}
        }
    }
}
@Composable private fun lowWindow()=with(LocalDensity.current) {LocalWindowInfo.current.containerSize.height.toDp()}<=500.dp
@Composable private fun HallPlace(who:Who,name:String,dim:Boolean,bot:Boolean=false) {
    val low=lowWindow()
    Row(Modifier.heightIn(min=if(low)24.dp else 30.dp).semantics(mergeDescendants=true) {},Arrangement.spacedBy(8.dp),Alignment.CenterVertically) {
        WhoFace(who,if(low)22.dp else 28.dp)
        Text(name,fontFamily=Body,fontWeight=if(bot)FontWeight.Medium else FontWeight.Bold,fontSize=if(low)14.5.sp else 16.sp,lineHeight=20.sp,color=if(dim)Muted else Ink,maxLines=1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
}
/** Who has a side, or the ring where their face comes. */
@Composable private fun Place(g:Game,r:Pitch,id:String) {
    val tx=LocalPhrases.current
    val who=r.members.objects().find {it.str("id")==id}
    Row(Modifier.heightIn(min=36.dp).semantics(mergeDescendants=true) {},Arrangement.spacedBy(10.dp),Alignment.CenterVertically) {
        if(id.isBlank()) {
            val ring=Muted
            Canvas(Modifier.size(36.dp)) {
                val w=2.dp.toPx()
                drawCircle(ring,size.minDimension/2-w/2,style=Stroke(w,pathEffect=PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(),4.dp.toPx()))))
            }
            Copy(tx("An open place"),color=Muted)
        } else {
            WhoFace(g.memberWho(r,id),36.dp,Ink)
            val name=(who?.child("card")?.str("name").orEmpty()).ifEmpty {who?.child("me")?.str("name").orEmpty()}.ifEmpty {tx("A friend")}
            Strong(if(id==r.you)tx("{0} (you)",name) else name)
        }
    }
}
/** As wide as its words: marigold ([go]) or plain. */
@Composable internal fun LobbyButton(words:String,id:String,go:Boolean=true,enabled:Boolean=true,onTap:()->Unit)=
    Box(Modifier.graphicsLayer {alpha=if(enabled)1f else .55f}.heightIn(min=48.dp).press(enabled,id,onTap).plateShadow(6,4).outline(if(go)Gold else Paper,6).padding(16.dp,8.dp),Alignment.Center) {
        Text(words.uppercase(),fontFamily=Head,fontSize=20.sp,lineHeight=22.sp,color=if(go)LocalSkin.current.onGold else Ink)
    }
