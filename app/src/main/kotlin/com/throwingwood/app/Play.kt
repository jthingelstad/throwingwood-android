package com.throwingwood.app

import com.throwingwood.pitch.Counts.Event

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

val ranks=listOf("beginner","club","pro")
fun Game.sceneName(id:String)=scenes.find {it.str("id")==id}?.str("name") ?: id.title()
@Composable fun Banner(scene:String,word:String,mod:Modifier=Modifier.fillMaxWidth()) {
    Box(mod.height(148.dp).boxed(Mint)) {
        SceneArt(scene,Modifier.fillMaxSize())
        Box(Modifier.align(Alignment.BottomStart).padding(10.dp).boxed(Paper).padding(10.dp,4.dp)){Title(word,27)}
    }
}
@Composable fun Play(g:Game) {
    val Ink=Ink
    val b=g.backyard
    val bot=b.b.first()
    val vs=if(b.a.isEmpty() && b.b.size==1)"You vs ${bot.title()} Bot" else "${b.a.size+1} vs ${b.b.size}"
    BoxWithConstraints(Modifier.fillMaxWidth()) {
    val wide=maxWidth>=600.dp
    Column(Modifier.fillMaxWidth().padding(top=if(wide)0.dp else 16.dp),Arrangement.spacedBy(15.dp),Alignment.CenterHorizontally) {
        if(!wide)Text(if(g.card.has("name")) "Back for more, ${g.name}?" else "Hej! Want a game?",
            Modifier.plateShadow(24).outline(Paper,24).padding(20.dp,12.dp),fontFamily=Head,fontSize=26.sp)
        val screenHeight=with(androidx.compose.ui.platform.LocalDensity.current){androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.height.toDp()}
        Spacer(Modifier.height(if(wide)(screenHeight-630.dp).coerceIn(0.dp,220.dp) else (screenHeight-710.dp).coerceIn(24.dp,330.dp)))
        val backyard:@Composable ()->Unit={
        CardBox {
            Line {
                Art("Art/bots/bot-$bot-256.png",Modifier.size(61.dp))
                Column(Modifier.weight(1f)) {
                    Text("Backyard",fontFamily=Head,fontSize=25.sp)
                    Copy("${g.sceneName(b.scene)} · $vs",size=14)
                }
                Box(Modifier.heightIn(min=48.dp).clickable {g.push(Page.SETUP)},Alignment.Center){
                    Text("CHANGE",fontFamily=Head,fontSize=18.sp,textDecoration=androidx.compose.ui.text.style.TextDecoration.Underline)
                }
            }
            Box(Modifier.fillMaxWidth().height(60.dp).press{g.play()}.plateShadow(6,5).outline(Gold,6),Alignment.Center) {
                Title(if(g.saveExists)"Resume" else "Play",29)
            }
            if(!g.signed) Text("Sign in to earn chips and badges",Modifier.align(Alignment.CenterHorizontally).clickable {g.push(Page.ACCOUNT)}.padding(10.dp),
                fontFamily=Body,fontSize=14.sp,textDecoration=androidx.compose.ui.text.style.TextDecoration.Underline)
            else {
                val t=g.chips.child("today")
                val left=(t.optInt("of")-t.optInt("paid")).coerceAtLeast(0)
                if(t.has("of")) Copy(if(left==0)"No more chip games today" else if(left==1)"1 more chip game today" else "$left more chip games today",Modifier.align(Alignment.CenterHorizontally))
            }
        }
        }
        val tile:@Composable (Int,Modifier)->Unit={i,mod->
                Column(mod.heightIn(min=if(wide)109.dp else 122.dp).press{if(i==0)g.push(Page.MAKE) else g.practice()}.plateShadow().outline(Paper).padding(12.dp),
                    Arrangement.spacedBy(4.dp),Alignment.CenterHorizontally) {
                    Canvas(Modifier.size(30.dp)){
                        val r=size.width/2
                        if(i==0) for(x in listOf(.62f,1.38f)){
                            drawCircle(Ink,r*.36f,androidx.compose.ui.geometry.Offset(x*r,r*.5f))
                            drawRoundRect(Ink,androidx.compose.ui.geometry.Offset((x-.39f)*r,r),androidx.compose.ui.geometry.Size(.78f*r,.75f*r),androidx.compose.ui.geometry.CornerRadius(r*.3f))
                        } else for(j in listOf(.95f,.6f,.19f)) drawCircle(Ink,r*j,style=androidx.compose.ui.graphics.drawscope.Stroke(r*.17f))
                    }
                    Text(if(i==0)"Play a friend" else "Practice",fontFamily=Head,fontSize=21.sp)
                    Text(if(i==0)"Make a pitch, send the link" else "Throw at the King alone",fontFamily=Body,fontSize=14.sp,lineHeight=17.sp,textAlign=androidx.compose.ui.text.style.TextAlign.Center)
                }
        }
        if(wide) Row(Modifier.fillMaxWidth(),Arrangement.spacedBy(24.dp),Alignment.Bottom){
            Column(Modifier.weight(1.2f)){backyard()}
            Column(Modifier.weight(1f),gap) {tile(0,Modifier.fillMaxWidth());tile(1,Modifier.fillMaxWidth())}
        } else {
            backyard()
            Line {tile(0,Modifier.weight(1f));tile(1,Modifier.weight(1f))}
        }
    }
    }
}
@Composable fun Setup(g:Game) {
    val b=g.backyard
    fun save(next:Backyard) {g.backyard=next;g.persist()}
    var choose by remember {mutableStateOf(false)}
    fun scene()=g.chooseScene {save(b.copy(scene=it))}
    Quiet("Back",id="back"){g.back()}
    Line {
        SceneArt(b.scene,Modifier.size(88.dp,56.dp).outline(Paper,5,2).clickable {scene()})
        Column(Modifier.weight(1f)){Heading("Backyard");Copy(g.sceneName(b.scene))}
    }
    Act("Change scene",id="change-scene",Modifier){scene()}
    HorizontalDivider(thickness=3.dp,color=Ink)
    TeamCard(g,true,{choose=!choose},::save)
    if(choose)ThrowRow(b.level){save(b.copy(level=it));choose=false}
    TeamCard(g,false,{},::save)
    Label("Sides")
    val sides=listOf(1,2,3,6).associateBy {"$it v $it"}
    Segments(sides.keys.toList(),if(b.a.size+1==b.b.size)"${b.b.size} v ${b.b.size}" else "",Modifier.fillMaxWidth()) {
        val count=sides.getValue(it)
        save(b.copy(a=List(count-1){n->b.a.getOrNull(n)?:"club"},b=List(count){n->b.b.getOrNull(n)?:"club"}))
    }
    Label("This game")
    Copy(listOf(b.opening,"raise by "+b.raising,"wind "+b.wind).joinToString(" · "),color=Muted)
    Label("First turns")
    Segments(listOf("2-4-6","six"),b.opening,Modifier.fillMaxWidth()){save(b.copy(opening=it))}
    Label("Raising")
    Segments(listOf("hand","auto"),b.raising,Modifier.fillMaxWidth()){save(b.copy(raising=it))}
    Label("Wind")
    Segments(listOf("off","light","strong"),b.wind,Modifier.fillMaxWidth()){save(b.copy(wind=it))}
    SwitchRow("Throw for first",b.togo){save(b.copy(togo=it))}
}
@Composable fun GamePages(g:Game) {
    val s=g.session
    val ctx=LocalContext.current
    when(g.page) {
        Page.GUIDE -> {
            Column(verticalArrangement=gap) {
                Heading("Knock down the king last",23)
                Copy("Each team starts with five base kubbs. Throw your batons underhand, end over end. Clear the other team’s kubbs, then hit the king to win. Hit it too soon and you lose.")
                Title("Make a throw")
                Copy("Tap a target. Drag to fine-tune your aim or slide with two fingers to move your feet. Tap THROW, tap POWER at the white stripes, then RELEASE at the gold mark.")
                Title("Throw for first")
                Copy("Land closest to the king without knocking it down. The winner starts with two batons, the next team gets four, then each gets six.")
                Title("Field kubbs")
                Copy("Throw any kubbs you lost into the far half. Your opponent stands them up. Clear field kubbs before base kubbs or those base hits come back. If you miss a field kubb, the other side can step up to it.")
                Title("Out twice")
                Copy("You get one rethrow. Miss again and your opponent places the kubb, at least a baton away from the king and corner stakes.")
            }
            if(g.pitch==null) Act("Go to practice",id="go-to-practice",color=Gold){g.practice()}
        }
        else -> {
            val online=s.mode==Session.Mode.ONLINE
            val practice=s.mode==Session.Mode.PRACTICE
            Heading("Menu")
            Act("Back to the pitch",id="back-to-the-pitch",color=Gold){g.back()}
            MenuRow("Settings",id="settings"){g.push(Page.SETTINGS)}
            if(!practice)MenuRow("Score sheet",id="score-sheet"){g.runTask {g.sheet=g.engine.call("sheet");g.push(Page.SHEET)}}
            MenuRow("How to throw",id="how-to-throw"){g.push(Page.GUIDE)}
            MenuRow("Feedback",id="feedback"){g.push(Page.FEEDBACK)}
            if(online)MenuRow("Invite",id="invite"){ctx.share("https://play.throwingwood.com/p/${g.code}")}
            if(practice) {
                var level by remember {mutableStateOf(s.stroke.level)}
                if(s.ready)ThrowRow(level) {
                        s.aim("setLevel",obj("level" to it))
                        s.stroke.level=it;level=it
                }
                Label("Scene")
                ScenePlate(g,s.scene){g.chooseScene {g.practice(it)}}
            }
        }
    }
}
@Composable fun MenuFoot(g:Game) {
    val s=g.session
    val online=s.mode==Session.Mode.ONLINE
    val practice=s.mode==Session.Mode.PRACTICE
    val end=s.kind=="over"
    var resign by remember {mutableStateOf(false)}
    Line {
        if(!end && (s.mode==Session.Mode.BACKYARD || online && s.local))Quiet("Resign",id="resign",enabled=!s.busy){resign=true}
        if(practice)Quiet("Reset",id="reset"){g.practice(s.scene)}
        Spacer(Modifier.weight(1f))
        Quiet(if(online)"Leave pitch" else "Home"){g.home()}
    }
    if(resign) Confirm("Resign?","The other team wins this match.","Resign",{resign=false}){
        g.back();g.counts.add(Event.RESIGN);g.runTask{s.act(obj("type" to "resign","side" to if(online)s.need.str("side") else "A"))}
    }
}

fun Game.shareGame(ctx:android.content.Context) = runTask {
    val t=session.track
    val out=engine.call("renameStart",obj("start" to t.str("start"),"names" to obj("A" to name),"log" to t.getJSONArray("log")))
    val game=obj("client" to "android","engine" to engine.version,"start" to out.str("start"),"log" to JSONArray(out.items("log").map {obj("a" to it.opt("a"))}),
        "end" to obj("winner" to session.need.child("winner").str("winner"),"throws" to session.need.optInt("throws")))
    val result=api.send("share","POST",obj("g" to game))
    if(result.str("code").isNotBlank()) {counts.add(Event.SHARED);ctx.share("https://play.throwingwood.com/p/"+result.str("code"))} else error="Replay unavailable. "+result.str("why").title()
}
