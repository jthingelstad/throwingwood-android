package com.throwingwood.app

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.focus.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import kotlin.math.pow
import com.throwingwood.pitch.Crumbs

internal data class Skin(
    val ink:Color=Color(0xff16130f),val paper:Color=Color(0xfff7f0de),val gold:Color=Color(0xfff2b705),
    val muted:Color=Color(0xff5b4a2c),val header:Color=Color(0xffecd09a),val violet:Color=Color(0xff8e44ad),
    val field:Color=Color.White,val drop:Color=ink,val dark:Boolean=false,val mono:Boolean=false
) {
    val plate=if(mono)ink else (if(dark)paper else ink).copy(alpha=.84f)
    val plateText=if(dark)ink else paper
    val onGold=if(dark || mono)paper else ink
    companion object {
        val day=Skin()
        private val night=Skin(Color(0xffdbe9ff),Color(0xff0d1424),Color(0xff9cc8ff),Color(0xffa9bcdc),
            Color(0xff1c2a45),Color(0xff5e2a78),Color(0xff0d1424),Color.Black.copy(.55f),dark=true)
        private val neon=Skin(Color(0xffc8fdff),Color(0xff02050a),Color(0xff5ff0ff),Color(0xff86c4cf),
            Color(0xff06141c),Color(0xff5e2a78),Color(0xff02050a),Color(0x592be4ff),dark=true)
        private val bw=Skin(Color.Black,Color.White,Color.Black,Color.Black,Color.White,Color.Black,mono=true)
        fun of(id:String)=when(id){"night"->night;"neon"->neon;"bw"->bw;else->day}
    }
}
internal val LocalSkin=staticCompositionLocalOf { Skin.day }
val LocalStill=staticCompositionLocalOf { false }
val LocalGame=staticCompositionLocalOf<Game> { error("Outside the game") }
val Ink:Color @Composable get()=LocalSkin.current.ink
val Paper:Color @Composable get()=LocalSkin.current.paper
val Gold:Color @Composable get()=LocalSkin.current.gold
val Lilac:Color @Composable get()=LocalSkin.current.violet
val Muted:Color @Composable get()=LocalSkin.current.muted

@Composable internal fun Modifier.plateShadow(radius:Int=8,offset:Int=4):Modifier {
    val drop=LocalSkin.current.drop
    return drawBehind {
        val d=offset.dp.toPx()
        drawRoundRect(drop,Offset(d,d),size,CornerRadius(radius.dp.toPx()))
    }
}
@Composable fun Modifier.outline(bg:Color,r:Int=8,weight:Int=3):Modifier {
    val shape=RoundedCornerShape(r.dp)
    return clip(shape).background(bg).border(weight.dp,Ink,shape)
}
/** A button. `id` names it in code for an error report's breadcrumb (the web's data-test), never its words. */
/** The buttons that start or go on with a game: PLAY on Home, on a mode's Home, on its setup card, and PLAY AGAIN. */
private val ways=setOf("play","mode-play","play-again")+HomeMode.entries.map {"${it.id}-play"}
/** With the keys or a controller, a page's main way on has the focus when the page opens. */
@Composable internal fun Modifier.leads(first:Boolean):Modifier {
    if(!first)return this
    val c=LocalControls.current ?: return this
    val here=remember {FocusRequester()}
    DisposableEffect(c) {
        val lead={runCatching {here.requestFocus()}.getOrDefault(false)}
        c.lead=lead
        onDispose {if(c.lead===lead)c.lead=null}
    }
    return focusRequester(here)
}
@Composable internal fun Modifier.press(enabled:Boolean=true,id:String?=null,onClick:()->Unit):Modifier {
    val held=rememberHeld()
    if(LocalInert.current)return this
    val source=remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val down=pressed && !LocalStill.current
    val y by animateFloatAsState(if(down)2f else 0f,tween(75),label="Press")
    return graphicsLayer {translationX=y*density;translationY=y*density}
        .leads(id in ways).ring(held,onClick).focusRequester(held.focus).clickable(interactionSource=source,indication=null,enabled=enabled,role=Role.Button) {
            if(id!=null) Crumbs.add("tap",id)
            onClick()
        }
}
@Composable fun Heading(t:String,size:Int=32,modifier:Modifier=Modifier,color:Color=Ink,align:TextAlign?=null) {
    Text(t,modifier,textAlign=align,fontFamily=Head,fontSize=size.sp,lineHeight=(size+3).sp,color=color)
}
@Composable fun Strong(t:String,modifier:Modifier=Modifier,size:Int=16,color:Color=Ink) {
    Text(t,modifier,fontFamily=Body,fontWeight=FontWeight.Bold,fontSize=size.sp,lineHeight=(size+4).sp,color=color)
}
@Composable fun PopTitle(t:String,size:Int,modifier:Modifier=Modifier,align:TextAlign=TextAlign.Start) {
    val edge=with(LocalDensity.current){5.5.dp.toPx()}
    Box(modifier) {
        val style=TextStyle(fontFamily=Head,fontSize=size.sp,lineHeight=(size+5).sp,textAlign=align)
        val m=Modifier.matchParentSize().clearAndSetSemantics {}
        Text(t,m.offset(2.dp,3.dp),color=Ink,style=style.copy(drawStyle=Stroke(edge,join=StrokeJoin.Round)))
        Text(t,m,color=Ink,style=style.copy(drawStyle=Stroke(edge,join=StrokeJoin.Round)))
        Text(t,Modifier.fillMaxWidth(),color=Paper,style=style)
    }
}
@Composable fun Quiet(t:String,id:String?=null,modifier:Modifier=Modifier,enabled:Boolean=true,back:Boolean=false,action:()->Unit) {
    Row(modifier.sizeIn(minWidth=48.dp,minHeight=48.dp).press(enabled,id,action),Arrangement.spacedBy(8.dp,Alignment.CenterHorizontally),Alignment.CenterVertically) {
        if(back)BackMark()
        Text(t.uppercase(),fontFamily=Head,fontSize=19.sp,color=Ink.copy(if(enabled)1f else .55f),textDecoration=TextDecoration.Underline)
    }
}
@Composable fun MenuRow(t:String,id:String?=null,action:()->Unit) {
    Box(Modifier.fillMaxWidth().heightIn(min=50.dp).press(id=id,onClick=action).outline(Paper).padding(15.dp,9.dp),
        Alignment.CenterStart) {Strong(t,size=17)}
}
/** Those in [off] are shown and cannot be picked; [words] is what a value reads as. Equal shares, or with [fitted] each word's own width: a translated one is not broken or cut. */
@Composable fun Segments(values:List<String>,selected:String,modifier:Modifier=Modifier,fitted:Boolean=false,off:Set<String> =emptySet(),head:Boolean=false,
                        words:(String)->String={it.replaceFirstChar {c->c.uppercase()}},change:(String)->Unit) {
    val skin=LocalSkin.current
    val style=TextStyle(fontFamily=if(head)Head else Body,fontWeight=if(head)null else FontWeight.Bold,fontSize=(if(head)17 else 15).sp,lineHeight=(if(head)20 else 18).sp,textAlign=TextAlign.Center)
    val measurer=rememberTextMeasurer()
    val density=LocalDensity.current
    Row(modifier.height(IntrinsicSize.Min).heightIn(min=48.dp).outline(skin.field,6),verticalAlignment=Alignment.CenterVertically) {
        values.forEachIndexed {i,v->
            if(i>0)Spacer(Modifier.fillMaxHeight().width(2.dp).background(Ink))
            val isOn=selected==v
            val label=LocalPhrases.current(words(v))
            val wide=v=="standard" || values.size==3 && label.length>10
            val share=if(fitted)with(density) {measurer.measure(label,style).size.width.toDp().value}+18f else if(wide)1.62f else 1f
            Box(Modifier.weight(share).fillMaxHeight().background(if(isOn)Ink else skin.field)
                .semantics { this.selected=isOn;if(v in off)disabled() }.then(if(v in off)Modifier.alpha(.4f) else Modifier.woodClick {change(v)}).padding(if(fitted)8.dp else 3.dp,3.dp),Alignment.Center) {
                Text(label,style=style,color=if(isOn)Paper else Ink)
            }
        }
    }
}
@Composable fun Label(t:String,modifier:Modifier=Modifier) {
    Text(t.uppercase(),modifier,fontFamily=Body,fontSize=14.sp,fontWeight=FontWeight.Bold,letterSpacing=.75.sp,color=Ink)
}
@Composable fun SwitchRow(t:String,active:Boolean,change:(Boolean)->Unit) {
    // Switch labels such as Desactivado need more room than Off. Allow
    // the control to move below the label on narrow screens or large text.
    FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,
        verticalArrangement=Arrangement.spacedBy(4.dp),itemVerticalAlignment=Alignment.CenterVertically) {
        Label(t,Modifier.padding(end=8.dp))
        Segments(listOf("on","off"),if(active)"on" else "off",
            Modifier.widthIn(min=112.dp).width(IntrinsicSize.Max),fitted=true){change(it=="on")}
    }
}
/** The Throw row. [locked] while a match this device plays runs: shown, not changed. */
@Composable fun ThrowRow(level:String,locked:Boolean=false,change:(String)->Unit) {
    val tx=LocalPhrases.current
    val values=listOf("easy","standard","hard")
    val g=LocalGame.current
    val pick:(String)->Unit=if(locked) { _->} else { next->
        if(level!=next && g.localGames!=null && g.canTrackHand())g.counts.add(com.throwingwood.pitch.Counts.Event.LEVEL_CHANGED)
        change(next)
    }
    Column(Modifier.fillMaxWidth().alpha(if(locked) .55f else 1f),verticalArrangement=gap) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if(maxWidth<280.dp || LocalDensity.current.fontScale>1.14f) {
            Column(verticalArrangement=gap) {
                Label(tx("Throw"))
                Segments(values,level,Modifier.fillMaxWidth(),fitted=true,change=pick)
            }
        } else Line {
            Label(tx("Throw"),Modifier.weight(1f))
            Segments(values,level,Modifier.widthIn(min=211.dp).width(IntrinsicSize.Max),fitted=true,change=pick)
        }
    }
    if(locked) Copy(tx(com.throwingwood.pitch.PitchSocial.THROW_LOCKED),color=Muted,size=14)
    }
}

@Composable fun SceneArt(id:String,modifier:Modifier) {
    val game=LocalGame.current
    Canvas(modifier.clip(RoundedCornerShape(5.dp))) {
        drawIntoCanvas {game.drawing.preview(drawingCanvas(it,size),size.width,size.height,id,tile=true)}
    }
}
@Composable fun PitchPreview(modifier:Modifier,scene:String="day",elapsed:()->Double={2.94}) {
    val game=LocalGame.current
    Canvas(modifier) {
        drawIntoCanvas {game.drawing.preview(drawingCanvas(it,size),size.width,size.height,scene,seconds=elapsed())}
    }
}

/** Material's own pieces (fields, switches, dialogs) in the scene's paper and ink. */
@Composable internal fun WoodTheme(skin:Skin,content:@Composable ()->Unit)=MaterialTheme(
    colorScheme=lightColorScheme(primary=skin.ink,onPrimary=skin.paper,surface=skin.paper,onSurface=skin.ink,
        surfaceContainerHigh=skin.paper),typography=letters,content=content)
/** Material spaces its letters out; the web's type is set as it is. */
private val letters=Typography().run { copy(bodyLarge=bodyLarge.copy(letterSpacing=0.sp)) }
