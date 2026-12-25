package com.throwingwood.app

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import com.throwingwood.engine.*
import com.throwingwood.renderer.*

// What stands on the pitch while a throw flies and once it has landed (the web's src/game/hud.js):
// SKIP or the computer's speed and skip, WATCH in the button's place, and the verdict.

/** A key's cap beside the word it does. */
@Composable internal fun KeyCap(key:String) {
    Box(Modifier.height(26.dp).widthIn(min=26.dp).background(Paper,Corners).border(2.dp,Ink,Corners).padding(3.dp)
        .background(Ink,Corners).padding(horizontal=6.dp),Alignment.Center) {
        Text(key.uppercase(),fontFamily=Body,fontWeight=FontWeight.ExtraBold,fontSize=13.sp,lineHeight=14.sp,color=Paper,maxLines=1)
    }
}
/** Whether a throw or a raise can be cut short here. */
internal val Session.canSkip get()=!racing && mode!=Session.Mode.REPLAY && mode!=Session.Mode.WATCH && !lesson && (busy || isCpu)
/** SKIP; on the computer's turn in a match against it, how fast it is watched and a skip to the player's own throw. */
@NonSkippableComposable
@Composable internal fun SkipPlates(g:Game,key:String?,mod:Modifier=Modifier,skip:()->Unit) {
    val s=g.session;g.revision
    val tx=LocalPhrases.current
    Row(mod,Arrangement.spacedBy(8.dp),Alignment.CenterVertically) {
        if(s.isCpu && s.mode==Session.Mode.BACKYARD) {
            Speed(g)
            Box(Modifier.size(52.dp,48.dp).press(true,"skip",skip).plateShadow(6,3).outline(Paper,6)
                .semantics {contentDescription=tx("Skip the computer's turn")},Alignment.Center) {
                val ink=Ink
                Canvas(Modifier.size(20.dp)) {
                    val u=size.width/24
                    for(x in listOf(4f,12f))drawPath(Path().apply {moveTo(x*u,5*u);lineTo((x+9)*u,12*u);lineTo(x*u,19*u);close()},ink)
                    drawRect(ink,androidx.compose.ui.geometry.Offset(20*u,5*u),androidx.compose.ui.geometry.Size(2.5f*u,14*u))
                }
            }
        } else Row(Modifier.height(48.dp).press(true,"skip",skip).plateShadow(6,3).outline(Paper,6).padding(horizontal=14.dp),
            Arrangement.spacedBy(8.dp),Alignment.CenterVertically) {
            key?.let {KeyCap(it)}
            Title(tx("SKIP"),21)
        }
    }
}
/** The button's place while somebody else throws. */
@Composable internal fun WatchPlate(mod:Modifier=Modifier) {
    val skin=LocalSkin.current
    Box(mod.height(44.dp).background(Paper,Round).then(if(skin.dark || skin.mono)Modifier.border(2.dp,Ink,Round) else Modifier),Alignment.Center) {
        Title(LocalPhrases.current("WATCH"),19)
    }
}
/** The engine's distance from the target, "50 CM AWAY", in the player's words. */
private fun away(text:String,tx:Phrases)=Regex("""^(\d+(?:\.\d+)?) (C?M) AWAY$""").find(text)?.let {
    tx("{0} AWAY",tx.decimal(it.groupValues[1].toDouble(),it.groupValues[1].substringAfter('.',"").length)+"\u00a0"+it.groupValues[2])
} ?: text
/** What came of the throw: the ruling on ink, what went wrong on ink too, what was right on paper, and how
 *  far off it came to rest. [row]: beside each other on a wide pitch. */
@NonSkippableComposable
@Composable internal fun Verdicts(g:Game,row:Boolean,mod:Modifier=Modifier) {
    val s=g.session;g.revision
    val result=s.verdict ?: return
    val tx=LocalPhrases.current
    // Baseball says it over the pitch, and how far off only at the lag
    val flag=if(s.baseball)"" else tx.verdict(result.flag)
    BoxWithConstraints(mod.appear().semantics(mergeDescendants=true) {liveRegion=LiveRegionMode.Polite}) {
        val small=maxWidth<260.dp
        val word:@Composable ()->Unit={
            if(flag.isNotBlank())Box(Modifier.drawBehind {
                drawRoundRect(Color(0x7316130f),androidx.compose.ui.geometry.Offset(4.dp.toPx(),4.dp.toPx()),size,androidx.compose.ui.geometry.CornerRadius(6.dp.toPx()))
            }.background(Ink,RoundedCornerShape(6.dp)).woodClick {s.dismissVerdict()}.padding(if(small)14.dp else 18.dp,if(small)4.dp else 6.dp)) {
                Title(flag,if(small)26 else if(row)40 else 30,Paper)
            }
        }
        val chips:@Composable ()->Unit={
            for(v in result.off)Row(Modifier.background(Ink,Corners).padding(if(small)9.dp else 12.dp,4.dp),Arrangement.spacedBy(6.dp),Alignment.CenterVertically) {
                offIcon[v]?.let {Text(it,fontFamily=Body,fontWeight=FontWeight.Black,fontSize=15.sp,color=Paper)}
                Text(tx(v),fontFamily=Body,fontWeight=FontWeight.Black,fontSize=(if(small)15 else 18).sp,letterSpacing=.05.em,color=Paper,maxLines=1)
            }
            for(v in result.on)Chip(tx(v),Paper,small)
            if(result.rest.isNotBlank())Chip(away(result.rest,tx),LocalSkin.current.header,small)
        }
        if(row)Row(Modifier.fillMaxWidth(),Arrangement.spacedBy(6.dp,Alignment.CenterHorizontally),Alignment.CenterVertically) {
            word()
            FlowRow(Modifier.weight(1f,fill=false),Arrangement.spacedBy(6.dp),Arrangement.spacedBy(6.dp)) {chips()}
        } else Column(Modifier.fillMaxWidth(),Arrangement.spacedBy(6.dp),Alignment.CenterHorizontally) {
            word()
            FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp,Alignment.CenterHorizontally),verticalArrangement=Arrangement.spacedBy(6.dp)) {chips()}
        }
    }
}
private val offIcon=mapOf("SHORT" to "↓","LOW" to "↓","LONG" to "↑","HIGH" to "↑",
    "PULLED LEFT" to "←","PULLED RIGHT" to "→","SHAKY" to "≈","SLOW" to "◷","EARLY" to "◷","LATE" to "◷")
@Composable private fun Chip(words:String,color:Color,small:Boolean) {
    Text(words,Modifier.background(color,RoundedCornerShape(4.dp)).border(2.dp,Ink,RoundedCornerShape(4.dp)).padding(if(small)7.dp else 9.dp,3.dp),
        fontFamily=Body,fontWeight=FontWeight.ExtraBold,fontSize=(if(small)12 else 14).sp,letterSpacing=.04.em,
        color=Ink,maxLines=1)
}
/** Over the whole board: the verdict and SKIP in the header's row of a wide pitch, SKIP over an upright
 *  one's buttons, and WATCH. [key]: what a controller or the keyboard skips with. */
@NonSkippableComposable
@Composable internal fun FlightPlates(g:Game,key:String?,skip:()->Unit) {
    val s=g.session;g.revision
    if(g.onScreen!=Page.BOARD || s.kind=="over" || s.mode==Session.Mode.WATCH || s.mode==Session.Mode.REPLAY)return
    val safe=WindowInsets.safeDrawing.asPaddingValues()
    BoxWithConstraints(Modifier.fillMaxSize().padding(safe)) {
        val watching=s.isCpu
        if(maxWidth<=maxHeight*1.05f) {
            if(s.canSkip)SkipPlates(g,key,Modifier.align(if(g.drawing.left)Alignment.BottomStart else Alignment.BottomEnd).padding(12.dp).padding(bottom=72.dp),skip)
            if(watching)WatchPlate(Modifier.align(if(g.drawing.left)Alignment.BottomStart else Alignment.BottomEnd).padding(horizontal=76.dp).padding(bottom=26.dp).width(168.dp))
            return@BoxWithConstraints
        }
        val rail=Rail(minOf(maxWidth,maxHeight))
        val room=rail.width+rail.pad*2
        val top=if(maxHeight<460.dp)10.dp else 14.dp
        if(watching)WatchPlate(Modifier.align(if(g.drawing.left)Alignment.BottomStart else Alignment.BottomEnd)
            .padding(horizontal=rail.pad).padding(bottom=rail.pad+68.dp).width(rail.width))
        // the header's row, past the menu and short of the rail; under it where that is no room
        val strip=with(androidx.compose.ui.platform.LocalDensity.current) {g.strip.width.toDp() to g.strip.height.toDp()}
        val from=strip.first+8.dp-safe.calculateLeftPadding(androidx.compose.ui.unit.LayoutDirection.Ltr)
        val to=if(g.drawing.left)maxWidth-12.dp else maxWidth-room-12.dp
        val beside=!g.drawing.left && to-from>=148.dp+300.dp
        val under=!beside && to-from<148.dp
        if(s.canSkip)SkipPlates(g,key,Modifier.align(if(g.drawing.left)Alignment.TopStart else Alignment.TopEnd)
            .padding(top=if(under || !beside)strip.second+6.dp else top)
            .padding(start=if(g.drawing.left)room+12.dp else 0.dp,end=if(g.drawing.left)0.dp else room+12.dp),skip)
        val race=g.raceTop(maxWidth,maxHeight)
        if(race>0.dp)Box(Modifier.width(if(s.variant.isMany)maxWidth-room else maxWidth).padding(top=race),Alignment.Center) {
            Verdicts(g,true,Modifier.widthIn(max=420.dp))
        } else if(beside) {
            // over the pitch's middle where that leaves it room
            val half=(maxWidth-room)/2-from
            val end=to-148.dp
            val width=if(half>=160.dp && from+half*2<=end)half*2 else end-from
            Verdicts(g,true,Modifier.padding(top=top).offset(x=from).width(width))
        } else Box(Modifier.align(if(g.drawing.left)Alignment.BottomEnd else Alignment.BottomStart).width(maxWidth-room).padding(bottom=12.dp),Alignment.Center) {
            Verdicts(g,true,Modifier.widthIn(max=420.dp))
        }
    }
}
