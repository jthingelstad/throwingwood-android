package com.throwingwood.app

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.focus.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import com.throwingwood.engine.*
import com.throwingwood.renderer.*
import org.json.JSONObject
import kotlin.math.*

// Speed Kubb over the pitch, the web's src/modes/speed: King Race's clock and both races at a glance,
// Kubb 99's place, rivals and field, the count to GO, the words that flash over the pitch, and a race held.
// Its colours are the race's own, the same in every scene.

internal val SP_INK=Color(0xff16130f)
internal val SP_PAPER=Color(0xfffbf6ea)
internal val SP_ME=Color(0xffffd23f)
private val SP_THEM=Color(0xff3b82f6)
internal val SP_AHEAD=Color(0xff4fe08f)
private val SP_BEHIND=Color(0xffff6f61)
private val SP_SLATE=Color(0xff232a35)
private val rgb={n:Int->Color(0xff000000L or n.toLong())}

/** Paper type with an ink edge, cut with an ellipsis where it has no room. */
@Composable internal fun Word(t:String,size:Float,edge:Float=6f,mod:Modifier=Modifier,color:Color=SP_PAPER,lines:Int=1,line:Float=1.08f) {
    val pen=with(LocalDensity.current) {edge.dp.toPx()}
    val style=TextStyle(fontFamily=Head,fontSize=size.sp,lineHeight=(size*line).sp,letterSpacing=.01.em,textAlign=if(lines>1)TextAlign.Center else TextAlign.Unspecified)
    Box(mod) {
        Text(t,Modifier.clearAndSetSemantics {},color=SP_INK,style=style.copy(drawStyle=Stroke(pen,join=StrokeJoin.Round)),maxLines=lines,softWrap=lines>1,overflow=TextOverflow.Ellipsis)
        Text(t,color=color,style=style,maxLines=lines,softWrap=lines>1,overflow=TextOverflow.Ellipsis)
    }
}
/** One made smaller until it is whole in its place. */
@Composable private fun FitWord(t:String,size:Float,edge:Float,color:Color,mod:Modifier=Modifier) {
    val measure=rememberTextMeasurer()
    BoxWithConstraints(mod) {
        val wide=remember(t,size) {measure.measure(t,TextStyle(fontFamily=Head,fontSize=size.sp,letterSpacing=.01.em),maxLines=1,softWrap=false).size.width}
        val room=constraints.maxWidth
        Word(t,if(wide>room && room>0)max(11f,size*room/wide*.98f) else size,edge,color=color)
    }
}

// ---------- the small pictures the race is told in

private val DIM=SP_PAPER.copy(.42f)
/** A path in a box of [w] by [h], as large as this one takes. */
private fun DrawScope.boxed(w:Float,h:Float,draw:DrawScope.()->Unit) {
    val k=min(size.width/w,size.height/h)
    withTransform({translate((size.width-w*k)/2,(size.height-h*k)/2);scale(k,k,Offset.Zero)}) {draw()}
}
private fun DrawScope.wood(color:Color,x:Float,y:Float,w:Float,h:Float,r:Float,pen:Float) {
    drawRoundRect(color,Offset(x,y),Size(w,h),CornerRadius(r))
    drawRoundRect(SP_INK,Offset(x,y),Size(w,h),CornerRadius(r),style=Stroke(pen))
}
private fun DrawScope.kubbGlyph(body:Color,head:Color)=boxed(14f,26f) {
    wood(body,1.5f,1.5f,11f,23f,1.6f,2.4f);wood(head,1.5f,1.5f,11f,5.5f,1.6f,2.4f)
}
private fun DrawScope.kingGlyph(body:Color,crown:Color)=boxed(22f,30f) {
    wood(body,5f,11f,12f,16.5f,0f,2.4f)
    val p=Path().apply {moveTo(2.5f,11f);lineTo(4f,2.5f);lineTo(8.2f,7.1f);lineTo(11f,1.6f);lineTo(13.8f,7.1f);lineTo(18f,2.5f);lineTo(19.5f,11f);close()}
    drawPath(p,crown);drawPath(p,SP_INK,style=Stroke(2.4f,join=StrokeJoin.Round))
}
private fun DrawScope.batonGlyph()=boxed(12f,28f) {wood(Color(0xffecd09a),2f,1.5f,8f,25f,4f,2.2f)}

/** The five and the king: down ones in the lane's colour. The one that has just fallen pops. */
@Composable private fun Track(l:JSONObject,down:Int,color:Color,pip:DpSize,king:DpSize) {
    val still=LocalStill.current
    val n=if(l.isNull("time"))min(5,down) else 6
    var was by remember {mutableIntStateOf(n)}
    var fell by remember {mutableIntStateOf(-1)}
    val pop=remember {Animatable(1f)}
    LaunchedEffect(n) {
        val more=n>was
        was=n
        if(more && !still) {fell=n-1;pop.snapTo(0f);pop.animateTo(1f,tween(450))}
    }
    fun Modifier.pop(i:Int)=if(i!=fell)this else graphicsLayer {
        transformOrigin=TransformOrigin(.5f,1f)
        val t=pop.value
        fun mix(a:Float,b:Float,f:Float)=a+(b-a)*f
        scaleX=if(t<.55f)mix(1.6f,.9f,t/.55f) else mix(.9f,1f,(t-.55f)/.45f)
        scaleY=if(t<.55f)mix(.6f,1.15f,t/.55f) else mix(1.15f,1f,(t-.55f)/.45f)
    }
    val open=l.optBoolean("kingOpen") && l.isNull("time")
    val glow=if(open && !still)rememberInfiniteTransition("King").animateFloat(0f,1f,infiniteRepeatable(tween(1000),RepeatMode.Reverse),"Glow") else null
    Row(horizontalArrangement=Arrangement.spacedBy(3.dp),verticalAlignment=Alignment.Bottom) {
        repeat(5) {i->Canvas(Modifier.pop(i).size(pip)) {if(i<down)kubbGlyph(color,SP_INK) else kubbGlyph(DIM,DIM)}}
        val out=!l.isNull("out");val over=!l.isNull("time")
        Canvas(Modifier.padding(start=4.dp).pop(5).size(king).alpha(if(open || over)1f else .6f)) {
            if(glow!=null)drawCircle(Brush.radialGradient(listOf(color.copy(.75f*glow.value),Color.Transparent),Offset(size.width/2,size.height*.24f),size.width*.85f),size.width*.85f,Offset(size.width/2,size.height*.24f))
            kingGlyph(if(out)SP_BEHIND else if(over)color else DIM,if(out)SP_BEHIND else if(over || open)color else DIM)
        }
    }
}
@Composable private fun Batons(n:Int,size:Float,edge:Float,glyph:DpSize,color:Color,least:Dp)=
    Row(Modifier.widthIn(min=least),Arrangement.spacedBy(3.dp),Alignment.CenterVertically) {
        Canvas(Modifier.size(glyph)) {batonGlyph()}
        Word("$n",size,edge,color=color)
    }

/** A kubb (0), the king (1) or a baton (2), over a column of the end page. */
@Composable internal fun RaceGlyph(n:Int,said:String)=Canvas(Modifier.size(if(n==1)14.dp else if(n==2)7.dp else 10.dp,18.dp).semantics {contentDescription=said}) {
    if(n==0)kubbGlyph(SP_PAPER,SP_PAPER) else if(n==1)kingGlyph(SP_PAPER,SP_PAPER) else batonGlyph()
}

// ---------- what may be told now

/** A race as the page may tell it. A throw changes the engine's state as it is released; what it did
 *  is told once its wood has done it (the lane's `known`). */
private class RaceTold(val words:()->RaceWords) {
    class Moment(val lines:List<String>,val color:Color,val big:Boolean,val ms:Int,val until:Long)
    class Crack(val at:Long,val batons:Int,val cracks:Int,val field:List<String>)
    var beat by mutableIntStateOf(0)
    /** The view told now, King Race's with each lane as it is told. */
    var view=JSONObject()
    var clock=-3000L
    var me="A"
    /** The person playing here, or null for somebody watching. */
    var player:String?=null
    /** Another lane than this device's own is on the pitch (Kubb 99), or it has none. */
    var watching=false
    val moments=mutableStateListOf<Moment>()
    val calls=Callouts()
    var call by mutableStateOf<Callout?>(null)
    var crack:Crack?=null
    var counted by mutableStateOf(false)
    var tiles=listOf<String>()
    private var tiledAt=-9999L
    private var latest=JSONObject()
    private var mark=""
    private val lanes=mutableMapOf<String,JSONObject>()

    fun take(v:JSONObject,lane:String,now:Long,hold:Boolean) {
        latest=v
        val turned=me!=lane && view.length()>0
        me=lane
        val tenth=now/100!=clock/100
        clock=now
        if(now<0)counted=true
        var news=false
        if(v.isMany) {
            val old=view.lane(me);val mine=v.lane(me)
            val held=!turned && hold && view.length()>0 && v.str("phase")!="over" && mine.isNull("out") && mine.optInt("batons")>old.optInt("batons") && mine.optLong("known")>now
            if(!held) {
                val m=v.laneIds().joinToString {id->v.lane(id).let {"${it.optInt("batons")}.${it.optInt("cracks")}.${it.optInt("incoming")}.${it.str("out")}"}}+v.str("phase")
                if(m!=mark) {
                    if(mark.isNotEmpty())tell(view,v,now)
                    mark=m;news=true
                }
                view=v
            }
            if(turned) {crack=null;news=true}
            val c=crack
            if(c!=null && (now-c.at>=SWEPT || mine.optInt("batons")!=c.batons)) {crack=null;news=true}
            if(now-tiledAt>=1000) {
                // a watcher's stand in the lanes' order: a list to find somebody in
                val next=player?.let {Races.byTrouble(view,it)} ?: view.laneIds()
                if(next!=tiles) {tiles=next;tiledAt=now;news=true}
            }
            call=calls.at(now)
        } else {
            for(id in v.laneIds()) {
                val old=lanes[id];val new=v.lane(id)
                if(old!=null && hold && v.str("phase")!="over" && new.optInt("batons")>old.optInt("batons") && new.optLong("known")>now)continue
                if(old!=null) {
                    if(old.optInt("batons")!=new.optInt("batons") || old.isNull("out")!=new.isNull("out"))news=true
                    race(id,old,new,now)
                }
                lanes[id]=new
            }
            view=v
        }
        if(moments.removeAll {it.until<=now} || news || tenth)beat++
    }
    fun lane(id:String)=if(view.isMany)view.lane(id) else lanes[id] ?: view.lane(id)
    /** What lands next is judged at the release of a baton still in the air. */
    fun due()=if(latest.lane(me).optInt("batons")>view.lane(me).optInt("batons"))min(clock,latest.lane(me).child("last").optLong("t",clock)) else clock
    fun cracking()=crack?.let {it to (clock-it.at>=CRACKS)}
    private fun race(id:String,a:JSONObject,b:JSONObject,now:Long) {
        val w=words()
        if(b.optBoolean("kingOpen") && !a.optBoolean("kingOpen") && b.isNull("time") && b.isNull("out"))say(id,now,w.open(id==me,id),SP_ME,1000,1800)
        if(!b.isNull("time") && a.isNull("time"))say(id,now,w.finished(id==me,id,b.optLong("time")),SP_ME,1600,1800)
        if(b.str("out")=="early" && a.isNull("out"))say(id,now,w.early(id==me,id),SP_BEHIND,1600,2000)
    }
    private fun say(id:String,now:Long,lines:List<String>,color:Color,mine:Int,theirs:Int) {
        val own=id==me
        val ms=if(own)mine else theirs
        moments+=Moment(lines,if(own)color else SP_THEM,own,ms,now+ms)
    }
    private fun tell(was:JSONObject,v:JSONObject,now:Long) {
        val w=words()
        val mine=player
        if(mine==null || watching) {
            calls.push(w.callouts(was,v,mine),now)
            return
        }
        val a=was.lane(me);val b=v.lane(me)
        if(b.str("out")=="early" && a.isNull("out"))say(me,now,w.early(true,me),SP_BEHIND,1600,0)
        if(a.optInt("batons")!=b.optInt("batons")) {
            val l=Races.landing(was,v,me)
            crack=if(l==null || l.cracked==0 || !b.isNull("out"))null else Crack(now,b.optInt("batons"),a.optInt("cracks"),l.kept+l.stood)
        }
        calls.push(w.callouts(was,v,me).map {if(it.crack && crack!=null)it.copy(after=CRACKS) else it},now)
    }
    companion object {
        /** A crack on the player's own pitch, ms from the baton's result: the kubbs land, the field cracks, and it is swept. */
        const val CRACKS=450L
        const val SWEPT=850L
    }
}
internal fun RaceWords.open(mine:Boolean,id:String)=listOf(if(mine)tx("King's open") else tx("{0}'s king is open",name(id)))
internal fun RaceWords.finished(mine:Boolean,id:String,t:Long)=if(mine)listOf(tx("Finish"),finish(t)) else listOf(name(id)+" "+finish(t))
internal fun RaceWords.early(mine:Boolean,id:String)=listOf(if(mine)tx("Early king") else tx("{0} toppled the king early",name(id)))

@Composable internal fun Game.raceWords():RaceWords {
    val tx=LocalPhrases.current
    return RaceWords(tx) {racerName(it,tx)}
}
/** The lane this device plays, or null for somebody watching. */
internal val Game.racer get()=if(pitch==null)"A" else pitch?.playingSide

/** The race over the whole board. */
@NonSkippableComposable
@Composable internal fun RaceHud(g:Game) {
    g.revision
    val s=g.session
    if(!s.gameMode.race || !s.variant.has("lanes"))return
    val tx=LocalPhrases.current
    val words by rememberUpdatedState(g.raceWords())
    SideEffect {
        g.drawing.stage.words=Stage.Words({n,of->tx("{0} of {1} in",n,of)},{words.short(s.variant,it)},{tx("{0} out",words.short(s.variant,it))})
    }
    val told=remember(s,s.matchKey()) {RaceTold {words}.apply {player=g.racer;watching=s.watched!=null;take(s.variant,s.lane,s.raceClock,false)}}
    val tips=remember(s,s.matchKey()) {RaceTips(g.localGames?.raceTips.orEmpty()) {g.localGames?.raceTips=it}}
    LaunchedEffect(told) {
        while(true) {withFrameNanos {};told.player=g.racer;told.watching=s.watched!=null;told.take(s.variant,s.lane,s.raceClock,s.mode!=Session.Mode.REPLAY)}
    }
    if(g.onScreen!=Page.BOARD || s.kind=="over")return
    val safe=WindowInsets.safeDrawing.asPaddingValues()
    FixedType {BoxWithConstraints(Modifier.fillMaxSize().padding(safe)) {
        told.beat
        val W=maxWidth;val H=maxHeight
        val tall=W<=H*1.05f
        val low=!tall && H<=500.dp
        val wide=W>=900.dp && H>=560.dp
        val d=LocalDensity.current
        // MENU, which the header has put in its place: its left and right edges here
        // (nothing until it has: never left of the board beside a camera's cutout)
        val menu=max(0.dp,with(d) {g.strip.width.toDp()}-safe.calculateLeftPadding(LayoutDirection.Ltr))
        if(told.view.isMany)ManyTop(g,told,words,tips,W,H,tall,low,wide,menu) else KingTop(told,words,W,tall,low,wide,menu)
        if(s.mode!=Session.Mode.REPLAY)Count(told,low,H)
        for(m in told.moments)key(m) {
            if(m.big)Box(Modifier.fillMaxWidth().padding(top=if(low)H*.24f else if(wide)max(H*.21f,232.dp) else H*.21f),Alignment.TopCenter) {Big(m,if(low)44f else 58f)}
            else Word(m.lines.joinToString(" "),18f,5f,Modifier.align(Alignment.TopCenter).padding(top=if(low)74.dp else if(wide)206.dp else 160.dp)
                .semantics {liveRegion=LiveRegionMode.Polite},m.color)
        }
        // out of Kubb 99, the end shows at once: the place is final. The others race on behind it
    }
    if(told.view.isMany && g.pitch==null && s.mode!=Session.Mode.REPLAY && s.mode!=Session.Mode.WATCH && told.player!=null && !told.lane(told.me).isNull("out")) {
        LaunchedEffect(told) {s.rush()}
        RaceEnd(g,early=true)
    } else if(s.raceHeld && g.page==Page.BOARD)Held(s)}
}
/** The race's clock: this lane's own time once it has finished; a replay's, the view's. */
private val Session.raceClock get()=if(mode==Session.Mode.REPLAY)variant.optLong("at") else if(kind=="over")variant.optLong("decided",raceTime) else raceTime

@Composable private fun Big(m:RaceTold.Moment,size:Float) {
    val still=LocalStill.current
    val at=remember {Animatable(0f)}
    LaunchedEffect(Unit) {at.animateTo(1f,tween(1100,easing=EaseOut))}
    Column(Modifier.graphicsLayer {
        if(!still) {
            val t=at.value
            fun mix(a:Float,b:Float,f:Float)=a+(b-a)*f.coerceIn(0f,1f)
            alpha=if(t<.14f)t/.14f else mix(1f,0f,(t-.78f)/.22f)
            val k=if(t<.14f)mix(.5f,1.08f,t/.14f) else mix(1.08f,1f,(t-.14f)/.1f)
            scaleX=k;scaleY=k
            translationY=-24*density*((t-.78f)/.22f).coerceIn(0f,1f)
        }
    }.semantics(mergeDescendants=true) {liveRegion=LiveRegionMode.Polite},Arrangement.spacedBy(4.dp),Alignment.CenterHorizontally) {
        m.lines.forEachIndexed {i,t->Word(t,if(i==0)size else size*.7f,9f,color=m.color)}
    }
}
/** The count to GO: on your marks, then 3, 2, 1, GO. */
@NonSkippableComposable
@Composable private fun BoxScope.Count(told:RaceTold,low:Boolean,H:Dp) {
    val tx=LocalPhrases.current
    val v=told.view
    val t=told.clock
    val ready=v.str("phase")=="ready"
    if(!ready && t>=0 && !(told.counted && t<900))return
    val span=v.optLong("countdown",3000).coerceAtLeast(1)
    val n=if(ready)0 else if(t>=0)4 else (floor((t+span).toDouble()/span*3).toInt()+1).coerceIn(1,3)
    val still=LocalStill.current
    Box(Modifier.fillMaxWidth().height(H*(if(low).8f else .6f)),Alignment.Center) {
        key(n) {
            val at=remember {Animatable(0f)}
            LaunchedEffect(Unit) {at.animateTo(1f,if(n==4)tween(600,easing=CubicBezierEasing(.2f,1.6f,.4f,1f)) else tween(250,easing=EaseOut))}
            Word(if(n==0)tx("On your marks") else if(n==4)tx("GO") else "${4-n}",if(n==0)30f else if(low)84f else 120f,if(n==0)6f else 12f,
                Modifier.graphicsLayer {
                    if(still || n==0)return@graphicsLayer
                    val k=if(n==4).4f+.6f*at.value else 1.5f-.5f*at.value
                    scaleX=k;scaleY=k;alpha=(if(n==4)at.value*2 else .2f+.8f*at.value).coerceIn(0f,1f)
                }.semantics {liveRegion=LiveRegionMode.Assertive},
                if(n==0)SP_PAPER else if(n==4)SP_AHEAD else Color(0xfff25c54))
        }
    }
}
/** A race against the computer, held while the app was away. */
@Composable private fun Held(s:Session) {
    val tx=LocalPhrases.current
    val go=remember {FocusRequester()}
    LaunchedEffect(Unit) {runCatching {go.requestFocus()}}
    Column(Modifier.fillMaxSize().background(SP_INK.copy(.6f)).pointerInput(Unit) {detectTapGestures {}},
        Arrangement.spacedBy(18.dp,Alignment.CenterVertically),Alignment.CenterHorizontally) {
        Word(tx("Paused"),44f,8f,Modifier.semantics {heading()})
        Pill(tx("Go on"),"race-go-on",Modifier.focusRequester(go)) {s.goOn()}
    }
}
/** The race's own button: a gold pill with an ink edge. */
@Composable internal fun Pill(t:String,id:String,mod:Modifier=Modifier,low:Boolean=false,enabled:Boolean=true,go:()->Unit) {
    val shape=RoundedCornerShape(30.dp)
    Box(mod.widthIn(min=220.dp).height(if(low)52.dp else 60.dp).alpha(if(enabled)1f else .6f).press(enabled,id,go).drawBehind {
        val o=4.dp.toPx()
        drawRoundRect(SP_INK,Offset(o,o),size,CornerRadius(30.dp.toPx()))
    }.background(SP_ME,shape).border(4.dp,SP_INK,shape).padding(horizontal=28.dp),Alignment.Center) {
        Text(t.uppercase(LocalPhrases.current.locale),fontFamily=Head,fontSize=(if(low)28 else 32).sp,lineHeight=(if(low)29 else 33).sp,color=SP_INK,maxLines=1)
    }
}

// ---------- King Race

/** How tall King Race's clock and gap line stand on an upright screen: the map goes under them. */
/** Where a throw's words begin under a race on a wide screen; 0 outside one. */
internal fun Game.raceTop(w:Dp,h:Dp)=when {
    !session.gameMode.race -> 0.dp
    h<=500.dp -> 84.dp
    session.variant.isMany && w>=1280.dp && h>=780.dp -> 290.dp
    session.variant.isMany && w>=900.dp && h>=560.dp -> 226.dp
    else -> 206.dp
}
internal fun raceClock(w:Dp)=(w.value*.15f).coerceIn(50f,78f)

@NonSkippableComposable
@Composable private fun BoxScope.KingTop(told:RaceTold,words:RaceWords,W:Dp,tall:Boolean,low:Boolean,wide:Boolean,menu:Dp) {
    val tx=LocalPhrases.current
    val v=told.view
    val me=told.me
    val other=v.laneIds().firstOrNull {it!=me} ?: "B"
    val mine=told.lane(me);val theirs=told.lane(other)
    val kubbs=v.optInt("kubbs",5)
    val phase=v.str("phase")
    val done=!mine.isNull("time") && told.clock>=mine.optLong("time")
    val clock:@Composable ()->Unit={
        val size=if(low)50f else if(wide)84f else raceClock(W)
        Word(words.clock(if(done)mine.optLong("time") else max(0,told.clock)),size,if(low)7f else 8f,Modifier.clearAndSetSemantics {},if(done)SP_ME else SP_PAPER)
    }
    val photo=phase=="photo"
    val at=if(photo || phase=="race" && Races.progress(mine,kubbs)+Races.progress(theirs,kubbs)>0)words.standing(mine,theirs,kubbs) else null
    val gap:@Composable ()->Unit={
        val still=LocalStill.current
        val blink=if(photo && !still)rememberInfiniteTransition("Photo").animateFloat(1f,.35f,infiniteRepeatable(keyframes {durationMillis=1000;1f at 0;1f at 499;.35f at 500;.35f at 999}),"Blink") else null
        val size=if(low)15f else 20f
        Box(Modifier.heightIn(min=size.dp).graphicsLayer {alpha=blink?.value ?: 1f}.semantics {liveRegion=LiveRegionMode.Polite}) {
            if(at!=null)Word(if(photo)tx("Photo finish") else at.words,size,if(low)4f else 5f,color=if(photo)SP_ME else if(at.lead>0)SP_AHEAD else if(at.lead<0)SP_BEHIND else SP_PAPER)
        }
    }
    val lanes:@Composable ()->Unit={
        val names=listOf(if(told.player==me)tx("You") else words.name(me),words.name(other))
        val rows=listOf(mine,theirs)
        val h=listOf(if(wide)35.dp else 26.dp,if(wide)27.dp else 19.dp)
        val type=listOf(if(wide)20f else 16f,14f)
        @Composable fun cells(align:Alignment.Horizontal,content:@Composable (Int)->Unit)=Column(horizontalAlignment=align,verticalArrangement=Arrangement.spacedBy(3.dp)) {
            repeat(2) {i->Box(Modifier.height(h[i]),Alignment.Center) {content(i)}}
        }
        fun tint(i:Int)=if(rows[i].isNull("out"))SP_PAPER else SP_BEHIND
        Row(Modifier.background(SP_INK.copy(.8f),RoundedCornerShape(12.dp)).padding(10.dp,5.dp)
            .clearAndSetSemantics {contentDescription=rows.indices.joinToString(". ") {words.lane(names[it],rows[it])}},Arrangement.spacedBy(7.dp),Alignment.CenterVertically) {
            cells(Alignment.End) {i->Word(names[i],type[i],if(i==0)5f else 4f,Modifier.widthIn(max=(type[i]*7).dp),tint(i))}
            cells(Alignment.Start) {i->
                Track(rows[i],Races.progress(rows[i],kubbs),if(i==0)SP_ME else SP_THEM,
                    if(i==0)(if(wide)DpSize(18.dp,33.dp) else DpSize(13.dp,24.dp)) else if(wide)DpSize(14.dp,25.dp) else DpSize(10.dp,18.dp),
                    if(i==0)(if(wide)DpSize(26.dp,35.dp) else DpSize(19.dp,26.dp)) else if(wide)DpSize(20.dp,27.dp) else DpSize(14.dp,19.dp))
            }
            cells(Alignment.Start) {i->Batons(rows[i].optInt("batons"),type[i],if(i==0)5f else 4f,if(i==0)DpSize(9.dp,20.dp) else DpSize(7.dp,15.dp),tint(i),(type[i]*1.9f).dp)}
        }
    }
    if(low) {
        // either side of MENU, clear of the map at the left and the throw at the right
        Box(Modifier.width(max(0.dp,menu-56.dp)).padding(top=4.dp),Alignment.TopEnd) {clock()}
        Column(Modifier.padding(start=menu+8.dp,top=4.dp)) {lanes();gap()}
    } else Column(Modifier.align(Alignment.TopCenter).padding(top=if(wide)14.dp else 6.dp),Arrangement.spacedBy(2.dp),Alignment.CenterHorizontally) {
        clock();gap();Spacer(Modifier.height(2.dp));lanes()
    }
}

// ---------- Kubb 99

/** The second game's sizes on this screen. */
private class Fit(val place:Float,val of:Float,val clock:Float,val press:Float,val next:Float,val warn:Float,val tile:Dp?,val tag:Float,val dot:Dp,
    val pip:DpSize,val king:DpSize,val crack:Dp,val slot:DpSize,val digit:Float,val coming:Float,val hit:Float,val plate:Dp?,val gap:Dp,val pad:DpSize)
private val phone=Fit(44f,18f,22f,17f,17f,16f,null,19f,7.dp,DpSize(15.dp,27.dp),DpSize(21.dp,29.dp),17.dp,DpSize(23.dp,25.dp),19f,18f,24f,330.dp,6.dp,DpSize(9.dp,6.dp))
private val small=Fit(44f,18f,22f,17f,17f,16f,33.dp,15f,6.dp,DpSize(11.dp,20.dp),DpSize(16.dp,22.dp),11.dp,DpSize(15.dp,17.dp),13f,14f,19f,null,3.dp,DpSize(8.dp,4.dp))
private val large=Fit(64f,26f,32f,22f,17f,21f,44.dp,19f,8.dp,DpSize(13.dp,24.dp),DpSize(16.dp,22.dp),11.dp,DpSize(15.dp,17.dp),13f,17f,26f,null,3.dp,DpSize(8.dp,4.dp))
private val huge=Fit(72f,30f,38f,24f,24f,21f,60.dp,26f,10.dp,DpSize(19.dp,34.dp),DpSize(26.dp,36.dp),22.dp,DpSize(32.dp,34.dp),25f,24f,32f,456.dp,8.dp,DpSize(12.dp,8.dp))

@NonSkippableComposable
@Composable private fun BoxScope.ManyTop(g:Game,told:RaceTold,words:RaceWords,tips:RaceTips,W:Dp,H:Dp,tall:Boolean,low:Boolean,wide:Boolean,menu:Dp) {
    val tx=LocalPhrases.current
    val v=told.view
    val me=told.me
    val mine=told.lane(me)
    // the lane raced in here: null for a watcher; a player who is out watches the others too
    val own=told.player
    val watch=told.watching
    val gone=watch && own!=null
    val due=told.due()
    val t=told.clock
    val danger=if(gone)2 else Races.danger(v,me,due)
    val tint=if(watch)rgb(Races.colour(v,me,own)) else SP_ME
    val who=if(watch)words.short(v,me,own) else tx("You")
    val fit=if(tall)phone else if(wide && W>=1280.dp && H>=780.dp)huge else if(wide)large else small
    val still=LocalStill.current
    val flash=if(still)null else rememberInfiniteTransition("Race").animateFloat(0f,1f,infiniteRepeatable(tween(450,easing=EaseInOut),RepeatMode.Reverse),"Flash")
    val place:@Composable ()->Unit={
        Row(horizontalArrangement=Arrangement.spacedBy(10.dp),verticalAlignment=Alignment.CenterVertically) {
            Row(Modifier.clearAndSetSemantics {contentDescription=words.manyLane(who,mine,v.cracksOut)},Arrangement.spacedBy(4.dp)) {
                if(own!=null)Word(words.ordinal(v.lane(own).optInt("place",1)),if(low)min(fit.place,36f) else fit.place,7f,Modifier.alignByBaseline(),if(danger>0)SP_BEHIND else SP_ME)
                if(own!=null)Word(tx("of {0}",v.laneIds().size),fit.of,5f,Modifier.alignByBaseline())
            }
            Column(verticalArrangement=Arrangement.spacedBy(2.dp)) {
                Word(words.clock(max(0,t)),fit.clock,5f,Modifier.clearAndSetSemantics {})
                if(danger==0) {
                    val (now,next)=words.pressure(v,t)
                    val level=v.child("many").optInt("pressure",1)
                    Row(horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                        Word(now,fit.press,5f,Modifier.alignByBaseline(),if(level>=3)SP_BEHIND else if(level==2)SP_ME else SP_PAPER)
                        if(next.isNotEmpty())Word(next,fit.next,4f,Modifier.alignByBaseline())
                    }
                } else Text(tx(if(gone)"You're out" else if(danger==2)"Last crack coming" else "One crack left"),Modifier.drawBehind {
                    drawRoundRect(lerp(Color(0xffc62f22),SP_INK,if(danger==2 && !gone)flash?.value ?: 0f else 0f),cornerRadius=CornerRadius(4.dp.toPx()))
                }.padding(7.dp,3.dp).semantics {liveRegion=LiveRegionMode.Polite},fontFamily=Head,fontSize=fit.warn.sp,lineHeight=(fit.warn+1).sp,letterSpacing=.02.em,color=Color.White,maxLines=1)
            }
        }
    }
    val tiles:@Composable (Modifier)->Unit={mod->
        val hit=Races.lastHit(v,me)?.str("to")
        val at=Races.attackers(v,me,t)
        val names=W>=600.dp && H>500.dp
        val room=if(own!=null || !wide)fit.tile else if(W>=1800.dp && H>=900.dp)156.dp else if(W>=1280.dp && H>=780.dp)108.dp else 88.dp
        val small=if(room==156.dp)20f else if(wide && W>=1280.dp && H>=780.dp)13f else if(wide)12f else 11f
        val count=if(own!=null || !wide)11f else max(15f,small)
        Row(mod,Arrangement.spacedBy(3.dp)) {
            for(id in told.tiles)key(id) {
                val l=v.lane(id)
                val inn=l.isIn
                val shape=RoundedCornerShape(4.dp)
                val away=inn && g.session.laneAway(id)
                Column((if(room==null)Modifier.weight(1f) else Modifier.width(if(low && W<=700.dp)22.dp else room))
                    .then(if(watch && id==me)Modifier.drawBehind {
                        val o=3.dp.toPx();drawRoundRect(SP_ME,Offset(-o,-o),Size(size.width+2*o,size.height+2*o),CornerRadius(7.dp.toPx()))
                    } else Modifier)
                    .then(if(inn && id==hit)Modifier.border(2.dp,SP_PAPER,shape).padding(2.dp) else Modifier).alpha(if(inn)1f else .5f).clip(shape)
                    .drawBehind {drawRect(if(id in at)lerp(SP_SLATE,SP_BEHIND,flash?.value ?: 1f) else SP_SLATE)}
                    .drawWithContent {drawContent();if(!inn)drawLine(Color.White,Offset(0f,size.height),Offset(size.width,0f),3.dp.toPx())}
                    .clearAndSetSemantics {contentDescription=words.manyLane(words.short(v,id),l,v.cracksOut)},horizontalAlignment=Alignment.CenterHorizontally) {
                    Text(Races.tag(l,id),Modifier.fillMaxWidth().background(if(inn)rgb(Races.colour(v,id,own)) else Color(0xff6b7280)).alpha(if(away).55f else 1f),
                        style=TextStyle(fontFamily=Head,fontSize=fit.tag.sp,lineHeight=(fit.tag+3).sp,textAlign=TextAlign.Center,shadow=Shadow(SP_INK,Offset(0f,1.5f),4f)),color=Color.White,maxLines=1)
                    val line=TextStyle(fontFamily=Body,fontWeight=FontWeight.Bold,textAlign=TextAlign.Center,color=Color.White,fontFeatureSettings="tnum")
                    if(names && (!l.optBoolean("cpu") || own==null && wide))Text(words.short(v,id,own),Modifier.padding(horizontal=3.dp),style=line.copy(fontSize=small.sp,lineHeight=(small*1.35f).sp),maxLines=1,overflow=TextOverflow.Ellipsis)
                    Dots(l.optInt("cracks"),v.cracksOut,if(low && W<=700.dp)5.dp else fit.dot,1.2.dp,Modifier.padding(vertical=3.dp),3.dp)
                    // its field, and its place once it is out, for somebody watching; and whose person has gone
                    if(away || watch && !low)Text(if(away)tx("away") else if(inn)"${l.items("field").size}/${v.fieldMax}" else if(l.isNull("place"))"" else words.ordinal(l.optInt("place")),
                        Modifier.padding(bottom=2.dp),style=line.copy(fontSize=count.sp,lineHeight=(count*1.3f).sp),maxLines=1,softWrap=false)
                }
            }
        }
    }
    val over=told.cracking()
    val field=mine.items("field").size
    val next=Races.next(v,mine,due)
    val bad=over!=null || next.crack
    val plate:@Composable (Modifier)->Unit={mod->
        val (line,more)=when {
            !mine.isNull("out") -> tx("Out") to ""
            over!=null -> tx(if(over.second)"Cracked!" else "Too full!") to ""
            else -> words.coming(v,mine,due).let {(a,b)->a.ifEmpty {if(field>=v.fieldMax)tx("Full!") else tx("{0} of {1}",field,v.fieldMax)} to b}
        }
        val soon=if(bad || field>=v.fieldMax)SP_BEHIND else if(next.lands>0 || next.air>0)SP_ME else SP_PAPER
        val pips:@Composable ()->Unit={Track(mine,Races.down(mine),tint,fit.pip,fit.king)}
        val cracks:@Composable ()->Unit={Dots(if(over!=null && !over.second)over.first.cracks else mine.optInt("cracks"),v.cracksOut,fit.crack,if(fit.crack>15.dp)2.5.dp else 2.dp,Modifier,if(fit.crack>15.dp)5.dp else 3.dp)}
        val slots:@Composable ()->Unit={
            val stand=over?.first?.field ?: mine.items("field").map {it.str("from")}
            val kubbs=(stand.map {it to true}+(if(over!=null)emptyList() else Races.waiting(mine).take(next.lands).map {it to false})).take(v.fieldMax)
            Row(horizontalArrangement=Arrangement.spacedBy(if(fit.slot.width>30.dp)4.dp else if(fit.slot.width>20.dp)3.dp else 2.dp)) {
                repeat(v.fieldMax) {i->
                    val k=kubbs.getOrNull(i)
                    val c=k?.let {rgb(Races.colour(v,it.first,own))}
                    val shape=RoundedCornerShape(3.dp)
                    Box(Modifier.size(if(low && W<=700.dp)DpSize(12.dp,fit.slot.height) else fit.slot).then(when {
                        c==null -> Modifier.background(SP_PAPER.copy(.14f),shape)
                        k.second -> Modifier.background(c,shape)
                        else -> Modifier.graphicsLayer {alpha=1-.65f*(flash?.value ?: 0f)}.border(2.dp,c,shape)
                    }),Alignment.Center) {
                        if(k!=null)Text(Races.tag(v.lane(k.first),k.first),style=TextStyle(fontFamily=Head,fontSize=fit.digit.sp,lineHeight=(fit.digit+1).sp,shadow=Shadow(SP_INK,Offset.Zero,4f)),color=Color.White,maxLines=1,softWrap=false)
                    }
                }
            }
        }
        val coming:@Composable (Modifier)->Unit={m->
            // (a phone held sideways has room for "Next" alone)
            val said=if(low && next.lands>0 && over==null && tx.language=="en")line.replace(" throw:",":") else line
            Column(m.semantics {liveRegion=LiveRegionMode.Polite},horizontalAlignment=if(fit.plate!=null)Alignment.End else Alignment.Start) {
                FitWord(said,fit.coming,4f,soon)
                if(more.isNotEmpty())FitWord(more,max(11f,fit.coming*.68f),3f,SP_PAPER)
            }
        }
        val color=if(bad)Color(0xff6e1a12) else SP_SLATE
        val rim=if(bad || field>=v.fieldMax)SP_BEHIND else if(field==v.fieldMax-1)Color(0xfff2a51a) else tint
        val box=mod.alpha(if(mine.isNull("out"))1f else .6f).clip(RoundedCornerShape(4.dp)).background(color).drawBehind {
            val r=3.dp.toPx();drawRect(rim,Offset(0f,size.height-r),Size(size.width,r))
        }.padding(fit.pad.width,fit.pad.height).padding(bottom=3.dp)
        if(low)Row(box,Arrangement.spacedBy(8.dp),Alignment.CenterVertically) {
            if(W>700.dp)pips()
            cracks();slots();coming(Modifier.weight(1f,false))
        } else Column(box,Arrangement.spacedBy(fit.gap)) {
            val row=if(fit.plate!=null)Modifier.fillMaxWidth() else Modifier
            val space=if(fit.plate!=null)Arrangement.SpaceBetween else Arrangement.spacedBy(7.dp)
            if(watch)Word(who,if(fit===huge)32f else if(wide)26f else 20f,4f)
            Row(row,space,Alignment.CenterVertically) {pips();cracks()}
            Row(row,space,Alignment.CenterVertically) {slots();coming(Modifier.padding(start=if(fit.plate!=null)7.dp else 0.dp).weight(1f,false))}
        }
    }
    val call=told.call
    val tip=tips.at(v,if(watch)null else own,due,t,t>1200 && call==null && !g.session.paused,tx)
    val hit:@Composable ()->Unit={
        Box(Modifier.heightIn(min=(fit.hit+2).dp),Alignment.CenterStart) {
            if(call!=null)key(call) {Hit(call,fit.hit,flash==null)}
        }
    }
    val advice:@Composable (Modifier)->Unit={mod->
        if(tip.isNotEmpty())Text(tip,mod.background(SP_INK.copy(.88f),RoundedCornerShape(12.dp)).padding(if(low)9.dp else 11.dp,if(low)4.dp else 6.dp).semantics {liveRegion=LiveRegionMode.Polite},
            fontFamily=Body,fontWeight=FontWeight.SemiBold,fontSize=(if(low)13 else if(wide)16 else 14).sp,lineHeight=(if(low)16 else if(wide)20 else 18).sp,color=SP_PAPER)
    }
    when {
        tall -> Column(Modifier.padding(start=8.dp,top=6.dp).width(min(330.dp,W-mapWidth()-28.dp)),Arrangement.spacedBy(4.dp)) {
            place();tiles(Modifier.fillMaxWidth());plate(Modifier.fillMaxWidth())
            if(tip.isEmpty())hit() else advice(Modifier.widthIn(max=300.dp))
        }
        // the rivals and the plate on one side of MENU, the place and the callout on the other
        low -> {
            val left=mapWidth()+20.dp
            Column(Modifier.padding(start=left,top=8.dp).width(max(0.dp,menu-56.dp-left)),Arrangement.spacedBy(5.dp)) {tiles(Modifier);plate(Modifier);advice(Modifier.widthIn(max=300.dp))}
            Column(Modifier.padding(start=menu+12.dp,top=6.dp),Arrangement.spacedBy(3.dp)) {place();hit()}
        }
        wide -> Column(Modifier.align(if(g.drawing.left)Alignment.TopEnd else Alignment.TopStart).padding(top=12.dp).width(if(own==null)W else W-280.dp),Arrangement.spacedBy(6.dp),Alignment.CenterHorizontally) {
            place();tiles(Modifier);plate(fit.plate?.let {Modifier.width(it)} ?: Modifier)
            if(tip.isEmpty())hit() else advice(Modifier.widthIn(max=420.dp))
        }
        else -> Column(Modifier.padding(start=menu+12.dp,top=6.dp),Arrangement.spacedBy(4.dp)) {
            place();tiles(Modifier);plate(Modifier)
            if(tip.isEmpty())hit() else advice(Modifier.widthIn(max=300.dp))
        }
    }
}
@Composable private fun Dots(n:Int,of:Int,size:Dp,edge:Dp,mod:Modifier,gap:Dp)=Row(mod,Arrangement.spacedBy(gap)) {
    repeat(of) {i->Box(Modifier.size(size).then(if(i<n)Modifier.background(SP_BEHIND,CircleShape) else Modifier.border(edge,SP_PAPER,CircleShape)))}
}
/** One callout: two or three with one baton, or kubbs blocked, jumps out. */
@Composable private fun Hit(c:Callout,size:Float,still:Boolean) {
    val jump=c.kind=="multi" || c.kind=="block"
    val at=remember {Animatable(if(still)1f else 0f)}
    LaunchedEffect(Unit) {at.animateTo(1f,if(jump)tween(450,easing=CubicBezierEasing(.2f,1.6f,.4f,1f)) else tween(300,easing=EaseOut))}
    FitWord(c.text,size,5f,when(c.kind) {"good"->SP_AHEAD;"bad"->SP_BEHIND;"clear","block","multi"->SP_ME;else->SP_PAPER},Modifier.graphicsLayer {
        val t=at.value
        if(jump) {transformOrigin=TransformOrigin(0f,.5f);scaleX=1.7f-.7f*t;scaleY=scaleX}
        else {translationX=-6*density*(1-t);alpha=t.coerceIn(0f,1f)}
    }.semantics {liveRegion=LiveRegionMode.Polite})
}
