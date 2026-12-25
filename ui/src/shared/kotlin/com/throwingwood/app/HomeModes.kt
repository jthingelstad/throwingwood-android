package com.throwingwood.app

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.focus.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import com.throwingwood.engine.*
import com.throwingwood.pitch.*
import kotlin.math.*

/** The modes on Home, as the web has them (src/ui/look/modes.jsx, each mode's `home` and `line`,
 * docs/MODES.md "Home"): Kubb first, and Speed Kubb's two games as one mode. */
enum class HomeMode(val games:List<KubbMode>,val title:String,val line:String,val about:String,val base:Long,
                    val place:String="",val placeLine:String?=null,val go:String="Play",val hello:String?=null) {
    KUBB(listOf(KubbMode.KUBB),"Kubb","The standard game","Scenes, wind and stacking.",0xff7ca838),
    BASEBALL(listOf(KubbMode.BASEBALL),"Baseball Kubb","Innings and runs","Six to nine innings. Every base kubb is a run.",
        0xffd8753e,"Ballpark",go="PLAY BALL",hello="Play ball!"),
    POWER(listOf(KubbMode.POWER),"Power Kubb","Earn power, spend it",
        "Every kubb you topple earns power. Spend it on a move for your next baton.",0xff75424d,"The Forge","Kubb with power"),
    SPEED(listOf(KubbMode.SPEED,KubbMode.MANY),"Speed Kubb","Race to the king",
        "Race the other player down your own pitch: five kubbs, then the king.",0xfff1c785,"Speedway","King Race or Kubb 99");
    val id=name.lowercase()
    companion object {
        fun of(mode:KubbMode)=entries.first {mode in it.games}
        /** The one [by] places on, round the end. */
        fun beside(all:List<HomeMode>,at:HomeMode,by:Int)=all[(all.indexOf(at)+by).mod(all.size)]
    }
}

/** What Home offers, Kubb first. One only its game under way keeps here is RESUME. */
fun Game.homeModes():List<Pair<HomeMode,Offer>> {
    val offers=offers().toMap()
    if(offers.isEmpty())return emptyList()
    return HomeMode.entries.mapNotNull {home->
        if(home==HomeMode.KUBB)return@mapNotNull home to Offer.OPEN
        val here=home.games.mapNotNull {mode->offers[mode]?.let {mode to it}}
        when {
            here.isEmpty() -> null
            here.any {it.second==Offer.OPEN && mayStart(it.first)} -> home to Offer.OPEN
            here.any {it.second!=Offer.LOCKED} -> home to Offer.RESUME
            else -> home to Offer.LOCKED
        }
    }
}
/** The mode Home shows: the picked one while it is offered, else Kubb. */
val Game.homeMode get()=localGames?.home?.takeIf {at-> homeModes().any {it.first==at}} ?: HomeMode.KUBB
internal fun Game.offer(mode:HomeMode)=homeModes().firstOrNull {it.first==mode}?.second ?: Offer.OPEN
/** The mode whose own Games stand in Pitches' place, or null in Kubb and for a locked one. */
val Game.modeWithGames get()=homeMode.takeIf {it!=HomeMode.KUBB && offer(it)!=Offer.LOCKED}
/** Home in [mode]; one the player may open is there again the next time. */
fun Game.pick(mode:HomeMode) { localGames?.show(mode,keep=offer(mode)!=Offer.LOCKED) }
internal fun Game.beta(mode:HomeMode)=mode==HomeMode.POWER || mode.games.any {localGames?.public?.beta(it)==true}

/** The pages that open over Home, which stays behind them and takes no press. */
internal val homeOver=setOf(Page.MODES,Page.LEVELS,Page.HOW)
internal val LocalInert=staticCompositionLocalOf { false }

/** The computer's level in [mode], and the one picked for its next game. */
fun Game.levelIn(mode:KubbMode)=localGames?.level(mode) ?: "beginner"
fun Game.pickLevel(mode:KubbMode,level:String) { localGames?.setLevel(mode,level) }

/** PLAY in a mode: its kept game, or the card that starts a new one. */
fun Game.playHome(mode:HomeMode) {
    val games=checkNotNull(localGames)
    val kept=mode.games.firstOrNull(games::saved)
    val last=mode.games.firstNotNullOfOrNull {m->lastMode(m)?.let {m to it}}
    when {
        offer(mode)!=Offer.RESUME -> { games.selection=kept ?: mode.games.first();push(Page.BASEBALL) }
        kept!=null -> startMode(kept,true)
        last!=null -> runTask { openInvitation(last.second,requireMode=last.first) }
    }
}

// ---------- the scenery ----------

private val dim=Color(0xff211b1b).copy(alpha=.38f)
/** The mode's own picture behind Home, dimmed (modes.css `.lk-scenery`): the whole window, or on a
 * tall one its top 69 %, fading into the mode's colour. One fades in over the one before. */
@Composable internal fun HomeScenery(mode:HomeMode,modifier:Modifier=Modifier) {
    val still=LocalStill.current
    var below by remember { mutableStateOf(mode) }
    val fade=remember(mode) { Animatable(if(still || below==mode)1f else 0f) }
    LaunchedEffect(mode) { fade.animateTo(1f,tween(350,easing=LinearEasing));below=mode }
    Box(modifier.clearAndSetSemantics {}) {
        if(below!=mode)SceneryLayer(below,Modifier.fillMaxSize())
        key(mode) { SceneryLayer(mode,Modifier.fillMaxSize().graphicsLayer {alpha=fade.value}) }
    }
}
@Composable private fun SceneryLayer(mode:HomeMode,modifier:Modifier) {
    val base=Color(mode.base)
    BoxWithConstraints(modifier.toned(.8f).background(base)) {
        val tall=maxHeight>=maxWidth
        Art("modes/${mode.id}-home.webp",Modifier.fillMaxWidth().fillMaxHeight(if(tall).69f else 1f),scale=ContentScale.Crop)
        if(tall)Box(Modifier.fillMaxSize().background(Brush.verticalGradient(.59f to base.copy(alpha=0f),.69f to base)))
    }
    Box(modifier.background(dim))
}
/** The content with its colours this strong, and [alpha]. */
internal fun Modifier.toned(saturation:Float,alpha:Float=1f):Modifier {
    val paint=Paint().apply {
        colorFilter=ColorFilter.colorMatrix(ColorMatrix().apply {setToSaturation(saturation)})
        this.alpha=alpha
    }
    return drawWithContent {
        drawIntoCanvas {
            it.saveLayer(Rect(Offset.Zero,size),paint)
            drawContent()
            it.restore()
        }
    }
}

// ---------- the carousel ----------

/** Left and right, while this has the focus, are [step]'s and not the focus's. */
@Composable private fun Modifier.sideways(step:(Int)->Unit):Modifier {
    val controls=LocalControls.current
    val current by rememberUpdatedState(step)
    val me=remember { {by:Int->current(by)} }
    DisposableEffect(controls) { onDispose { if(controls?.sideways===me)controls.sideways=null } }
    return onFocusChanged {
        if(it.hasFocus)controls?.sideways=me else if(controls?.sideways===me)controls.sideways=null
    }.onPreviewKeyEvent {
        val by=when(it.key) {Key.DirectionLeft->-1;Key.DirectionRight->1;else->0}
        if(by==0)false else {
            if(it.type==KeyEventType.KeyDown)me(by)
            true
        }
    }
}

private data class HeroSize(val art:Dp,val name:Int,val line:Int,val arrow:DpSize,val chevron:DpSize)

/** The chosen mode's picture, name and line, with an arrow either side. A swipe, the arrows, and
 * left and right on a keyboard or a controller change it; a press opens every mode. */
@Composable private fun ModeCarousel(g:Game,size:HeroSize,modifier:Modifier=Modifier) {
    val tx=LocalPhrases.current
    val all=g.homeModes().map {it.first}
    val at=g.homeMode
    val locked=g.offer(at)==Offer.LOCKED
    var from by remember { mutableIntStateOf(0) }
    fun step(by:Int) { from=by;g.pick(HomeMode.beside(all,g.homeMode,by)) }
    val swipe by rememberUpdatedState(::step)
    val inert=LocalInert.current
    Row(modifier.then(if(inert)Modifier else Modifier.pointerInput(Unit) {
        var start=Offset.Zero
        var end=Offset.Zero
        detectHorizontalDragGestures(onDragStart={start=it;end=it},onDragEnd={
            val way=end-start
            if(abs(way.x)>=40.dp.toPx() && abs(way.x)>=abs(way.y))swipe(if(way.x<0)1 else -1)
        }) {change,_-> end=change.position;change.consume() }
    }),Arrangement.SpaceBetween,Alignment.CenterVertically) {
        Arrow(-1,size,tx("Previous mode: {0}",HomeMode.beside(all,at,-1).title)) {step(-1)}
        val words=tx("{0}. Show all modes",at.title)+if(locked)". "+tx(LOCKED) else ""
        // one control whatever it shows, so the focus stays on it from mode to mode
        Box(Modifier.weight(1f).sideways(::step).press(id="modes") {g.push(Page.MODES)}
            .semantics(mergeDescendants=true) {contentDescription=words},Alignment.Center) {
            key(at) { Hero(at,locked,from,size,Modifier.clearAndSetSemantics {}) }
        }
        Arrow(1,size,tx("Next mode: {0}",HomeMode.beside(all,at,1).title)) {step(1)}
    }
}
@Composable private fun Arrow(way:Int,size:HeroSize,words:String,onClick:()->Unit) {
    val ink=Ink;val paper=Paper
    val path=remember(way) { PathParser().parsePathString(if(way<0)"M22 8 8 36l14 28" else "M10 8l14 28-14 28").toPath() }
    // the picture between them takes the focus, and left and right there do the same
    Box(Modifier.size(size.arrow).focusProperties {canFocus=false}.press(id="modes-"+if(way<0)"prev" else "next",onClick=onClick)
        .semantics {contentDescription=words},Alignment.Center) {
        Canvas(Modifier.size(size.chevron)) {
            val u=min(this.size.width/34,this.size.height/74)
            translate((this.size.width-34*u)/2,(this.size.height-74*u)/2) { scale(u,u,Offset.Zero) {
                val wide=Stroke(13f,cap=StrokeCap.Round,join=StrokeJoin.Round)
                translate(2f,2f) { drawPath(path,ink,style=wide) }
                drawPath(path,ink,style=wide)
                drawPath(path,paper,style=Stroke(7f,cap=StrokeCap.Round,join=StrokeJoin.Round))
            } }
        }
    }
}
@Composable private fun Hero(mode:HomeMode,locked:Boolean,from:Int,size:HeroSize,modifier:Modifier) {
    val still=LocalStill.current || LocalInert.current
    val slide=remember { Animatable(if(from==0 || still)0f else from.toFloat()) }
    LaunchedEffect(Unit) { slide.animateTo(0f,tween(400,easing=CubicBezierEasing(.2f,.8f,.2f,1f))) }
    val float=if(still)null else rememberInfiniteTransition("Mode").animateFloat(0f,-6f,
        infiniteRepeatable(tween(2250,easing=EaseInOut),RepeatMode.Reverse),"Float")
    val across=with(LocalDensity.current) { 1000.dp.toPx() }
    Column(Modifier.graphicsLayer {translationX=slide.value*across}.then(modifier),horizontalAlignment=Alignment.CenterHorizontally) {
        ModeArt(mode,locked,Modifier.width(size.art),Modifier.graphicsLayer {translationY=(float?.value ?: 0f)*density})
        FixedType(1.15f) { CenterPop(mode.title,size.name) }
        Outlined(LocalPhrases.current(mode.line),size.line,Modifier.padding(top=6.dp))
    }
}
/** The picture, faded with a lock at its foot while the mode is locked. */
@Composable private fun ModeArt(mode:HomeMode,locked:Boolean,modifier:Modifier,moving:Modifier=Modifier) {
    Box(modifier,Alignment.BottomCenter) {
        Art("modes/${mode.id}.webp",Modifier.fillMaxWidth().aspectRatio(4f/3).then(moving)
            .then(if(locked)Modifier.toned(.1f,.8f) else Modifier))
        if(locked)Box(Modifier.padding(bottom=3.dp).outline(Paper,12).padding(8.dp,6.dp)) { Lock(26.dp,31.dp) }
    }
}
/** PopTitle as wide as its words, in the middle. */
@Composable private fun CenterPop(t:String,size:Int) {
    val edge=with(LocalDensity.current) {5.5.dp.toPx()}
    val style=TextStyle(fontFamily=Head,fontSize=size.sp,lineHeight=(size*1.1f).sp,textAlign=TextAlign.Center)
    val ink=Ink
    Box(contentAlignment=Alignment.Center) {
        for(at in listOf(DpOffset(2.dp,3.dp),DpOffset.Zero))
            Text(t,Modifier.offset(at.x,at.y).clearAndSetSemantics {},color=ink,style=style.copy(drawStyle=Stroke(edge,join=StrokeJoin.Round)))
        Text(t,color=Paper,style=style)
    }
}
/** Ink on the scenery, with the paper round each letter. */
@Composable private fun Outlined(t:String,size:Int,modifier:Modifier=Modifier) {
    val edge=with(LocalDensity.current) {5.dp.toPx()}
    val style=TextStyle(fontFamily=Body,fontWeight=FontWeight.Bold,fontSize=size.sp,lineHeight=(size*1.3f).sp,textAlign=TextAlign.Center)
    Box(modifier,contentAlignment=Alignment.Center) {
        Text(t,Modifier.clearAndSetSemantics {},color=Paper,style=style.copy(drawStyle=Stroke(edge,join=StrokeJoin.Round)))
        Text(t,color=Ink,style=style)
    }
}

// ---------- Home ----------

/** Home under the top bar: the carousel in the open middle, then the mode's card and its tiles.
 * [screen] is the whole window. The three layouts are the web's: a phone, a phone on its side,
 * and a wide window with the card and the tiles in its lower corners. */
@Composable internal fun HomePage(g:Game,screen:DpSize,modifier:Modifier=Modifier) {
    val mode=g.homeMode
    // one that opens while it is looked at is the picked one from then on
    val offer=g.offer(mode)
    LaunchedEffect(mode,offer) { if(g.localGames!=null)g.pick(mode) }
    val modes=g.homeModes().isNotEmpty()
    BoxWithConstraints(modifier) {
        val room=maxHeight
        val wide=screen.width>=1100.dp && screen.height>=600.dp && room>=500.dp && LocalDensity.current.fontScale<=1.3f
        val side=!wide && screen.height<=480.dp && screen.width>=600.dp
        if(wide) {
            val art=minOf(320.dp,screen.height*.36f).let {if(screen.width<1500.dp)minOf(it,(room-424.dp)*4/3) else it}
            val hero=HeroSize(art,60,19,DpSize(72.dp,120.dp),DpSize(40.dp,90.dp))
            Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(40.dp),Arrangement.SpaceBetween,Alignment.Bottom) {
                // right from the card is the tiles, not the picture above and between them
                val (left,right)=remember { List(2) {FocusRequester()} }
                val beside=mode==HomeMode.KUBB || offer==Offer.OPEN
                Box(Modifier.width(420.dp).focusRequester(left).focusGroup()
                    .then(if(beside)Modifier.focusProperties {this.right=right} else Modifier)) {
                    HomeCard(g,mode,true)
                }
                Column(Modifier.width(340.dp).focusRequester(right).focusGroup().focusProperties {this.left=left},gap) { HomeTiles(g,mode,true) }
            }
            PopTitle(g.hello(mode),44,Modifier.padding(start=40.dp,top=20.dp,end=40.dp))
            if(modes)ModeCarousel(g,hero,Modifier.align(Alignment.TopCenter).width(560.dp).layout {measurable,limits->
                val it=measurable.measure(limits.copy(minHeight=0))
                val middle=minOf((room/2-42.dp).toPx(),if(screen.width<1500.dp)(room-254.dp).toPx()-it.height/2f else Float.MAX_VALUE)
                layout(it.width,it.height) { it.place(0,(middle-it.height/2).roundToInt()) }
            })
        } else {
            val hero=HeroSize(minOf(210.dp,screen.height*.26f),if(side)27 else 38,15,
                DpSize(if(side)44.dp else 52.dp,88.dp),DpSize(30.dp,68.dp))
            val main:@Composable ()->Unit={
                Column(verticalArrangement=Arrangement.spacedBy(14.dp)) {
                    HomeCard(g,mode,false)
                    HomeTiles(g,mode,false)
                }
            }
            val scroll=Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
            if(side && modes)Row(scroll.wrapContentWidth().widthIn(max=860.dp).padding(16.dp,8.dp,16.dp,16.dp),
                Arrangement.spacedBy(14.dp),Alignment.Top) {
                ModeCarousel(g,hero,Modifier.weight(5f))
                Box(Modifier.weight(6f)) { main() }
            } else Layout({
                Box(Modifier.widthIn(max=480.dp).fillMaxWidth(),Alignment.Center) {
                    if(modes)ModeCarousel(g,hero,Modifier.fillMaxWidth())
                    else Text(g.hello(mode),Modifier.plateShadow(14,3).outline(Paper,14).padding(16.dp,10.dp),
                        fontFamily=Head,fontSize=22.sp,textAlign=TextAlign.Center)
                }
                Box(Modifier.widthIn(max=480.dp).fillMaxWidth()) { main() }
            },scroll.padding(16.dp,12.dp,16.dp,16.dp)) {children,limits->
                val (top,foot)=children.map {it.measure(Constraints(maxWidth=limits.maxWidth))}
                val between=24.dp.roundToPx()
                val height=max(top.height+between+foot.height,(room-28.dp).roundToPx())
                layout(limits.maxWidth,height) {
                    foot.place((limits.maxWidth-foot.width)/2,height-foot.height)
                    top.place((limits.maxWidth-top.width)/2,(height-foot.height-between-top.height)/2)
                }
            }
        }
    }
}
private fun Game.hello(mode:HomeMode)=mode.hello?.let {phrases(it)} ?:
    if(returning)phrases("Back for more, {0}?",name) else phrases("Hej! Want a game?")

@Composable private fun HomeCard(g:Game,mode:HomeMode,wide:Boolean) {
    val tx=LocalPhrases.current
    val offer=g.offer(mode)
    val beta=mode!=HomeMode.KUBB && offer!=Offer.LOCKED && g.beta(mode)
    Box {
        Column(Modifier.fillMaxWidth().plateShadow(if(wide)14 else 8,5).outline(Paper,if(wide)14 else 8)
            .padding(if(wide)18.dp else 16.dp),Arrangement.spacedBy(12.dp)) {
            if(mode==HomeMode.KUBB) {
                val b=g.backyard
                val bot=b.b.first()
                val versus=if(b.a.isEmpty() && b.b.size==1)tx("· you vs")+" "+tx.bot(bot)
                    else "· "+tx("{0} vs {1}",b.a.size+1,b.b.size)
                CardHead(tx("Backyard"),g.sceneName(b.scene)+" "+versus,{g.push(Page.SETUP)}) {
                    Art("Art/bots/bot-$bot-256.png",Modifier.size(52.dp))
                }
                BigGo(tx(if(g.saveExists)"RESUME" else "PLAY"),"play",wide) {g.play()}
            } else if(offer==Offer.LOCKED) {
                CardHead(tx(mode.place),tx(LOCKED)) {
                    Box(Modifier.size(52.dp).border(3.dp,Ink,CircleShape),Alignment.Center) { Lock(22.dp,26.dp) }
                }
                return@Column
            } else {
                val resume=offer==Offer.RESUME
                val bot=tx("· you vs")+" "+tx.bot(g.localGames!!.level(mode.games.first()))
                val line=if(resume)tx("Your game is waiting") else mode.placeLine?.let {tx(it)+" "+bot}
                    ?: bot.removePrefix("· ").replaceFirstChar {it.uppercase()}
                CardHead(tx(mode.place),line,if(resume)null else ({g.push(Page.LEVELS)})) {
                    Art("modes/${mode.id}-home.webp",Modifier.size(52.dp).clip(CircleShape).border(3.dp,Ink,CircleShape),scale=ContentScale.Crop)
                }
                BigGo(if(resume)tx("RESUME") else tx(mode.go),"mode-play",wide,!g.busy) {g.playHome(mode)}
            }
            ChipLine(g,mode)
        }
        if(beta)Strong(tx("Beta"),Modifier.offset(18.dp,(-15).dp).outline(Paper,6,2).padding(7.dp,2.dp),14)
    }
}
@Composable private fun CardHead(title:String,line:String,change:(()->Unit)?=null,picture:@Composable ()->Unit) {
    // large text has no room for three side by side: words would break inside
    val large=LocalDensity.current.fontScale>1.3f
    val other:@Composable ()->Unit={
        if(change!=null)Box(Modifier.heightIn(min=48.dp).press(id="change",onClick=change),Alignment.Center) {
            Text(LocalPhrases.current("CHANGE"),fontFamily=Head,fontSize=18.sp,color=Ink,textDecoration=TextDecoration.Underline)
        }
    }
    Row(Modifier.fillMaxWidth(),Arrangement.spacedBy(12.dp),Alignment.CenterVertically) {
        picture()
        Column(Modifier.weight(1f)) {
            Text(title,fontFamily=Head,fontSize=24.sp,lineHeight=26.sp,color=Ink)
            Copy(line,color=Muted)
        }
        if(!large)other()
    }
    if(large)other()
}
@Composable internal fun BigGo(words:String,id:String,wide:Boolean=false,enabled:Boolean=true,onClick:()->Unit) {
    Box(Modifier.fillMaxWidth().heightIn(min=if(wide)72.dp else 60.dp).press(enabled,id,onClick).plateShadow(6,5).outline(Gold,6)
        .padding(10.dp,6.dp),Alignment.Center) {
        Text(words.uppercase(),fontFamily=Head,fontSize=(if(wide)34 else 28).sp,lineHeight=(if(wide)36 else 30).sp,
            textAlign=TextAlign.Center,color=LocalSkin.current.onGold)
    }
}
/** The chip games left today, each mode's own count, or what signing in is for. */
@Composable private fun ColumnScope.ChipLine(g:Game,mode:HomeMode) {
    val tx=LocalPhrases.current
    if(g.accounts && !g.signed) {
        Text(tx("Sign in to earn chips and badges"),Modifier.align(Alignment.CenterHorizontally).woodClick {g.push(Page.ACCOUNT)}.padding(8.dp,6.dp),
            fontFamily=Body,fontSize=15.sp,fontWeight=FontWeight.Bold,color=Ink,textAlign=TextAlign.Center,textDecoration=TextDecoration.Underline)
        return
    }
    if(!g.signed)return
    val today=if(mode==HomeMode.KUBB)g.chips.child("today")
        else g.chips.items("modes").firstOrNull {it.str("variant")==mode.id}?.child("today") ?: return
    if(!today.has("of"))return
    val left=(today.optInt("of")-today.optInt("paid")).coerceAtLeast(0)
    Row(Modifier.align(Alignment.CenterHorizontally),Arrangement.spacedBy(8.dp),Alignment.CenterVertically) {
        Chip(22.dp)
        Strong(if(left==0)tx("No more chip games today") else if(left==1)tx("1 more chip game today") else tx("{0} more chip games today",left),
            size=15)
    }
}

/** Lucide 1.91.0 (ISC licence), as the web's tiles: users, target, scroll-text. */
private enum class TileIcon(vararg val paths:String) {
    FRIEND("M16 21v-2a4 4 0 0 0-4-4H6a4 4 0 0 0-4 4v2","M13 7a4 4 0 1 1-8 0a4 4 0 1 1 8 0","M22 21v-2a4 4 0 0 0-3-3.87","M16 3.13a4 4 0 0 1 0 7.75"),
    PRACTICE("M22 12a10 10 0 1 1-20 0a10 10 0 1 1 20 0","M18 12a6 6 0 1 1-12 0a6 6 0 1 1 12 0","M14 12a2 2 0 1 1-4 0a2 2 0 1 1 4 0"),
    WATCH("M2.062 12.348a1 1 0 0 1 0-.696 10.75 10.75 0 0 1 19.876 0 1 1 0 0 1 0 .696 10.75 10.75 0 0 1-19.876 0","M15 12a3 3 0 1 1-6 0a3 3 0 1 1 6 0"),
    HOW("M15 12h-5","M15 8h-5","M19 17V5a2 2 0 0 0-2-2H4",
        "M8 21h12a2 2 0 0 0 2-2v-1a1 1 0 0 0-1-1H11a1 1 0 0 0-1 1v1a2 2 0 1 1-4 0V5a2 2 0 1 0-4 0v2a1 1 0 0 0 1 1h3")
}
@Composable private fun HomeTiles(g:Game,mode:HomeMode,wide:Boolean) {
    val tx=LocalPhrases.current
    val offer=g.offer(mode)
    val tiles=buildList<Triple<TileIcon,Pair<String,String>,()->Unit>> {
        if(mode==HomeMode.KUBB) {
            if(g.friends)add(Triple(TileIcon.FRIEND,"Play a friend" to "Make a pitch, send the link") {g.newPitch()})
            add(Triple(TileIcon.PRACTICE,"Practice" to "Throw at the King alone") {g.practice()})
            add(Triple(TileIcon.WATCH,"Watch bots" to "Sit back and watch a match") {g.watchBots()})
        } else if(offer==Offer.OPEN) {
            if(g.friends)add(Triple(TileIcon.FRIEND,"Play a friend" to "Make a pitch, send the link") {g.modeFriend(mode)})
            add(Triple(TileIcon.HOW,"How it plays" to "What changes from Kubb") {g.push(Page.HOW)})
        }
    }
    val tile:@Composable (Triple<TileIcon,Pair<String,String>,()->Unit>,Modifier)->Unit={(icon,words,go),mod->
        val plate=mod.press(id="tile-"+icon.name.lowercase(),onClick=go).plateShadow().outline(if(wide)Color.White else Paper)
        if(wide)Row(plate.heightIn(min=64.dp).padding(14.dp,10.dp),Arrangement.spacedBy(12.dp),Alignment.CenterVertically) {
            Lucide(icon)
            Column {
                Text(tx(words.first),fontFamily=Head,fontSize=18.sp,lineHeight=20.sp,color=Ink)
                Copy(tx(words.second),color=Muted,size=14)
            }
        } else Column(plate.heightIn(min=88.dp).padding(6.dp,10.dp),Arrangement.spacedBy(6.dp,Alignment.CenterVertically),Alignment.CenterHorizontally) {
            Lucide(icon)
            Text(tx(words.first),fontFamily=Head,fontSize=18.sp,lineHeight=20.sp,color=Ink,textAlign=TextAlign.Center)
        }
    }
    if(wide)for(t in tiles)tile(t,Modifier.fillMaxWidth())
    else if(tiles.isNotEmpty())Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),gap) {
        for(t in tiles)tile(t,Modifier.weight(1f).fillMaxHeight())
    }
}
@Composable private fun Lucide(icon:TileIcon) {
    val ink=Ink
    val paths=remember(icon) { icon.paths.map {PathParser().parsePathString(it).toPath()} }
    Canvas(Modifier.size(28.dp)) {
        scale(size.width/24,size.width/24,Offset.Zero) {
            for(p in paths)drawPath(p,ink,style=Stroke(2f,cap=StrokeCap.Round,join=StrokeJoin.Round))
        }
    }
}

// ---------- over Home ----------

/** What stands over Home on a page of [homeOver]. */
@Composable internal fun HomeOver(g:Game,screen:DpSize) {
    when(g.page) {
        Page.MODES -> ModePicker(g,screen)
        Page.LEVELS -> LevelPicker(g)
        Page.HOW -> HowItPlays(g,screen)
        else -> Unit
    }
}
/** Takes the presses beside a card: [close] them, and never what is under it. */
@Composable private fun Scrim(color:Color,close:()->Unit,content:@Composable BoxScope.()->Unit) {
    val go by rememberUpdatedState(close)
    Box(Modifier.fillMaxSize().background(color).pointerInput(Unit) { detectTapGestures {go()} },Alignment.Center,content=content)
}
/** Every mode, over a veil of paper: a press picks one, and a locked one only says why. */
@Composable private fun ModePicker(g:Game,screen:DpSize) {
    val tx=LocalPhrases.current
    val wide=screen.width>=1100.dp && screen.height>=600.dp && LocalDensity.current.fontScale<=1.3f
    val modes=g.homeModes()
    val now=g.homeMode
    Scrim(Color(0xfffbf6ea).copy(alpha=.9f),{g.back()}) {
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min=maxHeight).padding(12.dp,24.dp),
                Arrangement.spacedBy(10.dp,Alignment.CenterVertically),Alignment.CenterHorizontally) {
                Text(tx("Choose a mode"),Modifier.semantics {heading()},fontFamily=Head,fontSize=(if(wide)52 else 36).sp,
                    lineHeight=(if(wide)54 else 38).sp,textAlign=TextAlign.Center,color=Ink)
                Text(tx("The same wood and the same throw, with different rules."),Modifier.padding(bottom=14.dp),
                    fontFamily=Body,fontSize=15.sp,lineHeight=20.sp,textAlign=TextAlign.Center,color=Muted)
                val one:@Composable (Pair<HomeMode,Offer>,Modifier)->Unit={(mode,offer),mod->
                    ModeChoice(g,mode,offer,mode==now,wide,if(wide)min(40f,screen.width.value*.034f).roundToInt() else 27,mod)
                }
                if(wide)Row(horizontalArrangement=Arrangement.spacedBy(minOf(48.dp,screen.width*.024f))) {
                    for(m in modes)one(m,Modifier.weight(1f,false).width(300.dp))
                } else Column(Modifier.widthIn(max=480.dp),Arrangement.spacedBy(20.dp)) {
                    for(pair in modes.chunked(2))Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        for(m in pair)one(m,Modifier.weight(1f))
                        if(pair.size==1)Spacer(Modifier.weight(1f))
                    }
                }
                Quiet(tx("CLOSE"),"modes-close") {g.back()}
            }
        }
    }
}
@Composable private fun ModeChoice(g:Game,mode:HomeMode,offer:Offer,now:Boolean,wide:Boolean,name:Int,modifier:Modifier) {
    val tx=LocalPhrases.current
    val locked=offer==Offer.LOCKED
    val status=when {
        locked -> tx(LOCKED)
        now -> tx("PLAYING NOW")
        g.beta(mode) -> tx("Beta")
        else -> ""
    }
    // a screen reader hears a locked one as one item: its name, that it is locked, and why
    val spoken=if(locked)"${mode.title}. ${tx("Locked")}. ${tx(LOCKED)} ${tx(mode.about)}"
        else listOf(mode.title+".",tx(mode.about),status).filter {it.isNotEmpty()}.joinToString(" ")
    val press=if(locked)Modifier.dead() else Modifier.press(id="mode-${mode.id}") { g.pick(mode);g.back() }
    Column(modifier.then(press).semantics {contentDescription=spoken;if(locked)disabled() else selected=now},
        horizontalAlignment=Alignment.CenterHorizontally) {
        Column(Modifier.clearAndSetSemantics {},horizontalAlignment=Alignment.CenterHorizontally) {
            ModeArt(mode,locked,Modifier.widthIn(max=if(wide)260.dp else 160.dp).fillMaxWidth())
            FixedType(1.15f) { CenterPop(mode.title,name) }
            Text(tx(mode.about),Modifier.padding(top=6.dp),fontFamily=Body,fontSize=14.sp,lineHeight=19.sp,textAlign=TextAlign.Center,color=Ink)
            if(status.isNotEmpty())Column(Modifier.padding(top=6.dp).width(IntrinsicSize.Max),horizontalAlignment=Alignment.CenterHorizontally) {
                if(now && !locked)Box(Modifier.padding(bottom=4.dp).fillMaxWidth().height(6.dp).background(Gold))
                Text(status,fontFamily=Body,fontWeight=FontWeight.Bold,fontSize=14.sp,lineHeight=18.sp,letterSpacing=.5.sp,
                    textAlign=TextAlign.Center,color=Ink)
            }
        }
    }
}
/** The keyboard, a controller and a screen reader reach it, and it does nothing. */
@Composable private fun Modifier.dead()=ring {}
    .clickable(remember {androidx.compose.foundation.interaction.MutableInteractionSource()},null,role=Role.Button) {}

/** A card over Home with a cross to close it (the web's `Card`). */
@Composable private fun OverCard(title:String,close:()->Unit,content:@Composable ColumnScope.()->Unit) {
    val ink=Ink
    Scrim(Color(0x8016130f),close) {
        Box(Modifier.safeDrawingPadding().padding(16.dp).widthIn(max=420.dp).pointerInput(Unit) {detectTapGestures {}}) {
            Column(Modifier.padding(top=14.dp,end=8.dp).fillMaxWidth().plateShadow(8,5).outline(Paper)
                .verticalScroll(rememberScrollState()).padding(16.dp),Arrangement.spacedBy(12.dp)) {
                Heading(title,26,Modifier.padding(end=36.dp))
                content()
            }
            Box(Modifier.align(Alignment.TopEnd).size(44.dp).press(id="close",onClick=close).plateShadow(22,2).outline(Paper,22)
                .semantics {contentDescription="×"},Alignment.Center) {
                Canvas(Modifier.size(12.dp)) {
                    val pen=3.dp.toPx()
                    drawLine(ink,Offset.Zero,Offset(size.width,size.height),pen,StrokeCap.Round)
                    drawLine(ink,Offset(size.width,0f),Offset(0f,size.height),pen,StrokeCap.Round)
                }
            }
        }
    }
}
/** How well the computer plays in the mode on Home. */
@Composable private fun LevelPicker(g:Game) {
    val tx=LocalPhrases.current
    val games=checkNotNull(g.localGames)
    val mode=g.homeMode.games.first()
    OverCard(tx("Who do you play?"),{g.back()}) {
        FixedType(1.3f) { Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),Arrangement.spacedBy(8.dp)) {
            for(level in ranks) {
                val on=level==games.level(mode)
                Column(Modifier.weight(1f).fillMaxHeight().press(id="level-$level") {games.setLevel(mode,level);g.back()}
                    .semantics {selected=on}.then(if(on)Modifier.outline(Gold,6) else Modifier).padding(4.dp,10.dp),
                    Arrangement.spacedBy(6.dp),Alignment.CenterHorizontally) {
                    Art("Art/bots/bot-$level-256.png",Modifier.size(52.dp))
                    Text(tx.bot(level),fontFamily=Head,fontSize=17.sp,lineHeight=19.sp,textAlign=TextAlign.Center,
                        color=if(on)LocalSkin.current.onGold else Ink)
                }
            }
        } }
    }
}

// ---------- how a mode plays ----------

private val counted=mapOf(6 to "six",7 to "seven",8 to "eight",9 to "nine")
/** A mode's rules on one page (the web's src/modes/rules-page.js): its name on wood, the rules on
 * paper, and the button at the foot, always on the screen. The whole screen on a phone. */
@Composable private fun HowItPlays(g:Game,screen:DpSize) {
    val tx=LocalPhrases.current
    val mode=g.homeMode
    val card=screen.width>=700.dp && screen.height>=600.dp
    val scroll=rememberScrollState()
    DisposableEffect(scroll) {
        g.controls.scrollPage={ forward ->
            val step=scroll.viewportSize*.8f
            scroll.dispatchRawDelta(if(forward) step else -step)!=0f
        }
        onDispose { g.controls.scrollPage=null }
    }
    Scrim(Color(0x7316130f),{if(card)g.back()}) {
        val shape=if(card)Modifier.safeDrawingPadding().padding(24.dp).width(600.dp).plateShadow(10,6).outline(Paper,10)
            else Modifier.fillMaxSize().background(Paper)
        Column(shape.pointerInput(Unit) {detectTapGestures {}}) {
            val edge=if(card)Modifier else Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal+WindowInsetsSides.Top))
            Column(Modifier.fillMaxWidth().background(LocalSkin.current.header).then(edge).padding(16.dp,12.dp),Arrangement.spacedBy(5.dp)) {
                Text(if(mode==HomeMode.SPEED)tx("King Race") else mode.title,Modifier.semantics {heading()},
                    fontFamily=Head,fontSize=38.sp,lineHeight=39.sp,color=Ink)
                when(mode) {
                    HomeMode.BASEBALL -> Copy(tx("Kubb in turns, with innings and runs: not baseball with a bat. Same wood, same throw."))
                    HomeMode.POWER -> Copy(tx("It is Kubb, and what you do on the pitch fills your meter. Spend it on a move before you throw."))
                    else -> Unit
                }
            }
            Box(Modifier.fillMaxWidth().height(3.dp).background(Ink))
            Column(Modifier.weight(1f,!card).verticalScroll(scroll).then(if(card)Modifier else Modifier.windowInsetsPadding(
                WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))).padding(16.dp,14.dp),Arrangement.spacedBy(12.dp)) {
                when(mode) {
                    HomeMode.BASEBALL -> BaseballRules(g.localGames?.innings ?: 6)
                    HomeMode.POWER -> PowerRules()
                    else -> SpeedRules()
                }
            }
            Box(Modifier.fillMaxWidth().then(if(card)Modifier else Modifier.windowInsetsPadding(
                WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal+WindowInsetsSides.Bottom))).padding(start=16.dp,end=20.dp,top=8.dp,bottom=18.dp)) {
                BigGo(tx("Got it"),"how-go") {g.back()}
            }
        }
    }
}
@Composable private fun Rule(title:String,words:String) {
    Column { Text(title,fontFamily=Head,fontSize=20.sp,lineHeight=22.sp,color=Ink);Copy(words,color=Muted) }
}
@Composable private fun BaseballRules(innings:Int) {
    val tx=LocalPhrases.current
    val n=if(tx.language=="en")counted[innings] ?: "$innings" else "$innings"
    Rule(tx("{0} innings",n).replaceFirstChar {it.uppercase()},tx("Away bats in the top of each inning, home in the bottom."))
    Rule(tx("Six batons, three strikes"),tx("A half ends after six batons, or sooner on three misses."))
    Rule(tx("A baseline kubb is a run"),tx("Clear the field kubbs first. One on the baseline is red, and is no run. A base that falls with the last one counts only if the baton hit the field kubb first."))
    Rule(tx("King: a run and a reset"),tx("Once your targets are down, even on a rebound: a run, a king, the pitch stands again and your half goes on."))
    Rule(tx("An early king gives a run away"),tx("Too soon, and the other side gets the run and the king. The pitch stands again and your half is over."))
    Rule(tx("No advantage line"),tx("The side that defended puts a field kubb left standing anywhere on its baseline."))
    Rule(tx("The last inning never runs dry"),tx("Batons keep coming until three strikes. Tied after {0}? Most kings wins, then a throw-off: one baton each, away first.",n))
}
@Composable private fun PowerRules() {
    val tx=LocalPhrases.current
    Heading(tx("Earn"),23)
    Column {
        for((what,n) in listOf("Throw a baton" to 10,"Topple a field kubb" to 20,"Topple a baseline kubb" to 50,
            "Each extra kubb with one baton" to 20,"Lose a baseline kubb" to 20))Line {
            Copy(tx(what),Modifier.weight(1f))
            Text("+$n",fontFamily=Head,fontSize=20.sp,color=Ink)
        }
    }
    Copy(tx("One move a baton. The meter holds {0}. Topple the king early and you still lose, whatever knocked him over.",600))
    Heading(tx("Spend"),23)
    for((name,does) in listOf("Low G's" to "This throw floats at half gravity","Giant Baton" to "Twice as long, for one throw",
        "Bonus Baton" to "One more baton this turn","Kubb Shield" to "Saves one of your kubbs once","Boulder" to "Blocks their next turn",
        "Bomb Baton" to "Blows up where it stops","Baton Bandit" to "Take a baton from their next turn","Heal a Kubb" to "Stand a fallen kubb back up"))
        Rule(tx(name),tx(does))
}
@Composable private fun SpeedRules() {
    val tx=LocalPhrases.current
    @Composable fun list(vararg rules:String)=rules.forEachIndexed {i,r->
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) { Strong("${i+1}.");Copy(r,Modifier.weight(1f)) }
    }
    list(tx("You and your opponent each get a pitch of your own, side by side, and as many batons as you can throw."),
        tx("At GO, knock down your five baseline kubbs. Every throw is from your baseline."),
        tx("Then the king. First king down wins."),
        tx("Topple the king before your five are down and you are out."),
        tx("After five minutes, the most kubbs down wins."))
    Heading(tx("Last one standing of eight"),23)
    list(tx("{0} players, each on their own pitch, all at once. The last one in wins.",8),
        tx("A kubb you knock down flies to a rival, or stops one coming at you."),
        tx("Kubbs sent to you stand in your field, with their sender's number. Take those first, then your five, then the king."),
        tx("Your field holds {0}. One more and your pitch cracks. {1} cracks and you are out.",5,3),
        tx("Clear it all, king too, to mend a crack and send more."),
        tx("King down early and you are out. Later on, each kubb sends more."))
}

// ---------- before a game ----------

/** What PLAY opens in a mode (the web's src/modes/solo.js cards): the game kept here, Speed Kubb's
 * two games to pick from, or the next game's options. */
@Composable internal fun BeforeGame(g:Game) {
    val games=checkNotNull(g.localGames)
    val tx=LocalPhrases.current
    val mode=HomeMode.of(games.selection)
    var fresh by remember { mutableStateOf(false) }
    val kept=mode.games.filter(games::saved)
    val waiting=kept.isNotEmpty() && !fresh
    // the one asked for began under rules no longer played, so it cannot go on (the web's solo.js)
    val old=if(waiting)(listOf(games.selection)+kept).firstOrNull {it in kept}?.let {which->games.oldRules(which,g.gameOwner)?.let {which to it}} else null
    fun start(which:KubbMode) { games.selection=which;games.bot=games.level(which);g.startMode(which) }
    Text((mode.title+if(g.beta(mode))" · "+tx("Beta") else "").uppercase(),fontFamily=Body,fontWeight=FontWeight.ExtraBold,fontSize=14.sp,letterSpacing=.08.em,color=Muted)
    val own=old!=null && old.first==KubbMode.BASEBALL && old.second<old.first.revision
    Heading(tx(if(own)"New rules, new game" else if(old!=null)"This game cannot go on" else if(waiting)"Your game is waiting" else if(mode.games.size>1)"Pick a game" else "Set up your game"))
    when {
        old!=null -> {
            Copy(if(own)tx("A field kubb left standing is now placed on the baseline by hand, by the side that defended. The game you had going began under the old rules, so it cannot go on. A new one is a tap away.")
                else tx("{0} has changed since you started it. Start a new one to play by the rules as they are now.",g.title(old.first)))
            if(mode.games.any(g::mayStart))Act(tx("NEW GAME"),"new-game",color=Gold) {fresh=true}
        }
        waiting -> {
            for((i,which) in kept.withIndex()) {
                if(kept.size>1)Strong(g.title(which))
                Act(tx("RESUME"),"resume-${which.name.lowercase()}",color=if(i==0)Gold else Paper,enabled=!g.busy) {g.startMode(which,true)}
            }
            if(mode.games.any(g::mayStart))Act(tx("NEW GAME"),"new-game") {fresh=true}
        }
        mode.games.none(g::mayStart) -> Copy(tx(ModePitch.PAUSED))
        mode.games.size>1 -> mode.games.filter(g::mayStart).forEachIndexed {i,which->
            Column(Modifier.fillMaxWidth().border(2.dp,Ink.copy(alpha=.2f),androidx.compose.foundation.shape.RoundedCornerShape(12.dp)).padding(10.dp),
                Arrangement.spacedBy(8.dp)) {
                val name=g.title(which)
                Act(name,"game-${which.name.lowercase()}",color=if(i==0)Gold else Paper,enabled=!g.busy) {start(which)}
                Copy(tx(if(which==KubbMode.SPEED)"First to clear five and the king" else "Last one standing of eight"),Modifier.padding(top=2.dp))
                LevelRow(tx("{0}: how well the computer plays",name),games.level(which)) {games.setLevel(which,it)}
            }
        }
        else -> {
            if(g.beta(mode))Copy(tx("Moves and balance may change."))
            if(mode==HomeMode.BASEBALL) {
                Row(Modifier.fillMaxWidth(),Arrangement.spacedBy(10.dp),Alignment.CenterVertically) {
                    Strong(tx("Innings"))
                    val shape=androidx.compose.foundation.shape.RoundedCornerShape(10.dp)
                    Row(Modifier.weight(1f).height(48.dp).clip(shape).border(2.dp,Ink,shape)) {
                        for(n in 6..9) {
                            val on=n==games.innings
                            if(n>6)Box(Modifier.width(2.dp).fillMaxHeight().background(Ink))
                            Box(Modifier.weight(1f).fillMaxHeight().background(if(on)Ink else Color.Transparent).semantics {
                                selected=on;contentDescription=tx("{0} innings",n)
                            }.woodClick {games.pickInnings(n)},Alignment.Center) {
                                Text("$n",Modifier.clearAndSetSemantics {},fontFamily=Head,fontSize=20.sp,color=if(on)Paper else Ink)
                            }
                        }
                    }
                }
            }
            BigGo(tx(mode.go),"${mode.id}-play",enabled=!g.busy) {start(mode.games.first())}
        }
    }
    Box(Modifier.fillMaxWidth(),Alignment.CenterEnd) { Quiet(tx("HOME"),"before-home") {g.back()} }
}
@Composable private fun LevelRow(words:String,level:String,pick:(String)->Unit) {
    FlowRow(Modifier.semantics {contentDescription=words},horizontalArrangement=Arrangement.spacedBy(6.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
        for(rank in ranks) {
            val on=rank==level
            Box(Modifier.heightIn(min=40.dp).press(id="level-$rank") {pick(rank)}.semantics {selected=on}.outline(if(on)Ink else Paper,20,2)
                .padding(12.dp,4.dp),Alignment.Center) { Strong(LocalPhrases.current(rank.title()),size=14,color=if(on)Paper else Ink) }
        }
    }
}
