package com.throwingwood.app

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import com.throwingwood.engine.*
import com.throwingwood.input.Source
import com.throwingwood.pitch.Counts
import com.throwingwood.renderer.FreeCam
import com.throwingwood.renderer.Session
import com.throwingwood.renderer.isMany
import com.throwingwood.renderer.stamp
import kotlinx.coroutines.delay
import kotlin.random.Random

/** The winner card stays up this long before the bots' next match (the web's watchTune.nextMs). */
private const val NEXT=20_000L
/** Which side throws first: the other one each match. */
private var first="A"

internal fun botsMatch(level:String,opening:String,wind:String,scene:String,first:String)=obj("mode" to "match",
    "seed" to Random.nextInt(Int.MAX_VALUE),"scene" to scene,"cpu" to "both","computer" to level,"first" to first,
    "opening" to opening,"raising" to "auto","wind" to wind,"maxTurns" to 60,"start" to stamp(),
    "teams" to obj("A" to botSide("North",level),"B" to botSide("South",level)))
private fun botSide(name:String,level:String)=obj("name" to name,
    "players" to org.json.JSONArray(listOf(obj("name" to name,"level" to level))))

/** Watch bots (the web's ?watch=1): two of the Backyard's bot play each other in its scene, match
 *  after match, until someone stops them. Nothing is kept, paid or counted as a game. */
fun Game.watchBots() {
    home()
    openLocal {
        stopped=false
        val b=backyard
        session.open(Session.Mode.WATCH,botsMatch(b.b.first(),b.opening,b.wind,b.scene,first))
        first=if(first=="A")"B" else "A"
        counts.add(Counts.Event.START_WATCH)
        page=Page.BOARD
    }
}

/** STOP THE BOTS: this match was the last until someone asks for the next. */
private var stopped by mutableStateOf(false)
private var thrower by mutableStateOf(false)
/** The hint goes after this long, or at the first move (the web's camTune.hintMs). */
private const val HINT=8_000L

/** The web's wideBox: the window as the engine's 400 x 240 frame sees it, less the header and a
 *  margin. Every measure in dp. */
internal fun wideBox(w:Double,h:Double,left:Double=0.0,top:Double=0.0,right:Double=0.0,bottom:Double=0.0):org.json.JSONObject {
    val k=minOf(w/400,h/240)
    val x=(w-400*k)/2
    val y=(h-240*k)/2
    return obj("left" to (left+16-x)/k,"right" to (w-right-16-x)/k,
        "top" to (top+(if(h>w)132 else 70)-y)/k,"bottom" to (h-bottom-16-y)/k)
}

/** Whether somebody watching sees the whole pitch or stands behind the thrower. */
internal val watchesThrower get()=thrower
internal fun switchView() {thrower=!thrower}
/** The button's word for who does not throw (the web's hud.ts hintFor): SEND ONE over the open emotes. */
internal val Game.watchWord get()=if(page==Page.PICK)"SEND ONE" else "WATCH"
/** The throw tray's word for who does not throw (the web's hud.js hintFor). */
@Composable internal fun WatchPlate(g:Game,size:Int,modifier:Modifier=Modifier)=Box(modifier.height(44.dp).background(Paper,Round),Alignment.Center) {
    Title(LocalPhrases.current(g.watchWord),size,Ink)
}

internal val Session.watchedWide get()=mode==Session.Mode.WATCH || mode==Session.Mode.REPLAY || observed

/** The wide view and the watcher's own camera over it. One finger or the mouse turns it, two fingers
 *  or the wheel come closer, turn and move; the right button moves. [below] is kept clear of the pitch. */
@NonSkippableComposable @Composable internal fun WatchCamera(g:Game,below:Dp=0.dp,moved:(Boolean)->Unit) {
    g.revision
    val s=g.session
    val density=LocalDensity.current
    val window=LocalWindowInfo.current.containerSize
    val edges=WindowInsets.safeDrawing
    val turned=LocalLayoutDirection.current
    val box=with(density) { wideBox(window.width.toDp().value.toDouble(),window.height.toDp().value.toDouble(),
        edges.getLeft(this,turned).toDp().value.toDouble(),edges.getTop(this).toDp().value.toDouble(),
        edges.getRight(this,turned).toDp().value.toDouble(),edges.getBottom(this).toDp().value.toDouble()+below.value) }
    val k=minOf(window.width/400.0,window.height/240.0).coerceAtLeast(.1)
    LaunchedEffect(s.openedAt,box.toString(),thrower) { s.look(if(thrower)null else box);moved(s.free.moved) }
    if(!thrower)Box(Modifier.fillMaxSize().pointerInput(k) {
        awaitPointerEventScope { while(true) {
            val event=awaitPointerEvent()
            val free=s.free
            val down=event.changes.filter { it.pressed && it.previousPressed }
            when {
                event.type==PointerEventType.Scroll -> free.wheel(event.changes.first().scrollDelta.y*16.0)
                down.size>=2 -> {
                    val (a,b)=down
                    val was=b.previousPosition-a.previousPosition
                    val now=b.position-a.position
                    if(was.getDistance()>1 && now.getDistance()>1)free.zoom((was.getDistance()/now.getDistance()).toDouble())
                    free.turn(FreeCam.turned(was.x,was.y,now.x,now.y),0.0)
                    val by=(a.position+b.position-a.previousPosition-b.previousPosition)/2f
                    free.drag(by.x/k,by.y/k)
                }
                down.size==1 -> {
                    val by=down[0].position-down[0].previousPosition
                    if(by.getDistance()==0f)continue
                    if(event.buttons.isSecondaryPressed || event.buttons.isTertiaryPressed || event.keyboardModifiers.isShiftPressed)
                        free.drag(by.x/k,by.y/k)
                    else free.look((by.x/this@pointerInput.density).toDouble(),(by.y/this@pointerInput.density).toDouble())
                }
                else -> continue
            }
            event.changes.forEach { it.consume() }
            if(free.moved)moved(true)
        } }
    })
}
/** What the camera answers to, for a few seconds or until it is moved, and the way back from where it went. */
@Composable internal fun CameraHint(g:Game,moved:Boolean,modifier:Modifier,reset:()->Unit) {
    val tx=LocalPhrases.current
    var hint by remember { mutableStateOf(true) }
    LaunchedEffect(moved) { if(moved)hint=false else {delay(HINT);hint=false} }
    if(!thrower)Row(modifier,Arrangement.spacedBy(8.dp),Alignment.CenterVertically) {
        if(hint)Strong(tx(if(g.controls.source==Source.TOUCH)"Drag to look around. Pinch to zoom."
            else "Drag to look around. Scroll to zoom."),Modifier.outline(Paper,4).padding(10.dp,6.dp),14)
        if(moved)Act(tx("RESET VIEW"),"cam-reset",Modifier.width(IntrinsicSize.Max)) {g.session.free.reset(g.session.reduced);reset()}
    }
}
/** WIDE VIEW or THROWER'S VIEW, whichever is not on. */
@Composable internal fun ViewButton(modifier:Modifier=Modifier)=
    Act(LocalPhrases.current(if(thrower)"WIDE VIEW" else "THROWER'S VIEW"),"view",modifier.width(IntrinsicSize.Max)) {switchView()}
/** Watching the bots, or a shared match: the two views, and in the wide one the watcher's own camera. An upright
 *  screen's button for a shared match stands under the header's words (Hud). */
@Composable internal fun WatchView(g:Game,modifier:Modifier) {
    val window=LocalWindowInfo.current.containerSize
    val tall=window.height>window.width
    var moved by remember { mutableStateOf(g.session.free.moved) }
    Box(modifier.fillMaxSize()) {
        WatchCamera(g) {moved=it}
        if(g.session.variant.isMany && g.session.observed) {
            // the tiles and the plate have the top: the button is at the foot, with the words over it
            val low=!tall && with(LocalDensity.current) {window.height.toDp()}<=500.dp
            val note=openingNote(g,g.pitch)
            Column(Modifier.align(Alignment.BottomStart),Arrangement.spacedBy(8.dp)) {
                if(!low)note?.let {OpeningNote(it)}
                CameraHint(g,moved,Modifier) {moved=false}
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically) {
                    ViewButton()
                    if(low)note?.let {OpeningNote(it)}
                }
            }
            return@Box
        }
        if(!tall)ViewButton(Modifier.align(Alignment.TopEnd))
        else if(!g.session.observed)ViewButton(Modifier.align(Alignment.TopStart).padding(top=112.dp))
        CameraHint(g,moved,Modifier.align(Alignment.BottomStart)) {moved=false}
    }
}

@Composable internal fun BotsEnd(g:Game,modifier:Modifier) {
    g.revision
    val tx=LocalPhrases.current
    val s=g.session
    val need=s.need
    val names=need.child("teams")
    val won=need.child("winner")
    LaunchedEffect(stopped) { if(!stopped) { delay(NEXT);g.watchBots() } }
    Box(Modifier.fillMaxSize().then(modifier).padding(14.dp),Alignment.Center) {
        Column(Modifier.widthIn(max=440.dp).fillMaxWidth().appear().plateShadow(14,5).outline(Paper,14)
            .verticalScroll(rememberScrollState()).padding(17.dp),Arrangement.spacedBy(12.dp)) {
            PopTitle((if(s.winner.isEmpty())tx("Game over") else tx("{0} wins",tx(names.str(s.winner)))).uppercase(),40,
                Modifier.fillMaxWidth(),TextAlign.Center)
            Copy(endSentence(need,tx,null) {tx(names.str(it))},Modifier.fillMaxWidth().wrapContentWidth())
            if(won.optInt("thrown")>0)Copy(tx("baton hits {0}%",Math.round(100.0*won.optInt("hits")/won.optInt("thrown"))),
                Modifier.fillMaxWidth().wrapContentWidth())
            if(!stopped)Copy(tx("The next match starts in {0} seconds.",NEXT/1000),Modifier.fillMaxWidth().wrapContentWidth())
            Act(tx("NEXT MATCH"),"next-match",Modifier.fillMaxWidth(),Gold) {g.watchBots()}
            Line {
                Act(tx("SCORE SHEET"),"sheet",Modifier.weight(1f)) {g.openSheet()}
                if(!stopped)Act(tx("STOP THE BOTS"),"stop",Modifier.weight(1f)) {stopped=true}
            }
            Act(tx("Home"),"home",Modifier.fillMaxWidth()) {g.home()}
        }
    }
}
