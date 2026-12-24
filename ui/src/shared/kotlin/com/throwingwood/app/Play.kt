package com.throwingwood.app

import com.throwingwood.pitch.Counts.Event

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.*
import com.throwingwood.engine.*
import com.throwingwood.renderer.*
import org.json.JSONArray
import org.json.JSONObject


val ranks=listOf("beginner","club","pro")
fun Game.sceneName(id:String)=phrases(scenes.find {it.str("id")==id}?.str("name") ?: id.title())
@Composable fun Banner(scene:String,word:String,mod:Modifier=Modifier.fillMaxWidth()) {
    Box(mod.height(148.dp).boxed(Mint)) {
        SceneArt(scene,Modifier.fillMaxSize())
        Box(Modifier.align(Alignment.BottomStart).padding(10.dp).boxed(Paper).padding(10.dp,4.dp)){Title(word,27)}
    }
}
@Composable fun Play(g:Game) {
    val tx=LocalPhrases.current
    val Ink=Ink
    val b=g.backyard
    val bot=b.b.first()
    val vs=if(b.a.isEmpty() && b.b.size==1)tx("You vs {0} Bot",tx(bot.title())) else tx("{0} vs {1}",b.a.size+1,b.b.size)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
    val wide=maxWidth>=600.dp
    Column(Modifier.fillMaxWidth().padding(top=if(wide)0.dp else 16.dp),Arrangement.spacedBy(15.dp),Alignment.CenterHorizontally) {
        if(!wide)Text(if(g.card.has("name")) tx("Back for more, {0}?",g.name) else tx("Hej! Want a game?"),
            Modifier.plateShadow(24).outline(Paper,24).padding(20.dp,12.dp),fontFamily=Head,fontSize=26.sp)
        val screenHeight=with(androidx.compose.ui.platform.LocalDensity.current){androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.height.toDp()}
        if(g.accounts)Spacer(Modifier.height(if(wide)(screenHeight-630.dp).coerceIn(0.dp,220.dp) else (screenHeight-710.dp).coerceIn(24.dp,330.dp)))
        val backyard:@Composable ()->Unit={
        CardBox {
            Line {
                Art("Art/bots/bot-$bot-256.png",Modifier.size(61.dp))
                Column(Modifier.weight(1f)) {
                    Text(tx("Backyard"),fontFamily=Head,fontSize=25.sp)
                    Copy("${g.sceneName(b.scene)} · $vs",size=14)
                }
                Box(Modifier.heightIn(min=48.dp).woodClick {g.push(Page.SETUP)},Alignment.Center){
                    Text(tx("CHANGE"),fontFamily=Head,fontSize=18.sp,textDecoration=androidx.compose.ui.text.style.TextDecoration.Underline)
                }
            }
            Box(Modifier.fillMaxWidth().height(60.dp).press{g.play()}.plateShadow(6,5).outline(Gold,6),Alignment.Center) {
                Title(if(g.saveExists)tx("Resume") else tx("Play"),29)
            }
            if(g.accounts && !g.signed) Text(tx("Sign in to earn chips and badges"),Modifier.align(Alignment.CenterHorizontally).woodClick {g.push(Page.ACCOUNT)}.padding(10.dp),
                fontFamily=Body,fontSize=14.sp,textDecoration=androidx.compose.ui.text.style.TextDecoration.Underline)
            else if(g.signed) {
                val t=g.chips.child("today")
                val left=(t.optInt("of")-t.optInt("paid")).coerceAtLeast(0)
                if(t.has("of")) Copy(if(left==0)tx("No more chip games today") else if(left==1)tx("1 more chip game today") else tx("{0} more chip games today",left),Modifier.align(Alignment.CenterHorizontally))
            }
        }
        }
        val tile:@Composable (Int,Modifier)->Unit={i,mod->
                Column(mod.heightIn(min=if(!g.friends)164.dp else if(wide)109.dp else 122.dp).press{if(i==0)g.push(Page.MAKE) else g.practice()}.plateShadow().outline(Paper).padding(12.dp),
                    Arrangement.spacedBy(4.dp,if(g.friends)Alignment.Top else Alignment.CenterVertically),Alignment.CenterHorizontally) {
                    Canvas(Modifier.size(30.dp)){
                        val r=size.width/2
                        if(i==0) for(x in listOf(.62f,1.38f)){
                            drawCircle(Ink,r*.36f,androidx.compose.ui.geometry.Offset(x*r,r*.5f))
                            drawRoundRect(Ink,androidx.compose.ui.geometry.Offset((x-.39f)*r,r),androidx.compose.ui.geometry.Size(.78f*r,.75f*r),androidx.compose.ui.geometry.CornerRadius(r*.3f))
                        } else for(j in listOf(.95f,.6f,.19f)) drawCircle(Ink,r*j,style=androidx.compose.ui.graphics.drawscope.Stroke(r*.17f))
                    }
                    Text(if(i==0)tx("Play a friend") else tx("Practice"),fontFamily=Head,fontSize=21.sp,textAlign=androidx.compose.ui.text.style.TextAlign.Center)
                    Text(if(i==0)tx("Make a pitch, send the link") else tx("Throw at the King alone"),fontFamily=Body,fontSize=14.sp,lineHeight=17.sp,textAlign=androidx.compose.ui.text.style.TextAlign.Center)
                }
        }
        if(wide) Row(Modifier.fillMaxWidth(),Arrangement.spacedBy(24.dp),Alignment.Bottom){
            Column(Modifier.weight(1.2f)){backyard()}
            Column(Modifier.weight(1f),gap) {
                if(g.friends)tile(0,Modifier.fillMaxWidth())
                tile(1,Modifier.fillMaxWidth())
                OtherGames(g)
            }
        } else {
            backyard()
            OtherGames(g)
            Row(Modifier.height(IntrinsicSize.Min),gap) {if(g.friends)tile(0,Modifier.weight(1f).fillMaxHeight());tile(1,Modifier.weight(1f).fillMaxHeight())}
        }
    }
    }
}
@Composable fun Setup(g:Game) {
    val tx=LocalPhrases.current
    val b=g.backyard
    fun save(next:Backyard) {g.backyard=next;g.persist()}
    var choose by remember {mutableStateOf(false)}
    fun scene()=g.chooseScene {save(b.copy(scene=it))}
    Quiet(tx("Back"),id="back"){g.back()}
    Line {
        SceneArt(b.scene,Modifier.size(88.dp,56.dp).outline(Paper,5,2).woodClick {scene()})
        Column(Modifier.weight(1f)){Heading(tx("Backyard"));Copy(g.sceneName(b.scene))}
    }
    Act(tx(com.throwingwood.pitch.LobbyWords.CHANGE_SCENE),id="change-scene",Modifier){scene()}
    HorizontalDivider(thickness=3.dp,color=Ink)
    TeamCard(g,true,{choose=!choose},::save)
    if(choose)ThrowRow(b.level){save(b.copy(level=it));choose=false}
    TeamCard(g,false,{},::save)
    Label(tx(com.throwingwood.pitch.LobbyWords.SIDES))
    val sides=listOf(1,2,3,6).associateBy {"$it v $it"}
    Segments(sides.keys.toList(),if(b.a.size+1==b.b.size)"${b.b.size} v ${b.b.size}" else "",Modifier.fillMaxWidth()) {
        val count=sides.getValue(it)
        save(b.copy(a=List(count-1){n->b.a.getOrNull(n)?:"club"},b=List(count){n->b.b.getOrNull(n)?:"club"}))
    }
    Label(tx(com.throwingwood.pitch.LobbyWords.GAME))
    // Kubb Stacking named only when on (the web's game line)
    Copy((listOf(tx(b.opening),tx("raise by {0}",tx(b.raising)),tx("wind {0}",tx(b.wind)))+
        listOfNotNull(tx(com.throwingwood.pitch.LobbyWords.LINE_ON.getValue("stacking")).takeIf { b.stacking })).joinToString(" · "),color=Muted)
    Label(tx(com.throwingwood.pitch.LobbyWords.ROWS.getValue("opening")))
    Segments(listOf("2-4-6","six"),b.opening,Modifier.fillMaxWidth()){save(b.copy(opening=it))}
    Label(tx(com.throwingwood.pitch.LobbyWords.ROWS.getValue("raising")))
    Segments(listOf("hand","auto"),b.raising,Modifier.fillMaxWidth()){save(b.copy(raising=it))}
    Label(tx("Wind"))
    Segments(listOf("off","light","strong"),b.wind,Modifier.fillMaxWidth()){save(b.copy(wind=it))}
    SwitchRow(tx(com.throwingwood.pitch.LobbyWords.ROWS.getValue("togo")),b.togo){save(b.copy(togo=it))}
    // Kubb Stacking (engine 3.3.0), off by default, with Jamie's words as its note
    SwitchRow(tx(com.throwingwood.pitch.LobbyWords.ROWS.getValue("stacking")),b.stacking){save(b.copy(stacking=it))}
    Copy(tx(com.throwingwood.pitch.LobbyWords.STACKING_NOTE),color=Muted,size=13)
}
