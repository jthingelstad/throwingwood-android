package com.throwingwood.app

import com.throwingwood.ui.R

import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import com.throwingwood.input.*
import android.annotation.SuppressLint
import android.net.Uri
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*
import com.throwingwood.engine.*
import com.throwingwood.renderer.*
import org.json.JSONArray
import org.json.JSONObject

import android.os.SystemClock
import android.view.MotionEvent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.semantics.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlin.math.*

@OptIn(ExperimentalComposeUiApi::class)
// ConfigurationScreenWidthHeight: the meter is sized by the screen without its system bars,
// which the window's own size would count in.
@SuppressLint("ConfigurationScreenWidthHeight")
@Composable fun Board(g:Game) {
    val tx=LocalPhrases.current
    val s=g.session
    val revision=g.revision
    var arm by remember {mutableDoubleStateOf(0.0)}
    var active by remember {mutableStateOf(true)}
    // (turning the phone is not leaving the app)
    val activity=androidx.activity.compose.LocalActivity.current
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) {active=false;s.stroke.cancel();if(activity?.isChangingConfigurations!=true)s.holdRace();g.revision++}
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {active=true}
    var kingTime by remember {mutableFloatStateOf(1f)}
    var seen by remember {mutableIntStateOf(s.kingMoment)}
    val still=LocalStill.current
    LaunchedEffect(s.kingMoment) {
        if(seen!=s.kingMoment) {
            seen=s.kingMoment
            val start=withFrameNanos {it}
            kingTime=0f
            if(still){kotlinx.coroutines.delay(1000);kingTime=1f}
            else while(kingTime<1f)kingTime=(withFrameNanos {it}-start)*1e-9f
        }
    }
    AndroidView({
        g.drawing.displayFont=it.resources.getFont(R.font.londrina)
        BoardView(it,s,g.drawing)
    },Modifier.fillMaxSize().kingShake { if(still)1f else kingTime },onRelease={it.dispose()}) { board->
        board.running=active && revision>=0 && g.onScreen==Page.BOARD
        board.error=g::problem
        board.progress={arm=it}
        board.sound=g.sound
        board.haptics=g.haptics
        board.invalidate()
    }
    val n=s.need
    val screen=LocalWindowInfo.current.containerSize
    val window=LocalDensity.current
    val safe=WindowInsets.safeDrawing
    LaunchedEffect(screen,safe.getTop(window),safe.getBottom(window),s.matchKey()) {
        fun v(px:Int)=(px/window.density).toDouble()
        s.frame(v(screen.width),v(screen.height),v(safe.getLeft(window,LayoutDirection.Ltr)),v(safe.getTop(window)),v(safe.getRight(window,LayoutDirection.Ltr)),v(safe.getBottom(window)))
    }
    SideEffect {g.drawing.left=g.left;s.reduced=still}
    var last by remember {mutableStateOf("")}
    val phase=s.stroke.phase
    LaunchedEffect(phase,s.stroke.message) {
        if (phase!=TimedThrow.Phase.THROW) { last="" }
        else if(s.stroke.message.isNotEmpty()) {
            last=if(s.busy)"" else s.stroke.message
            kotlinx.coroutines.delay(1600);last=""
        }
    }
    fun press(time:Double){
        runCatching {g.controls.play(g,touch(if(s.stroke.phase==TimedThrow.Phase.THROW)Control.THROW else Control.TAP,time));arm=s.stroke.arm(time)}.onFailure(g::problem)
    }
    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal=12.dp,vertical=8.dp)) {
        g.revision
        val wide=maxWidth>maxHeight
        val pitch=g.pitch
        val throwNow=s.ready && s.mode!=Session.Mode.REPLAY
        val rail=minOf(if(maxHeight>=520.dp)280.dp else 236.dp,maxWidth*.32f)
        val side=if(g.left) Alignment.BottomStart else Alignment.BottomEnd
        val header=if(g.onScreen==Page.END && wide && maxWidth>=700.dp)
            Modifier.widthIn(max=maxWidth-minOf(390.dp,maxWidth*.49f)-14.dp).align(Alignment.TopStart)
            else if(wide) Modifier.widthIn(max=maxWidth-rail-8.dp).align(if(g.left) Alignment.TopEnd else Alignment.TopStart)
            else Modifier.fillMaxWidth()
        var opened by remember(throwNow,s.kind,s.scene) { mutableStateOf("") }
        LaunchedEffect(s.verdict,s.moving) {
            if(s.verdict!=null && !s.moving) {
                kotlinx.coroutines.delay(3500)
                s.dismissVerdict()
            }
        }
        LaunchedEffect(opened,phase) {
            if(opened.isNotEmpty())s.dismissVerdict()
            if(s.usesHand && phase!=TimedThrow.Phase.THROW)opened=""
        }
        // the lesson's whole pitch is its button, as on the web; once the swing runs, every game's is (below)
        if(s.lesson && throwNow && phase==TimedThrow.Phase.THROW && g.page==Page.BOARD)
            Box(Modifier.matchParentSize().pointerInput(Unit) { detectTapGestures { press(SystemClock.uptimeMillis()/1000.0) } })
        var headerHeight by remember { mutableIntStateOf(0) }
        if((s.mode==Session.Mode.WATCH || s.observed) && g.onScreen==Page.BOARD)WatchView(g,Modifier)
        if(s.mode==Session.Mode.REPLAY)ReplayView(g,Modifier)
        // practice held upright has its buttons where the cue goes: before the swing it is said just over THROW, as on the web
        val lowCue=!wide && s.mode==Session.Mode.PRACTICE && !s.lesson && phase==TimedThrow.Phase.THROW
        Score(g,header.onSizeChanged { headerHeight=it.height },wide,throwNow && opened.isEmpty()) {if(opened.isEmpty() && !lowCue)HandCue(s) {arm}}
        if(lowCue && throwNow && opened.isEmpty())HandCue(s,Modifier.align(Alignment.BottomCenter)
            .windowInsetsPadding(WindowInsets.safeDrawing).padding(start=16.dp,end=16.dp,bottom=92.dp)) {arm}
        if(throwNow && opened.isEmpty())KingCue(s,Modifier.align(if(wide)side else Alignment.BottomEnd).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
            .padding(start=16.dp,end=16.dp,bottom=if(lowCue)140.dp else if(wide)126.dp else 80.dp))
        if(wide && throwNow && opened.isEmpty())HandCue(s,Modifier.align(Alignment.TopCenter)
            .padding(top=with(LocalDensity.current) {maxOf(headerHeight.toDp()+6.dp,if(s.gameMode.race)g.raceTop(maxWidth,maxHeight)+WindowInsets.safeDrawing.getTop(this).toDp() else 0.dp)})) {arm}
        // who is watching, just under the header, while nothing covers the pitch
        if(pitch!=null && (wide || opened.isEmpty()))WatchersRow(g,pitch,if(s.variant.isMany)Modifier.offset(y=(-8).dp).then(hallWatchers())
            else if(wide && g.left)Modifier.align(Alignment.TopEnd).padding(top=with(LocalDensity.current) {headerHeight.toDp()}+6.dp)
            else Modifier.align(Alignment.TopStart).underHeader(g))
        if (opened.isNotEmpty()) {
            Box(Modifier.matchParentSize().pointerInteropFilter {
                if(it.actionMasked==MotionEvent.ACTION_UP) opened=""
                true
            })
            if(!wide) {
                val kubb=s.state.child("aim").str("projectile")=="kubb" || n.optBoolean("drill")
                val tip=when (opened) {
                    "arc" -> when {
                        kubb -> tx("Higher drops steeper. Lower skids in.")
                        s.control("arc").drive -> tx("Low and hard, no flip.")
                        else -> tx("Higher drops steeper. Lower drives harder.")
                    }
                    "spin" -> tx("Spin keeps a drilled kubb steady in the air.")
                    else -> tx("Tilt leans the baton to steer it through a group.")
                }
                // under the header's last line (a friend's match has two), beside the map
                Box(Modifier.padding(top=with(LocalDensity.current) {(g.wordsFoot ?: g.headerWords.y).toDp()}+8.dp,end=84.dp).fillMaxWidth(),Alignment.TopCenter) {
                    Text(tip.uppercase(),Modifier.widthIn(max=194.dp).boxed(Paper).padding(6.dp),
                        fontSize=15.sp,lineHeight=17.sp,fontFamily=Head,
                        textAlign=androidx.compose.ui.text.style.TextAlign.Center)
                }
            }
        }
        var ghost by remember {mutableStateOf(false)}
        var demo by remember {mutableDoubleStateOf(0.0)}
        var demoStep by remember {mutableStateOf("")}
        LaunchedEffect(throwNow,phase,revision,active,opened) {
            ghost=false
            if(s.usesHand || opened!="" || !throwNow || phase!=TimedThrow.Phase.THROW || !active)return@LaunchedEffect
            kotlinx.coroutines.delay(if(g.fumbles>=2)800L else if(g.throwsMade<3)8000L else 30000L)
            val dial=s.state.child("dial")
            val back=(dial.num("powerLo")+dial.num("powerHi"))/2
            val stop=(dial.num("releaseLo")+dial.num("releaseHi"))/2
            val descent=if(s.stroke.level=="easy")54.0 else 90.0
            val sweep=if(s.stroke.level=="easy")240.0 else 400.0
            val power=.65+back/descent
            val release=power+(back+stop)/sweep
            val begin=withFrameNanos{it}
            do {
                val at=if(g.reduced)power-.00001 else ((withFrameNanos{it}-begin)*1e-9)%(release+1.9)
                ghost=at<release+1
                demoStep=when{at<.65->"THROW";at<power->"POWER";else->"RELEASE"}
                demo=when{at<.65->0.0;at<power->-(at-.65)*descent;at<release->-back+(at-power)*sweep;else->stop}
            } while(!g.reduced)
        }
        if(throwNow && wide && !s.usesHand && maxHeight>=480.dp) Column(Modifier.width(rail).align(if(g.left)Alignment.TopStart else Alignment.TopEnd),Arrangement.spacedBy(6.dp)) {
            FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){ FixedType {
                TimedThrow.Phase.entries.forEachIndexed{i,x->
                    Box(Modifier.outline(if(x==phase)Gold else Paper.copy(.65f),20).padding(8.dp,5.dp)){Title("${i+1} ${s.stepLabel(x)}",15,if(x==phase)LocalSkin.current.onGold else Ink)}
                }
            } }
        }
        if(throwNow || s.isCpu && !s.busy && s.engine.minor!=Supported.NEWEST) {
            val watching=!throwNow
            val distance=tx("{0} M",max(1,s.state.child("aim").child("plan").num("dist").roundToInt()))
            if(throwNow && s.usesHand) {
                val panel=if(wide) Modifier.align(side).padding(bottom=126.dp).width(minOf(392.dp,maxWidth*.42f))
                    .height((maxHeight-if(maxHeight>=480.dp)214.dp else 130.dp).coerceIn(0.dp,392.dp))
                else Modifier.align(Alignment.BottomCenter).padding(bottom=72.dp)
                    .widthIn(max=365.dp).fillMaxWidth().height((maxHeight*.46f).coerceAtMost(390.dp))
                if(opened.isEmpty())ThrowHand(s,panel) { arm }
            } else if(phase!=TimedThrow.Phase.THROW || watching || ghost) {
                val height=if(wide) minOf(450.dp,maxHeight-(if(maxHeight>=480.dp)216.dp else 134.dp)) else minOf((androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp * .47f).dp.coerceIn(390.dp,450.dp),maxHeight-350.dp)
                Meter(s,Modifier.align(side).padding(bottom=if(wide)130.dp else 79.dp)
                    .width(if(wide) rail else (maxWidth*.2f).coerceIn(64.dp,96.dp)).height(height.coerceAtLeast(100.dp)),
                    g.left,watching || ghost,if(ghost)demoStep else if(watching)"WATCH" else distance) {if(ghost)demo else if(watching)s.state.child("dial").num("arm") else arm}
            } else if(!wide) {
                HudWords(distance,Modifier.align(side).padding(bottom=86.dp).graphicsLayer { alpha=.85f })
            }
            if(throwNow) Tray(g,if(wide)Rail(maxHeight+16.dp).let {r->Modifier.align(side)
                .padding(start=if(g.left)r.pad-12.dp else 0.dp,end=if(g.left)0.dp else r.pad-12.dp).width(r.width)}
                else Modifier.align(Alignment.BottomCenter).fillMaxWidth(),if(wide)maxHeight+16.dp else null,last,opened,{opened=it},::press)
        }
        if(s.watchesThrow && g.onScreen==Page.BOARD) {
            if(wide)Rail(maxHeight+16.dp).let {r->WatchPlate(g,19,Modifier.align(side)
                .padding(start=if(g.left)r.pad-12.dp else 0.dp,end=if(g.left)0.dp else r.pad-12.dp,bottom=r.pad-8.dp+r.plate.height+12.dp).width(r.width))}
            else Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(bottom=14.dp)) {
                // the plates' side and the emotes' stay clear
                Spacer(Modifier.width(if(g.left)64.dp else 132.dp));WatchPlate(g,18,Modifier.weight(1f));Spacer(Modifier.width(if(g.left)132.dp else 64.dp))
            }
        }
        if(!throwNow) Column(Modifier.align(Alignment.BottomCenter).widthIn(max=760.dp),gap,Alignment.CenterHorizontally) {
            when {
                s.mode==Session.Mode.REPLAY -> Unit
                s.isCpu || s.busy || s.kind=="over" -> Unit
                s.baseball && s.variant.str("phase")=="choose" -> Unit
                // the header says whose turn it is; only a kubb being placed is told here
                !s.local -> if(Placement.of(s.need)!=null)Box(Modifier.boxed(Paper).padding(10.dp)){Title(waitingWord(g,tx),18)}
                s.hand!=null -> PlacePanel(g)
                s.kind=="raise" -> RaisePanel(g,touch=g.controls.glyphs==null,keys=g.controls.glyphs!=null)
                s.kind=="punish" -> PunishPanel(g)
            }
        }
        val showKing by remember {derivedStateOf {kingTime<1f}}
        if(showKing)KingWord(still){kingTime}
        if(g.onScreen==Page.BOARD && !throwNow && g.showEmotes && s.emotesAside) EmoteButton(g,Modifier.align(Alignment.TopStart)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).padding(start=8.dp,top=with(LocalDensity.current) {headerHeight.toDp()}+6.dp),false)
        else if(g.onScreen==Page.BOARD && !throwNow && g.showEmotes && (!s.watchedWide || s.observed) && !s.lesson) EmoteButton(g,Modifier.align(if(g.left)Alignment.BottomStart else Alignment.BottomEnd)
            .then(if(wide)Rail(maxHeight+16.dp).let {r->Modifier.padding(start=if(g.left)r.pad-12.dp else 0.dp,end=if(g.left)0.dp else r.pad-12.dp,bottom=r.pad-8.dp)} else Modifier.padding(bottom=8.dp)))
        if(phase!=TimedThrow.Phase.THROW) Box(Modifier.matchParentSize().pointerInteropFilter {
            if(it.actionMasked==MotionEvent.ACTION_DOWN) press(it.eventTime/1000.0)
            true
        })
        // over the swing's own surface: Skip is Skip, not a press of the throw
        if(s.lesson && g.page==Page.BOARD)LessonActions(g,wide,Modifier.align(Alignment.BottomStart).padding(bottom=8.dp))
        if (g.onScreen==Page.BOARD) g.bubble?.let { ShowBubble(g,it,with(LocalDensity.current) {headerHeight.toDp()}) }
    }
    FlightPlates(g,g.controls.glyphs?.south) {g.runTask{g.controls.play(g,touch(Control.TAP,SystemClock.uptimeMillis()/1000.0,Context.PLAYBACK))}}
    PowerHud(g)
    BaseballOver(g)
    RaceHud(g)
    ReplayEnd(g)
}
/** KingMoment.swift. Only the camera moves. Controls keep their tap positions. */
private val shakeX=floatArrayOf(0f,6f,-5f,4f,-3f,2f,0f)
private val shakeY=floatArrayOf(0f,-4f,3f,3f,-2f,1f,0f)
private fun Modifier.kingShake(clock:()->Float)=graphicsLayer {
    val f=clock()*6/.32f
    if(f<6) {
        val i=f.toInt()
        fun lerp(a:FloatArray)=a[i]+(a[i+1]-a[i])*(f-i)
        translationX=lerp(shakeX)*density
        translationY=lerp(shakeY)*density
        scaleX=1+.03f*minOf(1f,f,6-f)
        scaleY=scaleX
    } else {
        translationX=0f;translationY=0f;scaleX=1f;scaleY=1f
    }
}
@Composable private fun BoxWithConstraintsScope.KingWord(still:Boolean,clock:()->Float) {
    val tx=LocalPhrases.current
    val boardHeight=constraints.maxHeight
    val spring=remember {androidx.compose.animation.core.CubicBezierEasing(.3f,1.6f,.5f,1f)}
    PopTitle(tx("KING!"),66,Modifier.align(Alignment.Center).fillMaxWidth().graphicsLayer {
        val f=clock()
        val a=spring.transform((f/.14f).coerceIn(0f,1f))
        val fade=((f-.8f)/.2f).coerceIn(0f,1f)
        translationY=-.12f*boardHeight
        rotationZ=if(still)-3f else -6f+3f*a
        scaleX=when {still->1f;f<.14f->.5f+.62f*a;f<.24f->1.12f-1.2f*(f-.14f);else->1+.08f*fade}
        scaleY=scaleX
        alpha=if(still)1f else minOf(a,1-fade).coerceIn(0f,1f)
    },androidx.compose.ui.text.style.TextAlign.Center)
}
