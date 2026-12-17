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
import androidx.compose.ui.layout.ContentScale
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
import androidx.compose.ui.draw.shadow
import kotlin.math.*
import androidx.compose.foundation.shape.CircleShape

val DarkPlate=Color(0xde161611)
val Lilac=Color(0xffad67bc)
val Round=RoundedCornerShape(50)
fun Modifier.outline(bg:Color,r:Int=10)=clip(RoundedCornerShape(r.dp)).background(bg).border(2.dp,Ink,RoundedCornerShape(r.dp))
@NonSkippableComposable
@Composable fun Score(g:Game,mod:Modifier,wide:Boolean,aiming:Boolean) {
    val s=g.session;g.revision
    val n=s.need
    val setup=n.child("setup")
    val practice=s.mode==Session.Mode.PRACTICE
    val solo=s.mode==Session.Mode.BACKYARD
    val opponent=g.backyard.b.first()
    val names=n.child("teams")
    val map=s.state.child("minimap")
    val phase=s.stroke.phase
    val first=if(solo)"You" else names.str("A","Team A")
    val other=if(solo && names.str("B")=="Computer") opponent.title()+" Bot" else names.str("B","Team B")
    val online=g.pitch?.match?.child("players")
    val a=online?.items("A")?.firstOrNull()
    val b=online?.items("B")?.firstOrNull()
    fun face(person:JSONObject?,side:String):String{
        val who=g.pitch?.members?.objects()?.find {it.str("id")==person?.str("id")}
        if(who!=null && who.str("id")==g.pitch?.you || solo && side=="A")return "Art/avatars/${g.face}-256.png"
        val bot=if(solo)opponent else person?.str("level","club")
        return if(solo || person?.optBoolean("cpu")==true || person?.str("name")?.endsWith(" Bot")==true)
            "Art/bots/bot-$bot-256.png" else "Art/avatars/"+(who?.child("me")?.child("card")?.str("king","day-king") ?: "day-king")+"-256.png"
    }
    val me=if(setup.str("side")=="B")other else first
    val label=when {
        s.mode==Session.Mode.REPLAY -> "Replay · Turn ${n.optInt("turn")}"
        s.kind=="togo" -> "$me · Throw for first"
        s.kind=="throw" -> "$me · Turn ${n.optInt("turn")} · ${setup.str("projectile","baton")} ${setup.optInt("n")} of ${setup.optInt("of")}"
        else -> "$me · ${s.kind}"
    }
    Column(mod,Arrangement.spacedBy(7.dp)) {
        Row(Modifier.fillMaxWidth(),Arrangement.spacedBy(8.dp),Alignment.CenterVertically) {
            if(wide) MapView(map,true)
            Row(Modifier.weight(1f).outline(Paper).padding(9.dp,8.dp),Arrangement.spacedBy(6.dp),Alignment.CenterVertically) {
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
            Box(Modifier.size(48.dp).outline(Paper,24).clickable {g.push(Page.MENU)}.semantics{contentDescription="Menu"},Alignment.Center){
                Canvas(Modifier.size(18.dp)){ for(i in 1..3)drawLine(Ink,Offset(0f,size.height*i/4),Offset(size.width,size.height*i/4),2.7.dp.toPx()) }
            }
        }
        if(!practice) Box(Modifier.background(DarkPlate,Round).padding(11.dp,4.dp)){Title(label,15,Paper)}
        Row(Modifier.fillMaxWidth(),Arrangement.SpaceBetween) {
            Column(Modifier.weight(1f),Arrangement.spacedBy(6.dp)) {
                if(practice && aiming) {
                    Row(horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                        val drill=n.optBoolean("drill")
                        listOf("Batons","Kubbs","Reset").forEachIndexed {i,t->
                            Box(Modifier.height(44.dp).outline(if(i==if(drill)1 else 0)Gold else Paper).clickable{
                                if(i==2)s.aim("reset") else s.aim("setDrill",obj("on" to (i==1)))
                            }.padding(horizontal=9.dp),Alignment.Center){Title(t,16)}
                        }
                    }
                }
                if(aiming && !wide) {
                    TimedThrow.Phase.entries.forEachIndexed {i,step->
                        Row(Modifier.height(29.dp).outline(if(step==phase)Gold else Paper.copy(.5f),20).padding(start=4.dp,end=10.dp),
                            Arrangement.spacedBy(6.dp),Alignment.CenterVertically){
                            Box(Modifier.size(21.dp).background(Ink,CircleShape),Alignment.Center){Title((i+1).toString(),14,Paper)}
                            Title(step.name,15)
                        }
                    }
                }
                val msg=g.pitch?.status?.ifBlank {null} ?: s.notice.takeIf {it.isNotEmpty() && it!=s.stroke.message}
                if(msg!=null) Box(Modifier.background(DarkPlate,Round).padding(10.dp,5.dp)){Title(msg,17,Paper)}
            }
            if(!wide) MapView(map,false)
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
@Composable fun MapView(map:JSONObject,compact:Boolean) {
    Canvas(Modifier.size(if(compact)50.dp else 74.dp,if(compact)85.dp else 142.dp).outline(Paper,5)) {
        fun at(x:Double,y:Double)=Offset(size.width*(.5f+x.toFloat()*.177f),size.height*(.86f-y.toFloat()*.09f))
        drawRect(Color(0xff74b54c),at(-2.5,8.0),Size(size.width*.885f,size.height*.72f))
        for(i in 0..10) drawLine(Paper,at(i*.45-2.5,4.0),at(i*.45-2.24,4.0),1.dp.toPx())
        val aim=map.child("aim")
        if(aim.has("x0")) drawLine(Paper,at(aim.num("x0"),aim.num("y0")),at(aim.num("x1"),aim.num("y1")),1.dp.toPx())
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
    val d=s.state.child("dial")
    val swing=if(watching)distance=="RELEASE" || d.str("phase")=="swinging" else s.stroke.phase!=TimedThrow.Phase.POWER
    BoxWithConstraints(mod){
        val x=if(left) 28.dp else maxWidth-28.dp
        val travel=maxHeight-56.dp
        Canvas(Modifier.fillMaxSize()) {
            val cx=x.toPx()
            fun y(a:Double)=size.height/2-travel.toPx()*a.toFloat()/360f
            val white=Color.White.copy(if(watching).55f else .96f)
            fun mark(at:Double,w:Float,color:Color=white) {
                val r=w.dp.toPx()
                drawLine(color,Offset(cx-r,y(at)),Offset(cx+r,y(at)),2.dp.toPx())
            }
            drawLine(white.copy(.45f),Offset(cx,y(180.0)),Offset(cx,y(-180.0)),6.dp.toPx())
            mark(0.0,14f)
            val lo=d.num("powerLo")
            val hi=d.num("powerHi")
            val count=max(2,((y(-hi)-y(-lo))/5.dp.toPx()).roundToInt())
            for(i in 0..count)mark(-lo-(hi-lo)*i/count,if(i==0||i==count)21f else 14f,if(-angle()>=lo)white else white.copy(.72f))
            val top=y(d.num("releaseHi"))
            drawRoundRect(if(s.scene=="bw")white else Color(0xffffd23f),Offset(cx-15.dp.toPx(),top),Size(30.dp.toPx(),y(d.num("releaseLo"))-top),CornerRadius(3.dp.toPx()))
            if(swing)mark(-s.stroke.armed,17f)
            val knob=Offset(cx,y(angle()))
            if(swing)drawCircle(white,14.dp.toPx(),knob) else drawCircle(white,12.dp.toPx(),knob,style=Stroke(4.dp.toPx()))
            drawCircle(Ink,14.dp.toPx(),knob,style=Stroke(1.5.dp.toPx()))
        }
        Title(distance,17,Paper,Modifier.offset {IntOffset(x.roundToPx()+if(left) 21.dp.roundToPx() else -63.dp.roundToPx(),
            (maxHeight.toPx()/2-travel.toPx()*angle()/360-12.dp.toPx()).roundToInt())}.background(DarkPlate,Round).padding(6.dp,3.dp))
    }
}
@OptIn(ExperimentalComposeUiApi::class)
@NonSkippableComposable
@Composable fun Tray(g:Game,mod:Modifier,wide:Boolean,last:String,press:(Double)->Unit) {
    val s=g.session;g.revision
    val phase=s.stroke.phase
    val running=phase!=TimedThrow.Phase.THROW
    val plan=s.state.child("aim").child("plan")
    val k=if(s.state.child("aim").str("projectile")=="kubb" || s.need.optBoolean("drill"))"spin" else "tilt"
    var opened by remember(k) {mutableStateOf("")}
    DisposableEffect(opened) {
        s.planning=opened!=""
        g.revision++
        onDispose {s.planning=false}
    }
    val hint:@Composable (Modifier)->Unit={m->
        val words=if(!running && last.isNotBlank())last else phase.name
        Box(m.heightIn(min=46.dp).background(if(running)Gold else Paper,Round)
            .semantics{role=Role.Button;onClick {press(SystemClock.uptimeMillis()/1000.0);true}}
            .pointerInteropFilter { if(it.actionMasked==MotionEvent.ACTION_DOWN) {opened="";press(it.eventTime/1000.0)};true },Alignment.Center){
            Title(words,if(words.length>9)15 else 19)
        }
    }
    val plates:@Composable ()->Unit={
        listOf("arc",k).forEach {id->
            val arc=id=="arc"
            val value=if(arc)"${plan.num("loft").roundToInt()}°" else {
                val v=plan.num(id)
                if(v==0.0)"0" else abs(v).toString().removeSuffix(".0")+if(v<0)"L" else "R"
            }
            val label=if(arc && s.control(id).drive)"Drive" else id
            Column(Modifier.size(58.dp,48.dp).clip(Corners).background(DarkPlate).border(2.dp,Paper,Corners)
                .semantics {
                    role=Role.Button
                    onClick {opened=id;true}
                    customActions=listOf(-1,1).map {sign->
                        CustomAccessibilityAction(if(sign<0)"Decrease" else "Increase") {
                            val control=s.control(id)
                            s.setPlan(id,(control.value+sign*control.step).coerceIn(control.min,control.max));true
                        }
                    }
                }
                .planSlide(s,id,false,{opened=it},{opened}),Arrangement.Center,Alignment.CenterHorizontally) {
                Title(label,13,Paper)
                Title(value,19,Paper)
            }
        }
    }
    val social:@Composable ()->Unit={
        if(g.signed && g.enabled("emotes")) Art("emotes.png",Modifier.size(50.dp).clickable {g.push(Page.PICK)},"Emotes")
        else if(!wide) Spacer(Modifier.width(56.dp))
    }
    Column(mod.padding(bottom=12.dp),Arrangement.spacedBy(8.dp),Alignment.CenterHorizontally){
        if(opened!="") {
            val arc=opened=="arc"
            val c=s.control(opened)
            val at=c.fraction()
            Canvas(Modifier.align(if(g.left)Alignment.End else Alignment.Start)
                .size(if(arc)78.dp else 200.dp,if(arc)208.dp else 72.dp)
                .background(Paper,Corners).border(3.dp,Ink,Corners).planSlide(s,opened,true,{opened=it},{opened})) {
                val inset=16.dp.toPx()
                fun pos(f:Double)=if(arc)Offset(size.width/2,size.height-inset-(size.height-2*inset)*f.toFloat())
                    else Offset(inset+(size.width-2*inset)*f.toFloat(),size.height/2)
                drawLine(Ink,pos(0.0),pos(1.0),4.dp.toPx())
                if(c.share>0)drawLine(Gold,pos(0.0),pos(c.share),4.dp.toPx())
                val count=if(arc)10 else if(opened=="spin")6 else 8
                for(i in 0..count) {
                    val r=(if(i*2==count)14 else 7).dp.toPx()
                    val d=if(arc)Offset(r,0f) else Offset(0f,r)
                    val p=pos(i.toDouble()/count)
                    drawLine(Ink,p-d,p+d,2.dp.toPx())
                }
                drawCircle(Ink,13.dp.toPx(),pos(at))
                drawCircle(Color(0xffecd09d),10.dp.toPx(),pos(at))
                drawCircle(Ink,4.dp.toPx(),pos(at))
            }
        }
        if(wide) hint(Modifier.fillMaxWidth())
        Row(Modifier.fillMaxWidth(),Arrangement.spacedBy(8.dp,Alignment.CenterHorizontally),Alignment.CenterVertically) {
            if(g.left) {social();if(!wide) hint(Modifier.weight(1f))}
            plates()
            if(!g.left) {if(!wide)hint(Modifier.weight(1f));social()}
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
        if((e.actionMasked==MotionEvent.ACTION_MOVE || track) && (track || abs(delta)>6 || start[2]!=0f)) {
            if(start[2]==0f) {start[2]=if(delta>0)6f else -6f;open(k)}
            val f=(if(track) (if(arc)192-e.y/density else e.x/density-16)/(if(arc)176 else 168)
                else start[1]+(delta-start[2])/(if(arc)176 else 168)).coerceIn(0f,1f)
            s.setPlan(k,s.control(k).at(f.toDouble()))
        }
        if(e.actionMasked==MotionEvent.ACTION_UP && !track) {
            if(start[2]==0f) open(if(current()==k)"" else k) else if(start[3]==0f) open("")
        }
        true
    }
}
