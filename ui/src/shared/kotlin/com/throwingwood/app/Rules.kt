package com.throwingwood.app

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import com.throwingwood.engine.*
import com.throwingwood.pitch.KubbMode
import com.throwingwood.renderer.isMany
import org.json.JSONObject

/** The page of a mode's rules (the web's src/modes/rules-page.js and each mode's how): the mode's name on
 *  wood, its rules on paper, and "Got it" at the foot. [view]: the game being played, whose own rules these
 *  are; without one, Home's mode. */
@Composable internal fun HowItPlays(g:Game,screen:DpSize,view:JSONObject?=null) {
    val tx=LocalPhrases.current
    val mode=if(view!=null)HomeMode.of(g.session.gameMode) else g.homeMode
    val card=screen.width>=700.dp && screen.height>=600.dp
    val side=screen.height<=480.dp && screen.width>screen.height
    val scroll=rememberScrollState()
    DisposableEffect(scroll) {
        g.controls.scrollPage={ forward ->
            val step=scroll.viewportSize*.8f
            scroll.dispatchRawDelta(if(forward) step else -step)!=0f
        }
        onDispose { g.controls.scrollPage=null }
    }
    Scrim(Color(0x7316130f),{if(card)g.back()}) {
        val shape=if(card)Modifier.safeDrawingPadding().padding(24.dp).width(600.dp).plateShadow(10,6).outline(Paper,10)
            else Modifier.fillMaxSize().background(Paper)
        Column(shape.pointerInput(Unit) {detectTapGestures {}}) {
            val edge=if(card)Modifier else Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal+WindowInsetsSides.Top))
            Column(Modifier.fillMaxWidth().background(LocalSkin.current.header).then(edge).padding(16.dp,if(side)8.dp else 12.dp),Arrangement.spacedBy(if(side)2.dp else 5.dp)) {
                val name=if(view?.isMany==true)g.title(KubbMode.MANY) else if(mode==HomeMode.SPEED)tx("King Race") else mode.title
                Text(name,Modifier.semantics {heading()},fontFamily=Head,fontSize=(if(side)27 else 38).sp,lineHeight=(if(side)28 else 39).sp,color=Ink)
                when(mode) {
                    HomeMode.BASEBALL -> Copy(tx("Kubb in turns, with innings and runs: not baseball with a bat. Same wood, same throw."))
                    HomeMode.POWER -> Copy(tx("It is Kubb, and what you do on the pitch fills your meter. Spend it on a move before you throw."))
                    else -> Unit
                }
            }
            Box(Modifier.fillMaxWidth().height(3.dp).background(Ink))
            Column(Modifier.weight(1f,!card).verticalScroll(scroll).then(if(card)Modifier else Modifier.windowInsetsPadding(
                WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))).padding(16.dp,if(side)10.dp else 14.dp),Arrangement.spacedBy(14.dp)) {
                when(mode) {
                    HomeMode.BASEBALL -> BaseballRules(if(view!=null)BaseballWords.innings(view) else g.localGames?.innings ?: 6,side)
                    HomeMode.POWER -> PowerRules(view,!card && screen.width>=600.dp)
                    else -> SpeedRules(view)
                }
            }
            Box(Modifier.fillMaxWidth().then(if(card)Modifier else Modifier.windowInsetsPadding(
                WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal+WindowInsetsSides.Bottom))).padding(start=16.dp,end=20.dp,top=8.dp,bottom=if(side)10.dp else 18.dp)) {
                BigGo(tx("Got it"),"how-go") {g.back()}
            }
        }
    }
}
private val counted=mapOf(6 to "six",7 to "seven",8 to "eight",9 to "nine")
/** A line of one of the pictures: the SVG path, its fill and its pen. */
private class PicLine(val d:String,val fill:Color?=null,val pen:Float=2.5f,val ink:Color=PEN)
private val PEN=Color(0xff16130f)
private val WOOD_PIC=Color(0xffecd09a)
@Composable private fun Pic(vararg lines:PicLine) {
    val paths=remember(lines.size) {lines.map {PathParser().parsePathString(it.d).toPath() to it}}
    Canvas(Modifier.width(72.dp).height((72*40/84f).dp)) {
        scale(size.width/84,size.width/84,Offset.Zero) {
            for((p,l) in paths) {
                l.fill?.let {drawPath(p,it)}
                drawPath(p,l.ink,style=Stroke(l.pen,cap=StrokeCap.Round,join=StrokeJoin.Round))
            }
        }
    }
}
@Composable private fun BaseballRules(innings:Int,two:Boolean) {
    val tx=LocalPhrases.current
    val n=if(tx.language=="en")counted[innings] ?: "$innings" else "$innings"
    @Composable fun rule(title:String,words:String,pic:@Composable ()->Unit) {
        Row(Modifier.fillMaxWidth(),Arrangement.spacedBy(12.dp),Alignment.CenterVertically) {
            Box(Modifier.width(72.dp).clearAndSetSemantics {},Alignment.Center) {pic()}
            Column(Modifier.weight(1f),Arrangement.spacedBy(2.dp)) {
                Text(title,fontFamily=Head,fontSize=20.sp,lineHeight=21.sp,color=Ink)
                Copy(words,color=Muted,size=14)
            }
        }
    }
    val rules=listOf<@Composable ()->Unit>(
        {rule(tx("{0} innings",n).replaceFirstChar {it.uppercase()},tx("Away bats in the top of each inning, home in the bottom.")) {
            Row(Modifier.fillMaxWidth(),Arrangement.spacedBy(2.dp)) {
                for(i in 1..innings)Box(Modifier.weight(1f).height(16.dp).background(if(i==innings)Gold else Ink).then(if(i==innings)Modifier.border(2.dp,Ink) else Modifier))
            }
        }},
        {rule(tx("Six batons, three strikes"),tx("A half ends after six batons, or sooner on three misses.")) {
            Column(verticalArrangement=Arrangement.spacedBy(6.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                Row(horizontalArrangement=Arrangement.spacedBy(3.dp)) {repeat(6) {Box(Modifier.size(8.dp,14.dp).background(WOOD_PIC,RoundedCornerShape(2.dp)).border(2.dp,Ink,RoundedCornerShape(2.dp)))}}
                Row(horizontalArrangement=Arrangement.spacedBy(3.dp)) {repeat(3) {Box(Modifier.size(13.dp).background(Color(0xffe2483d),CircleShape).border(2.dp,Ink,CircleShape))}}
            }
        }},
        {rule(tx("A baseline kubb is a run"),tx("Clear the field kubbs first. One on the baseline is red, and is no run. A base that falls with the last one counts only if the baton hit the field kubb first.")) {
            Pic(PicLine("M22 36l12-5 12 5-12 4z",Color.White),PicLine("M28 34V8h12v26z",WOOD_PIC),PicLine("M52 37V25h24v12z",Color(0xffc79a58)),
                PicLine("M52 14q8-10 16 0M68 14V6M68 14h-8"))
        }},
        {rule(tx("King: a run and a reset"),tx("Once your targets are down, even on a rebound: a run, a king, the pitch stands again and your half goes on.")) {
            Pic(PicLine("M34 39V15h16v24z",WOOD_PIC),PicLine("M34 15V3l4 5 4-7 4 7 4-5v12z",Color(0xfff2b705)))
        }},
        {rule(tx("An early king gives a run away"),tx("Too soon, and the other side gets the run and the king. The pitch stands again and your half is over.")) {
            Pic(PicLine("M14 38h56",pen=3f),PicLine("M22 37V25h30v12z",WOOD_PIC),PicLine("M52 37V25h10l-4 3 6 3-6 3 4 3z",Color(0xfff2b705)),
                PicLine("M66 4l12 12M78 4L66 16",pen=3.5f,ink=Color(0xffc0392b)))
        }},
        {rule(tx("No advantage line"),tx("The side that defended puts a field kubb left standing anywhere on its baseline.")) {
            Pic(PicLine("M4 8h76",pen=3f),PicLine("M26 38V24h9v14z",WOOD_PIC),PicLine("M42 30q12-2 14-16M50 18l6-5 5 6"))
        }},
        {rule(tx("The last inning never runs dry"),tx("Batons keep coming until three strikes. Tied after {0}? Most kings wins, then a throw-off: one baton each, away first.",n)) {
            Text(tx.finish(innings),fontFamily=Head,fontSize=34.sp,lineHeight=34.sp,color=Ink)
        }})
    if(two)Row(horizontalArrangement=Arrangement.spacedBy(24.dp)) {
        for(k in 0..1)Column(Modifier.weight(1f),Arrangement.spacedBy(7.dp)) {rules.forEachIndexed {i,r->if(i%2==k)r()}}
    } else Column(verticalArrangement=Arrangement.spacedBy(9.dp)) {rules.forEach {it()}}
}
private val powerMoves=listOf("lowg" to "Low G's","giant" to "Giant Baton","bonus" to "Bonus Baton","shield" to "Kubb Shield",
    "boulder" to "Boulder","bomb" to "Bomb Baton","bandit" to "Baton Bandit","heal" to "Heal a Kubb")
private val powerDoes=mapOf("lowg" to "This throw floats at half gravity","giant" to "Twice as long, for one throw",
    "bonus" to "One more baton this turn","shield" to "Saves one of your kubbs once","boulder" to "Blocks their next turn",
    "bomb" to "Blows up where it stops","bandit" to "Take a baton from their next turn","heal" to "Stand a fallen kubb back up")
@Composable private fun PowerRules(view:JSONObject?,two:Boolean) {
    val tx=LocalPhrases.current
    val earn:@Composable ()->Unit={
        Column {
            Heading(tx("Earn"),24)
            for((what,n) in listOf("Throw a baton" to 10,"Topple a field kubb" to 20,"Topple a baseline kubb" to 50,
                "Each extra kubb with one baton" to 20,"Lose a baseline kubb" to 20))Line {
                Copy(tx(what),Modifier.weight(1f))
                Text("+$n",fontFamily=Head,fontSize=21.sp,lineHeight=23.sp,color=Ink)
            }
            Copy(tx("One move a baton. The meter holds {0}. Topple the king early and you still lose, whatever knocked him over.",
                view?.optInt("cap")?.takeIf {it>0} ?: 600),Modifier.padding(top=8.dp))
        }
    }
    val spend:@Composable ()->Unit={
        Column(verticalArrangement=Arrangement.spacedBy(5.dp)) {
            Heading(tx("Spend"),24)
            val costs=view?.items("moves").orEmpty().associate {it.str("id") to it.optInt("cost")}
            for((id,name) in if(costs.isEmpty())powerMoves else powerMoves.filter {it.first in costs}.sortedBy {costs[it.first]}) {
                Row(horizontalArrangement=Arrangement.spacedBy(10.dp),verticalAlignment=Alignment.CenterVertically) {
                    MoveIcon(id,Modifier.size(38.dp))
                    Column(Modifier.weight(1f)) {
                        Row {
                            Text(tx(name),Modifier.weight(1f),fontFamily=Head,fontSize=19.sp,lineHeight=21.sp,color=Ink)
                            costs[id]?.let {Text("$it",fontFamily=Head,fontSize=19.sp,lineHeight=21.sp,color=Ink)}
                        }
                        Copy(tx(powerDoes.getValue(id)),size=14)
                    }
                }
            }
        }
    }
    if(two)Row(horizontalArrangement=Arrangement.spacedBy(28.dp)) {Box(Modifier.weight(1f)) {earn()};Box(Modifier.weight(1f)) {spend()}}
    else {earn();spend()}
}
@Composable private fun SpeedRules(view:JSONObject?) {
    val tx=LocalPhrases.current
    @Composable fun list(vararg rules:String)=Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {rules.forEachIndexed {i,r->
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) { Strong("${i+1}.");Copy(r,Modifier.weight(1f)) }
    }}
    if(view?.isMany!=true)list(tx("You and your opponent each get a pitch of your own, side by side, and as many batons as you can throw."),
        tx("At GO, knock down your five baseline kubbs. Every throw is from your baseline."),
        tx("Then the king. First king down wins."),
        tx("Topple the king before your five are down and you are out."),
        tx("After five minutes, the most kubbs down wins."))
    if(view==null)Heading(tx("Last one standing of eight"),24)
    if(view==null || view.isMany)list(tx("{0} players, each on their own pitch, all at once. The last one in wins.",8),
        tx("A kubb you knock down flies to a rival, or stops one coming at you."),
        tx("Kubbs sent to you stand in your field, with their sender's number. Take those first, then your five, then the king."),
        tx("Your field holds {0}. One more and your pitch cracks. {1} cracks and you are out.",5,3),
        tx("Clear it all, king too, to mend a crack and send more."),
        tx("King down early and you are out. Later on, each kubb sends more."))
}
