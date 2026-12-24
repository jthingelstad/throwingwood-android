package com.throwingwood.app

import com.throwingwood.input.PlanSlide
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*
import com.throwingwood.engine.*
import com.throwingwood.renderer.*
import org.json.JSONArray
import org.json.JSONObject

import android.os.SystemClock
import android.view.MotionEvent
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.semantics.*
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import kotlin.math.*
import androidx.compose.foundation.shape.CircleShape

@OptIn(ExperimentalComposeUiApi::class)
@NonSkippableComposable
@Composable fun Tray(g:Game,mod:Modifier,wide:Boolean,last:String,opened:String,open:(String)->Unit,press:(Double)->Unit) {
    val tx=LocalPhrases.current
    val skin=LocalSkin.current
    val Ink=Ink;val Gold=Gold;val Paper=Paper
    val s=g.session;g.revision
    val phase=s.stroke.phase
    val running=phase!=TimedThrow.Phase.THROW
    val plan=s.state.child("aim").child("plan")
    val k=if(s.state.child("aim").str("projectile")=="kubb" || s.need.optBoolean("drill"))"spin" else "tilt"
    DisposableEffect(opened) {
        s.planning=opened=="arc"
        g.revision++
        onDispose {s.planning=false}
    }
    val hint:@Composable (Modifier)->Unit={m->
        val words=if(!running && last.isNotBlank())tx.timing(last) else if(g.page==Page.PICK)tx("SEND ONE") else s.stepLabel(phase)
        Box(m.heightIn(min=44.dp).background(if(running && !(s.usesHand && phase==TimedThrow.Phase.POWER))Gold else Paper,Round).clip(Round)
            .then(if(s.usesHand)Modifier.handFace(phase) else Modifier)
            .then(if(skin.dark || skin.mono)Modifier.border(2.dp,Ink,Round) else Modifier)
            .semantics{role=Role.Button;onClick {press(SystemClock.uptimeMillis()/1000.0);true}}
            .pointerInteropFilter { if(it.actionMasked==MotionEvent.ACTION_DOWN) {open("");press(it.eventTime/1000.0)};true },Alignment.Center){
            Title(words,if(words.length>9)15 else if(wide)19 else 18,if(s.usesHand && phase==TimedThrow.Phase.POWER)Color(0xff17140f) else if(running)skin.onGold else Ink)
        }
    }
    fun label(id:String)=if(id=="arc" && s.control(id).drive)tx("Drive") else tx(id.uppercase())
    fun value(id:String):String {
        if(id=="arc") return "${plan.num("loft").roundToInt()}°"
        val v=s.control(id).value
        val a=abs(v)
        val shown=when {
            id=="tilt" -> a.roundToInt().toString()
            a>0 && a<.01 -> "<"+tx.decimal(0.01,2)
            else -> tx.decimal((a*100).roundToInt()/100.0,2).trimEnd('0').trimEnd('.',',')
        }
        return if(shown=="0")shown else shown+tx(if(v<0)"Left" else "Right").take(1).uppercase()
    }
    val plates:@Composable ()->Unit={ FixedType {
        listOf("arc",k).forEach {id->
            val arc=id=="arc"
            Column(Modifier.size(58.dp,48.dp).clip(Corners).background(DarkPlate).border(2.dp,skin.plateText,Corners)
                .semantics {
                    role=Role.Button
                    onClick {open(id);true}
                    customActions=listOf(-1,1).map {sign->
                        CustomAccessibilityAction(if(sign<0)tx("Decrease") else tx("Increase")) {
                            val control=s.control(id)
                            s.setPlan(id,(control.value+sign*control.step).coerceIn(control.min,control.max));true
                        }
                    }
                }
                .planSlide(s,id,false,open,{opened}).drawBehind {
                    val w=size.width/2;val h=size.height/2
                    val a=4.dp.toPx()
                    for(sign in listOf(-1,1)){
                        val x=if(arc)w else w+(w-a)*sign
                        val y=if(arc)h+(h-a)*sign else h
                        val arrow=Path().apply {
                            moveTo(x,y)
                            if(arc){lineTo(x-a,y-sign*a);lineTo(x+a,y-sign*a)}
                            else{lineTo(x-sign*a,y-a);lineTo(x-sign*a,y+a)}
                            close()
                        }
                        drawPath(arrow,skin.plateText.copy(.6f))
                    }
                },Arrangement.Center,Alignment.CenterHorizontally) {
                val spoken=if(arc && s.control(id).drive)tx("DRIVE") else tx(id.title())
                Text(label(id).uppercase(),Modifier.clearAndSetSemantics {contentDescription=spoken},fontFamily=Body,fontSize=11.sp,letterSpacing=.66.sp,
                    fontWeight=androidx.compose.ui.text.font.FontWeight.Bold,color=skin.plateText)
                Title(value(id),19,skin.plateText)
            }
        }
    } }
    val social:@Composable ()->Unit={
        if(g.signed && g.enabled("emotes")) Art("emotes.png",Modifier.size(50.dp).woodClick {g.push(Page.PICK)},tx("Emotes"))
        else if(!wide) Spacer(Modifier.width(56.dp))
    }
    Box(mod.padding(bottom=12.dp)) {
      Column(Modifier.align(Alignment.BottomCenter),verticalArrangement=Arrangement.spacedBy(8.dp),horizontalAlignment=Alignment.CenterHorizontally) {
        if(wide) hint(Modifier.fillMaxWidth())
        if(s.lesson) {
            if(wide) Spacer(Modifier.height(48.dp)) else hint(Modifier.offset(x=34.dp).width(170.dp))
            return@Column
        }
        Row(Modifier.fillMaxWidth().alpha(if(wide && running && s.usesHand)0f else 1f),Arrangement.spacedBy(8.dp,Alignment.CenterHorizontally),Alignment.CenterVertically) {
            if(g.left) {social();if(!wide) hint(Modifier.weight(1f))}
            plates()
            if(!g.left) {if(!wide)hint(Modifier.weight(1f));social()}
        }
      }
      if (opened.isNotEmpty()) {
          val arc=opened=="arc"
          val offset=if(arc)0.dp else 66.dp
          Column(Modifier.align(if(g.left)Alignment.BottomEnd else Alignment.BottomStart)
              .offset(x=if(g.left)-offset else offset).size(if(arc)86.dp else 200.dp,if(arc)256.dp else 84.dp)
              .plateShadow(6).outline(Paper,6).padding(2.dp)) {
              Box(Modifier.fillMaxWidth().height(24.dp).background(Ink).padding(bottom=2.dp)
                  .background(skin.header).woodClick {open("")},Alignment.Center){
                  Title(label(opened)+" "+value(opened),16)
              }
              val control=s.control(opened)
              Canvas(Modifier.fillMaxSize().planSlide(s,opened,true,open,{opened})) {
                  val inset=(if(arc)18 else 16).dp.toPx()
                  val run=(if(arc)size.height else size.width)-inset*2
                  fun pos(f:Float)=if(arc)Offset(size.width*.32f,inset+run*(1-f))
                      else Offset(inset+run*f,size.height*.64f)
                  drawLine(Ink,pos(0f),pos(1f),6.dp.toPx(),StrokeCap.Round)
                  if(control.share>0)drawLine(Gold,pos(0f),pos(control.share.toFloat()),4.dp.toPx())
                  for ((f,long) in control.marks((run/density).toDouble())) {
                      val xy=pos(f)
                      val a=if(arc)Offset(size.width*.6f,xy.y) else Offset(xy.x,xy.y-18.dp.toPx())
                      val b=if(arc)Offset(size.width*(if(long).86f else .76f),xy.y)
                          else Offset(xy.x,xy.y-(if(long)34 else 27).dp.toPx())
                      drawLine(Ink,a,b,(if(long)3 else 2).dp.toPx())
                  }
                  val at=pos(control.fraction().toFloat())
                  drawCircle(Ink,16.dp.toPx(),at)
                  drawCircle(Paper,13.dp.toPx(),at)
                  drawCircle(if(skin.dark || skin.mono)Gold else Color(0xffdbb37c),8.dp.toPx(),at)
                  drawCircle(Ink,3.dp.toPx(),at)
              }
          }
      }
    }
}
@OptIn(ExperimentalComposeUiApi::class)
@Composable private fun Modifier.planSlide(s:Session,k:String,track:Boolean,open:(String)->Unit,current:()->String):Modifier {
    val density=androidx.compose.ui.platform.LocalDensity.current.density
    val slide=remember(k){PlanSlide(k)}
    return pointerInteropFilter {e->
        slide.read(e,density,{s.control(k).fraction().toFloat()},open,current,track) { input,position ->
            if(input.action==com.throwingwood.input.Action.PLAN)s.setPlan(k,s.control(k).at(position))
        }
        true
    }
}
