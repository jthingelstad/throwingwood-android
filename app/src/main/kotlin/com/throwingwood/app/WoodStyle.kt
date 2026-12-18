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
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import android.widget.ImageView
import com.github.penfeizhou.animation.apng.APNGDrawable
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
internal val LocalStill=staticCompositionLocalOf { false }
internal val LocalGame=staticCompositionLocalOf<Game> { error("Outside the game") }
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
@Composable internal fun Modifier.press(enabled:Boolean=true,id:String?=null,onClick:()->Unit):Modifier {
    val source=remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val down=pressed && !LocalStill.current
    val y by animateFloatAsState(if(down)2f else 0f,tween(75),label="Press")
    return graphicsLayer {translationX=y*density;translationY=y*density}
        .clickable(interactionSource=source,indication=null,enabled=enabled,role=Role.Button) {
            if(id!=null) Crumbs.add("tap",id)
            onClick()
        }
}
@Composable fun Heading(t:String,size:Int=32,modifier:Modifier=Modifier,color:Color=Ink) {
    Text(t,modifier,fontFamily=Head,fontSize=size.sp,lineHeight=(size+3).sp,color=color)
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
@Composable fun Quiet(t:String,id:String?=null,modifier:Modifier=Modifier,enabled:Boolean=true,action:()->Unit) {
    Box(modifier.sizeIn(minWidth=48.dp,minHeight=48.dp).press(enabled,id,action),Alignment.Center) {
        Text(t.uppercase(),fontFamily=Head,fontSize=19.sp,color=Ink.copy(if(enabled)1f else .55f),textDecoration=TextDecoration.Underline)
    }
}
@Composable fun MenuRow(t:String,id:String?=null,action:()->Unit) {
    Box(Modifier.fillMaxWidth().heightIn(min=50.dp).press(id=id,onClick=action).outline(Paper).padding(15.dp,9.dp),
        Alignment.CenterStart) {Strong(t,size=17)}
}
@Composable fun Segments(values:List<String>,selected:String,modifier:Modifier=Modifier,change:(String)->Unit) {
    val skin=LocalSkin.current
    Row(modifier.height(IntrinsicSize.Min).heightIn(min=48.dp).outline(skin.field,6),verticalAlignment=Alignment.CenterVertically) {
        values.forEachIndexed {i,v->
            if(i>0)Spacer(Modifier.fillMaxHeight().width(2.dp).background(Ink))
            val isOn=selected==v
            Box(Modifier.weight(if(v=="standard")1.62f else 1f).fillMaxHeight().background(if(isOn)Ink else skin.field)
                .semantics { this.selected=isOn }.clickable {change(v)}.padding(3.dp),Alignment.Center) {
                Text(v.replaceFirstChar {it.uppercase()},fontFamily=Body,fontWeight=FontWeight.Bold,fontSize=15.sp,lineHeight=18.sp,
                    textAlign=TextAlign.Center,color=if(isOn)Paper else Ink)
            }
        }
    }
}
@Composable fun Label(t:String,modifier:Modifier=Modifier) {
    Text(t.uppercase(),modifier,fontFamily=Body,fontSize=14.sp,fontWeight=FontWeight.Bold,letterSpacing=.75.sp,color=Ink)
}
@Composable fun SwitchRow(t:String,active:Boolean,change:(Boolean)->Unit) {
    Line {
        Label(t,Modifier.weight(1f))
        Segments(listOf("on","off"),if(active)"on" else "off",Modifier.width(112.dp)){change(it=="on")}
    }
}
@Composable fun ThrowRow(level:String,change:(String)->Unit) {
    val values=listOf("easy","standard","hard")
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if(maxWidth<280.dp || LocalDensity.current.fontScale>1.14f) {
            Column(verticalArrangement=gap) {
                Label("Throw")
                Segments(values,level,Modifier.fillMaxWidth(),change)
            }
        } else Line {
            Label("Throw",Modifier.weight(1f))
            Segments(values,level,Modifier.width(211.dp),change)
        }
    }
}
@Composable fun Version(g:Game) {
    Column {
        Copy("Throwing Wood "+BuildConfig.VERSION_NAME,color=Muted,size=14)
        Copy("build "+BuildConfig.VERSION_CODE,color=Muted,size=14)
        Copy("Engine "+g.engine.version,color=Muted,size=14)
    }
}
@Composable fun SceneArt(id:String,modifier:Modifier) {
    val game=LocalGame.current
    Canvas(modifier.clip(RoundedCornerShape(5.dp))) {
        drawIntoCanvas {game.drawing.preview(it.nativeCanvas,size.width,size.height,id,tile=true)}
    }
}
@Composable fun Park(modifier:Modifier,elapsed:()->Double={2.94}) {
    val game=LocalGame.current
    Canvas(modifier) {
        drawIntoCanvas {game.drawing.preview(it.nativeCanvas,size.width,size.height,seconds=elapsed())}
    }
}

@Composable internal fun Opening(dismiss:()->Unit) {
    var time by remember {mutableDoubleStateOf(0.0)}
    LaunchedEffect(Unit) {
        val start=withFrameNanos {it}
        while(time<2.95) time=(withFrameNanos {it}-start)*1e-9
        dismiss()
    }
    BoxWithConstraints(Modifier.fillMaxSize().graphicsLayer {alpha=((2.95-time)/.30).coerceIn(0.0,1.0).toFloat()}
        .clickable(onClickLabel="Skip opening",onClick=dismiss).background(Sky),contentAlignment=Alignment.Center) {
        Park(Modifier.matchParentSize()){time}
        val wide=maxWidth>maxHeight*.9f
        val width=minOf(maxWidth*.94f,maxHeight*if(wide).86f else .83f)
        val offset=maxHeight*if(wide)-.002f else -.008f
        AndroidView({ctx->ImageView(ctx).apply {
            val art=APNGDrawable.fromAsset(ctx,"Opening.png")
            setImageDrawable(art);art.start()
        }},Modifier.size(width,width*.5f).offset(y=offset-width*.215f).graphicsLayer {
            val s=when {
                time<.224 -> 1.024-.134*(1-time/.224).pow(2)
                time<.4 -> 1+.024*((.4-time)/.176).pow(2)
                else->1.0
            }
            scaleX=s.toFloat();scaleY=s.toFloat()
        },onRelease={ (it.drawable as? APNGDrawable)?.stop();it.setImageDrawable(null) })
        Strong("Setting out the pitch...",Modifier.offset(y=maxHeight*.04f),size=(maxHeight.value*.02).toInt().coerceIn(14,24))
    }
}
