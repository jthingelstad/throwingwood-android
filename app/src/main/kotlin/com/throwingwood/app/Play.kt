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
        Art("scenes/scene-$scene.webp",Modifier.fillMaxSize(),scale=ContentScale.Crop)
        Box(Modifier.align(Alignment.BottomStart).padding(10.dp).boxed(Paper).padding(10.dp,4.dp)){Title(word,27)}
    }
}
@Composable fun Play(g:Game) {
    val b=g.backyard
    val bot=b.b.first()
    val vs=if(b.a.isEmpty() && b.b.size==1)"You vs ${bot.title()} Bot" else "${b.a.size+1} vs ${b.b.size}"
    BoxWithConstraints(Modifier.fillMaxWidth()) {
    val wide=maxWidth>=600.dp
    Column(Modifier.fillMaxWidth().padding(top=if(wide)0.dp else 16.dp),Arrangement.spacedBy(15.dp),Alignment.CenterHorizontally) {
        Text(if(g.card.has("name")) "Back for more, ${g.name}?" else "Hej! Want a game?",
            Modifier.outline(Paper,24).padding(20.dp,12.dp),fontFamily=Head,fontSize=26.sp)
        val screenHeight=with(androidx.compose.ui.platform.LocalDensity.current){androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.height.toDp()}
        Spacer(Modifier.height(if(wide)(screenHeight-630.dp).coerceIn(0.dp,220.dp) else (screenHeight*.22f-42.dp).coerceIn(0.dp,230.dp)))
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
            Box(Modifier.fillMaxWidth().height(60.dp).outline(Gold).clickable {g.play()},Alignment.Center) {
                Title(if(g.saveExists)"Resume" else "Play",29)
            }
            if(!g.signed) Text("Sign in to earn chips and badges",Modifier.align(Alignment.CenterHorizontally).clickable {g.push(Page.ACCOUNT)}.padding(10.dp),
                fontFamily=Body,fontSize=14.sp,textDecoration=androidx.compose.ui.text.style.TextDecoration.Underline)
            else {
                val t=g.chips.child("today")
                val left=(t.optInt("of")-t.optInt("paid")).coerceAtLeast(0)
                if(t.has("of")) Copy(if(left==0)"No more chip games today" else "$left more chip games today",Modifier.align(Alignment.CenterHorizontally))
            }
        }
        }
        val tile:@Composable (Int,Modifier)->Unit={i,mod->
                Column(mod.heightIn(min=if(wide)109.dp else 122.dp).outline(Paper).clickable{if(i==0)g.push(Page.MAKE) else g.practice()}.padding(12.dp),
                    Arrangement.spacedBy(4.dp),Alignment.CenterHorizontally) {
                    Canvas(Modifier.size(30.dp)){
                        val r=size.width/2
                        if(i==0) for(x in listOf(.62f,1.38f)){
                            drawCircle(Ink,r*.36f,androidx.compose.ui.geometry.Offset(x*r,r*.5f))
                            drawRoundRect(Ink,androidx.compose.ui.geometry.Offset((x-.39f)*r,r),androidx.compose.ui.geometry.Size(.78f*r,.75f*r),androidx.compose.ui.geometry.CornerRadius(r*.3f))
                        } else for(j in listOf(.95f,.6f,.19f)) drawCircle(Ink,r*j,style=androidx.compose.ui.graphics.drawscope.Stroke(r*.17f))
                    }
                    Text(if(i==0)"Play a friend" else "Practice",fontFamily=Head,fontSize=21.sp)
                    Copy(if(i==0)"Make a pitch, send the link" else "Throw at the King alone",size=13)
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
@Composable fun Scenes(g:Game) {
    g.scenes.chunked(3).forEach {row->
        Line {
            row.forEach { s->
                val id=s.str("id")
                Banner(id,s.str("name"),Modifier.weight(1f).clickable {g.back();g.sceneSelected(id)})
            }
            
        }
    }
}
@Composable fun Setup(g:Game) {
    val b=g.backyard
    var replace by remember { mutableStateOf(false) }
    fun save(value:Backyard){g.backyard=value;g.persist()}
    Banner(b.scene,g.sceneName(b.scene),Modifier.fillMaxWidth().clickable { g.chooseScene {save(b.copy(scene=it))} })
    Act("Play",color=Gold){if(g.saveExists) replace=true else g.play(false)}
    if(replace) Confirm("Start a new game?","This replaces your saved Backyard game.","Start",{replace=false}){g.play(false)}
    Choice("Sides",if(b.a.size+1==b.b.size)b.b.size.toString() else "",listOf("1","2","3","6")){
        val count=it.toInt()
        save(b.copy(a=List(count-1){n->b.a.getOrNull(n)?:"club"},b=List(count){n->b.b.getOrNull(n)?:"club"}))
    }
    listOf("A","B").forEach {side->
        val us=side=="A"
        val team=if(us)b.a else b.b
        fun put(t:List<String>)=save(if(us)b.copy(a=t) else b.copy(b=t))
        CardBox {
            Title(if(us)"Us · "+g.name else "Them")
            team.forEachIndexed {i,rank->
                Line {
                    Art("Art/bots/bot-$rank-256.png",Modifier.size(44.dp))
                    Act("$rank bot  ›",Modifier.weight(1f)){put(team.toMutableList().also{it[i]=ranks[(ranks.indexOf(rank)+1)%3]})}
                    if(us || team.size>1) Act("Remove",Modifier){put(team.filterIndexed{j,_->j!=i})}
                }
            }
            if(team.size<(if(us)5 else 6)) Act("+ Add bot"){put(team+"club")}
        }
    }
    CardBox {
        Choice("Throw",b.level,listOf("easy","standard","hard")){save(b.copy(level=it))}
        Choice("First turns",b.opening,listOf("2-4-6","six")){save(b.copy(opening=it))}
        Choice("Raising",b.raising,listOf("hand","auto")){save(b.copy(raising=it))}
        Choice("Wind",b.wind,listOf("off","light","strong")){save(b.copy(wind=it))}
        Toggle("Throw for first",b.togo){save(b.copy(togo=it))}
    }
}
@Composable fun GamePages(g:Game) {
    val s=g.session
    val ctx=LocalContext.current
    var resign by remember {mutableStateOf(false)}
    when(g.page) {
        Page.GUIDE -> {
            CardBox {
                Title("Knock down the king last")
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
            if(g.pitch==null) Act("Go to practice",color=Gold){g.practice()}
        }
        Page.SHEET -> {
            CardBox { Copy(g.sheet) }
            Act("Share score sheet",color=Gold){ctx.share(g.sheet)}
        }
        else -> {
            val end=g.page==Page.END
            val online=s.mode==Session.Mode.ONLINE
            val practice=s.mode==Session.Mode.PRACTICE
            if(end) {
                val winner=s.need.child("winner")
                Banner(s.scene,s.need.child("teams").str(winner.str("winner",s.need.str("winner")),"Game over"))
                CardBox {
                    Title(s.need.child("last").str("short","Game over"))
                    Copy("${s.need.optInt("throws")} throws  ·  ${s.need.optInt("turn")} turns")
                    if(g.prize.has("amount"))Line {
                        Art("chip.png",Modifier.size(32.dp))
                        Title("+${g.prize.optInt("amount")} chips",22)
                        Copy("Balance ${g.prize.optInt("balance")}")
                    }
                    val new=g.badges.items("badges").filter {it.str("level").isNotEmpty() && it.str("id")+"-"+it.str("level") !in g.earnedBefore}
                    new.forEach {b->
                        val id=b.str("id")
                        Line {
                            Art("Art/badges/$id-${b.str("level")}-256.png",Modifier.size(52.dp))
                            Copy(g.definitions.items("badges").find{it.str("id")==id}?.str("name") ?: id.title())
                        }
                    }
                }
                if(online) {
                    val r=g.pitch
                    if(r!=null && r.mine) Act("Back to lobby",color=Gold){r.edit("backToLobby",obj("n" to r.n,"win" to winner.str("winner")))}
                    if(r!=null) Act("Share game"){ctx.share("https://play.throwingwood.com/p/${r.code}#${r.n}")}
                    if(!g.signed && r?.observer==false) Act("Sign in to claim rewards"){g.push(Page.ACCOUNT)}
                } else {
                    Act("Rematch",color=Gold){g.play(false)}
                    Act("Replay"){g.runTask {g.replay()}}
                    Act("Share replay"){g.shareGame(ctx)}
                    if(!g.signed) Act("Sign in to claim rewards"){g.push(Page.ACCOUNT)}
                }
            } else {
                Act("Continue",color=Gold){g.back()}
                if(practice) {
                    Act("Change scene"){g.chooseScene {g.practice(it)}}
                    Act("Reset practice"){g.practice(s.scene)}
                }
                if(online) Act("Invite"){ctx.share("https://play.throwingwood.com/p/${g.code}")}
                if(s.mode==Session.Mode.BACKYARD || online && s.local) Act("Resign",enabled=!s.busy){resign=true}
                if(resign) Confirm("Resign?","The other team wins this match.","Resign",{resign=false}){
                    g.back();g.counts.add(Event.RESIGN);g.runTask{s.act(obj("type" to "resign","side" to if(online)s.need.str("side") else "A"))}
                }
            }
            if(end && g.signed && g.enabled("emotes")){
                Act("Emotes"){g.push(Page.PICK)}
                g.bubble?.let {(id,role)->g.known.find {it.str("id")==id}?.let { Emote(g,it,role,true,Modifier.width(200.dp)) }}
            }
            if(!practice) Act("Score sheet"){g.runTask {g.sheet=g.engine.call("sheet").str("text");g.push(Page.SHEET)}}
            Act("How to play"){g.push(Page.GUIDE)}
            Act("Settings"){g.push(Page.SETTINGS)}
            Act("Send feedback"){g.push(Page.FEEDBACK)}
            Act(if(online)"Leave pitch" else if(!end && !practice && s.mode==Session.Mode.BACKYARD)"Save & quit" else "Home",color=Ink){g.home()}
        }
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
