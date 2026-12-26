package com.throwingwood.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.*
import com.throwingwood.engine.*
import com.throwingwood.input.*
import com.throwingwood.renderer.*
import kotlin.math.*

/** This overlay takes no pointer input. Both shells keep the button in the same place. */
@NonSkippableComposable
@Composable fun ThrowHand(s:Session,modifier:Modifier,angle:()->Double) {
    val hand=s.stroke.hand
    val timing=hand.timing
    val winding=hand.step==HandStroke.Step.POWER
    val skin=LocalSkin.current
    val kubb=s.state.child("aim").str("projectile")=="kubb" || s.need.optBoolean("drill")
    val tx=LocalPhrases.current
    val spoken=tx("Throwing hand. Press THROW to start the backswing. Press POWER at the white stripes, then RELEASE at gold.")
    Column(modifier.semantics { contentDescription=spoken },verticalArrangement=Arrangement.Bottom,horizontalAlignment=Alignment.CenterHorizontally) {
        if(timing!=null) {
            val back=hand.back
            val measure=rememberTextMeasurer()
            val power=messages()("timedHand.power")
            val release=messages()("timedHand.release")
            Box(Modifier.fillMaxWidth().weight(1f)) {
            Canvas(Modifier.fillMaxSize()) {
                drawHand(timing,angle().toFloat(),winding,back,kubb,skin.mono)
            }
            Canvas(Modifier.fillMaxSize()) {
                if(winding)markName(measure,power,-(timing.powerLo+timing.powerHi)/2-27,true)
                markName(measure,release,(timing.releaseLo+timing.releaseHi)/2+35,!winding)
            }
            }
        }
    }
}

/** What to press next, high over the pitch and clear of the hand (the web's hand cue). */
@NonSkippableComposable
@Composable fun HandCue(s:Session,modifier:Modifier=Modifier,angle:()->Double) {
    if(!s.usesHand || !s.ready)return
    val hand=s.stroke.hand
    val timing=hand.timing
    val winding=hand.step==HandStroke.Step.POWER
    var retry by remember(hand.miss) { mutableStateOf(hand.miss) }
    LaunchedEffect(hand.miss) {
        if(retry!=null) { kotlinx.coroutines.delay(3000); retry=null }
    }
    var thrown by androidx.compose.runtime.saveable.rememberSaveable(s.matchKey()) { mutableStateOf(false) }
    LaunchedEffect(s.verdict) { if(s.verdict!=null)thrown=true }
    val cue=when {
        timing==null -> retry ?: if(s.guided)"ready" else if(s.lesson)"moving" else if(s.mode==Session.Mode.PRACTICE && !thrown && s.stroke.level!="hard")"aim" else null
        hand.guided && winding -> if(-angle()>=timing.back)"set" else "waitWhite"
        hand.guided -> if(angle()>=timing.stop)"letGo" else "waitGold"
        s.stroke.level=="hard" -> null
        winding -> "white"
        else -> "gold"
    }
    if(cue==null)return
    val skin=LocalSkin.current
    Text(messages()("timedHand.$cue"),
        modifier.widthIn(max=390.dp).background(skin.plate,RoundedCornerShape(16.dp)).padding(14.dp,8.dp)
            .semantics { liveRegion=LiveRegionMode.Polite },
        color=skin.plateText,fontFamily=Body,fontWeight=FontWeight.Bold,fontSize=15.sp,lineHeight=18.sp,textAlign=TextAlign.Center,
        style=TextStyle(textDirection=TextDirection.Content))
}

/** The king stands between the thrower and the target: said over THROW before the swing (the web's coach.js withKing). */
@NonSkippableComposable
@Composable fun KingCue(s:Session,modifier:Modifier=Modifier) {
    if(!s.ready || s.stroke.phase!=TimedThrow.Phase.THROW || !s.state.child("aim").optBoolean("kingInLine"))return
    val tx=LocalPhrases.current
    Text(tx("The king is in the way").uppercase(tx.locale),
        modifier.widthIn(max=280.dp).background(Ink,RoundedCornerShape(8.dp)).padding(12.dp,7.dp).semantics {liveRegion=LiveRegionMode.Polite},
        color=Paper,fontFamily=Body,fontWeight=FontWeight.ExtraBold,fontSize=15.sp,lineHeight=19.sp,letterSpacing=.04.em)
}

/** A mark's name inside the tip's path, the next one larger. None where the hand is small, as on the web. */
private fun DrawScope.markName(measure:TextMeasurer,words:String,angle:Double,next:Boolean) {
    val k=size.minDimension/372f
    if(k/density<.95f)return
    val r=(138-if(next)34 else 30)*k
    val at=Offset(center.x+sin(angle*PI/180).toFloat()*r,size.height-186*k+cos(angle*PI/180).toFloat()*r)
    val style=TextStyle(fontFamily=Head,fontSize=(max(14f,(if(next)25 else 19)*k/density)*density).toSp())
    val text=measure.measure(words,style,softWrap=false)
    val corner=Offset(at.x-text.size.width/2f,at.y-text.size.height/2f)
    drawText(text,Color(0xff17140f),corner,drawStyle=Stroke(5.dp.toPx(),join=StrokeJoin.Round))
    // said again: Android keeps the outline's style for the next drawing of the same words
    drawText(text,Color.White,corner,drawStyle=Fill)
}

/** The hand swings about the shoulder. Zero hangs down, power to the left, release to
 *  the right. Scale the whole drawing together, leaving the tip exactly on the cursor. */
internal fun DrawScope.drawHand(t:HandTiming,angle:Float,winding:Boolean,back:Double,kubb:Boolean,mono:Boolean) {
    val k=size.minDimension/372f
    if(k<=0)return
    val ink=Color(0xff17140f)
    val paper=Color.White
    val gold=if(mono)paper else Color(0xfff2b705)
    withTransform({
        translate(center.x,size.height-186*k)
        scale(k,k,Offset.Zero)
    }) {
        fun arc(low:Double,high:Double,width:Float,color:Color) {
            drawArc(color,90f-high.toFloat(),(high-low).toFloat(),false,
                Offset(-158f,-158f),Size(316f,316f),style=Stroke(width))
        }
        fun line(top:Float,bottom:Float,width:Float,color:Color)=
            drawLine(color,Offset(0f,top),Offset(0f,bottom),width)
        fun mark(lo:Double,hi:Double,hot:Boolean,color:Color) {
            val depth=if(hot)38f else 30f
            arc(lo-1.5,hi+1.5,depth+7,ink)
            arc(lo,hi,depth,color)
        }
        val left=-min(178.0,t.powerHi+22)
        val right=min(120.0,t.releaseHi+25)
        arc(left,right,9f,ink.copy(if(mono)1f else .25f))
        arc(left,right,5f,paper.copy(if(mono)1f else .6f))
        mark(-t.powerHi,-t.powerLo,winding,paper)
        val n=max(2,((t.powerHi-t.powerLo)/4).roundToInt())
        for(i in 1 until n)rotate((t.powerLo+(t.powerHi-t.powerLo)*i/n).toFloat(),Offset.Zero) {
            line(143f,173f,2f,ink)
        }
        mark(t.releaseLo,t.releaseHi,!winding,if(mono)paper else Color(0xffffd23f))
        // where the POWER tap fell: a tick in its mark, or a cross, upright wherever the mark is
        if(!winding) {
            val hit=back in t.powerLo..t.powerHi
            val turn=Math.toRadians(back)
            val at=Offset((-158*sin(turn)).toFloat(),(158*cos(turn)).toFloat())
            val drawn=if(mono && hit)ink else paper
            fun stroke(p:Offset,q:Offset)=drawLine(drawn,at+p,at+q,3f,StrokeCap.Round)
            drawCircle(if(mono)(if(hit)paper else ink) else if(hit)Color(0xff3fae4a) else Color(0xffe0402b),11f,at)
            drawCircle(drawn,11f,at,style=Stroke(3f))
            if(hit){stroke(Offset(-5f,0f),Offset(-1f,4f));stroke(Offset(-1f,4f),Offset(5f,-4f))}
            else {stroke(Offset(-4f,-4f),Offset(4f,4f));stroke(Offset(4f,-4f),Offset(-4f,4f))}
        }
        rotate(-angle,Offset.Zero) {
            // painted whole before it is blended: the pitch shows through the hand, never its own parts
            drawIntoCanvas {
                it.saveLayer(Rect(-48f,-24f,48f,180f),Paint().apply {alpha=.68f})
                grip(kubb,mono,ink,gold)
                it.restore()
            }
            line(132f,178f,7f,ink)
            line(132f,178f,3f,paper)
        }
    }
}

private fun DrawScope.grip(kubb:Boolean,mono:Boolean,ink:Color,gold:Color) {
    fun relief(light:Color,shade:Color)=Brush.horizontalGradient(
        if(mono)listOf(Color.White,Color.White) else listOf(light,shade),startX=-18f,endX=19f)
    fun part(x:Float,y:Float,w:Float,h:Float,r:Float,fill:Brush) {
        val pos=Offset(x,y)
        val dim=Size(w,h)
        drawRoundRect(fill,pos,dim,CornerRadius(r))
        drawRoundRect(ink,pos,dim,CornerRadius(r),style=Stroke(2.6f))
    }
    val skin=relief(Color(0xffffdfb8),Color(0xffdba377))
    val sleeve=relief(gold,Color(0xffdc9200))
    part(-13f,0f,26f,48f,7f,skin)
    part(-20f,-14f,40f,32f,12f,sleeve)
    part(-19f,9f,38f,10f,4f,sleeve)
    part(-20f,31f,40f,55f,17f,skin)
    val w=if(kubb)17f else 9f
    val wood=if(mono)SolidColor(Color.White) else Brush.horizontalGradient(
        listOf(Color(0xffc5935a),Color(0xffffe4b2),Color(0xffc5935a)),startX=-w,endX=w)
    part(-w,54f,2*w,84f,if(kubb)1f else 5f,wood)
    if(kubb) {
        drawLine(ink,Offset(9f,85f),Offset(9f,137f),2f)
        drawLine(ink,Offset(-16f,130f),Offset(16f,130f),2f)
    } else {
        drawOval(ink,Offset(-9f,129f),Size(18f,9f),style=Stroke(2f))
    }
    for(i in 3 downTo 0)part(-21f+i,43f+i*10f,(if(kubb)39f else 34f)-i*1.8f,12f,6f,skin)
    rotate(30f,Offset(12f,45f)) { part(5f,30f,15f,33f,7f,skin) }
}

/** The throw button's face while the hand is drawn: a baton on THROW, POWER in its white stripes, RELEASE gold. */
@Composable internal fun Modifier.handFace(phase:TimedThrow.Phase):Modifier {
    val ink=Ink
    return drawBehind {
        when(phase) {
            TimedThrow.Phase.POWER -> {
                drawRect(Color.White)
                // 5 of white and 3 of grey, leaning as the web's (115 degrees)
                val step=8.dp.toPx()
                val lean=tan(25*PI/180).toFloat()*size.height
                val across=step/cos(25*PI/180).toFloat()
                var x=-lean
                while(x<size.width+lean) {
                    drawLine(Color(0xffe2e0d9),Offset(x+lean,0f),Offset(x,size.height),3.dp.toPx())
                    x+=across
                }
            }
            TimedThrow.Phase.THROW -> {
                val w=8.dp.toPx();val h=24.dp.toPx()
                val at=Offset(size.width*.08f,(size.height-h)/2)
                val round=CornerRadius(4.dp.toPx())
                rotate(23f,at+Offset(w/2,h/2)) {
                    drawRoundRect(Color(0xffe8a154),at,Size(w,h),round)
                    drawLine(ink,at+Offset(0f,h/2),at+Offset(w,h/2),1.5.dp.toPx())
                    drawRoundRect(ink,at,Size(w,h),round,style=Stroke(2.dp.toPx()))
                }
            }
            else -> Unit
        }
    }
}
