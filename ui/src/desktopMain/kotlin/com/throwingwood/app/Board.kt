package com.throwingwood.app

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.unit.*
import com.throwingwood.engine.*
import com.throwingwood.input.*
import com.throwingwood.renderer.*
import java.awt.event.MouseEvent
import kotlin.math.*

private fun now()=System.nanoTime()*1e-9

@OptIn(ExperimentalComposeUiApi::class)
private fun Modifier.pitchClick(g:Game) = onPointerEvent(PointerEventType.Press) {
    val event=it.nativeEvent as? MouseEvent
    if(event?.button==MouseEvent.BUTTON1 && (g.check!=null || g.session.ready))
        g.press(mouse(event.`when`))
}

/** The mouse on the pitch while a kubb waits for this player to place it: it goes where they click or drag. */
@OptIn(ExperimentalComposeUiApi::class)
private fun Modifier.placeClick(g:Game):Modifier {
    fun to(at:Offset) {
        if(g.session.placing)g.drawing.spot(at.x,at.y)?.let {spot->g.session.place(spot.num("x"),spot.num("y"))}
    }
    return onPointerEvent(PointerEventType.Press) {
        if(it.button==PointerButton.Primary)to(it.changes.first().position)
    }.onPointerEvent(PointerEventType.Move) {
        // held: a drag that began here
        if(it.changes.first().pressed && it.buttons.isPrimaryPressed)to(it.changes.first().position)
    }
}

/** The mouse on the ARC or TILT plate: its left half and the wheel down take one step off, its right
 *  half and the wheel up add one, as F and R or Q and E do. During a swing a press is the throw's. */
@OptIn(ExperimentalComposeUiApi::class)
private fun Modifier.stepClick(g:Game,arc:Boolean)=
    onPointerEvent(PointerEventType.Press) {
        if((it.nativeEvent as? MouseEvent)?.button==MouseEvent.BUTTON1)
            g.stepPlan(arc,if(it.changes.first().position.x<size.width/2)-1 else 1)
    }.onPointerEvent(PointerEventType.Scroll) {
        val y=it.changes.first().scrollDelta.y
        if(y!=0f)g.stepPlan(arc,if(y>0)-1 else 1)
    }

private fun Game.stepPlan(arc:Boolean,step:Int) {
    if(session.ready && session.stroke.phase==TimedThrow.Phase.THROW)
        session.aim(if(arc)"stepArc" else "stepSide",obj("step" to step))
}

@Composable fun DesktopBoard(g:Game) {
    val tx=LocalPhrases.current
    val s=g.session
    val c=g.controls
    var frame by remember { mutableLongStateOf(0L) }
    var arm by remember { mutableDoubleStateOf(0.0) }
    g.revision
    LaunchedEffect(g.hidden,g.error) {
        if(g.hidden || g.error.isNotEmpty())return@LaunchedEffect
        var previous=now()
        while(true) {
            withFrameNanos { }
            val time=now()
            val dt=(time-previous).coerceIn(.001,.1)
            previous=time
            if(s.expire(time-g.correction,time)) {
                s.notice=s.stroke.message
                s.changed()
            }
            if(s.stroke.phase!=TimedThrow.Phase.THROW) arm=s.stroke.arm(time)
            if(s.wantsFrame) g.attempt { s.tick(dt) }
            if(s.wantsFrame || !s.reduced) frame++
        }
    }
    LaunchedEffect(s.verdict,s.busy) {
        if(s.verdict!=null && !s.busy) { kotlinx.coroutines.delay(3500); s.dismissVerdict() }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val rail=minOf(if(maxHeight>=520.dp)280.dp else 236.dp,maxWidth*.32f)
        Canvas(Modifier.matchParentSize().pitchClick(g).placeClick(g)) {
            frame
            g.revision
            s.drawBoard(drawingCanvas(drawContext.canvas,size),g.drawing,density)
        }
        if(s.mode==Session.Mode.WATCH && g.onScreen==Page.BOARD)WatchView(g,Modifier.padding(14.dp))
        var header by remember {mutableIntStateOf(0)}
        Score(g,Modifier.align(Alignment.TopStart).widthIn(max=minOf(maxWidth-rail-32.dp,720.dp)).padding(14.dp).onSizeChanged {header=it.height},true,s.ready)
        HandCue(s,Modifier.align(Alignment.TopCenter).padding(top=with(LocalDensity.current) {header.toDp()}+20.dp)) {arm}
        if(s.mode==Session.Mode.REPLAY) {
            Column(Modifier.align(Alignment.TopEnd).padding(18.dp).width(180.dp),gap) {
                if(!s.replayDone)Act(tx(if(s.paused)"Play" else "Pause")){s.paused=!s.paused;g.revision++}
                Act(tx("Home")){g.home()}
            }
        }
        if(g.showEmotes && s.mode!=Session.Mode.WATCH && s.stroke.phase==TimedThrow.Phase.THROW)
            Act(tx("Emotes"),mod=Modifier.align(Alignment.CenterStart).padding(14.dp).widthIn(min=116.dp)){g.push(Page.PICK)}
        val keys=c.glyphs
        val keyboard=c.source==Source.KEYBOARD
        val phase=s.stroke.phase
        val running=phase!=TimedThrow.Phase.THROW
        if(s.ready) {
            if(!s.usesHand)Row(Modifier.align(Alignment.TopEnd).padding(14.dp),Arrangement.spacedBy(6.dp)) {
                TimedThrow.Phase.entries.forEachIndexed { index,step ->
                    Box(Modifier.outline(if(step==phase)Gold else Paper.copy(.75f),20).padding(9.dp,6.dp)) {
                        Title("${index+1} ${s.stepLabel(step)}",16,if(step==phase) LocalSkin.current.onGold else Ink)
                    }
                }
            }
            if(s.usesHand) {
                ThrowHand(s,Modifier.align(Alignment.BottomEnd).padding(bottom=155.dp,end=14.dp)
                    .width(392.dp).height((maxHeight-220.dp).coerceIn(0.dp,392.dp))) { arm }
            } else if(running) {
                val dist=s.state.child("aim").child("plan").num("dist").roundToInt().coerceAtLeast(1)
                Meter(s,Modifier.align(Alignment.BottomEnd).padding(bottom=155.dp,end=14.dp)
                    .width(rail).height(minOf(450.dp,maxHeight-220.dp)),false,false,tx("{0} M",dist)){ arm }
            }
            Column(Modifier.align(Alignment.BottomEnd).padding(14.dp).width(rail),gap) {
                val button=when {
                    keys!=null -> keys.throws+"   "
                    keyboard -> tx("Space   ")
                    else -> ""
                }
                if(!running && s.stroke.message.isNotBlank()) Plate(tx.timing(s.stroke.message))
                Box(Modifier.fillMaxWidth().then(if(s.usesHand)Modifier.height(48.dp).clip(Round)
                        .background(if(phase==TimedThrow.Phase.RELEASE)Gold else Paper).handFace(phase)
                    else Modifier.height(54.dp).plateShadow().outline(Gold)).pitchClick(g),Alignment.Center) {
                    Title(button+s.stepLabel(phase),24,if(!s.usesHand || phase==TimedThrow.Phase.RELEASE)LocalSkin.current.onGold
                        else if(phase==TimedThrow.Phase.POWER)Color(0xff17140f) else Ink)
                }
                // the web shows neither while the hand swings, nor in the lesson
                if(s.usesHand && (running || s.lesson))Spacer(Modifier.height(48.dp))
                else Row(Modifier.fillMaxWidth(),gap) {
                    val side=if(s.state.child("aim").str("projectile")=="kubb" || s.need.optBoolean("drill"))"spin" else "tilt"
                    listOf("arc",side).forEachIndexed { i,key ->
                        val v=s.control(key).value
                        val value=if(key=="spin")tx.decimal(v,2) else "${v.roundToInt()}°"
                        Column(Modifier.weight(1f).background(DarkPlate,Corners)
                            .border(2.dp,if(keys!=null && c.row==i)Gold else Paper,Corners)
                            .then(if(running)Modifier.pitchClick(g) else Modifier.stepClick(g,i==0))
                            .then(if(c.source==Source.MOUSE && !running)Modifier.stepArrows() else Modifier).padding(5.dp),
                            horizontalAlignment=Alignment.CenterHorizontally) {
                            Title(tx(key),14,LocalSkin.current.plateText)
                            Title(value,20,LocalSkin.current.plateText)
                        }
                    }
                }
            }
            // clear of the throw on the right, whatever the language
            val position=Modifier.align(Alignment.BottomStart).padding(14.dp).widthIn(max=this@BoxWithConstraints.maxWidth-rail-42.dp)
            when {
                s.lesson -> LessonActions(g,true,position)
                keys!=null -> Hints(position,"L" to tx("Aim"),keys.shoulders to tx("Target"),"R" to tx("Stand"),
                    "D-pad" to tx("Plan"),keys.north to tx("View"),keys.menu to tx("Menu"))
                keyboard -> Hints(position,tx("Arrows") to tx("Aim"),"WASD" to tx("Stand"),"R F" to tx("Arc"),
                    "Q E" to tx("Side"),"V" to tx("View"),"Esc" to tx("Menu"))
                else -> Plate(tx("Click the pitch to throw"),position)
            }
        } else if((s.busy || s.isCpu) && g.pitch==null && s.mode!=Session.Mode.WATCH) {
            Row(Modifier.align(Alignment.BottomStart).padding(14.dp),gap) {
                Act(when { keys!=null -> tx("{0}  Skip",keys.south);keyboard -> tx("Space  Skip");else -> tx("Skip") },
                    mod=Modifier.width(175.dp)){s.skip()}
                if(s.isCpu && s.engine.minor==Supported.NEWEST)Speed(g)
            }
        } else if(!s.busy && !s.local && g.pitch?.modePitch==true) {
            Row(Modifier.align(Alignment.BottomCenter).padding(16.dp)) {
                Strong(if(g.pitch?.observer==true)tx("Watching") else waitingWord(g,tx),
                    Modifier.outline(Paper,6).padding(10.dp))
            }
        } else if(!s.busy && s.local && !s.isCpu) {
            // As the web's panel: with a controller or the keys, its first button takes focus.
            val first=remember { FocusRequester() }
            val key="${s.kind}:${s.need.opt("kubb")}:${s.need.opt("n")}:${s.hand?.kubb}"
            val pointing=c.source==Source.MOUSE
            LaunchedEffect(key,pointing) {
                if(!pointing && s.kind in listOf("raise","punish","variant")) runCatching { first.requestFocus() }
            }
            if(s.hand!=null)PlacePanel(g,Modifier.align(Alignment.BottomCenter).padding(12.dp),first)
            else Row(Modifier.align(Alignment.BottomCenter).padding(20.dp).horizontalScroll(rememberScrollState()),gap) {
                when(s.kind) {
                    "variant" -> if(s.baseball) BaseballChoice(s,Modifier.focusRequester(first))
                    "raise" -> {
                        Act(tx("Auto"),mod=Modifier.focusRequester(first),color=Gold){s.act(obj("type" to "raise","at" to stamp()))}
                        for(k in s.need.items("lying")) for(choice in k.items("choices")) {
                            Act("${k.str("id")} · ${choice.str("which")}",mod=Modifier) {
                                s.act(obj("type" to "raise","kubb" to k.str("id"),"which" to choice.optInt("which"),"at" to stamp()))
                            }
                        }
                    }
                    "punish" -> Act(tx("Confirm placement"),mod=Modifier.focusRequester(first),color=Gold) { s.putDown() }
                }
            }
        }
    }
    PowerHud(g)
}

/** A small arrow at each side of a plate: a click there steps it down or up. */
@Composable private fun Modifier.stepArrows():Modifier {
    val color=LocalSkin.current.plateText
    return drawBehind {
        for(side in listOf(-1,1)) {
            val tip=if(side<0)8.dp.toPx() else size.width-8.dp.toPx()
            val base=tip-side*7.dp.toPx()
            drawPath(androidx.compose.ui.graphics.Path().apply {
                moveTo(tip,center.y);lineTo(base,center.y-6.dp.toPx());lineTo(base,center.y+6.dp.toPx());close()
            },color)
        }
    }
}

fun Game.calibrate() { check=LatencyCheck(now()) }

@Composable fun Latency(g:Game,check:LatencyCheck) {
    val tx=LocalPhrases.current
    var time by remember(check) { mutableDoubleStateOf(now()) }
    LaunchedEffect(check) { while(!check.done(time)) { withFrameNanos { }; time=now() } }
    val done=check.done(time)
    LaunchedEffect(done) {
        g.controls.clear?.invoke()
        if(done && g.controls.source!=Source.MOUSE)g.controls.move(Direction.FORWARD)
    }
    Box(Modifier.fillMaxSize().background(Ink).then(if(done)Modifier else Modifier.pitchClick(g)),Alignment.Center) {
        Column(Modifier.width(450.dp),Arrangement.spacedBy(16.dp),Alignment.CenterHorizontally) {
            Heading(tx("Latency check"),36,color=Paper)
            if(done) {
                val result=check.result()
                if(result!=null) {
                    Copy(tx("Measured delay · {0} ms",(result.correction*1000).roundToInt()),color=Paper)
                    if(result.uneven) Copy(tx("Uneven taps. Try game mode on your display."),color=Paper)
                    Act(tx("Use this delay"),color=Gold){ g.correction=result.correction;g.persist();g.back() }
                } else Copy(tx("Tap at least six times near the mark."),color=Paper)
                Act(tx("Try again")){g.calibrate()}
                Act(tx("Back")){g.back()}
            } else {
                val tap=g.controls.glyphs?.south ?: tx("Space or click")
                Copy(tx("{0} when the ring crosses the gold line.",tap),color=Paper)
                val gold=Gold
                Canvas(Modifier.size(120.dp,300.dp)) {
                    val mid=center
                    drawLine(Color.White.copy(.45f),Offset(mid.x,0f),Offset(mid.x,size.height),5.dp.toPx(),StrokeCap.Round)
                    drawLine(gold,Offset(0f,mid.y),Offset(size.width,mid.y),5.dp.toPx())
                    check.arm(time)?.let { angle ->
                        drawCircle(Color.White,15.dp.toPx(),Offset(mid.x,mid.y-(angle-60).toFloat()*size.height/240),style=Stroke(4.dp.toPx()))
                    }
                }
                Copy(tx("{0} of 8 taps",check.count),color=Paper)
                Act(tx("Back")){g.back()}
            }
        }
    }
}
