package com.throwingwood.app

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import com.throwingwood.input.Source
import com.throwingwood.engine.*
import com.throwingwood.pitch.ModePitch
import com.throwingwood.renderer.*
import org.json.JSONObject
import kotlin.math.*

// A race's end, over the pitch it was run on (the web's modes/speed/pages.js and many-end.js): who won and
// how, King Race's time and splits or Kubb 99's final standings, what it paid, and the ways on.

private class Column99(val head:String,val start:Boolean=false,val cells:List<Pair<String,Color?>>,val glyph:Int=-1)
/** Columns as wide as their widest word, on lines that run through them all. */
/** A table as wide as it is, made smaller where it has less room, down to seven tenths. */
@Composable internal fun Fits(content:@Composable ()->Unit)=Layout({Box {content()}}) {all,room->
    val p=all.single().measure(Constraints())
    val by=if(room.hasBoundedWidth && p.width>room.maxWidth)max(.7f,room.maxWidth/p.width.toFloat()) else 1f
    layout((p.width*by).roundToInt(),(p.height*by).roundToInt()) {
        p.placeWithLayer(0,0) {scaleX=by;scaleY=by;transformOrigin=TransformOrigin(0f,0f)}
    }
}
@Composable private fun Table(columns:List<Column99>,size:Float,color:Color,row:Dp,head:Dp=row,name:Dp=(size*9).dp) {
    val n=columns.maxOf {it.cells.size}
    Row(Modifier.drawBehind {
        for(i in 1 until n)drawLine(color.copy(.25f),Offset(0f,(head+row*i).toPx()),Offset(this.size.width,(head+row*i).toPx()),1.dp.toPx())
    }) {
        for((i,c) in columns.withIndex())Column(Modifier.width(IntrinsicSize.Max).padding(end=if(i==columns.lastIndex)0.dp else (size*.62f).dp),
            horizontalAlignment=if(c.start)Alignment.Start else Alignment.End) {
            Box(Modifier.height(head).widthIn(min=10.dp),Alignment.CenterEnd) {
                if(c.glyph>=0)RaceGlyph(c.glyph,c.head)
                else Text(c.head,fontFamily=Body,fontWeight=FontWeight.Medium,fontSize=size.sp,color=color,maxLines=1,softWrap=false)
            }
            for((t,tint) in c.cells)Box(Modifier.height(row).fillMaxWidth(),if(c.start)Alignment.CenterStart else Alignment.CenterEnd) {
                Text(t,Modifier.widthIn(max=name),fontFamily=Body,fontWeight=if(c.start || tint!=null)FontWeight.Bold else FontWeight.Medium,
                    fontSize=size.sp,color=tint ?: color,maxLines=if(row>head)2 else 1,softWrap=row>head && c.start,lineHeight=(size*1.15f).sp,overflow=TextOverflow.Ellipsis,style=androidx.compose.ui.text.TextStyle(fontFeatureSettings="tnum"))
            }
        }
    }
}
/** Each lane's time at every kubb and the king, the faster of the two marked, and its batons. */
@Composable internal fun Splits(v:JSONObject,side:String,words:RaceWords,size:Float,color:Color,fast:Color,room:Dp=360.dp) {
    val tx=LocalPhrases.current
    val lanes=listOf(side)+v.laneIds().filter {it!=side}
    val splits=lanes.map {id->words.splits(v.lane(id),v.lane(lanes.first {it!=id}))}
    // a whole name, on two lines where one is too short for it
    val name=(room.value*.16f).coerceIn(size*4.6f,size*9)
    val two=lanes.any {val n=words.name(it);' ' in n && n.length*size*.58f>name}
    Table(listOf(Column99("",true,lanes.map {words.name(it) to null}))+
        List(6) {i->Column99(if(i<5)tx("Kubb {0}",i+1) else tx("King"),cells=splits.map {s->s[i].first to fast.takeIf {_->s[i].second}},glyph=min(i,5)/5)}+
        Column99(tx("Batons"),cells=lanes.map {"${v.lane(it).optInt("batons")}" to null},glyph=2),size,color,(size*if(two)2.9f else 2f).dp,(size*2).dp,name.dp)
}
/** Every lane of Kubb 99 in the order it finished. [held]: the last two are still being checked. */
@Composable internal fun Standings(v:JSONObject,me:String?,words:RaceWords,early:Boolean,held:Boolean,size:Float,color:Color) {
    val tx=LocalPhrases.current
    val order=Races.order(v)
    @Composable fun column(head:String,start:Boolean=false,cell:(Int,String,JSONObject)->String)=
        Column99(head,start,order.mapIndexed {i,id->cell(i,id,v.lane(id)) to null})
    Table(listOf(
        column("") {i,_,l->if(early && l.isNull("out"))"" else if(held && i<2)"–" else "${l.optInt("place",i+1)}"},
        column("",true) {_,id,_->words.short(v,id,me)},
        column(tx("Cracks")) {_,_,l->words.out(l) ?: "${l.optInt("cracks")}/${v.cracksOut}"},
        column(tx("Sent")) {_,_,l->"${l.optInt("sent")}"},
        column(tx("Put out")) {_,_,l->"${l.optInt("ko")}"},
        column(tx("Out at")) {_,_,l->if(l.isNull("outAt"))"" else words.clock(l.optLong("outAt"))}),size,color,(size*2).dp)
}
/** The race so far, on paper. */
@NonSkippableComposable
@Composable internal fun RaceSheet(g:Game) {
    g.revision
    val v=g.session.variant
    val words=g.raceWords()
    Heading(LocalPhrases.current("Final standings"),21)
    Fits {
        if(v.isMany)Standings(v,g.racer,words,g.session.kind!="over",false,13f,Ink) else Splits(v,g.racer ?: "A",words,12f,Ink,Color(0xff1d7a3e))
    }
}

/** [early]: the player is out of Kubb 99 and the others race on; a way out is taken once they are done. */
@NonSkippableComposable
@Composable internal fun RaceEnd(g:Game,early:Boolean=false) {
    g.revision
    val s=g.session
    val v=s.variant
    val tx=LocalPhrases.current
    val words=g.raceWords()
    val still=LocalStill.current
    val shade=Brush.verticalGradient(listOf(Color(0xbd16130f),Color(0xd616130f)))
    val asked=g.raceAfter
    if(!early && asked!=null) {
        Box(Modifier.fillMaxSize().background(shade))
        LaunchedEffect(Unit) {g.raceAfter=null;asked()}
        return
    }
    val player=g.racer
    val winner=s.winner
    val many=v.isMany
    val side=player ?: if(many)"" else winner.ifEmpty {v.str("lane","A")}
    // between people the connection alone may have decided it, which only the server can say
    val room=g.pitch
    val checks=!early && room!=null && player!=null && Races.mayBeTooClose(v)
    var row by remember(s.matchKey()) {mutableStateOf<JSONObject?>(null)}
    var waiting by remember(s.matchKey(),checks) {mutableStateOf(checks)}
    if(waiting)LaunchedEffect(Unit) {kotlinx.coroutines.delay(22_000);waiting=false}
    val close=row?.str("how")=="too-close"
    val stands=if(early)words.outHead(v,side) else if(many)words.manyHead(v,side,winner) else words.headline(v,side,winner,player)
    val head=if(close)words.tooClose(v,row,side) else if(waiting)RaceWords.Head(false,tx("Checking the finish"),tx("It was close.")) else stands
    // the player's best on this device, once the race is known to stand
    val mine=if(many || early || player==null || v.lane(side).isNull("time"))null else v.lane(side).optLong("time")
    val games=g.localGames
    val game=v.str("game","kingrace")
    val sure=room==null || !Races.people(v) || row?.let {!close && it.optBoolean("won")==stands.won}==true
    var best by remember(s.matchKey()) {mutableStateOf("" to false)}
    if(!many && !early && player!=null && games!=null && s.mode!=Session.Mode.REPLAY)LaunchedEffect(sure) {
        val before=games.raceBest(game)
        if(best.second)return@LaunchedEffect
        if(mine!=null && (before==null || mine<before)) {
            if(!sure)return@LaunchedEffect
            games.keepRaceBest(game,mine)
            best=(if(before==null)tx("Your first King Race time") else tx("New best, {0} faster",words.finish(before-mine))) to true
        } else best=(if(before==null)"" else tx("Your best {0}",words.finish(before))) to false
    }
    val came=remember {System.nanoTime()}
    // the others race on, so the board is still the page: its Back is this card's Home, and the focus comes here
    if(early) {
        DisposableEffect(Unit) {
            val home={if(System.nanoTime()-came>=1_500_000_000L && g.raceAfter==null)g.raceAfter={g.home()}}
            g.closeCard=home
            onDispose {if(g.closeCard===home)g.closeCard=null}
        }
        LaunchedEffect(Unit) {
            if(g.controls.source!=Source.MOUSE && g.controls.source!=Source.TOUCH) {g.controls.clear?.invoke();g.controls.move(com.throwingwood.input.Direction.FORWARD)}
        }
    }
    val seen=remember {Animatable(if(still)1f else 0f)}
    LaunchedEffect(Unit) {seen.animateTo(1f,tween(250))}
    val safe=WindowInsets.safeDrawing.asPaddingValues()
    FixedType(1.15f) {BoxWithConstraints(Modifier.fillMaxSize().graphicsLayer {alpha=seen.value}.background(shade).pointerInput(Unit) {detectTapGestures {}}
        .padding(safe).semantics {liveRegion=LiveRegionMode.Polite}) {
        val W=maxWidth;val H=maxHeight
        val low=H<=500.dp && W>H
        val wide=W>=900.dp && H>=560.dp
        val type=if(low)(W.value*.02f).coerceIn(10f,13.5f) else (W.value*.03f).coerceIn(10f,13.5f)
        val title:@Composable ()->Unit={
            Word(head.title,if(low)34f else (W.value*.12f).coerceIn(34f,46f),8f,Modifier.semantics {heading()},if(head.won)SP_ME else SP_PAPER,3)
            if(head.why.isNotEmpty())Word(head.why,18f,5f,lines=4)
            if(!many) {
                val (big,under)=words.time(v,side,winner,player)
                if(big.isNotEmpty())Word(big,if(low)56f else 88f,10f)
                if(under.isNotEmpty())Text(under,fontFamily=Body,fontWeight=FontWeight.SemiBold,fontSize=16.sp,textAlign=TextAlign.Center,color=SP_PAPER)
                Text(best.first,Modifier.heightIn(min=20.dp),fontFamily=Body,fontWeight=if(best.second)FontWeight.Bold else FontWeight.SemiBold,fontSize=15.sp,color=if(best.second)SP_ME else SP_PAPER)
            }
        }
        val table:@Composable ()->Unit={
            Column(horizontalAlignment=Alignment.CenterHorizontally) {
                if(many && !early)Text(tx("Final standings"),fontFamily=Body,fontSize=type.sp,color=SP_PAPER)
                Fits {
                    if(many)Standings(v,player,words,early,waiting || close,type,SP_PAPER) else Splits(v,side,words,type,SP_PAPER,SP_AHEAD,W)
                }
            }
        }
        val paid:@Composable ()->Unit={
            if(early)Text(tx(if(asked==null)"The others finish the race." else "Finishing the race…"),fontFamily=Body,fontWeight=FontWeight.SemiBold,fontSize=15.sp,color=SP_PAPER)
            else {
                val card=LocalSkin.current
                CompositionLocalProvider(LocalSkin provides card.copy(ink=SP_PAPER,muted=SP_PAPER)) {ModePayment(g,card) {row=it;waiting=false}}
                GuestStrip(g,Modifier)
                room?.status?.ifBlank {null}?.let {Copy(tx(it),color=SP_PAPER)}
            }
        }
        val ways:@Composable ()->Unit={
            // a way out is taken once the race is over, so that the finished game is sent before the next begins
            // the end comes up in the middle of a throw: its presses were not for this page
            fun way(go:()->Unit) {if(System.nanoTime()-came<1_500_000_000L)return;if(early)g.raceAfter=go else go()}
            val free=!early || asked==null
            val go:@Composable ()->Unit={
                when {
                    room==null -> Pill(tx("Play again"),"play-again",low=low,enabled=free) {way {g.again()}}
                    // the host takes everybody to the lobby, where the next one waits for START (asked again as it changes)
                    room.many && !room.mine -> Copy(tx("{0} can start the next one",room.nameOf(room.host)),color=SP_PAPER)
                    room.observer -> Copy(tx("The players start the next game."),color=SP_PAPER)
                    g.modeAccess(room.mode) -> Pill(tx("Play again"),"play-again",low=low,enabled=free && room.canWrite && !early) {way {g.baseballAgain()}}
                    else -> Copy(tx(ModePitch.PAUSED),color=SP_PAPER)
                }
            }
            val links:@Composable ()->Unit={
                Row(horizontalArrangement=Arrangement.spacedBy(18.dp),verticalAlignment=Alignment.CenterVertically) {
                    if(room!=null && !early && g.transferChoices(room).isNotEmpty())Link(tx("Play something else"),"take-everyone",!g.busy) {way {g.elseCard(room)}}
                    Link(tx("Home"),"home",free,back=true) {way {g.home()}}
                    Link(tx("Games"),"end-games",free) {way {g.matchGames()}}
                }
            }
            // one row where there is room for it
            if(wide)Row(horizontalArrangement=Arrangement.spacedBy(12.dp),verticalAlignment=Alignment.CenterVertically) {go();links()}
            else Column(horizontalAlignment=Alignment.CenterHorizontally) {go();links()}
        }
        if(low)Row(Modifier.align(Alignment.BottomCenter).padding(16.dp,10.dp),Arrangement.spacedBy(28.dp),Alignment.CenterVertically) {
            Column(Modifier.weight(1f,false).verticalScroll(rememberScrollState()),Arrangement.spacedBy(2.dp),Alignment.CenterHorizontally) {title();paid()}
            Column(horizontalAlignment=Alignment.CenterHorizontally) {
                Box(Modifier.weight(1f,false).verticalScroll(rememberScrollState())) {table()}
                ways()
            }
        } else Column(Modifier.align(if(wide)Alignment.Center else Alignment.BottomCenter).widthIn(max=if(wide)640.dp else 560.dp).fillMaxWidth()
            .padding(horizontal=(W*.04f).coerceIn(8.dp,16.dp)).padding(top=24.dp,bottom=if(wide)24.dp else 18.dp),horizontalAlignment=Alignment.CenterHorizontally) {
            Column(Modifier.weight(1f,false).verticalScroll(rememberScrollState()),Arrangement.spacedBy(8.dp),Alignment.CenterHorizontally) {title();table();paid()}
            Spacer(Modifier.height(12.dp))
            ways()
        }
    }}
}
@Composable private fun Link(t:String,id:String,enabled:Boolean,back:Boolean=false,go:()->Unit)=Row(Modifier.heightIn(min=48.dp).alpha(if(enabled)1f else .6f).press(enabled,id,go).padding(6.dp),
    Arrangement.spacedBy(8.dp),Alignment.CenterVertically) {
    if(back)BackMark()
    Text(t,fontFamily=Body,fontWeight=FontWeight.Bold,fontSize=17.sp,color=SP_PAPER,textDecoration=TextDecoration.Underline)
}
