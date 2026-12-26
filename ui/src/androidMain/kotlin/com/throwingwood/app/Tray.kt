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
@Composable fun Tray(g:Game,mod:Modifier,railShort:Dp?,last:String,opened:String,open:(String)->Unit,press:(Double)->Unit) {
    val tx=LocalPhrases.current
    val wide=railShort!=null
    val skin=LocalSkin.current
    val Ink=Ink;val Gold=Gold;val Paper=Paper
    val s=g.session;g.revision
    val phase=s.stroke.phase
    val running=phase!=TimedThrow.Phase.THROW
    val k=s.sidePlan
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
    val rail=railShort?.let(::Rail)
    val plates:@Composable ()->Unit={FixedType {
        // the web shows neither while the hand swings; the button keeps its place
        if(!wide && running && s.usesHand)Spacer(Modifier.width(124.dp))
        else for(id in listOf("arc",k))PlanPlate(s,id,rail?.plate ?: DpSize(58.dp,48.dp),open,Modifier.alpha(if(rail!=null && opened==id)0f else 1f).planSlide(s,id,false,open,{opened}))
    }}
    val social:@Composable ()->Unit={
        if(g.signed && g.enabled("emotes")) EmoteButton(g)
        else Spacer(Modifier.width(56.dp))
    }
    Box(mod.padding(bottom=if(rail!=null)rail.pad-8.dp else 12.dp)) {
      Column(Modifier.align(Alignment.BottomCenter),verticalArrangement=Arrangement.spacedBy(if(wide)12.dp else 8.dp),horizontalAlignment=Alignment.CenterHorizontally) {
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
      if(opened.isNotEmpty()) {
          val arc=opened=="arc"
          val size=rail?.open(arc) ?: DpSize(if(arc)86.dp else 200.dp,if(arc)256.dp else 84.dp)
          // upright it grows up from its own place; beside the rail it stands over the pitch
          val x=if(rail!=null)-(size.width+rail.pad+8.dp) else if(arc)0.dp else 66.dp
          PlanOpen(s,opened,size,open,Modifier.planSlide(s,opened,true,open,{opened}),
              Modifier.align(if(g.left)Alignment.BottomEnd else Alignment.BottomStart).offset(x=if(g.left)-x else x).overMeter(g),rail!=null && !g.left)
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
