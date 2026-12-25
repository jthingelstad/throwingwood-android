package com.throwingwood.app

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.*
import com.throwingwood.engine.*
import com.throwingwood.pitch.Pitch
import com.throwingwood.renderer.*
import org.json.JSONArray
import org.json.JSONObject

import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.*
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import kotlin.math.*
import androidx.compose.foundation.shape.CircleShape

/** Whose turn the header names: the throw's side, or the side that raises or places a kubb (no throw is set up then). */
fun hudSide(need:JSONObject)=need.child("setup").str("side").ifEmpty {need.str("side")}

val Round=RoundedCornerShape(50)
/** Settings' gear, drawn: the character came from the system's emoji font on a Mac, in grey. */
@Composable internal fun Gear()=Drawing(listOf(
    "M9.671 4.136a2.34 2.34 0 0 1 4.659 0 2.34 2.34 0 0 0 3.319 1.915 2.34 2.34 0 0 1 2.33 4.033 2.34 2.34 0 0 0 0 3.831 2.34 2.34 0 0 1-2.33 4.033 2.34 2.34 0 0 0-3.319 1.915 2.34 2.34 0 0 1-4.659 0 2.34 2.34 0 0 0-3.32-1.915 2.34 2.34 0 0 1-2.33-4.033 2.34 2.34 0 0 0 0-3.831A2.34 2.34 0 0 1 6.35 6.051a2.34 2.34 0 0 0 3.319-1.915",
    "M9 12a3 3 0 1 0 6 0a3 3 0 1 0-6 0"),22.dp,weight=2.25f)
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
/** Under the turn: a side that has resigned while it waits for its turn, else the player whose
 *  turn it is and who has gone, in the web's words (its src/net/away-words.js). */
fun waitingLine(room:Pitch,need:JSONObject,tx:Phrases):String? {
    val side=need.str("resignPending")
    if(side.isNotEmpty()) {
        if(room.playingSide==side && room.match.child("players").items(side).size<=1)
            return tx("YOU RESIGNED. THE GAME ENDS ON YOUR TURN.")
        val team=need.child("teams").str(side).ifBlank { tx(if(side=="A")"Team A" else "Team B") }
        return tx("{0} RESIGNED. THE GAME ENDS ON THEIR TURN.",team.uppercase())
    }
    val away=room.away ?: return null
    // a mode's turn is its player's alone
    if(room.modePitch)return tx("{0} is away. It is their turn: it keeps for a week.",away.name)
    val act=tx(when(away.kind) { "throw" -> "THROW"; "raise" -> "RAISE"; "punish" -> "PLACE"; else -> "PLAY" })
    val actor=away.actor
    return tx("{0} IS AWAY.",away.name.uppercase())+" "+when {
        actor==null -> tx("WAITING FOR THEM TO COME BACK.")
        away.mine -> tx("YOU {0} FOR THEM.",act)
        else -> tx("{0} {1}S FOR THEM.",actor.uppercase(),act)
    }
}
@Composable fun Score(g:Game,mod:Modifier,wide:Boolean,aiming:Boolean,cue:@Composable ()->Unit={}) {
    val tx=LocalPhrases.current
    val skin=LocalSkin.current
    val Ink=Ink
    val s=g.session;g.revision
    val n=s.need
    val setup=n.child("setup")
    val practice=s.mode==Session.Mode.PRACTICE
    val solo=s.mode==Session.Mode.BACKYARD
    val opponent=s.computer ?: g.backyard.b.first()
    val names=n.child("teams")
    val map=s.state.child("minimap")
    val red=mustFallFirst(n)
    val phase=s.stroke.phase
    val watch=s.mode==Session.Mode.WATCH
    val replayBot=if(s.mode==Session.Mode.REPLAY) g.replayBot() else null
    // a bot's side by its level ("Club Bot"), in a match, on a pitch and in a replay, as the web's
    val level=if(solo)opponent else replayBot ?: g.pitch?.takeIf { s.mode==Session.Mode.ONLINE }?.computerLevel
    fun side(k:String,fallback:String)=if(watch)tx(names.str(k,fallback)) else shownSide(names.str(k,fallback),level,tx)
    val first=if(solo)g.name.ifBlank {tx("You")} else side("A",tx("Team A"))
    val other=if(solo && s.power)tx.bot(opponent) else side("B",tx("Team B"))
    val online=g.pitch?.match?.child("players")
    val a=online?.items("A")?.firstOrNull()
    val b=online?.items("B")?.firstOrNull()
    fun face(person:JSONObject?,side:String):String{
        val who=g.pitch?.members?.objects()?.find {it.str("id")==person?.str("id")}
        if(who!=null && who.str("id")==g.pitch?.you || solo && side=="A")return "Art/avatars/${g.face}-256.png"
        if(watch) return "Art/bots/bot-${s.computer}-256.png"
        if(!solo && level!=null && names.str(side)=="Computer") return "Art/bots/bot-$level-256.png"
        val bot=if(solo)opponent else person?.str("level","club")
        return if(solo || person?.optBoolean("cpu")==true || person?.str("name")?.endsWith(" Bot")==true)
            "Art/bots/bot-$bot-256.png" else memberFace(who)
    }
    // the thrower, as the iPhone's header names it: a bot partner by its level, not "You"
    val thrower=setup.optJSONObject("thrower")
    val me=if(s.baseball)g.baseballName(n.str("side",setup.str("side")),tx)
        else if(!watch && thrower?.optBoolean("cpu")==true) tx.botName(thrower.str("name"),thrower.str("level","club"))
        else if(hudSide(n)=="B")other else first
    // a throw level other than Standard is said, as the web's header does
    val swing=when(if(s.kind=="togo")n.child("throwers").child(n.str("side")).str("throw") else if(s.kind=="throw")thrower?.str("throw") else null) {"easy"->" · "+tx("Easy throw");"hard"->" · "+tx("Hard throw");else->""}
    val label=when {
        s.lesson -> tx("Practice")+" · "+messages()(if(s.guided)"timedHand.guided" else "timedHand.field")
        s.baseball && s.kind=="throw" && setup.str("projectile")=="baton" -> tx("{0} · {1} · {2} {3}",me,
            tx(if(setup.optBoolean("kingShot"))"King Shot" else "At bat"),if(n.child("variant").optBoolean("unlimited"))"∞" else n.child("variant").optInt("batonsLeft"),
            tx(if(!s.variant.optBoolean("unlimited") && s.variant.optInt("batonsLeft")==1)"Baton" else "Batons"))
        s.baseball && s.kind=="throw" -> tx("{0} · {1} {2}/{3}",me,tx("Kubb"),setup.optInt("n"),setup.optInt("of"))
        s.mode==Session.Mode.REPLAY -> tx("Replay · Turn {0}",n.optInt("turn"))
        s.kind=="over" -> tx("Game over")
        s.kind=="togo" -> tx("{0} · Throw for first",me)+swing
        s.kind=="throw" -> tx("{0} · Turn {1} · {2} {3} of {4}",me,n.optInt("turn"),tx(setup.str("projectile","baton")),setup.optInt("n"),setup.optInt("of"))+swing
        else -> "$me · ${tx(s.kind)}"
    }
    Column(mod,Arrangement.spacedBy(9.dp)) {
        Row(Modifier.fillMaxWidth(),Arrangement.spacedBy(8.dp),Alignment.CenterVertically) {
            if(wide && s.kind!="over" && !watch) MapView(map,true,s.scene,red)
            // a wide window's plate is as wide as a phone's; a mode's score takes what it needs
            Row(Modifier.weight(1f,fill=!wide || s.gameMode.race || s.baseball).then(if(wide)Modifier.width(330.dp) else Modifier)
                .plateShadow().outline(Paper).padding(9.dp,11.dp),Arrangement.spacedBy(6.dp),Alignment.CenterVertically) {
                if(s.lesson) {
                    Art("Art/avatars/${s.scene}-king-256.png",Modifier.size(39.dp).border(2.dp,Gold,CircleShape))
                    Heading(tx("Practice"),16,Modifier.weight(1f))
                } else if(s.gameMode.race) RaceScore(g)
                else if(s.baseball) BaseballScore(g)
                else if(practice) {
                    Art("Art/avatars/${s.scene}-king-256.png",Modifier.size(40.dp))
                    Column(Modifier.weight(1f)){Title(tx("Practice"),21);Title(g.sceneName(s.scene),15)}
                } else {
                    Art(face(a,"A"),Modifier.size(39.dp).border(2.dp,Gold,CircleShape))
                    Team(first,n.child("standing").optInt("A",5),Gold,Modifier.weight(1f))
                    Title(tx("vs"),13)
                    Team(other,n.child("standing").optInt("B",5),Lilac,Modifier.weight(1f),true)
                    Art(face(b,"B"),
                        Modifier.size(39.dp).border(2.dp,Lilac,CircleShape))
                }
            }
            Box(Modifier.size(48.dp).plateShadow(24).outline(Paper,24).woodClick {g.push(Page.MENU)}.semantics{contentDescription=tx("Menu")},Alignment.Center){
                Canvas(Modifier.size(18.dp)){ for(i in 1..3)drawLine(Ink,Offset(0f,size.height*i/4),Offset(size.width,size.height*i/4),2.7.dp.toPx()) }
            }
        }
        if(s.kind=="over")return@Column
        val room=g.pitch
        val lost=if(s.mode==Session.Mode.ONLINE && !s.busy && s.kind=="togo")room?.lostOpening(n) else null
        if(room!=null && lost!=null) {
            val game=room.n
            val round=n.optInt("round")
            Column(Modifier.outline(Paper).padding(12.dp),Arrangement.spacedBy(8.dp)) {
                Title(tx("Opening throw lost"),20)
                Copy(tx("The other team wins this match."))
                Line {
                    Act(tx("Resign"),mod=Modifier.weight(1f),color=Gold) {
                        if(g.pitch===room && room.n==game && s.need.optInt("round")==round &&
                            !s.busy && room.lostOpening(s.need)==lost) {
                            s.act(obj("type" to "resign","side" to lost))
                        }
                    }
                    Quiet(tx("Home")){g.home()}
                }
            }
            return@Column
        }
        if(room!=null && room.modePitch && !room.race && room.live && room.playingSide!=null &&
            s.mode==Session.Mode.ONLINE && !s.busy && s.kind in listOf("throw","variant")) {
            WeekChoice(g,room)
        }
        if(s.power)PowerBar(g)
        if(!s.gameMode.race && (!practice || s.lesson) && !(s.baseball && s.kind in listOf("variant","togo")))Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            if(watch)Box(Modifier.background(Gold,Round).padding(11.dp,4.dp)) { Title(tx("WATCH"),15,skin.onGold) }
            Box(Modifier.background(if(skin.dark)Ink else DarkPlate,Round).padding(11.dp,4.dp)){
            // the name as it is written, the rest in capitals
            val name=label.substringBefore(" · ")
            val said=if(name==label)label.uppercase() else name+label.removePrefix(name).uppercase()
            Text(said,fontFamily=Head,fontSize=15.sp,lineHeight=16.sp,color=if(skin.dark)Paper else skin.plateText)
        } }
        FirstPill(s)
        if(room!=null && s.mode==Session.Mode.ONLINE)waitingLine(room,n,tx)?.let {
            Box(Modifier.outline(Paper).padding(11.dp,5.dp).semantics { liveRegion=LiveRegionMode.Polite }) { Copy(it,size=14) }
        }
        Row(Modifier.fillMaxWidth(),Arrangement.SpaceBetween) {
            Column(Modifier.weight(1f),Arrangement.spacedBy(6.dp)) {
                if(practice && aiming && !s.lesson) {
                    Row(horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                        val drill=n.optBoolean("drill")
                        listOf(tx("Batons"),tx("Kubbs"),tx("Reset")).forEachIndexed {i,t->
                            val on=i==if(drill)1 else 0
                            Box(Modifier.height(44.dp).outline(if(on)Gold else Paper).woodClick{
                                if(i==2)s.aim("reset") else s.aim("setDrill",obj("on" to (i==1)))
                            }.padding(horizontal=9.dp),Alignment.Center){Title(t,16,if(on)skin.onGold else Ink)}
                        }
                    }
                }
                if(!wide)Box(Modifier.fillMaxWidth().padding(end=8.dp),Alignment.TopCenter) {cue()}
                val verdict=s.verdict
                if(verdict!=null) ThrowResult(verdict,s,wide)
                if(aiming && !wide && !s.usesHand && verdict==null) FixedType {
                    TimedThrow.Phase.entries.forEachIndexed {i,step->
                        Row(Modifier.height(30.dp).outline(if(step==phase)Gold else Paper.copy(.5f),20).padding(start=4.dp,end=10.dp),
                            Arrangement.spacedBy(6.dp),Alignment.CenterVertically){
                            Box(Modifier.size(21.dp).background(if(step==phase)skin.onGold else Ink,CircleShape),Alignment.Center){Title((i+1).toString(),14,if(step==phase)Gold else Paper)}
                            Title(s.stepLabel(step),15,if(step==phase)skin.onGold else Ink)
                        }
                    }
                }
                if(aiming && verdict==null) {
                    if(s.kind=="togo") Strong(tx(if(s.baseball)"The closest throw to the king gets to choose who bats first."
                        else "CLOSEST TO THE KING THROWS FIRST"),Modifier.outline(Paper,6,2).padding(6.dp),14)
                    val wind=s.state.child("aim").child("wind").str("text")
                    if(wind.isNotBlank())Strong(tx.wind(wind),Modifier.outline(Paper,6,2).padding(6.dp),14)
                }
                val msg=g.pitch?.status?.ifBlank {null} ?: s.notice.takeIf {it.isNotEmpty() && it!=s.stroke.message}
                if(msg!=null && verdict==null)Box(Modifier.background(DarkPlate,Round).padding(10.dp,5.dp)){Title(tx.verdict(msg),17,skin.plateText)}
            }
            if(!wide && s.free.lens==null) MapView(map,false,s.scene,red)
        }
    }
}
@Composable private fun Team(name:String,n:Int,color:Color,mod:Modifier,end:Boolean=false){
    Column(mod,horizontalAlignment=if(end)Alignment.End else Alignment.Start) {
        Text(name,fontFamily=Head,fontSize=16.sp,maxLines=1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        Row(horizontalArrangement=Arrangement.spacedBy(3.dp)) {
            // a fifth each at most: on a narrow phone a kubb shrinks and none is cut off
            repeat(5){Box(Modifier.weight(1f,fill=false).size(10.dp).outline(if(it<n)color else Paper,1))}
        }
    }
}
@Composable fun MapView(map:JSONObject,compact:Boolean,scene:String,first:Set<String> = emptySet()) {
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
        // a kubb to hit first is red here too (the web's minimap)
        map.items("pieces").forEach {p->
            if(!p.optBoolean("toppled")) {
                val xy=at(p.num("x"),p.num("y"))
                val r=(if(compact)2f else 3.25f).dp.toPx()
                drawRect(Ink,xy-Offset(r,r),Size(2*r,2*r))
                if(p.str("kind")!="king") drawCircle(if(p.str("id") in first)Color(0xffe2483d) else if(p.str("team")=="A")Gold else Lilac,r*.6f,xy)
            }
        }
    }
}
@NonSkippableComposable
@Composable fun Meter(s:Session,mod:Modifier,left:Boolean,watching:Boolean,distance:String,angle:()->Double) {
    val tx=LocalPhrases.current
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
        HudWords(if(watching)tx(distance) else distance,Modifier.wrapContentWidth(unbounded=true).layout { measurable, constraints ->
            val label=measurable.measure(constraints)
            layout(label.width,label.height) {
                val dx=if(left) 38.dp.roundToPx() else -38.dp.roundToPx()-label.width
                label.place(x.roundToPx()+dx,(home.toPx()-travel.toPx()*angle()/360-label.height/2).roundToInt())
            }
        })
    }
}

@NonSkippableComposable
@Composable fun Speed(g:Game) {
    val tx=LocalPhrases.current
    val s=g.session
    // "1x" as the iPhone writes it: the display face has no ×
    val faster={s.speed=if(s.speed==4)1 else s.speed*2;g.revision++}
    Act("${s.speed}x","speed",Modifier.clearAndSetSemantics {contentDescription=tx("Speed {0} times",s.speed);role=Role.Button
        onClick {faster();true}}){faster()}
}
