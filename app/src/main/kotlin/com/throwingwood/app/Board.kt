package com.throwingwood.app

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.*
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
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.semantics.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlin.math.*

@OptIn(ExperimentalComposeUiApi::class)
@Composable fun Board(g:Game) {
    val s=g.session
    val revision=g.revision
    var arm by remember {mutableDoubleStateOf(0.0)}
    var active by remember {mutableStateOf(true)}
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) {active=false;s.stroke.cancel();g.revision++}
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {active=true}
    AndroidView({ BoardView(it,s,g.drawing) },Modifier.fillMaxSize(),onRelease={it.dispose()}) { board->
        board.running=active && revision>=0
        board.error=g::problem
        board.progress={arm=it}
        board.sound=g.sound
        board.haptics=g.haptics
        board.invalidate()
    }
    val n=s.need
    SideEffect {g.drawing.left=g.left}
    var released by remember {mutableStateOf(false)}
    var last by remember {mutableStateOf("")}
    val phase=s.stroke.phase
    LaunchedEffect(phase,s.stroke.message) {
        if (phase!=TimedThrow.Phase.THROW) { released=false;last="" }
        else if(s.stroke.message.isNotEmpty()) {
            last=s.stroke.message
            released=last.contains(" MS ") || last=="RIGHT ON TIME"
            kotlinx.coroutines.delay(1600);released=false
            kotlinx.coroutines.delay(1400);last=""
        }
    }
    fun press(time:Double){
        runCatching {g.pressed(time);arm=s.stroke.arm(time)}.onFailure(g::problem)
    }
    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal=12.dp,vertical=8.dp)) {
        g.revision
        val wide=maxWidth>maxHeight
        val pitch=g.pitch
        val throwNow=s.ready && s.mode!=Session.Mode.REPLAY
        val rail=minOf(236.dp,maxWidth*.32f)
        val side=if(g.left) Alignment.BottomStart else Alignment.BottomEnd
        val header=if(g.page==Page.END && wide && maxWidth>=700.dp)
            Modifier.widthIn(max=maxWidth-minOf(390.dp,maxWidth*.49f)-14.dp).align(Alignment.TopStart)
            else if(wide) Modifier.widthIn(max=maxWidth-rail).align(if(g.left) Alignment.TopEnd else Alignment.TopStart)
            else Modifier.fillMaxWidth()
        var opened by remember(throwNow,s.kind) { mutableStateOf("") }
        Score(g,header,wide,throwNow && opened.isEmpty())
        if (opened.isNotEmpty()) {
            Box(Modifier.matchParentSize().pointerInteropFilter {
                if(it.actionMasked==MotionEvent.ACTION_UP) opened=""
                true
            })
            if(!wide) {
                val kubb=s.state.child("aim").str("projectile")=="kubb" || n.optBoolean("drill")
                val tip=when (opened) {
                    "arc" -> when {
                        kubb -> "Higher drops steeper. Lower skids in."
                        s.control("arc").drive -> "Low and hard, no flip."
                        else -> "Higher drops steeper. Lower drives harder."
                    }
                    "spin" -> "Spin keeps a drilled kubb steady in the air."
                    else -> "Tilt leans the baton to steer it through a group."
                }
                Box(Modifier.padding(top=110.dp,end=84.dp).fillMaxWidth(),Alignment.TopCenter) {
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
            if(opened!="" || !throwNow || phase!=TimedThrow.Phase.THROW || !active)return@LaunchedEffect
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
        if(throwNow && wide && maxHeight>=480.dp) Column(Modifier.width(rail).align(if(g.left)Alignment.TopStart else Alignment.TopEnd),Arrangement.spacedBy(6.dp)) {
            FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                TimedThrow.Phase.entries.forEachIndexed{i,x->
                    Box(Modifier.outline(if(x==phase)Gold else Paper.copy(.65f),20).padding(8.dp,5.dp)){Title("${i+1} ${x.name}",15)}
                }
            }
        }
        if(throwNow || released || s.isCpu && !s.busy) {
            val watching=!throwNow && !released
            val distance=max(1,s.state.child("aim").child("plan").num("dist").roundToInt()).toString()+" M"
            if(phase!=TimedThrow.Phase.THROW || released || watching || ghost) {
                val height=if(wide) minOf(450.dp,maxHeight-(if(maxHeight>=480.dp)216.dp else 134.dp)) else minOf((androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp * .47f).dp.coerceIn(390.dp,450.dp),maxHeight-350.dp)
                Meter(s,Modifier.align(side).padding(bottom=if(wide)130.dp else 79.dp)
                    .width(if(wide) rail else (maxWidth*.2f).coerceIn(64.dp,96.dp)).height(height.coerceAtLeast(100.dp)),
                    g.left,watching || ghost,if(ghost)demoStep else if(watching)"WATCH" else distance) {if(ghost)demo else if(released)s.stroke.stopAngle else if(watching)s.state.child("dial").num("arm") else arm}
            } else if(!wide) {
                HudWords(distance,Modifier.align(side).padding(bottom=86.dp).graphicsLayer { alpha=.85f })
            }
            if(throwNow) Tray(g,if(wide) Modifier.align(side).width(rail) else Modifier.align(Alignment.BottomCenter).fillMaxWidth(),wide,last,opened,{opened=it},::press)
        }
        if(!throwNow) Column(Modifier.align(Alignment.BottomCenter).widthIn(max=480.dp),gap) {
            when {
                s.mode==Session.Mode.REPLAY -> Line {
                    Act(if(s.replayDone && !s.busy)"Again" else if(s.paused)"Play" else "Pause",Modifier.weight(1f),Gold) {
                        if(s.replayDone && !s.busy) g.replay() else {s.paused=!s.paused;g.revision++}
                    }
                    Speed(g)
                    Act("Back",Modifier,enabled=!s.busy){s.replayBack()}
                    Act("Next",Modifier){s.replayNext()}
                    Act("Done",Modifier){g.runTask{g.finishReplay()}}
                }
                s.isCpu || s.busy -> if(pitch==null) Line {
                    Speed(g)
                    Act("Skip",Modifier.weight(1f),Gold){g.runTask{s.skip()}}
                }
                !s.local -> Box(Modifier.boxed(Paper).padding(10.dp)){Title(if(pitch?.observer==true)"Watching" else "Waiting for the other side",19)}
                s.kind=="raise" -> {
                    val lying=n.items("lying")
                    Row(Modifier.horizontalScroll(rememberScrollState()),gap) {
                        lying.forEach {k-> k.items("choices").forEach { c->
                            Act("${k.str("id")} · ${c.str("which")}",Modifier){
                                s.act(obj("type" to "raise","kubb" to k.str("id"),"which" to c.optInt("which"),"at" to stamp()))
                            }
                        }}
                        Act("Raise",Modifier,Gold){s.act(obj("type" to "raise","at" to stamp()))}
                    }
                }
                s.kind=="punish" -> Act("Tap field to place · Confirm",color=Gold){
                    s.cursor?.let {s.act(obj("type" to "punish","x" to it.num("x"),"y" to it.num("y"),"frame" to n.opt("frame"),"at" to stamp()))}
                }
            }
        }
        if(g.page==Page.BOARD && !throwNow && g.signed && g.enabled("emotes")) Art("emotes.png",Modifier.align(Alignment.CenterEnd).size(52.dp).clickable{g.push(Page.PICK)},"Emotes")
        if(phase!=TimedThrow.Phase.THROW) Box(Modifier.matchParentSize().pointerInteropFilter {
            if(it.actionMasked==MotionEvent.ACTION_DOWN) press(it.eventTime/1000.0)
            true
        })
        if (g.page==Page.BOARD) g.bubble?.let { (id,role) -> g.known.find {it.str("id")==id}?.let {
            Emote(g,it,role,true,Modifier.align(Alignment.Center).width(224.dp))
        } }
    }
}
@NonSkippableComposable
@Composable fun Speed(g:Game) {
    val s=g.session
    Act("${s.speed}×",Modifier){s.speed=if(s.speed==4)1 else s.speed*2;g.revision++}
}
