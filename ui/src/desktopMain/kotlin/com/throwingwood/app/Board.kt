package com.throwingwood.app

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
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

/** THROW: a click on it is the throw's next step. */
@OptIn(ExperimentalComposeUiApi::class)
private fun Modifier.throwClick(g:Game) = onPointerEvent(PointerEventType.Press) {
    val event=it.nativeEvent as? MouseEvent
    if(event?.button==MouseEvent.BUTTON1 && (g.check!=null || g.session.ready))
        g.press(mouse(event.`when`))
}

/** The mouse on the pitch, as the web's: it aims, and only once a swing runs is a click anywhere POWER, then
 *  RELEASE. The lesson's whole pitch is its button, and a word over the pitch goes with a click on it. */
@OptIn(ExperimentalComposeUiApi::class)
private fun Modifier.pitchClick(g:Game,aim:PitchMouse):Modifier {
    val s=g.session
    return onPointerEvent(PointerEventType.Press) {
        val event=it.nativeEvent as? MouseEvent
        if(it.button!=PointerButton.Primary || !s.ready)return@onPointerEvent
        val at=it.changes.first()
        if(s.lesson || s.telling || s.stroke.phase!=TimedThrow.Phase.THROW) {if(event!=null)g.press(mouse(event.`when`))}
        else aim.down(g.drawing,at.position.x,at.position.y,density,at.uptimeMillis)
    }.onPointerEvent(PointerEventType.Move) {
        val at=it.changes.first()
        if(at.pressed && it.buttons.isPrimaryPressed)aim.move(at.position.x,at.position.y,density,at.uptimeMillis)
    }.onPointerEvent(PointerEventType.Release) {
        val at=it.changes.first().position
        if(it.button==PointerButton.Primary)aim.up(g.drawing,at.x,at.y)
    }
}

/** The mouse on the pitch while a kubb waits for this player: it goes, or stands, where they click or drag. */
@OptIn(ExperimentalComposeUiApi::class)
private fun Modifier.placeClick(g:Game):Modifier {
    fun to(at:Offset) {
        if(g.session.placing)g.drawing.spot(at.x,at.y)?.let {spot->g.session.place(spot.num("x"),spot.num("y"))}
    }
    val raise=g.session.raise
    return onPointerEvent(PointerEventType.Press) {
        val at=it.changes.first().position
        if(it.button==PointerButton.Primary && !raise.down(g.drawing,at.x,at.y,density))to(at)
    }.onPointerEvent(PointerEventType.Move) {
        // held: a drag that began here
        val at=it.changes.first().position
        if(it.changes.first().pressed && it.buttons.isPrimaryPressed) {raise.move(at.x,at.y,density);to(at)}
    }.onPointerEvent(PointerEventType.Release) {
        val at=it.changes.first().position
        if(it.button==PointerButton.Primary)raise.up(g.drawing,at.x,at.y,density)
    }
}

/** The mouse on a closed plate, as the web's tray: a click opens its slider, a drag along its way sets
 *  it in one stroke, and the wheel takes a step. During a swing a press is the throw's. */
@Composable private fun Modifier.planDrag(g:Game,id:String,opened:()->String,open:(String)->Unit):Modifier {
    val s=g.session
    val arc=id=="arc"
    return pointerInput(id) {
        val span=(Rail(1000.dp).open(arc).let {if(arc)it.height-planBand-4.dp-36.dp else it.width-4.dp-32.dp}).toPx()
        awaitEachGesture {
            val from=awaitFirstDown().position
            val was=opened()==id
            var base=0f
            var slid=false
            while(true) {
                val c=awaitPointerEvent().changes.first()
                val along=if(arc)from.y-c.position.y else c.position.x-from.x
                if(!slid && abs(along)>8.dp.toPx()) {slid=true;base=s.control(id).fraction().toFloat()-(if(along>0)8 else -8).dp.toPx()/span;open(id)}
                if(slid)s.setPlan(id,s.control(id).at((base+along/span).coerceIn(0f,1f).toDouble()))
                c.consume()
                if(!c.pressed)break
            }
            if(slid) {if(!was)open("")} else open(if(was)"" else id)
        }
    }.onScroll {y->g.stepPlan(arc,if(y>0)-1 else 1)}
}
@OptIn(ExperimentalComposeUiApi::class)
private fun Modifier.onScroll(turn:(Float)->Unit)=onPointerEvent(PointerEventType.Scroll) {
    it.changes.first().scrollDelta.y.takeIf {y->y!=0f}?.let(turn)
}
/** The mouse on an open plate's track: the knob goes where it is pressed. */
@Composable private fun Modifier.planTrack(s:Session,id:String)=pointerInput(id) {
    val arc=id=="arc"
    awaitEachGesture {
        var c=awaitFirstDown()
        while(true) {
            val inset=(if(arc)18 else 16).dp.toPx()
            val run=(if(arc)size.height else size.width)-inset*2
            val f=if(arc)1-(c.position.y-inset)/run else (c.position.x-inset)/run
            s.setPlan(id,s.control(id).at(f.coerceIn(0f,1f).toDouble()))
            c.consume()
            if(!c.pressed)break
            c=awaitPointerEvent().changes.first()
        }
    }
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
    LaunchedEffect(s.verdict,s.moving) {
        if(s.verdict!=null && !s.moving) { kotlinx.coroutines.delay(3500); s.dismissVerdict() }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        LaunchedEffect(maxWidth,maxHeight,s.matchKey()) {s.frame(maxWidth.value.toDouble(),maxHeight.value.toDouble())}
        val rail=minOf(if(maxHeight>=520.dp)280.dp else 236.dp,maxWidth*.32f)
        val parts=Rail(minOf(maxWidth,maxHeight))
        var opened by remember(s.ready,s.kind,s.scene) {mutableStateOf("")}
        val swinging=s.stroke.phase!=TimedThrow.Phase.THROW
        LaunchedEffect(swinging,g.page,g.meter?.busy) {opened=""}
        DisposableEffect(opened) {
            if(opened.isNotEmpty())s.dismissVerdict()
            s.planning=opened=="arc"
            g.revision++
            onDispose {s.planning=false}
        }
        val aiming=remember(s) {PitchMouse(s)}
        Canvas(Modifier.matchParentSize().pitchClick(g,aiming).placeClick(g)) {
            frame
            g.revision
            s.drawBoard(drawingCanvas(drawContext.canvas,size),g.drawing,density)
        }
        if((s.mode==Session.Mode.WATCH || s.observed) && g.onScreen==Page.BOARD)WatchView(g,Modifier.padding(14.dp))
        if(s.mode==Session.Mode.REPLAY)ReplayView(g,Modifier.padding(14.dp))
        var header by remember {mutableIntStateOf(0)}
        Score(g,Modifier.align(Alignment.TopStart).widthIn(max=if(s.mode==Session.Mode.PRACTICE)maxWidth-rail-32.dp else minOf(maxWidth-rail-32.dp,720.dp)).padding(14.dp).onSizeChanged {header=it.height},true,s.ready)
        HandCue(s,Modifier.align(Alignment.TopCenter).padding(top=with(LocalDensity.current) {maxOf(header.toDp()+20.dp,g.raceTop(maxWidth,maxHeight))})) {arm}
        // who is watching, under the header, while nothing covers the pitch
        g.pitch?.let {r->WatchersRow(g,r,if(s.variant.isMany)Modifier.padding(horizontal=12.dp).then(hallWatchers())
            else Modifier.align(Alignment.TopStart).padding(start=14.dp,top=14.dp).underHeader(g))}
        // the web's place for it, in the rail's corner, whoever throws; not over the hand's swing
        if(g.showEmotes && (!s.watchedWide || s.observed) && !s.lesson && !swinging)
            if(s.emotesAside)EmoteButton(g,Modifier.align(Alignment.TopStart).padding(start=8.dp,top=with(LocalDensity.current) {header.toDp()}+6.dp),false)
            else EmoteButton(g,Modifier.align(Alignment.BottomEnd).padding(parts.pad))
        val keys=c.glyphs
        val keyboard=c.source==Source.KEYBOARD
        val phase=s.stroke.phase
        val running=phase!=TimedThrow.Phase.THROW
        if(s.watchesThrow && g.onScreen==Page.BOARD)WatchPlate(24,Modifier.align(Alignment.BottomEnd)
            .padding(end=parts.pad,bottom=parts.pad+68.dp).width(parts.width))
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
            // a press anywhere else closes an open plate first
            if(opened.isNotEmpty())Box(Modifier.matchParentSize().pointerInput(Unit) {detectTapGestures(onPress={opened=""})})
            if(opened.isEmpty())KingCue(s,Modifier.align(Alignment.BottomEnd).padding(end=parts.pad,bottom=parts.pad+(if(s.usesHand)44.dp else 54.dp)+76.dp))
            Column(Modifier.align(Alignment.BottomEnd).padding(parts.pad).width(parts.width),Arrangement.spacedBy(12.dp)) {
                val button=keys?.throws ?: tx("Space").takeIf {keyboard}
                if(!running && s.stroke.message.isNotBlank()) Plate(tx.timing(s.stroke.message))
                Box(Modifier.fillMaxWidth().then(if(s.usesHand)Modifier.height(44.dp).clip(Round)
                        .background(if(phase==TimedThrow.Phase.RELEASE)Gold else Paper).handFace(phase)
                    else Modifier.height(54.dp).plateShadow().outline(Gold)).throwClick(g),Alignment.Center) {
                    Row(horizontalArrangement=Arrangement.spacedBy(10.dp),verticalAlignment=Alignment.CenterVertically) {
                        button?.let {KeyCap(it)}
                        Title(s.stepLabel(phase),24,if(!s.usesHand || phase==TimedThrow.Phase.RELEASE)LocalSkin.current.onGold
                            else if(phase==TimedThrow.Phase.POWER)Color(0xff17140f) else Ink)
                    }
                }
                // the web shows neither while the hand swings, nor in the lesson
                if(running || s.lesson)Spacer(Modifier.height(56.dp))
                else Row(Modifier.height(56.dp),Arrangement.spacedBy(8.dp),Alignment.CenterVertically) {FixedType {
                    listOf("arc",s.sidePlan).forEachIndexed {i,id->
                        PlanPlate(s,id,parts.plate,{opened=it},Modifier.alpha(if(opened==id)0f else 1f).planDrag(g,id,{opened},{opened=it}),
                            if(keys!=null && c.row==i)Gold else LocalSkin.current.plateText)
                    }
                }}
            }
            if(opened.isNotEmpty())parts.open(opened=="arc").let {size->
                PlanOpen(s,opened,size,{opened=it},Modifier.planTrack(s,opened),
                    Modifier.align(Alignment.BottomEnd).padding(end=parts.pad*2+parts.width+8.dp,bottom=parts.pad+2.dp),mirror=true)
            }
            // clear of the throw on the right, whatever the language
            val position=Modifier.align(Alignment.BottomStart).padding(14.dp).widthIn(max=this@BoxWithConstraints.maxWidth-rail-42.dp)
            when {
                s.lesson -> LessonActions(g,true,position)
                keys!=null -> Hints(position,"L" to tx("Aim"),keys.shoulders to tx("Target"),"R" to tx("Stand"),
                    "D-pad" to tx("Plan"),keys.north to tx("View"),keys.menu to tx("Menu"))
                keyboard -> Hints(position,tx("Arrows") to tx("Aim"),"WASD" to tx("Stand"),"R F" to tx("Arc"),
                    "Q E" to tx("Side"),"V" to tx("View"),"Esc" to tx("Menu"))
            }
        } else if(!s.busy && !s.local && Placement.of(s.need)!=null) {
            Row(Modifier.align(Alignment.BottomCenter).padding(16.dp)) {
                Strong(waitingWord(g,tx),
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
            val foot=Modifier.align(Alignment.BottomCenter).padding(12.dp)
            when {
                s.hand!=null -> PlacePanel(g,foot,first)
                s.kind=="raise" -> RaisePanel(g,foot,touch=false,keys=!pointing,first)
                s.kind=="punish" -> PunishPanel(g,foot,first)
            }
        }
    }
    FlightPlates(g,c.glyphs?.south ?: tx("Space").takeIf {c.source==Source.KEYBOARD}) {s.skip()}
    PowerHud(g)
    BaseballOver(g)
    RaceHud(g)
    ReplayEnd(g)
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
    Box(Modifier.fillMaxSize().background(Ink).then(if(done)Modifier else Modifier.throwClick(g)),Alignment.Center) {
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
