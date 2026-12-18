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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import kotlin.math.*
import androidx.compose.foundation.shape.CircleShape

val Round=RoundedCornerShape(50)
val DarkPlate:Color @Composable get()=LocalSkin.current.plate
@Composable fun HudWords(words:String, mod:Modifier) {
    val edge = with(androidx.compose.ui.platform.LocalDensity.current) { 3.5.dp.toPx() }
    Box(mod) {
        Text(words, fontFamily=Head, fontSize=19.sp, lineHeight=20.sp, color=Color.Black,
            style=TextStyle(drawStyle=Stroke(width=edge,join=StrokeJoin.Round)))
        Title(words,19,Color.White)
    }
}

@NonSkippableComposable
@Composable fun Score(g:Game,mod:Modifier,wide:Boolean,aiming:Boolean) {
    val skin=LocalSkin.current
    val Ink=Ink
    val s=g.session;g.revision
    val n=s.need
    val setup=n.child("setup")
    val practice=s.mode==Session.Mode.PRACTICE
    val solo=s.mode==Session.Mode.BACKYARD
    val opponent=g.backyard.b.first()
    val names=n.child("teams")
    val map=s.state.child("minimap")
    val phase=s.stroke.phase
    val replayBot=if(s.mode==Session.Mode.REPLAY) g.replayBot() else null
    // a bot's side by its level ("Club Bot"), in a match and in its replay, as the web's
    fun side(k:String,fallback:String)=names.str(k,fallback).let {
        if(it!="Computer") it else if(solo) opponent.title()+" Bot" else replayBot?.let { l->l.title()+" Bot" } ?: it
    }
    val first=if(solo)"You" else side("A","Team A")
    val other=side("B","Team B")
    val online=g.pitch?.match?.child("players")
    val a=online?.items("A")?.firstOrNull()
    val b=online?.items("B")?.firstOrNull()
    fun face(person:JSONObject?,side:String):String{
        val who=g.pitch?.members?.objects()?.find {it.str("id")==person?.str("id")}
        if(who!=null && who.str("id")==g.pitch?.you || solo && side=="A")return "Art/avatars/${g.face}-256.png"
        if(replayBot!=null && names.str(side)=="Computer") return "Art/bots/bot-$replayBot-256.png"
        val bot=if(solo)opponent else person?.str("level","club")
        return if(solo || person?.optBoolean("cpu")==true || person?.str("name")?.endsWith(" Bot")==true)
            "Art/bots/bot-$bot-256.png" else "Art/avatars/"+(who?.child("me")?.child("card")?.str("king","day-king") ?: "day-king")+"-256.png"
    }
    // the thrower, as the iPhone's header names it: a bot partner by its level, not "You"
    val thrower=setup.optJSONObject("thrower")
    val me=if(thrower?.optBoolean("cpu")==true) thrower.str("name").takeIf { Regex("^(Beginner|Club|Pro) Bot( [1-9][0-9]?)?$").matches(it) }
            ?: (thrower.str("level","club").title()+" Bot")
        else if(setup.str("side")=="B")other else first
    val label=when {
        s.mode==Session.Mode.REPLAY -> "Replay · Turn ${n.optInt("turn")}"
        s.kind=="over" -> "Game over"
        s.kind=="togo" -> "$me · Throw for first"
        s.kind=="throw" -> "$me · Turn ${n.optInt("turn")} · ${setup.str("projectile","baton")} ${setup.optInt("n")} of ${setup.optInt("of")}"
        else -> "$me · ${s.kind}"
    }
    Column(mod,Arrangement.spacedBy(9.dp)) {
        Row(Modifier.fillMaxWidth(),Arrangement.spacedBy(8.dp),Alignment.CenterVertically) {
            if(wide && s.kind!="over") MapView(map,true,s.scene)
            Row(Modifier.weight(1f).plateShadow().outline(Paper).padding(9.dp,11.dp),Arrangement.spacedBy(6.dp),Alignment.CenterVertically) {
                if(practice) {
                    Art("Art/avatars/${s.scene}-king-256.png",Modifier.size(40.dp))
                    Column(Modifier.weight(1f)){Title("Practice",21);Title(g.sceneName(s.scene),15)}
                } else {
                    Art(face(a,"A"),Modifier.size(39.dp).border(2.dp,Gold,CircleShape))
                    Team(first,n.child("standing").optInt("A",5),Gold,Modifier.weight(1f))
                    Title("vs",13)
                    Team(other,n.child("standing").optInt("B",5),Lilac,Modifier.weight(1f),true)
                    Art(face(b,"B"),
                        Modifier.size(39.dp).border(2.dp,Lilac,CircleShape))
                }
            }
            Box(Modifier.size(48.dp).plateShadow(24).outline(Paper,24).clickable {g.push(Page.MENU)}.semantics{contentDescription="Menu"},Alignment.Center){
                Canvas(Modifier.size(18.dp)){ for(i in 1..3)drawLine(Ink,Offset(0f,size.height*i/4),Offset(size.width,size.height*i/4),2.7.dp.toPx()) }
            }
        }
        if(s.kind=="over")return@Column
        if(!practice)Box(Modifier.background(if(skin.dark)Ink else DarkPlate,Round).padding(11.dp,4.dp)){
            Title(label,15,if(skin.dark)Paper else skin.plateText)
        }
        Row(Modifier.fillMaxWidth(),Arrangement.SpaceBetween) {
            Column(Modifier.weight(1f),Arrangement.spacedBy(6.dp)) {
                if(practice && aiming) {
                    Row(horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                        val drill=n.optBoolean("drill")
                        listOf("Batons","Kubbs","Reset").forEachIndexed {i,t->
                            val on=i==if(drill)1 else 0
                            Box(Modifier.height(44.dp).outline(if(on)Gold else Paper).clickable{
                                if(i==2)s.aim("reset") else s.aim("setDrill",obj("on" to (i==1)))
                            }.padding(horizontal=9.dp),Alignment.Center){Title(t,16,if(on)skin.onGold else Ink)}
                        }
                    }
                }
                val verdict=s.verdict
                if(verdict!=null) ThrowResult(verdict,s,wide)
                if(aiming && !wide && verdict==null) FixedType {
                    TimedThrow.Phase.entries.forEachIndexed {i,step->
                        Row(Modifier.height(30.dp).outline(if(step==phase)Gold else Paper.copy(.5f),20).padding(start=4.dp,end=10.dp),
                            Arrangement.spacedBy(6.dp),Alignment.CenterVertically){
                            Box(Modifier.size(21.dp).background(if(step==phase)skin.onGold else Ink,CircleShape),Alignment.Center){Title((i+1).toString(),14,if(step==phase)Gold else Paper)}
                            Title(step.name,15,if(step==phase)skin.onGold else Ink)
                        }
                    }
                }
                if(aiming && verdict==null) {
                    if(s.kind=="togo") Strong("CLOSEST TO THE KING THROWS FIRST",Modifier.outline(Paper,6,2).padding(6.dp),14)
                    val wind=s.state.child("aim").child("wind").str("text")
                    if(wind.isNotBlank())Strong(wind,Modifier.outline(Paper,6,2).padding(6.dp),14)
                }
                val msg=g.pitch?.status?.ifBlank {null} ?: s.notice.takeIf {it.isNotEmpty() && it!=s.stroke.message}
                if(msg!=null && verdict==null)Box(Modifier.background(DarkPlate,Round).padding(10.dp,5.dp)){Title(msg,17,skin.plateText)}
            }
            if(!wide) MapView(map,false,s.scene)
        }
    }
}
@Composable private fun Team(name:String,n:Int,color:Color,mod:Modifier,end:Boolean=false){
    Column(mod,horizontalAlignment=if(end)Alignment.End else Alignment.Start) {
        Text(name,fontFamily=Head,fontSize=16.sp,maxLines=1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        Row(horizontalArrangement=Arrangement.spacedBy(3.dp)) {
            repeat(5){Box(Modifier.size(10.dp).outline(if(it<n)color else Paper,1))}
        }
    }
}
@Composable fun MapView(map:JSONObject,compact:Boolean,scene:String) {
    val Paper=Paper;val Ink=Ink;val Gold=Gold;val Lilac=Lilac
    val field=Color(when(scene){
        "beach"->0xffecd59f;"court"->0xff25827f;"mars"->0xffbe7151;"snow"->0xffeef3f8
        "neon"->0xff0a2632;"night"->0xff284a3b;"bw"->0xffffffff;else->0xff74b54c
    })
    val line=if(scene in listOf("bw","snow","neon","night"))Ink else Paper
    Canvas(Modifier.size(if(compact)50.dp else 76.dp,if(compact)85.dp else 146.dp).plateShadow(5).outline(Paper,5)) {
        fun at(x:Double,y:Double)=Offset(size.width*(.5f+x.toFloat()*.177f),size.height*(.86f-y.toFloat()*.09f))
        drawRect(field,at(-2.5,8.0),Size(size.width*.885f,size.height*.72f))
        for(i in 0..10) drawLine(line,at(i*.45-2.5,4.0),at(i*.45-2.24,4.0),1.dp.toPx())
        val aim=map.child("aim")
        if(aim.has("x0")) drawLine(line,at(aim.num("x0"),aim.num("y0")),at(aim.num("x1"),aim.num("y1")),1.dp.toPx())
        map.items("pieces").forEach {p->
            if(!p.optBoolean("toppled")) {
                val xy=at(p.num("x"),p.num("y"))
                val r=(if(compact)2f else 3.25f).dp.toPx()
                drawRect(Ink,xy-Offset(r,r),Size(2*r,2*r))
                if(p.str("kind")!="king") drawCircle(if(p.str("team")=="A")Gold else Lilac,r*.6f,xy)
            }
        }
    }
}
@NonSkippableComposable
@Composable fun Meter(s:Session,mod:Modifier,left:Boolean,watching:Boolean,distance:String,angle:()->Double) {
    val Ink=Ink
    val d=s.state.child("dial")
    val swing=if(watching)distance=="RELEASE" || d.str("phase")=="swinging" else s.stroke.phase!=TimedThrow.Phase.POWER
    BoxWithConstraints(mod){
        // LinearMeter's channel, frame, shadow and cap in iPhone points.
        val body=minOf(88.dp,maxWidth*.92f)
        val x=if(left) body*.35f else maxWidth-body*.425f
        val home=(maxHeight-body*.075f)*.5f
        val travel=(maxHeight-body*.815f).coerceAtLeast(1.dp)
        Canvas(Modifier.fillMaxSize()) {
            val cx=x.toPx()
            fun y(a:Double)=home.toPx()-travel.toPx()*a.toFloat()/360f
            val white=Color.White.copy(if(watching).55f else .96f)
            fun mark(at:Double,w:Float,color:Color=white) {
                val r=w.dp.toPx()
                drawLine(color,Offset(cx-r,y(at)),Offset(cx+r,y(at)),2.dp.toPx())
            }
            val topEnd = min(180.0,d.num("releaseHi",90.0)+50)
            val back = if (swing) s.stroke.armed else -angle()
            val foot = -min(180.0,max(d.num("powerHi",120.0),back)+20)
            drawLine(white.copy(.45f),Offset(cx,y(topEnd)),Offset(cx,y(foot)),6.dp.toPx(),StrokeCap.Round)
            mark(0.0,14f)
            val lo=d.num("powerLo")
            val hi=d.num("powerHi")
            val count=max(2,((y(-hi)-y(-lo))/5.dp.toPx()).roundToInt())
            for(i in 0..count)mark(-lo-(hi-lo)*i/count,if(i==0||i==count)21f else 14f,if(back>=lo)white else white.copy(.72f))
            val top=y(d.num("releaseHi"))
            drawRoundRect(if(s.scene=="bw")white else Color(0xffffd23f),Offset(cx-15.dp.toPx(),top),Size(30.dp.toPx(),y(d.num("releaseLo"))-top),CornerRadius(3.dp.toPx()))
            if(swing)mark(-s.stroke.armed,17f)
            val knob=Offset(cx,y(angle()))
            if(swing)drawCircle(white,14.dp.toPx(),knob) else drawCircle(white,12.dp.toPx(),knob,style=Stroke(4.dp.toPx()))
            drawCircle(Ink,14.dp.toPx(),knob,style=Stroke(1.5.dp.toPx()))
            if(!swing) drawCircle(Ink,10.dp.toPx(),knob,style=Stroke(1.dp.toPx()))
        }
        HudWords(distance,Modifier.wrapContentWidth(unbounded=true).layout { measurable, constraints ->
            val label=measurable.measure(constraints)
            layout(label.width,label.height) {
                val dx=if(left) 38.dp.roundToPx() else -38.dp.roundToPx()-label.width
                label.place(x.roundToPx()+dx,(home.toPx()-travel.toPx()*angle()/360-label.height/2).roundToInt())
            }
        })
    }
}
@OptIn(ExperimentalComposeUiApi::class)
@NonSkippableComposable
@Composable fun Tray(g:Game,mod:Modifier,wide:Boolean,last:String,opened:String,open:(String)->Unit,press:(Double)->Unit) {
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
        val words=if(!running && last.isNotBlank())last else phase.name
        Box(m.heightIn(min=44.dp).background(if(running)Gold else Paper,Round)
            .then(if(skin.dark || skin.mono)Modifier.border(2.dp,Ink,Round) else Modifier)
            .semantics{role=Role.Button;onClick {press(SystemClock.uptimeMillis()/1000.0);true}}
            .pointerInteropFilter { if(it.actionMasked==MotionEvent.ACTION_DOWN) {open("");press(it.eventTime/1000.0)};true },Alignment.Center){
            Title(words,if(words.length>9)15 else if(wide)19 else 18,if(running)skin.onGold else Ink)
        }
    }
    fun label(id:String)=if(id=="arc" && s.control(id).drive)"Drive" else id
    fun value(id:String):String {
        if(id=="arc") return "${plan.num("loft").roundToInt()}°"
        val v=s.control(id).value
        val a=abs(v)
        val shown=when {
            id=="tilt" -> a.roundToInt().toString()
            a>0 && a<.01 -> "<0.01"
            else -> ((a*100).roundToInt()/100.0).toString().removeSuffix(".0")
        }
        return if(shown=="0")shown else shown+if(v<0)"L" else "R"
    }
    val plates:@Composable ()->Unit={ FixedType {
        listOf("arc",k).forEach {id->
            val arc=id=="arc"
            Column(Modifier.size(58.dp,48.dp).clip(Corners).background(DarkPlate).border(2.dp,skin.plateText,Corners)
                .semantics {
                    role=Role.Button
                    onClick {open(id);true}
                    customActions=listOf(-1,1).map {sign->
                        CustomAccessibilityAction(if(sign<0)"Decrease" else "Increase") {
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
                Text(label(id).uppercase(),fontFamily=Body,fontSize=11.sp,letterSpacing=.66.sp,
                    fontWeight=androidx.compose.ui.text.font.FontWeight.Bold,color=skin.plateText)
                Title(value(id),19,skin.plateText)
            }
        }
    } }
    val social:@Composable ()->Unit={
        if(g.signed && g.enabled("emotes")) Art("emotes.png",Modifier.size(50.dp).clickable {g.push(Page.PICK)},"Emotes")
        else if(!wide) Spacer(Modifier.width(56.dp))
    }
    Box(mod.padding(bottom=12.dp)) {
      Column(Modifier.align(Alignment.BottomCenter),verticalArrangement=Arrangement.spacedBy(8.dp),horizontalAlignment=Alignment.CenterHorizontally) {
        if(wide) hint(Modifier.fillMaxWidth())
        Row(Modifier.fillMaxWidth(),Arrangement.spacedBy(8.dp,Alignment.CenterHorizontally),Alignment.CenterVertically) {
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
                  .background(skin.header).clickable {open("")},Alignment.Center){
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
    val start=remember(k){FloatArray(4)}
    val arc=k=="arc"

    return pointerInteropFilter {e->
        val p=if(arc)-e.rawY else e.rawX
        if(e.actionMasked==MotionEvent.ACTION_DOWN) {
            start[0]=p
            start[1]=s.control(k).fraction().toFloat()
            start[2]=0f
            start[3]=if(current()==k)1f else 0f
        }
        val delta=(p-start[0])/density
        if((e.actionMasked==MotionEvent.ACTION_MOVE || track) && (track || abs(delta)>=8 || start[2]!=0f)) {
            if(start[2]==0f) {start[2]=if(delta>0)8f else -8f;open(k)}
            val f=(if(track) (if(arc)210-e.y/density else e.x/density-16)/(if(arc)192 else 168)
                else start[1]+(delta-start[2])/(if(arc)192 else 168)).coerceIn(0f,1f)
            s.setPlan(k,s.control(k).at(f.toDouble()))
        }
        if(e.actionMasked==MotionEvent.ACTION_CANCEL && start[3]==0f && start[2]!=0f)open("")
        if(e.actionMasked==MotionEvent.ACTION_UP && !track) {
            if(start[2]==0f) open(if(current()==k)"" else k) else if(start[3]==0f) open("")
        }
        true
    }
}
