package com.throwingwood.app

import com.throwingwood.pitch.Counts.Event

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.*
import com.throwingwood.engine.*
import com.throwingwood.pitch.LobbyWords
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
/** The bots as the web's card says them. */
private val botLines=mapOf("beginner" to "Tosses its kubbs and misses plenty. Good for learning.",
    "club" to "Hits its share and drops its kubbs in loose groups.","pro" to "Rarely misses. Drops tight groups. Bring your best.")
private val Seam=Color(0xffecd09a)
/** Your own pitch before a match, laid out as the web's (src/ui/backyard.js): the teams, the sides and this
 *  game's options, one under the other on a phone; on a wide window side by side, with the options open. */
@Composable fun Setup(g:Game) {
    val tx=LocalPhrases.current
    val b=g.backyard
    fun save(next:Backyard) {g.backyard=next;g.persist()}
    fun scene()=g.chooseScene {save(g.backyard.copy(scene=it))}
    val wide=setupIsWide()
    @Composable fun picture(size:DpSize)=SceneArt(b.scene,Modifier.size(size).outline(Paper,5,2).woodClick {scene()})
    @Composable fun change()=Act(tx(LobbyWords.CHANGE_SCENE),id="change-scene",Modifier,flat=true){scene()}
    // a phone on its side: one line, or the heading alone would fill the card
    if(with(LocalDensity.current) {LocalWindowInfo.current.containerSize.height.toDp()<480.dp})Line {
        Quiet(tx("Back"),id="back"){g.back()}
        picture(DpSize(66.dp,42.dp))
        Column(Modifier.weight(1f)){Heading(tx("Backyard"),26);Copy(g.sceneName(b.scene),size=14)}
        change()
    } else {
        Quiet(tx("Back"),id="back"){g.back()}
        Line {
            picture(DpSize(88.dp,56.dp))
            Column(Modifier.weight(1f)){Heading(tx("Backyard"),32);Copy(g.sceneName(b.scene),size=14)}
        }
        change()
    }
    HorizontalDivider(thickness=3.dp,color=Ink)
    // a bot joins the shorter team, theirs when they are level
    val add=if(b.a.size+1<Backyard.MOST || b.b.size<Backyard.MOST)({
        g.pickBot(if(b.b.size<b.a.size+1)tx("Team B") else tx("Team A"),tx("Add a bot"),b.b.last()) {save(g.backyard.withBot(it))}
    }) else null
    if(wide)Row(Modifier.fillMaxWidth(),Arrangement.spacedBy(28.dp)) {
        Row(Modifier.weight(1.3f),Arrangement.spacedBy(12.dp)) {
            TeamCard(g,true,Modifier.weight(1f),::save,add)
            TeamCard(g,false,Modifier.weight(1f),::save,null)
        }
        Column(Modifier.weight(1f).drawBehind {drawLine(Seam,Offset(0f,0f),Offset(0f,size.height),2.dp.toPx())}.padding(start=24.dp),
            Arrangement.spacedBy(10.dp)) {
            SidesRow(b,::save)
            Label(tx(LobbyWords.GAME))
            GameRows(g,::save)
        }
    } else {
        TeamCard(g,true,Modifier.fillMaxWidth(),::save,add)
        TeamCard(g,false,Modifier.fillMaxWidth(),::save,null)
        SidesRow(b,::save)
        Row(Modifier.fillMaxWidth(),Arrangement.spacedBy(10.dp),Alignment.CenterVertically) {
            Label(tx(LobbyWords.GAME))
            // Kubb Stacking named only when on (the web's game line)
            Copy((listOf(if(b.opening=="six")tx("Six batons") else b.opening,tx("raise by {0}",tx(b.raising)),tx("wind {0}",tx(b.wind)))+
                listOfNotNull(tx(LobbyWords.LINE_ON.getValue("stacking")).takeIf {b.stacking})).joinToString(" · "),Modifier.weight(1f),size=14,color=Muted)
            Quiet(tx(LobbyWords.OPTIONS),"backyard-options") {
                g.show(tx(LobbyWords.GAME),tx(LobbyWords.GAME)) {
                    GameRows(g,::save)
                    BigAct(tx(LobbyWords.DONE),"backyard-options-done") {g.over=null}
                }
            }
        }
    }
}
/** A window wide enough for the teams beside the options (the web's 900 px). */
@Composable internal fun setupIsWide()=with(LocalDensity.current) {LocalWindowInfo.current.containerSize.width.toDp()>=900.dp}
@Composable private fun SidesRow(b:Backyard,save:(Backyard)->Unit)=Column(verticalArrangement=Arrangement.spacedBy(4.dp)) {
    val sides=listOf(1,2,3,6).associateBy {"$it v $it"}
    Label(LocalPhrases.current(LobbyWords.SIDES))
    Segments(sides.keys.toList(),if(b.a.size+1==b.b.size)"${b.b.size} v ${b.b.size}" else "",Modifier.fillMaxWidth()) {save(b.withSides(sides.getValue(it)))}
}
@Composable private fun GameRows(g:Game,save:(Backyard)->Unit) {
    val tx=LocalPhrases.current
    val b=g.backyard
    @Composable fun row(name:String,values:List<String>,now:String,note:String?=null,words:(String)->String={it.title()},pick:(String)->Unit)=
        Column(verticalArrangement=Arrangement.spacedBy(4.dp)) {
            Label(tx(name))
            Segments(values,now,Modifier.fillMaxWidth(),words=words,change=pick)
            if(note!=null)Note(tx(note))
        }
    row("First turns",listOf("2-4-6","six"),b.opening,LobbyWords.NOTES.getValue("opening")[b.opening],{if(it=="six")"Six batons" else it}) {save(b.copy(opening=it))}
    row("Raise kubbs",listOf("hand","auto"),b.raising,words={if(it=="hand")"By hand" else "Automatic"}) {save(b.copy(raising=it))}
    row("Wind",listOf("off","light","strong"),b.wind) {save(b.copy(wind=it))}
    row("Throw for first",listOf("on","off"),if(b.togo)"on" else "off",LobbyWords.NOTES.getValue("togo")[if(b.togo)"on" else "off"]) {save(b.copy(togo=it=="on"))}
    // Kubb Stacking (engine 3.3.0), off by default, with Jamie's words as its note
    row("Kubb Stacking",listOf("off","on"),if(b.stacking)"on" else "off",LobbyWords.STACKING_NOTE) {save(b.copy(stacking=it=="on"))}
}
/** One of a few, each with what it is and a tick on the one that stands. */
@Composable internal fun PickRow(name:String,line:String?,on:Boolean,id:String,last:Boolean,face:(@Composable ()->Unit)?=null,pick:()->Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min=56.dp).press(id=id,onClick=pick).semantics {selected=on}
        .then(if(last)Modifier else Modifier.drawBehind {drawLine(Seam,Offset(0f,size.height),Offset(size.width,size.height),2.dp.toPx())}).padding(vertical=8.dp),
        Arrangement.spacedBy(12.dp),Alignment.CenterVertically) {
        face?.invoke()
        Column(Modifier.weight(1f),Arrangement.spacedBy(2.dp)) {
            Heading(name,20)
            if(line!=null)Copy(line,size=14,color=Muted)
        }
        Box(Modifier.width(24.dp),Alignment.Center) {if(on)Drawing(listOf("M4 12l6 6L20 6"),20.dp)}
    }
}
internal fun Game.pickBot(who:String,title:String,now:String,pick:(String)->Unit)=show(title,title) {
    val tx=LocalPhrases.current
    Copy(who,Modifier.offset(y=(-8).dp),size=14,color=Muted)
    Column {for(rank in ranks)PickRow(tx.bot(rank),tx(botLines.getValue(rank)),rank==now,"bot-$rank",rank==ranks.last(),
        {Art("Art/bots/bot-$rank-256.png",Modifier.size(40.dp))}) {over=null;pick(rank)}}
}
internal fun Game.pickThrow(now:String,pick:(String)->Unit)=show(phrases("Your throw"),phrases("Your throw")) {
    val tx=LocalPhrases.current
    Copy(name,Modifier.offset(y=(-8).dp),size=14,color=Muted)
    val levels=listOf("easy","standard","hard")
    Column {for(level in levels)PickRow(tx(level.title()),null,level==now,"throw-$level",level==levels.last()) {over=null;pick(level)}}
    Note(tx("{0} This game only.",tx("Easy swings slower. Hard has smaller targets.")))
}
