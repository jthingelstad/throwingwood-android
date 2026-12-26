package com.throwingwood.app

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.focus.*
import androidx.compose.ui.layout.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import com.throwingwood.engine.*
import com.throwingwood.renderer.*

// The panels under a raise and a kubb to place (the web's src/ui/cards.js raisePanel, punishPanel, placePanel).

private fun Modifier.small()=widthIn(min=48.dp)

/** Paper at the foot of the pitch. [lift]: the pitch keeps the baseline over it, however tall the words make it.
 *  [beside]: what goes next to the words on a phone on its side, which has no room for it under them. */
@Composable private fun Panel(g:Game,kicker:String,mod:Modifier,lift:Boolean,head:(@Composable ()->Unit)?=null,
    words:@Composable ()->Unit,buttons:@Composable (low:Boolean)->Unit) {
    if(lift)DisposableEffect(g) { onDispose {g.drawing.panel=0f} }
    val dp=LocalDensity.current.density
    val low=with(LocalDensity.current) {LocalWindowInfo.current.containerSize.height.toDp()}<460.dp
    val text:@Composable (Modifier)->Unit={m->
        Column(m,Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(),Arrangement.spacedBy(8.dp),Alignment.CenterVertically) {
                Text(kicker,Modifier.weight(1f),fontFamily=Body,fontWeight=FontWeight.ExtraBold,fontSize=14.sp,lineHeight=17.sp,color=Muted)
                if(!low)head?.invoke()
            }
            words()
        }
    }
    Box(mod.widthIn(max=if(low)760.dp else 520.dp).fillMaxWidth().onGloballyPositioned {
        val covered=it.findRootCoordinates().size.height-it.positionInRoot().y
        if(!lift)g.session.cover((covered/dp).toInt().toDouble())
        else if(covered!=g.drawing.panel) {g.drawing.panel=covered;g.session.changed()}
    }.plateShadow(8,5).boxed(Paper).padding(14.dp,if(low)8.dp else 12.dp)) {
        if(low)Row(horizontalArrangement=Arrangement.spacedBy(12.dp),verticalAlignment=Alignment.CenterVertically) {
            text(Modifier.weight(1f))
            head?.invoke()
            buttons(true)
        } else Column(Modifier.fillMaxWidth(),Arrangement.spacedBy(8.dp)) {
            text(Modifier)
            buttons(false)
        }
    }
}
private fun Modifier.first(it:FocusRequester?)=if(it==null)this else focusRequester(it)

/** A mode's kubb to place on a line. It slides along the free stretches only, so there is never a
 *  wrong spot to explain. */
@Composable internal fun PlacePanel(g:Game,mod:Modifier=Modifier,first:FocusRequester?=null) {
    g.revision
    val hand=g.session.hand ?: return
    val tx=LocalPhrases.current
    val team=g.placerName(hand.side,tx).uppercase()
    Panel(g,if(hand.left>1)tx("{0}  {1} KUBBS TO PLACE",team,hand.left) else tx("{0}  ONE KUBB TO PLACE",team),mod,true,
        words={Strong(tx("Drag or tap along your baseline. It can’t touch another kubb."))}) {low->PlaceIt(g,low,first)}
}
@Composable private fun PlaceIt(g:Game,low:Boolean,first:FocusRequester?,enabled:Boolean=true) {
    Box(if(low)Modifier else Modifier.fillMaxWidth(),Alignment.CenterEnd) {
        Act(LocalPhrases.current("PLACE IT"),"place",Modifier.widthIn(min=88.dp).first(first),Gold,enabled) {g.session.putDown()}
    }
}
/** A penalty kubb, anywhere in this side's half that is clear of the king and the stakes. */
@Composable internal fun PunishPanel(g:Game,mod:Modifier=Modifier,first:FocusRequester?=null) {
    g.revision
    val s=g.session
    val n=s.need
    val tx=LocalPhrases.current
    val why=s.blocked
    Panel(g,tx("{0}  PUNISHMENT KUBB {1} OF {2}",n.str("team").uppercase(),n.optInt("n"),n.optInt("of")),mod,true,words={
        Strong(tx("Drag or tap a spot in your half, clear of the circles."))
        if(why.isNotEmpty())Strong(tx(why),Modifier.semantics {liveRegion=LiveRegionMode.Polite},color=Red)
    }) {low->PlaceIt(g,low,first,why.isEmpty())}
}
/** Raising: the kubb on the pitch is the control. AUTO stands this one on the engine's choice, AUTO ALL
 *  the rest of this turn's, REST OF GAME every one from now. [touch]: a finger, not a mouse. [keys]: a
 *  controller or the keyboard has no pitch to point at, so the ends are buttons. */
@NonSkippableComposable
@Composable internal fun RaisePanel(g:Game,mod:Modifier=Modifier,touch:Boolean,keys:Boolean,first:FocusRequester?=null) {
    g.revision
    val r=g.session.raise
    val n=r.need
    val tx=LocalPhrases.current
    val several=n.items("lying").size>1
    val ends=n.items("ends")
    fun end(i:Int):String {
        val e=ends[i]
        return if(e.optBoolean("ok",true))tx("END {0}",i+1) else tx("END {0}: {1}",i+1,tx(e.str("why").ifEmpty {"NO ROOM"}))
    }
    val auto=r.game || r.turn
    Panel(g,tx("{0}  RAISE {1} OF {2}",n.str("team").uppercase(),n.optInt("n"),n.optInt("of")),mod,false,
        head=if(auto || !n.has("camera") || n.optBoolean("kid"))null else {{
            Act(tx("THROWER’S VIEW"),"raise-view",Modifier.small(),if(r.across)Ink else Paper) {r.turnView()}
        }},words={
            if(auto)Strong(if(r.game)tx("Raising automatically for the rest of the game.") else tx("Raising the rest automatically."))
            else if(!keys)Strong(tx(when {
                several && touch -> "Pick any kubb. Touch it or drag it to the end to stand it on."
                several -> "Click any kubb to stand it up, nearer the end it should stand on."
                touch -> "Touch the kubb or drag it to the end to stand it on."
                else -> "Click the kubb to stand it up, nearer the end it should stand on."
            }),Modifier.semantics {
                // a screen reader has no kubb to touch: the ends and the other kubbs are this line's actions
                customActions=ends.indices.filter {ends[it].optBoolean("ok",true)}.map {i->CustomAccessibilityAction(end(i)) {r.stand(i)}}+
                    if(several)listOf(CustomAccessibilityAction(tx("NEXT KUBB")) {r.next();true}) else emptyList()
            })
        }) {
        FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            if(auto) {
                // no focus of its own: the press that skips a throw would end the raising
                Act(tx("BY HAND"),"raise-hand",Modifier.small()) {r.always(false)}
                if(!r.game)Act(tx("REST OF GAME"),"raise-game",Modifier.small()) {r.always(true)}
            } else {
                Act(tx("AUTO"),"auto",Modifier.small().first(first)) {r.auto()}
                if(n.optInt("n")<n.optInt("of"))Act(tx("AUTO ALL"),"auto-all",Modifier.small()) {r.rest()}
                Act(tx("REST OF GAME"),"raise-game",Modifier.small()) {r.always(true)}
                if(keys) {
                    for(i in ends.indices)Act(end(i),"end-${i+1}",Modifier.small(),Gold,ends[i].optBoolean("ok",true)) {r.stand(i)}
                    if(several)Act(tx("NEXT KUBB"),"raise-next",Modifier.small()) {r.next()}
                }
            }
        }
    }
}
