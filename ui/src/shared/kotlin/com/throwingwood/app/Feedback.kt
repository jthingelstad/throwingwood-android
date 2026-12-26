package com.throwingwood.app

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import com.throwingwood.engine.*
import com.throwingwood.pitch.*
import com.throwingwood.renderer.Session
import kotlinx.coroutines.CancellationException
import org.json.JSONObject
import kotlin.math.*

// SEND FEEDBACK, the web's src/ui/report.ts and src/ui/paint.ts: what it is about, one or two answers, and the
// pitch as it stood to paint on, sent with the game as it was when the card opened.

private const val WITH_THROW="This sends what you typed with this game as it stands (its options, names and throws), so the throw can be played again and tested. It is kept privately and not published."
private const val WITH_GAME="This sends what you typed with this game as it stands (its options, names and throws). It is kept privately and not published."
private const val WITHOUT_GAME="This sends what you typed, your language and the game's version. It is kept privately and not published."

/** The game as it stands now, for a report. Read once, when the card opens. */
internal fun Game.report(window:IntSize,density:Float):GameReport {
    val s=session
    val board=overBoard
    val r=pitch
    val told=obj("mode" to when {
        !board -> "settings"
        r!=null -> "pitch"
        s.mode==Session.Mode.PRACTICE -> "practice"
        s.mode==Session.Mode.WATCH -> "watch"
        else -> "solo"
    },"client" to if(hasApi)api.client else "","language" to language.effective,"at" to System.currentTimeMillis(),
        "build" to obj("version" to if(hasApi)api.version else ""),"viewport" to obj("w" to (window.width/density).roundToInt(),"h" to (window.height/density).roundToInt(),"dpr" to density.toDouble()))
    if(!board)return GameReport(told,emptyList())
    told.put("engine",s.engine.version).put("phase",s.phase).put("need",obj().apply {
        for(k in listOf("kind","side","turn","throws","cpu","practice","drill","surface","winner","how","resignPending"))
            s.need.opt(k)?.takeIf {it!=JSONObject.NULL}?.let {put(k,it)}
    })
    if(r!=null)told.put("pitch",r.code).put("match",obj("n" to r.n,"seq" to r.seq))
    fun <T> asked(what:()->T)=runCatching(what).getOrNull()
    val view=asked {s.engine.call("frameView")} ?: s.state
    val thrown=if(s.busy)null else asked {s.engine.call("reportThrow")}
    return GameReport.of(told,s.trail(),s.beforeLast,thrown,view.items("items"),r?.members?.objects()?.map {it.str("id")}.orEmpty())
}

@Composable internal fun Feedback(g:Game) {
    val tx=LocalPhrases.current
    val window=LocalWindowInfo.current.containerSize
    val density=LocalDensity.current.density
    val report=remember {g.report(window,density)}
    val board=remember {g.overBoard}
    var kind by remember {mutableStateOf(if(report.threw)"throw" else "feedback")}
    var happened by remember {mutableStateOf("")}
    var should by remember {mutableStateOf("")}
    var text by remember {mutableStateOf("")}
    var said by remember {mutableStateOf("")}
    var sending by remember {mutableStateOf(false)}
    var sent by remember {mutableStateOf(false)}
    val pad=remember {if(report.picture.isEmpty())null else PaintPad(report.picture)}
    val open=!sending && !sent
    Column(verticalArrangement=gap) {
        if(board)Segments(listOf("throw","feedback"),kind,Modifier.fillMaxWidth(),off=if(open)emptySet() else setOf("throw","feedback"),
            words={if(it=="throw")"A throw looked wrong" else "Something else"}) {kind=it;said=""}
        if(kind=="throw") {
            Field(tx("What happened?"),happened,3) {if(open)happened=GameReport.clip(it,GameReport.CHARS)}
            Field(tx("What should have happened?"),should,3) {if(open)should=GameReport.clip(it,GameReport.CHARS)}
        } else {
            Field(tx("What would you like to tell us?"),text,4) {if(open)text=GameReport.clip(it,GameReport.FEEDBACK_CHARS)}
            Copy(tx("A problem, an idea, something you liked or did not. Anything."),size=14)
        }
        if(pad!=null)PaintPicture(pad,open)
        Copy(tx(if(kind=="throw")WITH_THROW else if(board)WITH_GAME else WITHOUT_GAME),color=Muted,size=14)
        if(said!="")Strong(tx(said),Modifier.semantics {liveRegion=LiveRegionMode.Polite})
        // what was said, and the button under it, are at the card's foot: it goes there by itself
        val foot=remember {BringIntoViewRequester()}
        LaunchedEffect(said) {if(said!="") {withFrameNanos {};foot.bringIntoView()}}
        Box(Modifier.fillMaxWidth().bringIntoViewRequester(foot).padding(bottom=3.dp)) { // (the button's shadow)
            if(sent)Act(tx(if(board)"BACK TO THE PITCH" else "DONE"),"feedback-done",color=Gold) {g.home(board)}
            else Act(tx("SEND"),"send",color=Gold,enabled=!sending) {
                if(kind=="throw" && happened.isBlank() && should.isBlank()) {said="Write what happened, or what should have happened.";return@Act}
                if(kind=="feedback" && text.isBlank()) {said="Write what you would like to tell us.";return@Act}
                val message=if(kind=="throw")report.throwLooked(happened,should,pad?.message()) else report.anything(text,pad?.message())
                sending=true
                said="Sending..."
                g.runTask(false) {
                    try {
                        g.api.send("report","POST",message)
                        g.counts.add(Counts.Event.SENT)
                        said="Sent, thank you."
                        sent=true
                    } catch(e:CancellationException) {throw e} catch(e:Exception) {
                        said=when((e as? Refusal)?.payload?.str("code")) {
                            "too-many" -> "Too many sent at once. Try again in a moment."
                            "too-big" -> "That is too long to send."
                            null -> "The server could not be reached."
                            else -> "That did not work. Try again in a moment."
                        }
                    } finally {sending=false}
                }
            }
        }
    }
}
/** Done: the board from its menu, or the page this was opened from. */
private fun Game.home(board:Boolean) {
    back()
    if(board && page==Page.MENU)back()
}

/** What is painted, in the pitch's metres. The brush is as wide as a fingertip on the first picture drawn. */
internal class PaintPad(val pieces:List<JSONObject>) {
    val bounds=Paint.bounds(pieces)
    val strokes=mutableStateListOf<List<Paint.At>>()
    var brush=0.0
        private set
    var full by mutableStateOf(false)
    fun fit(dpPerMetre:Float) {if(brush==0.0)brush=Math.round(max(.1,BRUSH_DP/dpPerMetre.toDouble()).coerceAtMost(Paint.BRUSH_MAX)*100)/100.0}
    private val points get()=strokes.sumOf {it.size}
    fun down(at:Paint.At):Boolean {
        full=strokes.size>=Paint.STROKES || points>=Paint.POINTS
        if(!full)strokes+=listOf(at)
        return !full
    }
    fun move(at:Paint.At) {
        val stroke=strokes.lastOrNull() ?: return
        if(hypot(at.x-stroke.last().x,at.y-stroke.last().y)<brush*STEP)return
        if(points>=Paint.POINTS) {full=true;return}
        strokes[strokes.lastIndex]=stroke+at
    }
    fun undo() {strokes.removeLastOrNull();full=false}
    fun clear() {strokes.clear();full=false}
    fun message()=if(strokes.isEmpty() || brush==0.0)null else Paint.message(brush,strokes)
    private companion object {const val BRUSH_DP=13;const val STEP=.35}
}

/** Standing (the far baseline at the top) or lying (at the right): whichever shows the pitch bigger. */
internal class PaintFit(private val b:Paint.Box,width:Float,most:Float) {
    private val across=(b.x1-b.x0).toFloat()
    private val along=(b.y1-b.y0).toFloat()
    val upright=min(width/across,most/along)>=min(width/along,most/across)
    val scale=if(upright)min(width/across,most/along) else min(width/along,most/across)
    val w=(if(upright)across else along)*scale
    val h=(if(upright)along else across)*scale
    fun at(p:Paint.At)=if(upright)Offset(((p.x-b.x0)*scale).toFloat(),((b.y1-p.y)*scale).toFloat()) else Offset(((p.y-b.y0)*scale).toFloat(),((p.x-b.x0)*scale).toFloat())
    fun metres(o:Offset)=if(upright)Paint.At(b.x0+o.x/scale,b.y1-o.y/scale) else Paint.At(b.x0+o.y/scale,b.y0+o.x/scale)
}

@Composable private fun PaintPicture(pad:PaintPad,open:Boolean) {
    val tx=LocalPhrases.current
    val what=tx("The pitch from above, as it stood. Paint on it with a finger or the mouse.")
    val near=tx("YOUR BASELINE");val far=tx("FAR BASELINE")
    val measurer=rememberTextMeasurer()
    val label=TextStyle(fontFamily=Body,fontWeight=FontWeight.Bold,fontSize=11.sp,color=Color.White.copy(.85f))
    val ink=Ink;val teamA=Gold;val teamB=Lilac
    val tall=with(LocalDensity.current) {LocalWindowInfo.current.containerSize.height.toDp()}
    Copy(tx("If it helps, paint where it happened on the pitch."),size=14)
    BoxWithConstraints(Modifier.fillMaxWidth(),Alignment.Center) {
        val u=LocalDensity.current.density
        val fit=remember(maxWidth,tall,u) {PaintFit(pad.bounds,(maxWidth.value-6)*u,max(190f,tall.value*.55f)*u).also {pad.fit(it.scale/u)}}
        Canvas(Modifier.border(3.dp,ink,androidx.compose.foundation.shape.RoundedCornerShape(6.dp)).padding(3.dp).size((fit.w/u).dp,(fit.h/u).dp).clipToBounds()
            .semantics {contentDescription=what}
            // a finger here paints: it never scrolls the card
            .pointerInput(fit,open) {
                if(open)awaitEachGesture {
                    val down=awaitFirstDown(requireUnconsumed=false)
                    down.consume()
                    if(!pad.down(fit.metres(down.position)))return@awaitEachGesture
                    drag(down.id) {it.consume();pad.move(fit.metres(it.position))}
                }
            }) {
            fun shape(points:List<Paint.At>)=Path().apply {points.forEachIndexed {i,p->fit.at(p).let {if(i==0)moveTo(it.x,it.y) else lineTo(it.x,it.y)}};close()}
            val white=Color.White.copy(.9f)
            drawRect(Color(0xff3f7a2a))
            val pitch=shape(listOf(Paint.At(-2.5,0.0),Paint.At(2.5,0.0),Paint.At(2.5,8.0),Paint.At(-2.5,8.0)))
            drawPath(pitch,Color(0xff5fa43c))
            drawPath(pitch,white,style=Stroke(1.5f*u))
            drawLine(white,fit.at(Paint.At(-2.5,4.0)),fit.at(Paint.At(2.5,4.0)),1.5f*u)
            for(x in listOf(-2.5,2.5))for(y in listOf(0.0,4.0,8.0))drawCircle(Color.White,2.5f*u,fit.at(Paint.At(x,y)))
            val out=12*u/fit.scale
            fun word(t:String,y:Double) {
                val m=measurer.measure(t,label,maxLines=1)
                val c=fit.at(Paint.At(0.0,y))
                rotate(if(fit.upright)0f else -90f,c) {drawText(m,topLeft=c-Offset(m.size.width/2f,m.size.height/2f))}
            }
            if(pad.bounds.y0 < -out)word(near,-out.toDouble())
            if(pad.bounds.y1>8+out)word(far,8.0+out)
            for(p in pad.pieces) {
                val k=p.str("kind")
                if(k=="stake")continue
                val seen=Paint.footprint(p)
                // a kubb is a few dots across on a phone: up to half again its size, so its colour shows
                val grow=if(k=="baton")1.0 else (7*u/(2*Paint.size(k)[0]*fit.scale)).coerceIn(1.0,1.6)
                val x=p.num("x");val y=p.num("y")
                val path=shape(seen.outline.map {Paint.At(x+(it.x-x)*grow,y+(it.y-y)*grow)})
                val wood=Color(0xffc8955a)
                val fill=if(k=="king")Color(0xfff4ecd8) else if(k=="baton")wood else when(p.str("team")) {"A"->teamA;"B"->teamB;else->wood}
                drawPath(path,fill,if(seen.lying).55f else 1f)
                drawPath(path,ink,style=Stroke((if(seen.lying)1f else 1.5f)*u))
                if(k=="king" && !seen.lying)drawCircle(ink,1.5f*u,fit.at(Paint.At(x,y)))
            }
            // one layer, so a stroke over a stroke is no darker
            if(pad.strokes.isNotEmpty()) {
                val paint=Color(0xffe83cc8)
                drawContext.canvas.saveLayer(Rect(Offset.Zero,size),androidx.compose.ui.graphics.Paint().apply {alpha=.45f})
                val wide=(2*pad.brush*fit.scale).toFloat()
                for(s in pad.strokes) {
                    if(s.size==1)drawCircle(paint,wide/2,fit.at(s[0]))
                    else drawPath(Path().apply {s.forEachIndexed {i,p->fit.at(p).let {if(i==0)moveTo(it.x,it.y) else lineTo(it.x,it.y)}}},paint,
                        style=Stroke(wide,cap=StrokeCap.Round,join=StrokeJoin.Round))
                }
                drawContext.canvas.restore()
            }
        }
    }
    Row(horizontalArrangement=gap,verticalAlignment=Alignment.CenterVertically) {
        val any=pad.strokes.isNotEmpty() && open
        Act(tx("UNDO"),"paint-undo",Modifier,enabled=any) {pad.undo()}
        Act(tx("CLEAR"),"paint-clear",Modifier,enabled=any) {pad.clear()}
        if(pad.full)Copy(tx("That is as much paint as one report can carry."),Modifier.weight(1f),size=14)
    }
}
