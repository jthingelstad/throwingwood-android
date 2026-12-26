package com.throwingwood.app

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.*
import com.throwingwood.engine.*
import com.throwingwood.pitch.*
import com.throwingwood.renderer.stamp
import kotlinx.coroutines.CancellationException
import org.json.JSONObject
import kotlin.random.Random

// A Kubb pitch's lobby, as the web's (src/ui/lobby.jsx): the way back and the pitch menu at the top, the
// pitch's name and one line of facts, the seats under Us and Them, then one note and PLAY, or READY for
// everyone but the host. A tap on anything opens its card.

/** What the platform does for the lobby: hands the link on, opens a player where there is a page for one, and FOLLOW. */
internal class LobbyDoor(val share:()->Unit,val profile:((String)->Unit)?=null,val follow:@Composable ()->Unit={})

/** Somebody on the pitch, or a bot ([level] is set). */
internal class Sitter(val id:String,val side:String?,val name:String,val level:String?=null,val face:String="",val guest:Boolean=false,
                     val you:Boolean=false,val host:Boolean=false,val ready:Boolean=false,val away:Boolean=false,
                     val thrown:String="",val tag:String="",val about:String="")

/** The lobby as it stands: asked again with every change to the pitch. */
internal class LobbyView(val g:Game,val r:Pitch,val tx:Phrases) {
    val doc=r.doc
    val record=g.detail.takeIf {it.str("code")==r.code} ?: JSONObject()
    val host=r.mine && !r.observer
    /** The host may change things now. */
    val open=r.canWrite && !r.settingOut && r.n==0
    private val people=r.members.objects()
    private val bots=doc.child("computers")
    val options=r.call("optionsOf",obj("doc" to doc)) as? JSONObject ?: JSONObject()
    val kid=options.str("computer")=="kid"
    val ids=listOf("A","B").associateWith {side->
        doc.child("teams").strings(side).filter {id->bots.has(id) || people.any {it.str("id")==id}}
    }
    val mySide=ids.entries.find {r.you in it.value}?.key
    val order=if(mySide=="B")listOf("B","A") else listOf("A","B")
    val sides=LobbySeats.sidesOf(doc)
    val plan=LobbySeats.plan(ids,sides,mySide==null && !r.observer)
    /** Us and Them while you sit, else the teams' names. */
    fun word(side:String)=if(mySide==null)teamName(side) else tx(if(side==mySide)LobbyWords.US else LobbyWords.THEM)
    fun teamName(side:String)=r.teamName(side) ?: tx("Team {0}",side)
    /** Everyone by the name on their card, else the one they came with, else "Player 2"; two of one name are told apart: "II". */
    private val names=buildMap {
        val seen=mutableMapOf<String,Int>()
        people.forEachIndexed {i,m->
            val id=m.str("id")
            val place=ids.values.map {it.indexOf(id)}.find {it>=0} ?: i
            val name=m.child("card").str("name").ifEmpty {m.child("me").str("name")}.ifEmpty {tx("Player {0}",place+1)}
            val k=seen.merge(name,1,Int::plus)!!
            put(id,name+when(k) {1->"";in 2..6->" "+listOf("II","III","IV","V","VI")[k-2];else->" $k"})
        }
    }
    private fun person(m:JSONObject,side:String?):Sitter {
        val id=m.str("id")
        val me=m.child("me")
        val card=m.optJSONObject("card")?.takeIf {it.str("tag").isNotEmpty() || it.str("king").isNotEmpty()}
        val king=card?.str("king").orEmpty().ifEmpty {"day"}.let {if('-' in it)it else "$it-king"}
        return Sitter(id,side,names.getValue(id),face=memberFace(m),guest=card==null,you=id==r.you,host=id==r.host,
            ready=id!=r.host && if(id==r.you)r.ready else me.optBoolean("ready"),away=!m.optBoolean("connected"),
            thrown=me.str("throw").ifEmpty {"standard"},tag=card?.str("tag").orEmpty(),
            about=if(card==null)"" else listOf(g.faceName(king,tx),PitchSocial.place(card.child("city").str("name"),card.str("country")))
                .filter {it.isNotEmpty()}.joinToString(" · "))
    }
    fun sitter(id:String,side:String):Sitter {
        if(!bots.has(id))return person(people.first {it.str("id")==id},side)
        val level=bots.child(id).str("level","club")
        return Sitter(id,side,tx.botName(bots.child(id).str("name"),level),level=if(kid)"kid" else level)
    }
    /** Everyone here with no seat, you first. */
    val watchers=people.filter {m->ids.values.none {m.str("id") in it} && !PitchSocial.isScreen(m)}.map {person(it,null)}.sortedBy {!it.you}
    fun find(id:String)=ids.entries.find {id in it.value}?.let {sitter(id,it.key)} ?: watchers.find {it.id==id}
    val players=ids.values.flatten().count {!bots.has(it)}
    val hostName=names[r.host].orEmpty()
    val quick=record.optBoolean("quick")
    val house=doc.child("house").str("level",record.str("level").takeIf {record.optBoolean("house")}.orEmpty())
    val name=record.str("name").ifEmpty {doc.child("settings").str("name")}
    /** The tag, where a friend could use it. */
    val tag=record.str("tag").takeIf {!quick && house.isEmpty()}.orEmpty()
    val title=if(quick)tx(LobbyWords.QUICK) else name.ifEmpty {tag.ifEmpty {r.code.uppercase()}}
    val scene=r.sceneOf(record.str("scene","day"))
    val emptyBot get()=tx.bot(options.str("computer","club").takeIf {it in ranks} ?: "club")
    fun versus(n:Int)=tx("{0} v {1}",n,n)
    /** A side with more on it than the host's Sides is counted as it sits, your own first: "2 v 1". */
    private val seated=order.map {ids.getValue(it).size}
    /** "1 v 1 · 2-4-6 · wind off · throw for first" */
    val gameLine=listOfNotNull(if(seated.max()>sides)tx("{0} v {1}",maxOf(1,seated[0]),maxOf(1,seated[1])) else versus(sides),
        LobbyWords.VALUES.getValue("opening")[options.str("opening")]?.let {tx(it)},
        tx("raise auto").takeIf {options.str("raising")=="auto"},
        options.str("wind").takeIf {it.isNotEmpty()}?.let {tx("wind {0}",tx(it.title()).lowercase(tx.locale))},
        LobbyWords.LINE_ON.getValue("togo").takeIf {options.str("togo")=="on"}?.let {tx(it)},
        LobbyWords.LINE_ON.getValue("stacking").takeIf {options.str("stacking")=="on"}?.let {tx(it)}).joinToString(" · ")
    /** The one line over PLAY. */
    fun hint():String? {
        if(r.observer)return null
        if(!host)return if(mySide==null)tx(LobbyWords.TAP_SEAT) else if(hostName.isEmpty())tx(LobbyWords.HOST_STARTS) else tx("{0} starts the game",hostName)
        if(players==0)return tx(LobbyWords.TAP_SEAT)
        if(plan.open>0)return if(plan.open==1)tx("1 seat open: tap it to fill") else tx("{0} seats open: tap to fill",plan.open)
        plan.empty.firstOrNull()?.let {return tx("{0}: {1} plays",word(it),emptyBot)}
        val ready=ids.entries.flatMap {(side,who)->who.map {sitter(it,side)}}.count {it.ready}
        return if(ready==0)null else if(ready==1)tx("1 friend ready") else tx("{0} friends ready",ready)
    }
    val canPlay=open && players>0 && plan.open==0 && r.nextEngine!=null
}

private const val BACK="M15 18l-6-6 6-6"
private const val MENU="M4 6h16M4 12h16M4 18h16"
internal val LOCK=listOf("M5 11h14a2 2 0 0 1 2 2v7a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-7a2 2 0 0 1 2-2z","M7 11V7a5 5 0 0 1 10 0v4")
/** Them, in every scene. */
private val Purple=Color(0xff8e44ad)

@Composable internal fun KubbLobby(g:Game,r:Pitch,door:LobbyDoor) {
    val tx=LocalPhrases.current
    g.revision
    // the pitch's record, where the lobby was reached without its card: its name, tag, PIN and whose it is
    LaunchedEffect(r.code,g.signed) {
        g.runTask(false) {
            val record=try {g.pitchRecord(r.code)} catch(_:Refusal) {return@runTask}
            if(g.pitch===r)g.detail=record
        }
    }
    val v=LobbyView(g,r,tx)
    // a side of several plays under a team name: one is made for it until the host picks another
    LaunchedEffect(v.ids.mapValues {it.value.size},v.host,v.open) {
        if(v.host && v.open)v.ids.entries.find {it.value.size>1 && r.teamName(it.key)==null}?.let {r.setTeamName(it.key,g.newTeamName())}
    }
    // the host's own options go in on a new pitch, the throw for first on unless they last turned it off
    // (the engine's own default is off, the game's is on)
    val unset=v.host && v.open && v.record.length()>0 && v.doc.child("settings").str("togo").isEmpty()
    LaunchedEffect(unset) {
        if(unset) {
            val mine=obj("togo" to "on")
            for((key,values) in gameChoices)g.pitchOptions[key]?.takeIf {it in values}?.let {mine.put(key,it)}
            r.setOut(mine,v.record)
        }
    }
    val gate=r.asksPin!=null && !r.connected && !r.elsewhere
    if(r.observer && !gate && !r.elsewhere)return Door(tx(PitchSocial.WATCHING),640.dp) {WatchCard(v)}
    // whoever made it, or came first to an empty pitch, is its host: nobody to be welcomed by
    LaunchedEffect(r.connected,r.mine) {if(r.connected && r.mine)g.arriving=null}
    val hello=g.arriving?.takeIf {it.code==r.code && !gate && !r.elsewhere && !r.stopped && !r.observer}
    Box(Modifier.fillMaxSize()) {
        if(hello==null)Covered(gate) {BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
            val wide=wideWindow(DpSize(maxWidth,maxHeight))
            val low=maxHeight
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).heightIn(min=low).padding(12.dp,14.dp,17.dp,if(wide)32.dp else 20.dp),
                Arrangement.SpaceBetween,Alignment.CenterHorizontally) {
                Column(Modifier.fillMaxWidth(),Arrangement.spacedBy(12.dp),Alignment.CenterHorizontally) {
                    Row(Modifier.fillMaxWidth(),Arrangement.SpaceBetween) {
                        val size=if(wide)52.dp else 48.dp
                        RoundButton(BACK,tx(LobbyWords.BACK),"lobby-home",size=size) {g.home()}
                        RoundButton(MENU,tx(LobbyWords.MENU),"lobby-menu",size=size) {g.pitchMenu(r,door)}
                    }
                    Head(v,wide,door)
                    when {
                        r.elsewhere -> Elsewhere(g,r)
                        else -> SeatBox(v,wide,door)
                    }
                }
                if(!r.elsewhere)Foot(v,wide)
            }
        }}
        if(gate)Door(tx("A pitch with a PIN")) {PinGate(g,r)}
        else if(hello!=null)Door(tx("Jump in as a guest?")) {
            Welcome(g,r,hello,DoorPitchView(v.title,v.name.ifEmpty {if(v.quick)"" else v.title},v.scene,v.record.optBoolean("pin") || r.pin.isNotEmpty(),
                v.ids.flatMap {(side,who)->who.filter {it!=r.you}.map {v.sitter(it,side).name}},v.hostName.takeIf {it.isNotEmpty() && !r.mine}))
        }
    }
}
/** What a watcher sees between games, in place of the lobby (the web's ui/watching.js): who is on each team, who else is
 *  watching, and the ways on. */
@Composable private fun WatchCard(v:LobbyView) {
    val tx=v.tx
    val r=v.r
    val line=Modifier.fillMaxWidth().drawBehind {drawRect(Color(0xffd9cdb4),Offset(0f,size.height-2.dp.toPx()),Size(size.width,2.dp.toPx()))}.padding(top=6.dp,bottom=8.dp)
    @Composable fun Labelled(label:String,words:String)=Text(buildAnnotatedString {
        withStyle(SpanStyle(fontWeight=FontWeight.ExtraBold,fontSize=14.sp,letterSpacing=.84.sp)) {append(label.trim().uppercase()+" ")}
        append(words)
    },line,fontFamily=Body,fontSize=16.sp,lineHeight=22.sp,color=Ink)
    val waiting=if(!r.connected && r.status in connecting)" · "+tx(r.status) else ""
    Text((tx("PITCH {0}",r.code)+waiting).uppercase(),fontFamily=Body,fontWeight=FontWeight.ExtraBold,fontSize=14.sp,lineHeight=18.sp,letterSpacing=1.12.sp,color=Muted)
    Heading(tx(PitchSocial.WATCHING),32,Modifier.semantics {heading()})
    val seated=v.ids.values.flatten().any {id->r.members.objects().any {it.str("id")==id}}
    Copy(when {
        !seated -> tx("Nobody has picked a side yet.")
        v.hostName.isNotEmpty() -> tx("Waiting for {0} to start the match.",v.hostName)
        else -> tx("Waiting for the host to start the match.")
    },size=16)
    for(side in listOf("A","B"))Labelled(tx("Team {0}",side),
        v.ids.getValue(side).joinToString(", ") {v.sitter(it,side).name}.ifEmpty {tx("nobody yet")})
    FlowRow(line,Arrangement.spacedBy(5.dp),itemVerticalAlignment=Alignment.CenterVertically) {
        Text(tx("Watching ").trim(' ',':').uppercase(),fontFamily=Body,fontWeight=FontWeight.ExtraBold,fontSize=14.sp,lineHeight=22.sp,letterSpacing=.84.sp,color=Ink)
        v.watchers.forEachIndexed {i,w->
            Row(horizontalArrangement=Arrangement.spacedBy(4.dp),verticalAlignment=Alignment.CenterVertically) {
                WhoFace(v.g.memberWho(r,w.id),18.dp)
                Text((if(w.you)tx("{0} (you)",w.name) else w.name)+if(i<v.watchers.lastIndex)"," else "",fontFamily=Body,fontSize=16.sp,lineHeight=22.sp,color=if(w.away)Muted else Ink)
            }
        }
    }
    val said=r.status.takeIf {it.isNotBlank() && it !in connecting && it!=ModePitch.PIN}
        ?: "Setting out the pitch...".takeIf {r.settingOut}
    if(said!=null)Strong(tx(said))
    FlowRow(Modifier.padding(top=4.dp),Arrangement.spacedBy(10.dp),Arrangement.spacedBy(10.dp)) {
        if(r.stopped)Act(tx("Reconnect"),"reconnect",Modifier,Gold) {r.connect()}
        Act(tx("JOIN THIS PITCH"),"watch-join",Modifier) {v.g.joinToPlay(r)}
        Act(tx("HOME"),"home",Modifier) {v.g.home()}
    }
}
/** The lobby under a door: seen, not used. */
@Composable private fun Covered(over:Boolean,content:@Composable ()->Unit)=
    Box(if(over)Modifier.clearAndSetSemantics {} else Modifier) {CompositionLocalProvider(LocalInert provides (over || LocalInert.current),content=content)}
/** One device in use (API.md "The device in use"): this one may take it back. */
@Composable private fun Elsewhere(g:Game,r:Pitch) {
    val tx=LocalPhrases.current
    CardBox(Modifier.widthIn(max=460.dp).fillMaxWidth()) {
        CardTitle(tx(ACTIVE_TITLE))
        Copy(tx(if(r.status==ACTIVE_FAILED)ACTIVE_FAILED else ACTIVE_LINE))
        Act(tx(ACTIVE_USE_HERE),"use-here",color=Gold,enabled=!g.busy) {g.runTask {r.useHere()}}
        Act(tx(ACTIVE_HOME),"home") {g.home()}
    }
}
private val connecting=listOf("Connecting…","Reconnecting…")
@Composable private fun Head(v:LobbyView,wide:Boolean,door:LobbyDoor) {
    val tx=v.tx
    val r=v.r
    PopTitle(v.title,if(wide)48 else 40,Modifier.fillMaxWidth().offset(y=(-6).dp).semantics {heading()},TextAlign.Center)
    val facts=buildList {
        add(v.g.sceneName(v.scene))
        if(v.quick)add(tx(LobbyWords.QUICK_LINE))
        else if(v.house.isNotEmpty()) {add(tx(LobbyWords.HOUSE));add(tx(v.house.title()))}
        else LobbyWords.MODES[v.record.str("mode")]?.let {add(tx(it))}
    }
    Row(Modifier.offset(y=(-8).dp).background(Ink,RoundedCornerShape(14.dp)).padding(12.dp,4.dp),verticalAlignment=Alignment.CenterVertically) {
        val color=Paper
        @Composable fun word(t:String)=Strong(t,size=14,color=color)
        word(facts.joinToString(" · "))
        if(v.record.optBoolean("pin") && !v.quick && v.house.isEmpty()) {
            word(" · ")
            Box {Drawing(LOCK.take(1),13.dp,color,2.5f,filled=true);Drawing(LOCK.drop(1),13.dp,color,2.5f)}
            word(" "+tx(LobbyWords.PIN))
        }
        if(v.name.isNotEmpty() && v.tag.isNotEmpty())word(" · "+v.tag)
        if(!r.connected && r.status in connecting)word(" · "+tx(r.status))
    }
    if(PitchSocial.followShown(v.g.signed,v.record,r.code))door.follow()
    if(v.quick && !v.g.signed)Pill(tx(LobbyWords.QUICK_NOTE),false)
}
/** A line in a rounded paper box. */
@Composable private fun Pill(words:String,strong:Boolean=true)=
    Text(words,Modifier.outline(Paper,16,2).padding(14.dp,6.dp).semantics {liveRegion=LiveRegionMode.Polite},fontFamily=Body,textAlign=TextAlign.Center,
        fontWeight=if(strong)FontWeight.Bold else FontWeight.Normal,fontSize=if(strong)15.sp else 14.sp,lineHeight=20.sp,color=Ink)

@Composable private fun SeatBox(v:LobbyView,wide:Boolean,door:LobbyDoor) {
    val tx=v.tx
    val g=v.g
    Column(Modifier.widthIn(max=if(wide)760.dp else 740.dp).fillMaxWidth().plateShadow(14,5).outline(Paper,14).padding(12.dp),Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            v.order.forEachIndexed {i,side->
                Column(Modifier.weight(1f),Arrangement.spacedBy(10.dp)) {
                    Text(v.word(side),Modifier.fillMaxWidth().outline(if(i==0)Gold else Purple,8,2).padding(10.dp,4.dp).semantics {heading()},
                        fontFamily=Head,fontSize=19.sp,lineHeight=23.sp,maxLines=1,overflow=TextOverflow.Ellipsis,color=if(i==0)LocalSkin.current.onGold else Color.White)
                    Cells(v.plan.seats.getValue(side),if(wide)2 else 1,10.dp,10.dp) {id,cell->
                        if(id==null)OpenSeat(v,side,cell) {g.fillSeat(v.r,side,door)}
                        else TakenSeat(v,v.sitter(id,side),if(i==0)Gold else Purple,cell) {g.seatCard(v.r,id,door)}
                    }
                }
            }
        }
        FlowRow(Modifier.fillMaxWidth(),Arrangement.SpaceBetween) {
            FootLine(tx(LobbyWords.GAME)+": "+v.gameLine,"lobby-game") {g.gameOptions(v.r)}
            if(v.watchers.isNotEmpty())FootLine(tx(PitchSocial.WATCHING)+": "+watching(v),"watchers") {g.watchersCard(v.r,door)}
        }
    }
}
/** "Lea Moss, Tom Reyes and 4 more", or You alone. */
private fun watching(v:LobbyView):String {
    val names=v.watchers.filter {!it.you}.map {it.name}
    if(names.isEmpty())return v.tx(PitchSocial.WATCH_YOU)
    return names.take(2).joinToString(", ")+if(names.size>2)" "+v.tx("and {0} more",names.size-2) else ""
}
@Composable private fun FootLine(words:String,id:String,onTap:()->Unit)=
    Box(Modifier.heightIn(min=36.dp).press(id=id,onClick=onTap),Alignment.CenterStart) {
        Text(words,fontFamily=Body,fontSize=14.sp,lineHeight=19.sp,color=Muted)
    }
@Composable private fun OpenSeat(v:LobbyView,side:String,modifier:Modifier,onTap:()->Unit) {
    val ink=Ink
    val words=v.tx(if(v.mySide==null)LobbyWords.SIT else LobbyWords.FILL)
    val whose=v.word(side)
    Column(modifier.heightIn(min=116.dp).then(if(v.r.observer)Modifier else Modifier.press(id="seat-open",onClick=onTap)).clip(RoundedCornerShape(10.dp)).background(LocalSkin.current.field.copy(.55f)).drawBehind {
        val w=3.dp.toPx()
        drawRoundRect(ink,Offset(w/2,w/2),Size(size.width-w,size.height-w),CornerRadius(9.dp.toPx()),
            Stroke(w,pathEffect=PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(),4.dp.toPx()))))
    }.padding(6.dp,8.dp).semantics(true) {contentDescription="$whose: $words"},Arrangement.spacedBy(4.dp,Alignment.CenterVertically),Alignment.CenterHorizontally) {
        Box(Modifier.size(44.dp).outline(LocalSkin.current.field,22),Alignment.Center) {Drawing(listOf("M12 5v14M5 12h14"),22.dp,weight=5f)}
        Text(words,Modifier.clearAndSetSemantics {},fontFamily=Head,fontSize=17.sp,lineHeight=20.sp,color=ink,textAlign=TextAlign.Center)
    }
}
@Composable private fun Face(s:Sitter,size:Dp,ring:Color?) {
    val shape=if(s.level!=null)RoundedCornerShape(8.dp) else CircleShape
    Box(Modifier.size(size).clip(shape).then(if(ring!=null && s.level==null)Modifier.border(3.dp,ring,shape) else Modifier)) {
        // a guest's is the Park king in grey
        Art(if(s.level!=null)"Art/bots/bot-${s.level}-256.png" else s.face,if(s.guest)Modifier.fillMaxSize().padding(3.dp).clip(shape).greyed() else
            Modifier.fillMaxSize().padding(if(s.level==null)3.dp else 0.dp).clip(shape))
    }
}
internal fun Modifier.greyed()=drawWithCache {
    val paint=Paint().apply {colorFilter=ColorFilter.colorMatrix(ColorMatrix().apply {setToSaturation(0f)});alpha=.55f}
    onDrawWithContent {
        drawContext.canvas.saveLayer(Rect(Offset.Zero,size),paint)
        drawContent()
        drawContext.canvas.restore()
    }
}
@Composable private fun TakenSeat(v:LobbyView,s:Sitter,ring:Color,modifier:Modifier,onTap:()->Unit) {
    val tx=v.tx
    val words=if(s.level!=null)tx(if(s.level=="kid")"Kid" else LobbyWords.BOT) else listOfNotNull(LobbyWords.YOU.takeIf {s.you},LobbyWords.HOST.takeIf {s.host},
        LobbyWords.IS_READY.takeIf {s.ready},LobbyWords.AWAY.takeIf {s.away}).let {
            if(s.guest && it.size<=(if(s.you)1 else 0))it+LobbyWords.GUEST else it
        }.joinToString(" · ") {tx(it)}
    Column(modifier.heightIn(min=116.dp).graphicsLayer {alpha=if(s.away).55f else 1f}.press(id=if(s.level!=null)"seat-bot" else "seat-person",onClick=onTap)
        .outline(LocalSkin.current.field,10).padding(6.dp,8.dp),Arrangement.spacedBy(4.dp,Alignment.CenterVertically),Alignment.CenterHorizontally) {
        Face(s,56.dp,ring)
        Text(s.name,fontFamily=Head,fontSize=18.sp,lineHeight=20.sp,color=Ink,maxLines=1,overflow=TextOverflow.Ellipsis)
        if(words.isNotEmpty())Text(words,fontFamily=Body,fontSize=13.sp,lineHeight=16.sp,color=Muted,maxLines=1,overflow=TextOverflow.Ellipsis)
        if(s.level==null) {
            val skin=LocalSkin.current
            val tint=when(s.thrown) {"easy"->Color(0xffdff3d6);"hard"->Color(0xfff8d9d2);else->skin.paper}
            Text(tx(PitchSocial.throwLine(s.thrown)),Modifier.background(tint,CircleShape).border(1.dp,skin.ink,CircleShape).padding(7.dp,1.dp),fontFamily=Body,
                fontWeight=FontWeight.ExtraBold,fontSize=12.sp,lineHeight=16.sp,color=if(s.thrown=="standard")skin.ink else Color(0xff16130f),maxLines=1)
        }
    }
}

/** What the lobby has to say, and PLAY (the host's) or READY (everyone else's). */
@Composable private fun Foot(v:LobbyView,wide:Boolean) {
    val tx=v.tx
    val r=v.r
    Column(Modifier.padding(top=12.dp).widthIn(max=if(wide)420.dp else 740.dp).fillMaxWidth(),Arrangement.spacedBy(10.dp),Alignment.CenterHorizontally) {
        if(r.status.isNotBlank() && r.status !in connecting && r.status!=ModePitch.PIN)Pill(tx(r.status))
        else if(r.settingOut)Pill(tx("Setting out the pitch..."))
        if(r.connected && r.doc.length()>0 && r.nextEngine==null && r.status!=EngineWords.NO_SHARED_ENGINE)Pill(tx(EngineWords.NO_SHARED_ENGINE))
        newerOffWords(r,tx)?.let {Pill(it)}
        r.waitingFor?.let {Pill(tx("Waiting for {0}. The next match starts when they are back.",it))}
        if(r.connected)v.hint()?.let {Pill(it)}
        when {
            r.stopped && r.asksPin==null -> BigAct(tx("Reconnect"),"reconnect",Big.XL) {r.connect()}
            v.host -> BigAct(tx(LobbyWords.PLAY),"play",Big.XL,enabled=v.canPlay) {v.g.runTask {r.start(stamp())}}
            else -> BigAct(tx(LobbyWords.READY)+if(r.ready)" ✓" else "","ready",Big.XL,!r.ready,v.mySide!=null && r.connected && r.n==0) {r.setReady(!r.ready)}
        }
    }
}
internal enum class Big(val height:Dp,val text:Int,val drop:Int) {LG(56.dp,22,3),XL(68.dp,32,5)}
/** The web's big button: marigold ([go]) or plain. */
@Composable internal fun BigAct(words:String,id:String,size:Big=Big.LG,go:Boolean=true,enabled:Boolean=true,onTap:()->Unit) {
    val skin=LocalSkin.current
    Box(Modifier.fillMaxWidth().heightIn(min=size.height).press(enabled,id,onTap).then(if(enabled)Modifier.plateShadow(6,size.drop) else Modifier)
        .outline(if(!enabled)Color(0xffe3d7bd) else if(go)Gold else skin.field,6).padding(14.dp,8.dp),Alignment.Center) {
        Text(words.uppercase(),fontFamily=Head,fontSize=size.text.sp,lineHeight=(size.text+2).sp,textAlign=TextAlign.Center,
            color=if(!enabled)Color(0xff8a7a5c) else if(go)skin.onGold else Ink)
    }
}

// ---------- the cards ----------

/** A card over the lobby, drawn again with every change to the pitch. */
private fun Game.lobbyCard(r:Pitch,label:String,title:String?=label,content:@Composable ColumnScope.(LobbyView)->Unit)=show(label,title) {
    revision
    if(pitch===r)content(LobbyView(this@lobbyCard,r,LocalPhrases.current))
}
/** An open seat: sit here, invite by link, or (the host's) a bot. */
private fun Game.fillSeat(r:Pitch,side:String,door:LobbyDoor)=lobbyCard(r,phrases(LobbyWords.FILL_TITLE)) {v->
    val tx=v.tx
    Note(v.word(side),Modifier.padding(top=0.dp))
    val room=v.ids.getValue(side).size<LobbySeats.TEAM_MAX
    val sit=r.canWrite && r.n==0 && room && v.mySide!=side
    if(sit)BigAct(tx(LobbyWords.SIT_HERE),"join-side") {over=null;r.edit("joinTeam",obj("id" to r.you,"side" to side))}
    BigAct(messages()("sharePitch.invite"),"lobby-invite",go=!sit) {over=null;door.share()}
    // only where the tag lets a friend in: an Invite pitch's page has no JOIN
    if(v.tag.isNotEmpty() && v.record.str("mode") in setOf("open","nearby"))Row {Copy(tx(LobbyWords.TELL_TAG)+" ",color=Muted,size=14);Strong(v.tag,size=14)}
    if(v.host && v.open && room && enabled("bots")) {
        Copy(tx(LobbyWords.OR_BOT),color=Muted,size=14)
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            for(level in ranks)Box(Modifier.weight(1f).heightIn(min=48.dp).press(id="add-bot") {
                over=null
                r.edit("addComputer",obj("side" to side,"level" to v.house.ifEmpty {level}))
            }.outline(LocalSkin.current.field,8,2).padding(4.dp),Alignment.Center) {Text(tx(level.title()),fontFamily=Head,fontSize=18.sp,color=Ink,maxLines=1)}
        }
    }
}
@Composable private fun WhoHead(v:LobbyView,s:Sitter,line:String) =
    Row(Modifier.padding(end=24.dp),Arrangement.spacedBy(12.dp),Alignment.CenterVertically) {
        Face(s,64.dp,s.side?.let {if(it==(v.mySide ?: "A"))Gold else Purple})
        Column {
            Heading(s.name,28,Modifier.semantics {heading()})
            if(line.isNotEmpty())Copy(line,color=Muted,size=14)
        }
    }
private fun other(side:String)=if(side=="A")"B" else "A"
private fun withSide(v:LobbyView,side:String?)=when {
    side==null -> v.tx(PitchSocial.WATCHING)
    v.mySide==null -> v.tx("with {0}",v.word(side))
    side==v.mySide -> v.tx("with us")
    else -> v.tx("with Them")
}
@Composable private fun ColumnScope.Last(words:String,id:String,onTap:()->Unit)=Quiet(words,id,Modifier.align(Alignment.CenterHorizontally),action=onTap)
@Composable private fun MoveTo(v:LobbyView,side:String,id:String,onTap:()->Unit)=
    BigAct(v.tx("MOVE TO {0}",v.word(side).uppercase(v.tx.locale)),id,go=false,onTap=onTap)
/** A seat, or somebody watching: you, a friend or a bot. */
private fun Game.seatCard(r:Pitch,id:String,door:LobbyDoor)=lobbyCard(r,LobbyView(this,r,phrases).find(id)?.name.orEmpty(),null) {v->
    val tx=v.tx
    val s=v.find(id)
    // they left, or the bot was taken off
    if(s==null) {LaunchedEffect(Unit) {over=null};return@lobbyCard}
    val move:(String)->Unit={side->over=null;r.edit("joinTeam",obj("id" to id,"side" to side))}
    val change=v.host && v.open
    when {
        s.level!=null -> {
            WhoHead(v,s,if(s.level=="kid")tx(LobbyWords.BOT)+" · "+tx("Kid") else tx(LobbyWords.BOT_PLAYS.getValue(s.level)))
            if(change && s.level!="kid" && v.house.isEmpty())Column(verticalArrangement=Arrangement.spacedBy(6.dp)) {
                Label(tx(LobbyWords.LEVEL))
                Segments(ranks,s.level,Modifier.fillMaxWidth()) {r.edit("setComputerLevel",obj("id" to id,"level" to it))}
            }
            BigAct(tx(LobbyWords.DONE),"bot-done") {over=null}
            if(change)Last(tx(LobbyWords.REMOVE_BOT),"seat-remove") {over=null;r.edit("removeComputer",obj("id" to id))}
        }
        s.you -> {
            WhoHead(v,s,listOfNotNull(tx(LobbyWords.GUEST).takeIf {s.guest},withSide(v,s.side)).joinToString(" · "))
            if(!signed && s.side==null && !r.observer)BigAct(tx(LobbyWords.NEW_NAME),"lobby-name-shuffle",go=false) {shuffleName();r.setName(name)}
            if(!r.observer)Column(verticalArrangement=Arrangement.spacedBy(6.dp)) {
                Label(tx(LobbyWords.YOUR_THROW))
                Segments(listOf("easy","standard","hard"),backyard.level,Modifier.width(IntrinsicSize.Max),fitted=true) {if(!throwLocked)chooseThrow(it)}
                if(throwLocked)Note(tx(PitchSocial.THROW_LOCKED))
            }
            val to=s.side?.let(::other)
            if(to!=null && r.canWrite && r.n==0 && v.ids.getValue(to).size<LobbySeats.TEAM_MAX)MoveTo(v,to,"join-side") {move(to)}
            if(s.side!=null)Last(tx(LobbyWords.SIT_OUT),"sit-out") {over=null;r.edit("joinTeam",obj("id" to id,"side" to JSONObject.NULL))}
        }
        else -> {
            WhoHead(v,s,listOf(s.about,s.tag,tx(if(s.guest)LobbyWords.GUEST else PitchSocial.throwLine(s.thrown)),withSide(v,s.side)).filter {it.isNotEmpty()}.joinToString(" · "))
            if(s.guest)Copy(tx(LobbyWords.NO_PROFILE),color=Muted,size=14)
            else if(door.profile!=null && s.tag.isNotEmpty())BigAct(tx(LobbyWords.PROFILE),"lobby-view-profile",go=false) {over=null;door.profile.invoke(s.tag)}
            if(change && s.side!=null)MoveTo(v,other(s.side),"member-move") {move(other(s.side))}
            if(change)Last(tx(LobbyWords.REMOVE),"member-kick") {
                ask(tx("Remove {0}?",s.name),listOf(tx("{0} leaves this pitch and cannot join it again. Anyone else can still join with the link.",s.name)),
                    tx(LobbyWords.REMOVE),"kick") {r.kick(id)}
            }
        }
    }
}
private fun Game.watchersCard(r:Pitch,door:LobbyDoor)=lobbyCard(r,phrases(PitchSocial.WATCHING),null) {v->
    Heading(v.tx("Watching · {0}",v.watchers.size),28,Modifier.padding(end=30.dp).semantics {heading()})
    for(w in v.watchers)Row(Modifier.fillMaxWidth().heightIn(min=56.dp).press(id="watcher") {seatCard(r,w.id,door)}.outline(LocalSkin.current.field,8,2).padding(14.dp,6.dp),
        Arrangement.spacedBy(10.dp),Alignment.CenterVertically) {
        Face(w,40.dp,null)
        Column {Heading(w.name,20);if(w.you)Copy(v.tx(LobbyWords.YOU),color=Muted,size=13)}
    }
}
/** One of the pitch menu's rows: its name, a line, and what a press does. */
@Composable private fun LobbyRow(title:String,line:String?,go:String?,id:String,onTap:(()->Unit)?) =
    Row(Modifier.fillMaxWidth().heightIn(min=56.dp).then(if(onTap!=null)Modifier.press(id=id,onClick=onTap) else Modifier)
        .outline(LocalSkin.current.field,8,2).padding(14.dp,6.dp),Arrangement.spacedBy(10.dp),Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Heading(title,20)
            if(!line.isNullOrEmpty())Copy(line,color=Muted,size=13)
        }
        if(go!=null)Strong(go,size=15,color=Muted)
    }
/** Everything that is not a seat or PLAY. */
internal fun Game.pitchMenu(r:Pitch,door:LobbyDoor)=lobbyCard(r,phrases(LobbyWords.MENU),null) {v->
    val tx=v.tx
    Column(Modifier.padding(end=30.dp)) {
        Heading(v.title,28,Modifier.semantics {heading()})
        val sub=listOfNotNull(if(v.quick)tx(LobbyWords.QUICK_LINE) else LobbyWords.MODES[v.record.str("mode")]?.let {tx(it)},
            v.record.child("maker").str("name").takeIf {it.isNotEmpty()}?.let {tx("made by {0}",it)},v.tag.takeIf {it.isNotEmpty()}).joinToString(" · ")
        if(sub.isNotEmpty())Copy(sub,color=Muted)
    }
    Column(verticalArrangement=Arrangement.spacedBy(10.dp)) {
        LobbyRow(tx(LobbyWords.SHARE),if(v.tag.isEmpty())tx("The link") else tx("Link and tag {0}",v.tag),messages()("sharePitch.share"),"share") {over=null;door.share()}
        LobbyRow(tx(LobbyWords.OPTIONS),tx("For this game: {0}",v.gameLine),tx(if(v.host)LobbyWords.EDIT else LobbyWords.VIEW),"lobby-options-open") {gameOptions(r)}
        if(v.record.optBoolean("mine") && r.n==0 && !v.quick)LobbyRow(tx(LobbyWords.CHANGE_SCENE),sceneName(v.scene),tx(LobbyWords.CHANGE),"lobby-scene-change") {
            over=null
            chooseScene {if(it!=v.scene)changeScene(r,it)}
            initialScene=v.scene
        }
        if(v.record.optBoolean("pin"))LobbyRow(tx(LobbyWords.PIN),tx(LobbyWords.PIN_LINE),v.record.str("pinCode").ifEmpty {tx(LobbyWords.PIN_ON)},"lobby-pin",null)
        if(v.host && v.open && v.players>=2 && v.plan.empty.isEmpty())LobbyRow(tx(LobbyWords.SHUFFLE),null,tx(LobbyWords.SHUFFLE_GO),"lobby-shuffle") {
            over=null
            toast=if(r.shuffleTeams())LobbyWords.SHUFFLED else LobbyWords.NO_SHUFFLE
        }
        if(transferChoices(r).isNotEmpty())LobbyRow(tx("Play something else"),tx("Another game, with everyone here"),tx("PICK"),"lobby-other") {elseCard(r)}
        if(!v.quick && v.house.isEmpty() && v.record.length()>0)LobbyRow(tx(LobbyWords.CARD),tx(LobbyWords.CARD_LINE),tx("OPEN (action)"),"lobby-card") {
            over=null
            pitchCard(r.code)
        }
    }
}
/** The owner's new scene: on the record first, then the pitch reads it. */
private fun Game.changeScene(r:Pitch,scene:String)=runTask(false) {
    try {
        val record=api.send("pitch/${r.code}/scene","PUT",obj("scene" to scene)).getJSONObject("pitch")
        if(pitch!==r)return@runTask
        detail=record
        r.askRecord()
        toast=phrases("The scene is now {0}. The next game uses it.",sceneName(scene))
    } catch(e:CancellationException) {throw e}
    catch(e:Exception) {toast=if((e as? Refusal)?.payload?.str("error")=="not-owner")"Only the player who made this pitch can change its scene." else "Couldn't change the scene. Try again."}
}
private val gameChoices=mapOf("opening" to listOf("2-4-6","six"),"raising" to listOf("hand","auto"),
    "wind" to listOf("off","light","strong"),"togo" to listOf("on","off"),"stacking" to listOf("off","on"))
/** This game's options, the host's to set, everyone else's to read. */
private fun Game.gameOptions(r:Pitch)=lobbyCard(r,phrases(LobbyWords.GAME)) {v->
    val tx=v.tx
    val sets=v.host && v.open
    val sub=if(sets)tx(LobbyWords.OPTIONS_SUB) else if(v.hostName.isNotEmpty())tx("{0} sets these.",v.hostName) else ""
    if(sub.isNotEmpty())Copy(sub,Modifier.offset(y=(-8).dp),color=Muted)
    fun set(key:String,value:String) {
        pitchOptions=pitchOptions+(key to value)
        persist()
        r.edit("setOptions",obj("options" to obj(key to value)))
    }
    @Composable fun row(name:String,values:List<String>,now:String,note:String?=null,off:Set<String> =emptySet(),words:(String)->String={it.title()},pick:(String)->Unit) {
        if(sets)Column(verticalArrangement=Arrangement.spacedBy(6.dp)) {
            Label(name)
            Segments(values,now,Modifier.fillMaxWidth(),off=off,words=words,change=pick)
            if(note!=null)Note(tx(note))
        } else Row(Modifier.fillMaxWidth(),Arrangement.SpaceBetween) {Copy(name,Modifier.weight(1f,false));Strong(tx(words(now)))}
    }
    val most=v.ids.values.maxOf {it.size}
    row(tx(LobbyWords.SIDES),LobbySeats.SIDES.map {it.toString()},v.sides.toString(),off=LobbySeats.SIDES.filter {it<most}.map {it.toString()}.toSet(),
        words={v.versus(it.toInt())}) {r.setSides(it.toInt())}
    // the empty side's level; a Kid match only where one is already on, to turn it off
    val computer=if(v.plan.empty.isNotEmpty())"empty" else if(v.kid)"kid" else null
    for(key in LobbyWords.ORDER) {
        val now=v.options.str(key)
        if(key=="computer") {
            if(computer=="empty")row(tx(LobbyWords.EMPTY_SIDE),ranks,now) {set(key,it)}
            else if(computer=="kid")row(tx(LobbyWords.KID),listOf("off","on"),"on") {set(key,if(it=="on")"kid" else "club")}
        } else if(r.unavailable(key,v.scene)==null && !(key=="togo" && v.kid && computer!=null))
            row(tx(LobbyWords.ROWS.getValue(key)),gameChoices.getValue(key),now,LobbyWords.NOTES[key]?.get(now),
                words={LobbyWords.VALUES[key]?.get(it) ?: it.title()}) {set(key,it)}
    }
    // a newer setting this game cannot play, and why (docs/ENGINES.md)
    for(row in r.newerRows(v.scene))Column {
        Row(Modifier.fillMaxWidth(),Arrangement.SpaceBetween) {Copy(tx(row.label));Strong(tx(LobbyWords.NEWER_VALUE),color=Muted)}
        Note(tx("Needs every player on version {0}.",r.newestVersion))
    }
    for((side,who) in v.ids)if(who.size>1)Column(verticalArrangement=Arrangement.spacedBy(6.dp)) {
        Label(tx("{0} plays as",v.word(side)))
        Row(Modifier.fillMaxWidth(),Arrangement.SpaceBetween,Alignment.CenterVertically) {
            Heading(v.teamName(side),22,Modifier.weight(1f))
            if(sets)Quiet(tx(LobbyWords.CHANGE),"team-name") {r.setTeamName(side,newTeamName())}
        }
    }
    BigAct(tx(LobbyWords.DONE),"lobby-options-done") {over=null}
}
private fun Game.newTeamName()=engine.call("names.roll",obj("kind" to "team","seed" to Random.nextInt(Int.MAX_VALUE))).getString("text")
