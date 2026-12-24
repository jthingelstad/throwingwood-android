package com.throwingwood.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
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
    var retry by remember(hand.miss) { mutableStateOf(hand.miss) }
    LaunchedEffect(hand.miss) {
        if(retry!=null) { kotlinx.coroutines.delay(3000); retry=null }
    }
    val cue=when {
        timing==null -> retry ?: if(s.guided)"ready" else if(s.lesson)"moving" else null
        hand.guided && winding -> if(-angle()>=timing.back)"set" else "waitWhite"
        hand.guided -> if(angle()>=timing.stop)"letGo" else "waitGold"
        s.stroke.level=="hard" -> null
        winding -> "white"
        else -> "gold"
    }
    val skin=LocalSkin.current
    val kubb=s.state.child("aim").str("projectile")=="kubb" || s.need.optBoolean("drill")
    val tx=LocalPhrases.current
    val spoken=tx("Throwing hand. Press THROW to start the backswing. Press POWER at the white stripes, then RELEASE at gold.")
    Column(modifier.semantics { contentDescription=spoken },verticalArrangement=Arrangement.Bottom,horizontalAlignment=Alignment.CenterHorizontally) {
        if(timing!=null) {
            val back=hand.back
            Canvas(Modifier.fillMaxWidth().weight(1f).graphicsLayer { alpha=.76f }) {
                drawHand(timing,angle().toFloat(),winding,back,kubb,skin.mono)
            }
        }
        if(cue!=null) {
            Text(messages()("timedHand.$cue"),
                Modifier.background(skin.plate.copy(alpha=.84f),Corners).padding(horizontal=9.dp,vertical=5.dp)
                    .semantics { liveRegion=LiveRegionMode.Polite },
                color=skin.plateText,fontFamily=Body,fontSize=15.sp,lineHeight=18.sp,textAlign=TextAlign.Center,
                style=TextStyle(textDirection=TextDirection.Content))
        }
    }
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
        arc(left,right,9f,ink.copy(.48f))
        arc(left,right,5f,paper.copy(.8f))
        mark(-t.powerHi,-t.powerLo,winding,paper)
        val n=max(2,((t.powerHi-t.powerLo)/4).roundToInt())
        for(i in 1 until n)rotate((t.powerLo+(t.powerHi-t.powerLo)*i/n).toFloat(),Offset.Zero) {
            line(143f,173f,2f,ink)
        }
        mark(t.releaseLo,t.releaseHi,!winding,gold)
        if(!winding)rotate(back.toFloat(),Offset.Zero) {
            val hit=back in t.powerLo..t.powerHi
            drawCircle(ink,13f,Offset(0f,158f))
            val mid=if(hit)Offset(-2f,163f) else Offset(7f,164f)
            drawLine(paper,Offset(-7f,if(hit)157f else 152f),mid,3f)
            drawLine(paper,if(hit)mid else Offset(-7f,164f),Offset(7f,152f),3f)
        }
        rotate(-angle,Offset.Zero) {
            grip(kubb,mono,ink,gold)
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
