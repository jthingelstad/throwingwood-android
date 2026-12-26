package com.throwingwood.app

import com.throwingwood.pitch.Counts.Event

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.*
import com.throwingwood.engine.*
import com.throwingwood.renderer.*
import org.json.JSONArray
import org.json.JSONObject

import androidx.compose.ui.semantics.*
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.text.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.TextAlign
import kotlinx.coroutines.delay

val Sky=Color(0xff9ecdec)
val Mint=Color(0xffa9d587)
val Red=Color(0xffa63126)
val Corners=RoundedCornerShape(10.dp)
val gap=Arrangement.spacedBy(10.dp)
@Composable fun Modifier.boxed(color:Color)=outline(color)

@Composable fun Title(t:String,size:Int=26,color:Color=Ink,mod:Modifier=Modifier) {
    Text(t.uppercase(),mod,fontFamily=Head,fontSize=size.sp,lineHeight=(size+1).sp,color=color)
}
@Composable fun Copy(t:String,mod:Modifier=Modifier,color:Color=Ink,size:Int=15) {
    Text(t,mod,fontFamily=Body,fontSize=size.sp,lineHeight=(size+5).sp,color=color)
}
@Composable fun Act(t:String,id:String?=null,mod:Modifier=Modifier.fillMaxWidth(),color:Color=Paper,enabled:Boolean=true,caps:Boolean=true,back:Boolean=false,flat:Boolean=false,onTap:()->Unit) {
    Box(mod.heightIn(min=48.dp).press(enabled,id,onTap).then(if(flat)Modifier else Modifier.plateShadow(6,3))
        .outline(if(enabled)color else LocalSkin.current.header,6).padding(11.dp,8.dp),Alignment.Center) {
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically) {
        if(back)BackMark()
        Text(if(caps)t.uppercase() else t,fontFamily=Head,fontSize=21.sp,lineHeight=22.sp,textAlign=TextAlign.Center,
            color=if(!enabled) Ink.copy(alpha=.55f) else if(color==Gold) LocalSkin.current.onGold else if(color==Ink || color==Red) Paper else Ink)
        }
    }
}
/** Back's key on the button that does the same. */
@Composable internal fun BackMark() {LocalControls.current?.mark("Esc") {it.east}?.let {KeyCap(it)}}
@Composable fun CardBox(mod:Modifier=Modifier.fillMaxWidth(),content:@Composable ColumnScope.()->Unit) {
    Column(mod.plateShadow(8,5).boxed(Paper).padding(16.dp),gap,content=content)
}
@Composable fun Line(content:@Composable RowScope.()->Unit) {
    Row(Modifier.fillMaxWidth(),gap,Alignment.CenterVertically,content)
}
/** A labelled [InkField]. */
@Composable fun Field(label:String,value:String,lines:Int=1,modifier:Modifier=Modifier,
                      type:KeyboardType=KeyboardType.Text,done:(()->Unit)?=null,onChange:(String)->Unit) {
    Column(verticalArrangement=Arrangement.spacedBy(6.dp)) {
        Label(label)
        InkField(value,label,modifier,lines=lines,type=type,done=done,onChange=onChange)
    }
}
/** The web's text field: a white box with an ink edge, ringed while it is typed in. [label] is what a reader calls it, [type]
 *  the keyboard a phone shows for it, [words] starts each word with a capital, and [done] is its last key, and Enter. */
@Composable fun InkField(value:String,label:String,modifier:Modifier=Modifier,placeholder:String="",lines:Int=1,
                         type:KeyboardType=KeyboardType.Text,words:Boolean=false,find:Boolean=false,done:(()->Unit)?=null,onChange:(String)->Unit) {
    var focused by remember {mutableStateOf(false)}
    val ink=Ink
    val style=TextStyle(fontFamily=Body,fontSize=17.sp,lineHeight=23.sp,color=ink)
    BasicTextField(value,onChange,Modifier.typedField(done).then(modifier).onFocusChanged {focused=it.isFocused}.fillMaxWidth().semantics {contentDescription=label}
        .drawBehind {
            if(focused) {
                val out=3.5.dp.toPx()
                drawRoundRect(ink,Offset(-out,-out),Size(size.width+2*out,size.height+2*out),CornerRadius(9.dp.toPx()),Stroke(3.dp.toPx()))
            }
        },singleLine=lines==1,minLines=lines,textStyle=style,cursorBrush=SolidColor(ink),
        keyboardOptions=KeyboardOptions(if(words)KeyboardCapitalization.Words else KeyboardCapitalization.Unspecified,
            keyboardType=type,imeAction=if(done==null)ImeAction.Default else ImeAction.Go),
        keyboardActions=KeyboardActions(onGo=done?.let {go->{go()}}),
        decorationBox={field->
            Box(Modifier.fillMaxWidth().heightIn(min=48.dp).outline(LocalSkin.current.field,6).padding(13.dp,10.dp),
                if(lines==1)Alignment.CenterStart else Alignment.TopStart) {
                // the magnifier of a search
                if(find)Drawing(listOf("M10.5 4a6.5 6.5 0 1 0 0 13a6.5 6.5 0 1 0 0-13","M15.5 15.5L21 21"),22.dp)
                Box(Modifier.padding(start=if(find)34.dp else 0.dp)) {
                    if(value.isEmpty() && placeholder.isNotEmpty())Text(placeholder,Modifier.clearAndSetSemantics {},style=style,color=Muted,maxLines=1)
                    field()
                }
            }
        })
}
/** Tells the controls while a field is typed in, and what Enter does there. */
@Composable internal fun Modifier.typedField(done:(()->Unit)?):Modifier {
    val controls=LocalControls.current
    val me=remember { Any() }
    val go by rememberUpdatedState(done)
    val enter=remember { { go?.invoke();Unit } }
    fun left() {
        if(controls?.typing===me)controls.typing=null
        if(controls?.submit===enter)controls.submit=null
    }
    DisposableEffect(controls) { onDispose { left() } }
    return onFocusChanged {
        if(!it.isFocused)left()
        else { controls?.typing=me;controls?.submit=if(done==null)null else enter }
    }
}
@Composable fun Choice(name:String,active:String,values:List<String>,change:(String)->Unit) {
    if(name.isNotEmpty()) Title(name,20)
    FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
        values.forEach { v-> Act(LocalPhrases.current(v),mod=Modifier,color=if(active==v) Gold else Paper){change(v)} }
    }
}
@Composable fun Toggle(t:String,value:Boolean,onTap:(Boolean)->Unit) {
    Line { Copy(t,Modifier.weight(1f)); Switch(value,onTap) }
}
/** Words in a fixed-size board control: the system's font scale up to [max], so a large
 *  font never pushes a value out of its tile (the iPhone caps its step chips the same way). */
@Composable fun FixedType(max:Float=1f,content:@Composable ()->Unit) {
    val d=androidx.compose.ui.platform.LocalDensity.current
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides
        androidx.compose.ui.unit.Density(d.density,minOf(d.fontScale,max)),content=content)
}
