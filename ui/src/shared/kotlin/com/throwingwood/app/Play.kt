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
