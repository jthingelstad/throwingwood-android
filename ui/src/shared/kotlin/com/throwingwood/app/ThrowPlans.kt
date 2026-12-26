package com.throwingwood.app

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import com.throwingwood.engine.*
import com.throwingwood.renderer.*
import kotlin.math.*

/** The web's throw rail beside a wide pitch (its layout.js railParts): the button, then ARC, TILT and the emotes. */
internal class Rail(short:Dp) {
    private val phone=short<520.dp
    val pad=if(phone)12.dp else 18.dp
    val width=(if(phone)236.dp else 280.dp)-pad*2
    val plate=if(phone)DpSize(70.dp,48.dp) else DpSize(86.dp,52.dp)
    /** ARC's open plate; TILT's or SPIN's. */
    fun open(arc:Boolean)=if(arc)DpSize(86.dp,if(phone)256.dp else 300.dp) else DpSize(if(phone)200.dp else 240.dp,84.dp)
}
/** What the plate beside ARC sets: a kubb's spin, a baton's tilt. */
internal val Session.sidePlan get()=if(state.child("aim").str("projectile")=="kubb" || need.optBoolean("drill"))"spin" else "tilt"
internal fun planWord(s:Session,id:String,tx:Phrases)=if(id=="arc" && s.control(id).drive)tx("Drive") else tx(id.uppercase())
/** ARC says the degrees the baton leaves at; TILT and SPIN how much, and to which side. */
internal fun planValue(s:Session,id:String,tx:Phrases):String {
    if(id=="arc")return "${s.state.child("aim").child("plan").num("loft").roundToInt()}°"
    val v=s.control(id).value
    val a=abs(v)
    val shown=when {
        id=="tilt" -> a.roundToInt().toString()
        a>0 && a<.01 -> "<"+tx.decimal(0.01,2)
        else -> tx.decimal((a*100).roundToInt()/100.0,2).trimEnd('0').trimEnd('.',',')
    }
    return if(shown=="0")shown else shown+tx(if(v<0)"Left" else "Right").take(1).uppercase()
}

/** A closed plate: its word over its value, small arrows on the edges it slides to. */
@NonSkippableComposable
@Composable internal fun PlanPlate(s:Session,id:String,size:DpSize,open:(String)->Unit,mod:Modifier=Modifier,edge:Color=LocalSkin.current.plateText) {
    val tx=LocalPhrases.current
    val skin=LocalSkin.current
    val arc=id=="arc"
    Column(Modifier.size(size).clip(Corners).background(DarkPlate).border(2.dp,edge,Corners).semantics {
        role=Role.Button
        onClick {open(id);true}
        customActions=listOf(-1,1).map {sign->
            CustomAccessibilityAction(if(sign<0)tx("Decrease") else tx("Increase")) {
                val control=s.control(id)
                s.setPlan(id,(control.value+sign*control.step).coerceIn(control.min,control.max));true
            }
        }
    }.then(mod).drawBehind {
        val w=this.size.width/2;val h=this.size.height/2
        val a=4.dp.toPx()
        for(sign in listOf(-1,1)) {
            val x=if(arc)w else w+(w-a)*sign
            val y=if(arc)h+(h-a)*sign else h
            drawPath(Path().apply {
                moveTo(x,y)
                if(arc) {lineTo(x-a,y-sign*a);lineTo(x+a,y-sign*a)}
                else {lineTo(x-sign*a,y-a);lineTo(x-sign*a,y+a)}
                close()
            },skin.plateText.copy(.6f))
        }
    },Arrangement.Center,Alignment.CenterHorizontally) {
        val spoken=if(arc && s.control(id).drive)tx("DRIVE") else tx(id.title())
        Text(planWord(s,id,tx).uppercase(),Modifier.clearAndSetSemantics {contentDescription=spoken},fontFamily=Body,fontSize=11.sp,
            lineHeight=11.sp,letterSpacing=.66.sp,fontWeight=FontWeight.Bold,color=skin.plateText)
        Text(planValue(s,id,tx),fontFamily=Head,fontSize=19.sp,lineHeight=20.sp,color=skin.plateText)
    }
}

internal val planBand=24.dp
/** The plate opened into its slider; [slide] reads the hand on its track. */
@NonSkippableComposable
@Composable internal fun PlanOpen(s:Session,id:String,size:DpSize,open:(String)->Unit,slide:Modifier,mod:Modifier=Modifier,mirror:Boolean=false) {
    val tx=LocalPhrases.current
    val skin=LocalSkin.current
    val Ink=Ink;val Gold=Gold;val Paper=Paper
    val arc=id=="arc"
    Column(mod.size(size).plateShadow(6).outline(Paper,6).padding(2.dp)) {
        Box(Modifier.fillMaxWidth().height(planBand).background(Ink).padding(bottom=2.dp)
            .background(skin.header).woodClick {open("")},Alignment.Center) {Title(planWord(s,id,tx).uppercase()+" "+planValue(s,id,tx),16)}
        val control=s.control(id)
        Canvas(Modifier.fillMaxSize().then(slide).graphicsLayer {if(mirror && arc)scaleX=-1f}) {
            val inset=(if(arc)18 else 16).dp.toPx()
            val run=(if(arc)this.size.height else this.size.width)-inset*2
            fun pos(f:Float)=if(arc)Offset(this.size.width*.32f,inset+run*(1-f)) else Offset(inset+run*f,this.size.height*.64f)
            drawLine(Ink,pos(0f),pos(1f),6.dp.toPx(),StrokeCap.Round)
            if(control.share>0)drawLine(Gold,pos(0f),pos(control.share.toFloat()),4.dp.toPx())
            // the web's hud.css: the long marks fill the lane, a step's go near half of it, a tick's less
            for(m in control.marks((run/density).toDouble())) {
                val xy=pos(m.at)
                val lane=this.size.width*.24f
                val a=if(arc)Offset(this.size.width*.7f,xy.y) else Offset(xy.x,xy.y-13.dp.toPx())
                val b=if(arc)Offset(a.x+lane*(if(m.long)1f else if(m.minor).22f else .45f),xy.y)
                    else Offset(xy.x,a.y-(if(m.long)13 else if(m.minor)4 else 7).dp.toPx())
                drawLine(Ink.copy(if(m.minor).6f else 1f),a,b,(if(m.long)3 else if(m.minor)1 else 2).dp.toPx())
            }
            // ARC's pointer, from the knob to its place on the scale
            if(arc) {
                val y=pos(control.fraction().toFloat()).y;val x=this.size.width*.7f-1.dp.toPx();val r=6.dp.toPx()
                drawPath(Path().apply {moveTo(x-r,y);lineTo(x,y-r);lineTo(x,y+r);close()},Ink)
            }
            val at=pos(control.fraction().toFloat())
            drawCircle(Ink,16.dp.toPx(),at)
            drawCircle(Paper,13.dp.toPx(),at)
            drawCircle(if(skin.dark || skin.mono)Gold else Color(0xffdbb37c),8.dp.toPx(),at)
            drawCircle(Ink,3.dp.toPx(),at)
        }
    }
}

/** While kubbs are raised or placed the panel has the button's corner: it is under the header then, the bubble alone. */
internal val Session.emotesAside get()=kind=="raise" || kind=="punish" || hand!=null
/** The web's emote button: a paper disc with the speech bubble. */
@Composable internal fun EmoteButton(g:Game,mod:Modifier=Modifier,disc:Boolean=true)=
    Box(mod.size(56.dp).woodClick {g.push(Page.PICK)}.then(if(disc)Modifier.background(Paper,CircleShape) else Modifier),Alignment.Center) {
        Art("emotes.png",Modifier.size(40.dp,36.dp),LocalPhrases.current("Emotes"))
    }
