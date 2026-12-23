package com.throwingwood.app

import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.throwingwood.pitch.Gifts
import com.throwingwood.engine.*
import androidx.compose.material3.Text

private val Wood=Color(0xffecd09a)
private val BatonColor=Color(0xfffbf6ea)

/** The gift card (web 3.2 src/ui/look/gift.jsx; the gift screen canvas Jamie approved): the
 *  gifts of chips and emotes the api gave since the player last looked, once over the home.
 *  A paper card over the screen dimmed with ink; a wood band; the chips, the emote or a row
 *  each; LATER and the go button. Either button, back, or a tap on the dim marks them seen. */
@Composable fun GiftCard(g:Game,view:Gifts.View) {
    val tx=LocalPhrases.current
    val skin=LocalSkin.current
    Dialog({ g.giftChosen(view,null) },DialogProperties(usePlatformDefaultWidth=false,decorFitsSystemWindows=false)) {
        // the card draws its own dim: ink at 45%, not the window's grey
        (LocalView.current.parent as? DialogWindowProvider)?.window?.setDimAmount(0f)
        CompositionLocalProvider(LocalSkin provides skin) {
        Box(Modifier.fillMaxSize().background(skin.ink.copy(alpha=.45f))
            .clickable(remember { MutableInteractionSource() },null) { g.giftChosen(view,null) }
            .safeDrawingPadding().padding(16.dp),Alignment.Center) {
            Column(Modifier.widthIn(max=420.dp).fillMaxWidth()
                .clickable(remember { MutableInteractionSource() },null) {}
                .drawBehind { val d=5.dp.toPx(); drawRoundRect(skin.ink,Offset(d,d),size,CornerRadius(8.dp.toPx())) }
                .background(skin.paper,RoundedCornerShape(8.dp)).border(3.dp,skin.ink,RoundedCornerShape(8.dp))
                .semantics { paneTitle=tx(view.band) }
                .verticalScroll(rememberScrollState())) {
                Text(tx(view.band).uppercase(),Modifier.fillMaxWidth().background(Wood,RoundedCornerShape(topStart=8.dp,topEnd=8.dp))
                    .drawBehind { drawRect(skin.ink,Offset(0f,size.height-3.dp.toPx()),androidx.compose.ui.geometry.Size(size.width,3.dp.toPx())) }
                    .padding(20.dp,10.dp,20.dp,13.dp).semantics { heading() },
                    fontFamily=Body,fontWeight=FontWeight.Bold,fontSize=14.sp,letterSpacing=.84.sp,color=Color(0xff16130f))
                Column(Modifier.fillMaxWidth().padding(20.dp,if(view.kind==Gifts.Kind.SEVERAL)20.dp else 24.dp,20.dp,20.dp),
                    Arrangement.spacedBy(12.dp),if(view.kind==Gifts.Kind.SEVERAL)Alignment.Start else Alignment.CenterHorizontally) {
                    when(view.kind) {
                        Gifts.Kind.CHIPS -> ChipsGift(view.items.first())
                        Gifts.Kind.EMOTE -> EmoteGift(g,view.items.first())
                        Gifts.Kind.SEVERAL -> SeveralGifts(g,view)
                    }
                    if(view.chips) g.giftBalance?.let { Balance(it) }
                    Row(Modifier.fillMaxWidth().padding(top=8.dp),Arrangement.spacedBy(12.dp),Alignment.CenterVertically) {
                        Quiet(tx(Gifts.LATER),"gift-later",Modifier.widthIn(min=88.dp)) { g.giftChosen(view,null) }
                        Act(tx(Gifts.GO.getValue(view.go)),"gift-go",Modifier.weight(1f),Gold) { g.giftChosen(view,view.go) }
                    }
                }
            }
        }
        }
    }
}
@Composable private fun Big(t:String,size:Int,mod:Modifier=Modifier,align:TextAlign=TextAlign.Center) =
    Text(t,mod,fontFamily=Head,fontSize=size.sp,lineHeight=(size+2).sp,textAlign=align,color=Ink)
@Composable private fun Message(t:String,mod:Modifier=Modifier) {
    if(t.isNotBlank()) Text(t,mod.widthIn(max=300.dp),fontFamily=Body,fontSize=17.sp,lineHeight=24.sp,textAlign=TextAlign.Center,color=Ink)
}
@Composable private fun ChipsGift(gift:Gifts.Gift) {
    val tx=LocalPhrases.current
    Box(Modifier.size(120.dp).background(BatonColor,CircleShape).border(3.dp,Ink,CircleShape),Alignment.Center) {
        Art("chip.png",Modifier.size(72.dp))
    }
    if(gift.title.isNotBlank()) Big(gift.title,34,Modifier.semantics { heading() })
    Big(tx.chips(gift.chips),48)
    Message(gift.message)
}
@Composable private fun EmoteGift(g:Game,gift:Gifts.Gift) {
    val tx=LocalPhrases.current
    val e=g.known.find { it.str("id")==gift.emote } ?: return
    Box(Modifier.fillMaxWidth().background(BatonColor,RoundedCornerShape(8.dp)).border(3.dp,Ink,RoundedCornerShape(8.dp)).padding(8.dp),
        Alignment.Center) {
        Box(Modifier.widthIn(max=246.dp).fillMaxWidth().aspectRatio(164/124f).clearAndSetSemantics {}) { Still(g,e.str("still"),null) }
    }
    Big(tx(Gifts.NEW_EMOTE),34,Modifier.semantics { heading() })
    val tier=if(e.optBoolean("flag")) tx("Flag") else Gifts.TIERS[e.str("tier")]
    FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp,Alignment.CenterHorizontally),verticalArrangement=Arrangement.Center) {
        Big(tx(e.str("name")),24,Modifier.align(Alignment.CenterVertically))
        if(tier!=null) Text(tx(tier).uppercase(),Modifier.align(Alignment.CenterVertically)
            .background(BatonColor,RoundedCornerShape(6.dp)).border(2.dp,Ink,RoundedCornerShape(6.dp)).padding(8.dp,2.dp),
            fontFamily=Body,fontWeight=FontWeight.Bold,fontSize=14.sp,letterSpacing=.84.sp,color=Ink)
    }
    if(gift.chips>0) Big(tx.chips(gift.chips),24)
    Message(gift.message)
}
@Composable private fun SeveralGifts(g:Game,view:Gifts.View) {
    val tx=LocalPhrases.current
    Big(tx(Gifts.SEVERAL),34,Modifier.semantics { heading() },TextAlign.Start)
    Column(Modifier.fillMaxWidth().background(Color.White,RoundedCornerShape(6.dp)).border(2.dp,Ink,RoundedCornerShape(6.dp))) {
        view.items.forEachIndexed { i,gift->
            if(i>0) Spacer(Modifier.fillMaxWidth().height(2.dp).background(Ink.copy(alpha=.2f)))
            val e=gift.emote?.let { id-> g.known.find { it.str("id")==id } }
            Row(Modifier.fillMaxWidth().semantics(mergeDescendants=true) {}.padding(12.dp,10.dp),Arrangement.spacedBy(12.dp),Alignment.CenterVertically) {
                val shape=if(e!=null) RoundedCornerShape(6.dp) else CircleShape
                Box(Modifier.size(56.dp).background(BatonColor,shape).border(2.dp,Ink,shape).clearAndSetSemantics {},Alignment.Center) {
                    if(e!=null) Box(Modifier.size(54.dp,41.dp)) { Still(g,e.str("still"),null) } else Art("chip.png",Modifier.size(36.dp))
                }
                Column(Modifier.weight(1f),Arrangement.spacedBy(2.dp)) {
                    Big(e?.let {tx(it.str("name"))} ?: tx.chips(gift.chips),24,align=TextAlign.Start)
                    val note=listOf(gift.title,gift.message).filter { it.isNotBlank() }.joinToString(". ")
                    if(note.isNotEmpty()) Text(note,fontFamily=Body,fontSize=14.sp,lineHeight=20.sp,color=Muted,maxLines=3,
                        overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                }
            }
        }
    }
}
@Composable private fun Balance(n:Int) {
    val tx=LocalPhrases.current
    Row(Modifier.fillMaxWidth().padding(top=4.dp).background(BatonColor,RoundedCornerShape(6.dp)).border(2.dp,Ink,RoundedCornerShape(6.dp))
        .semantics(mergeDescendants=true) {}.padding(14.dp,10.dp),Arrangement.SpaceBetween,Alignment.CenterVertically) {
        Text(tx(Gifts.YOUR_CHIPS).uppercase(),fontFamily=Body,fontWeight=FontWeight.Bold,fontSize=14.sp,letterSpacing=.84.sp,color=Muted)
        Big(tx.count(n),24)
    }
}
