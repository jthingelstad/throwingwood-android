package com.throwingwood.app

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.focus.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import com.throwingwood.engine.*
import com.throwingwood.renderer.*
import kotlinx.coroutines.*
import org.json.JSONObject

// Baseball Kubb's page over the pitch (the web's src/modes/baseball: hud.js, score.js, moments.js, end.js):
// the line score and its lights, the line under it, the lag's choice, what a throw did said big, the card
// between halves, the box score and the final. Its plates are the park's own, the same in every scene.

internal val BB_INK=Color(0xff16130f)
internal val BB_PAPER=Color(0xfffbf6ea)
private val BB_DIM=Color(0xffd9cba8)
private val BB_GOLD=Color(0xfff2b705)
private val BB_LILAC=Color(0xffb06fce)
private val BB_WOOD=Color(0xffecd09a)
private val BB_SOFT=Color(0xff5b4a2c)
private val plateShape=RoundedCornerShape(8.dp)

/** A side by its own name, the player's too. */
internal fun Game.batter(side:String,tx:Phrases):String {
    val room=pitch ?: return if(side=="A")name.ifBlank {tx("You")} else tx.bot(localGames?.bot ?: session.computer ?: "beginner")
    return room.match.child("players").items(side).singleOrNull()?.str("name")?.takeIf {it.isNotBlank()}
        ?: session.need.child("teams").str(side,tx("Team {0}",side))
}
@Composable internal fun Game.baseballWords():BaseballWords {
    val tx=LocalPhrases.current
    return BaseballWords(tx,messages()) {batter(it,tx)}
}

private class Cell(val text:String,val now:Boolean=false)
/** What each inning's cell shows, and which one is being played. Nobody bats before the lag's winner has chosen. */
private fun cells(v:JSONObject,side:String):List<Cell> {
    val n=BaseballWords.innings(v)
    if(v.str("phase") in listOf("lag","choose"))return List(n) {Cell("")}
    val line=v.child("line").child(side).optJSONArray("innings")
    val live=v.str("phase")=="play" && BaseballWords.batting(v)==side
    return List(n) {i->
        val runs=if(line==null || line.isNull(i))null else line.optInt(i)
        val now=live && i+1==v.optInt("inning")
        // home's last inning, not needed
        val skipped=v.str("phase")=="over" && i+1==n && runs==null && side==BaseballWords.home(v) && v.optInt("inning")==n && v.str("how")!="resigned"
        Cell(runs?.toString() ?: if(now)"0" else if(skipped)"X" else "",now)
    }
}
/** The side that won on kings, tied on runs: its K is what decided the game. */
private fun onKings(v:JSONObject):String?=if(v.str("how")!="kings")null
    else v.items("events").firstOrNull {it.str("kind")=="final"}?.str("winner")?.ifEmpty {null}
        ?: if(v.child("line").child("A").optInt("K")>v.child("line").child("B").optInt("K"))"A" else "B"

@Composable private fun Num(t:String,size:Float,color:Color=BB_PAPER,mod:Modifier=Modifier)=
    Text(t,mod,fontFamily=Head,fontSize=size.sp,lineHeight=size.sp,color=color,maxLines=1,softWrap=false,textAlign=TextAlign.Center)

/** A row a side, away first, a column an inning, then runs, kings and field kubbs left standing. */
@Composable private fun LineTable(g:Game,v:JSONObject,row:Dp,head:Dp,type:Float) {
    val tx=LocalPhrases.current
    val n=BaseballWords.innings(v)
    val many=n>7
    val decided=onKings(v)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val w=maxWidth
        val narrow=w<290.dp
        val name=w*((if(many).26f else .31f)+if(narrow).01f else 0f)
        val total=w*.076f
        val left=w*.084f
        val inning=(w-name-total*2-left)/n
        Column {
            Row(Modifier.height(head).clearAndSetSemantics {},verticalAlignment=Alignment.CenterVertically) {
                Spacer(Modifier.width(name))
                val size=if(narrow)13f else 14f
                for(i in 1..n)Num("$i",size,BB_DIM,Modifier.width(inning))
                Num("R",size,BB_GOLD,Modifier.width(total));Num("K",size,BB_DIM,Modifier.width(total));Num("LS",size,BB_DIM,Modifier.width(left))
            }
            for(side in listOf(v.str("away","A"),BaseballWords.home(v))) {
                val line=v.child("line").child(side)
                val cells=cells(v,side)
                val who=g.batter(side,tx)
                val said=who+": "+cells.mapIndexedNotNull {i,c->c.text.ifEmpty {null}?.let {"${i+1}, $it"}}.joinToString(". ")+
                    ". ${tx("Runs")} ${line.optInt("R")}, ${tx("Kings")} ${line.optInt("K")}, ${tx("Left standing")} ${line.optInt("LS")}"
                Row(Modifier.height(row).clearAndSetSemantics {contentDescription=said},verticalAlignment=Alignment.CenterVertically) {
                    Row(Modifier.width(name).padding(end=5.dp),verticalAlignment=Alignment.CenterVertically) {
                        Box(Modifier.size(if(narrow)4.dp else 5.dp,17.dp).background(if(side=="A")BB_GOLD else BB_LILAC))
                        Text(who,Modifier.padding(start=if(narrow)3.dp else 5.dp),fontFamily=Head,fontSize=(if(narrow)13 else 15).sp,lineHeight=17.sp,
                            color=BB_PAPER,maxLines=1,overflow=TextOverflow.Ellipsis)
                    }
                    for(c in cells)Box(Modifier.width(inning).fillMaxHeight().then(if(c.now)Modifier.background(BB_GOLD,RoundedCornerShape(4.dp)) else Modifier),Alignment.Center) {
                        Num(c.text,if(narrow && many && c.text.length>1)11f else type,if(c.now)BB_INK else BB_PAPER)
                    }
                    for(k in listOf("R","K","LS")) {
                        val count=line.optInt(k)
                        val ring=k=="K" && decided==side
                        Box(Modifier.width(if(k=="LS")left else total).fillMaxHeight()
                            .then(if(ring)Modifier.border(2.dp,BB_GOLD,RoundedCornerShape(4.dp)) else Modifier),Alignment.Center) {
                            Num("$count",type,if(k=="R" || ring)BB_GOLD else BB_PAPER,if(k=="LS")Modifier else Modifier.bump(count))
                        }
                    }
                }
            }
        }
    }
}
/** A total that has just risen jumps once. */
@Composable private fun Modifier.bump(count:Int):Modifier {
    val still=LocalStill.current
    val size=remember {Animatable(1f)}
    var was by remember {mutableIntStateOf(count)}
    LaunchedEffect(count) {
        val more=count>was
        was=count
        if(more && !still)size.animateTo(1f,keyframes {durationMillis=500;1.5f at 150})
    }
    return graphicsLayer {scaleX=size.value;scaleY=size.value}
}
@Composable private fun Lights(n:Int,on:Int,strike:Boolean,low:Boolean) {
    Row(horizontalArrangement=Arrangement.spacedBy(3.dp)) {
        repeat(n) {i->
            val lit=i<on
            val shape=if(strike)CircleShape else RoundedCornerShape(2.dp)
            Box(Modifier.size(if(strike)if(low)11.dp else 13.dp else 8.dp,if(low)11.dp else if(strike)13.dp else 14.dp)
                .background(if(!lit)Color.Transparent else if(strike)Color(0xffe2483d) else BB_WOOD,shape)
                .border(2.dp,if(!lit)Color(0xff8b8069) else if(strike)Color(0xffff6a5e) else BB_WOOD,shape))
        }
    }
}
/** The line score in the place of Kubb's score plate, and its lights for batons and strikes. */
@NonSkippableComposable
@Composable internal fun LineScore(g:Game,mod:Modifier=Modifier) {
    g.revision
    val v=g.session.variant
    val tx=LocalPhrases.current
    val low=with(LocalDensity.current) {LocalWindowInfo.current.containerSize.height.toDp()}<=640.dp
    FixedType {Column(mod.drawBehind {
        val d=3.dp.toPx()
        drawRoundRect(Color(0x5916130f),Offset(d,d),size,CornerRadius(8.dp.toPx()))
    }.background(BB_INK,plateShape).padding(start=7.dp,end=7.dp,top=if(low)2.dp else 3.dp,bottom=if(low)3.dp else 5.dp)) {
        LineTable(g,v,if(low)18.dp else 23.dp,if(low)14.dp else 16.dp,if(low)16f else 17f)
        Spacer(Modifier.height(if(low)2.dp else 4.dp))
        Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0xff4c4438)))
        Row(Modifier.fillMaxWidth().padding(top=if(low)2.dp else 4.dp).heightIn(min=if(low)14.dp else 18.dp),
            Arrangement.SpaceBetween,Alignment.CenterVertically) {
            @Composable fun word(t:String,color:Color=BB_DIM,mod:Modifier=Modifier)=
                Text(t,mod,fontFamily=Head,fontSize=14.sp,lineHeight=14.sp,letterSpacing=.03.em,color=color,maxLines=1,overflow=TextOverflow.Ellipsis)
            when(v.str("phase")) {
                "lag","choose" -> {
                    word(tx("One baton each at the king"),mod=Modifier.weight(1f,false))
                    // whoever came by a link did not pick it
                    if(BaseballWords.innings(v)!=6)word(tx("{0} innings",BaseballWords.innings(v)),mod=Modifier.padding(start=10.dp))
                }
                "throwoff" -> for(side in listOf(v.str("away","A"),BaseballWords.home(v)))
                    Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                        word(g.batter(side,tx),mod=Modifier.widthIn(max=90.dp))
                        when(v.child("throwoff").str(side)) {
                            "hit" -> word(tx("Hit"),Color(0xff8fd16a))
                            "miss" -> word(tx("Miss"),Color(0xffff8a80))
                            else -> word("–",BB_PAPER)
                        }
                    }
                else -> {
                    val batons=v.optInt("batonsLeft")
                    val strikes=v.optInt("strikes")
                    Row(Modifier.clearAndSetSemantics {contentDescription=tx("{0} batons left",batons)},Arrangement.spacedBy(6.dp),Alignment.CenterVertically) {
                        word(tx("Batons"));Lights(6,batons,false,low)
                        if(v.optBoolean("unlimited"))word("+6",BB_GOLD)
                    }
                    Row(Modifier.clearAndSetSemantics {contentDescription=tx("{0} of 3 strikes",strikes)},Arrangement.spacedBy(6.dp),Alignment.CenterVertically) {
                        word(tx("Strikes"));Lights(3,strikes,true,low)
                    }
                }
            }
        }
    }}
}
/** The line under the score: the half and who does what, then what the batter must hit first. */
@NonSkippableComposable
@Composable internal fun BaseballPills(g:Game) {
    g.revision
    val s=g.session
    val tx=LocalPhrases.current
    val low=with(LocalDensity.current) {LocalWindowInfo.current.containerSize.height.toDp()}<=640.dp
    FixedType(1.3f) {
        Pill(g.baseballWords().status(s.variant,s.need),BB_INK,low)
        firstLine(s,tx)?.let {Pill(it,Color(0xffa92d26),low)}
    }
}
@Composable private fun Pill(t:String,color:Color,low:Boolean) {
    Text(t,Modifier.background(color,RoundedCornerShape(14.dp)).padding(if(low)10.dp else 12.dp,if(low)2.dp else 4.dp)
        .semantics {liveRegion=LiveRegionMode.Polite},
        fontFamily=Head,fontSize=(if(low)14 else 15).sp,lineHeight=(if(low)16 else 17).sp,color=BB_PAPER,maxLines=1,overflow=TextOverflow.Ellipsis)
}

// ---------- over the pitch ----------

private class Told(val events:List<JSONObject>,val view:JSONObject)
private sealed interface Shown
private class Word(val flash:BaseballWords.Flash):Shown
private class Half(val card:BaseballWords.Card,val view:JSONObject):Shown

/** What a throw did, the card between halves and the lag's choice, over the whole board. */
@NonSkippableComposable
@Composable internal fun BaseballOver(g:Game) {
    g.revision
    val s=g.session
    if(!s.baseball || s.mode==Session.Mode.REPLAY)return
    val words by rememberUpdatedState(g.baseballWords())
    var told by remember(s,s.matchKey()) {mutableStateOf<Told?>(null)}
    var shown by remember(s,s.matchKey()) {mutableStateOf<Shown?>(null)}
    val next=remember(s,s.matchKey()) {mutableStateOf(CompletableDeferred<Unit>())}
    var held by remember {mutableStateOf(false)}
    var box by remember {mutableStateOf(false)}
    DisposableEffect(box) {
        if(box)g.closeCard={box=false}
        onDispose {g.closeCard=null}
    }
    DisposableEffect(s,s.matchKey()) {
        s.tell={told=Told(it.items("events"),it);true}
        s.hush={next.value.complete(Unit)}
        onDispose {s.tell={false};s.hush={};s.told()}
    }
    /** Shows [what] for [ms], or until a press ends it. */
    suspend fun show(what:Shown,ms:Int) {
        next.value=CompletableDeferred()
        held=false;box=false
        shown=what
        withTimeoutOrNull(ms.toLong()) {next.value.await()}
        // the open box score is read as long as the player likes
        if(held)next.value.await()
        shown=null
    }
    val phase=s.variant.str("phase")
    val chooser=remember(s,s.matchKey()) {arrayOf<String?>(null)}
    LaunchedEffect(phase,s.matchKey()) {
        if(phase=="choose")chooser[0]=s.variant.str("chooser")
        else if(phase=="play" && chooser[0]!=null) {
            // the choice is made: say so as the first batter comes up. The game goes on under it
            val said=Word(BaseballWords.Flash(g.phrases("Play ball!"),words.lag(chooser[0].orEmpty(),s.variant),"good",2600))
            chooser[0]=null
            shown=said
            delay(2600)
            if(shown===said)shown=null
        }
    }
    LaunchedEffect(told) {
        val now=told ?: return@LaunchedEffect
        try {
            while(s.raise.lifting)withFrameNanos {}
            for(e in now.events) {
                words.flash(e,now.view)?.let {show(Word(it),it.ms)}
                if(e.str("kind")=="half")words.between(e,now.view,s.need)?.let {show(Half(it,now.view),if(it.long)6500 else 3800)}
            }
        } finally {shown=null;if(told===now)s.told()}
    }
    if(g.onScreen!=Page.BOARD)return
    val safe=WindowInsets.safeDrawing.asPaddingValues()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val low=maxHeight<=480.dp && maxWidth>maxHeight
        when(val what=shown) {
            is Word -> {
                if(s.telling)Box(Modifier.matchParentSize().pointerInput(what) {detectTapGestures(onPress={s.hush()})})
                BigWord(g,what.flash,if(low).42f else .46f,maxWidth,maxHeight)
            }
            is Half -> Foot(low,safe) {
                HalfCard(what.card,if(held)null else if(what.card.long)6500 else 3800,low,{held=true;box=true}) {s.hush()}
            }
            null -> if(phase=="choose" && !s.busy)Foot(low,safe) {Choice(g,low)}
        }
        (shown as? Half)?.takeIf {box}?.let {BoxScore(g,it.view) {box=false}}
    }
}
@Composable private fun BoxScope.Foot(low:Boolean,safe:PaddingValues,content:@Composable ()->Unit) {
    Box(Modifier.align(if(low)Alignment.CenterEnd else Alignment.BottomCenter).padding(safe)
        .padding(horizontal=12.dp).padding(top=8.dp,bottom=if(low)8.dp else 16.dp)) {content()}
}
@Composable private fun BigWord(g:Game,said:BaseballWords.Flash,top:Float,W:Dp,H:Dp) {
    val still=LocalStill.current
    val at=remember(said) {Animatable(0f)}
    LaunchedEffect(said) {at.animateTo(1f,tween(said.ms,easing=LinearEasing))}
    val short=minOf(W,H).value
    val word=said.word.uppercase(g.phrases.locale)
    val size=if(word.length>8)(short*.16f).coerceIn(48f,112f) else (short*.22f).coerceIn(64f,132f)
    // over the middle of the pitch, which a wide screen draws off its own
    val density=LocalDensity.current.density
    // (a close view has the king far to a side: the word stays in the middle then)
    val king=if(W>H)g.drawing.point(0.0,4.0)?.let {it.first/density-W.value/2} ?: 0f else 0f
    val off=if(kotlin.math.abs(king)<=W.value/4)king.dp else 0.dp
    val color=when(said.tone) {"bad"->Color(0xffff6a5e);"note"->BB_PAPER;else->BB_GOLD}
    FixedType {Column(Modifier.offset(off,H*top).fillMaxWidth().padding(horizontal=12.dp).graphicsLayer {
        if(!still) {
            val t=at.value
            fun mix(a:Float,b:Float,f:Float)=a+(b-a)*f.coerceIn(0f,1f)
            alpha=if(t<.1f)t*10 else if(t>.86f)mix(1f,0f,(t-.86f)/.14f) else 1f
            val scale=if(t<.1f)mix(.7f,1.06f,t*10) else mix(1.06f,1f,(t-.1f)/.06f)
            scaleX=scale;scaleY=scale
            translationY=if(t>.86f)mix(0f,-8f,(t-.86f)/.14f)*this.density else 0f
        }
    }.semantics(mergeDescendants=true) {liveRegion=LiveRegionMode.Polite},Arrangement.spacedBy(6.dp),Alignment.CenterHorizontally) {
        val style=TextStyle(fontFamily=Head,fontSize=size.sp,lineHeight=(size*.95f).sp,letterSpacing=.01.em,textAlign=TextAlign.Center)
        val edge=Stroke(with(LocalDensity.current) {10.dp.toPx()},join=StrokeJoin.Round)
        Box(contentAlignment=Alignment.Center) {
            Text(word,Modifier.offset(4.dp,5.dp).clearAndSetSemantics {},color=Color(0x5916130f),style=style.copy(drawStyle=edge))
            Text(word,Modifier.clearAndSetSemantics {},color=BB_INK,style=style.copy(drawStyle=edge))
            Text(word,color=color,style=style)
        }
        if(said.sub.isNotEmpty())Text(said.sub,Modifier.widthIn(max=420.dp).background(BB_INK,RoundedCornerShape(16.dp)).padding(14.dp,5.dp),
            style=TextStyle(fontFamily=Head,fontSize=18.sp,lineHeight=21.sp,letterSpacing=.02.em,textAlign=TextAlign.Center,lineBreak=LineBreak.Heading),color=BB_PAPER)
    }}
}

@Composable private fun ParkCard(low:Boolean,wide:Dp=420.dp,align:Alignment.Horizontal=Alignment.Start,content:@Composable ColumnScope.()->Unit) {
    Column(Modifier.widthIn(max=if(low)minOf(380.dp,wide) else wide).fillMaxWidth().appear().drawBehind {
        val d=5.dp.toPx()
        drawRoundRect(BB_INK,Offset(d,d),size,CornerRadius(10.dp.toPx()))
    }.background(BB_PAPER,RoundedCornerShape(10.dp)).border(3.dp,BB_INK,RoundedCornerShape(10.dp))
        .pointerInput(Unit) {detectTapGestures {}}
        .verticalScroll(rememberScrollState()).padding(if(low)14.dp else 16.dp,if(low)12.dp else 16.dp),horizontalAlignment=align,content=content)
}
@Composable private fun Eyebrow(t:String)=Text(t.uppercase(LocalPhrases.current.locale),fontFamily=Body,fontWeight=FontWeight.Bold,fontSize=14.sp,lineHeight=20.sp,letterSpacing=.06.em,color=BB_SOFT)
@Composable private fun CardHead(t:String,size:Int,mod:Modifier=Modifier)=
    Text(t,mod.semantics {heading()},fontFamily=Head,fontSize=size.sp,lineHeight=size.sp,color=BB_INK)

/** The lag's winner bats first or last. */
@Composable private fun Choice(g:Game,low:Boolean) {
    val s=g.session
    val tx=LocalPhrases.current
    val v=s.variant
    if(!s.local) {
        ParkCard(low,340.dp,Alignment.CenterHorizontally) {
            Eyebrow(tx("The lag"))
            Text(tx("{0} is choosing to bat first or last.",g.batter(v.str("chooser","A"),tx)),fontFamily=Body,fontSize=16.sp,lineHeight=21.sp,textAlign=TextAlign.Center,color=BB_INK)
        }
        return
    }
    val last=remember {FocusRequester()}
    val touch=LocalControls.current?.source.let {it==null || it==com.throwingwood.input.Source.TOUCH || it==com.throwingwood.input.Source.MOUSE}
    LaunchedEffect(touch) {if(!touch)runCatching {last.requestFocus()}}
    var why by remember {mutableStateOf("")}
    fun send(bat:String) {
        if(!s.act(obj("type" to "variant","act" to "choose","bat" to bat)))why=tx("Try again in a moment.")
    }
    ParkCard(low) {
        Eyebrow(tx("The lag"))
        CardHead(tx("You won the lag"),if(low)27 else 32,Modifier.padding(top=2.dp,bottom=6.dp))
        Copy(tx("Your baton came to rest closest to the king."),color=BB_INK,size=16)
        Row(Modifier.fillMaxWidth().padding(top=if(low)10.dp else 14.dp,bottom=if(low)8.dp else 12.dp),Arrangement.spacedBy(12.dp)) {
            @Composable fun pick(bat:String,title:String,line:String,color:Color,mod:Modifier)=
                Column(mod.weight(1f).heightIn(min=if(low)60.dp else 72.dp).press(true,"bat-$bat") {send(bat)}.plateShadow(6,3).outline(color,6)
                    .padding(8.dp).semantics(mergeDescendants=true) {},Arrangement.spacedBy(4.dp,Alignment.CenterVertically),Alignment.CenterHorizontally) {
                    Text(title.uppercase(tx.locale),fontFamily=Head,fontSize=26.sp,lineHeight=27.sp,color=BB_INK)
                    Text(line,fontFamily=Body,fontWeight=FontWeight.Bold,fontSize=15.sp,lineHeight=18.sp,textAlign=TextAlign.Center,color=BB_INK)
                }
            pick("first",tx("Away (baseball)"),tx("Bat first"),BB_PAPER,Modifier)
            pick("last",tx("Home (baseball)"),tx("Bat last"),BB_GOLD,Modifier.focusRequester(last))
        }
        Copy(tx("Home bats in the bottom of each inning, so home has the last word."),color=BB_SOFT,size=14)
        if(why.isNotEmpty())Copy(why,color=BB_SOFT,size=14)
    }
}
/** Between halves: what the last one brought and what comes next. The button fills as the card's time runs. */
@Composable private fun HalfCard(card:BaseballWords.Card,ms:Int?,low:Boolean,box:()->Unit,go:()->Unit) {
    val tx=LocalPhrases.current
    val first=remember {FocusRequester()}
    val touch=LocalControls.current?.source.let {it==null || it==com.throwingwood.input.Source.TOUCH || it==com.throwingwood.input.Source.MOUSE}
    LaunchedEffect(card,touch) {if(!touch)runCatching {first.requestFocus()}}
    val full=remember(card) {Animatable(0f)}
    LaunchedEffect(card,ms) {if(ms!=null)full.animateTo(1f,tween(ms,easing=LinearEasing))}
    ParkCard(low) {
        card.eyebrow?.let {Eyebrow(it)}
        CardHead(card.title,if(low)27 else 32,Modifier.padding(top=2.dp,bottom=6.dp))
        Column(Modifier.padding(top=if(low)2.dp else 6.dp,bottom=if(low)12.dp else 16.dp),Arrangement.spacedBy(if(low)6.dp else 10.dp)) {
            for(r in card.rows)Row(horizontalArrangement=Arrangement.spacedBy(12.dp),verticalAlignment=Alignment.CenterVertically) {
                Box(Modifier.size(if(low)30.dp else 36.dp).background(when(r.tone) {"run"->BB_GOLD;"next"->Color(0xffcfe6b8);"note"->BB_INK;else->BB_WOOD},RoundedCornerShape(6.dp))
                    .border(3.dp,BB_INK,RoundedCornerShape(6.dp)).clearAndSetSemantics {},Alignment.Center) {
                    FixedType {Num(r.mark,if(low)17f else 20f,if(r.tone=="note")BB_PAPER else BB_INK)}
                }
                Copy(r.text,color=BB_INK,size=16)
            }
        }
        Row(Modifier.height(IntrinsicSize.Min),Arrangement.spacedBy(12.dp)) {
            Box(Modifier.heightIn(min=48.dp).fillMaxHeight().press(true,"half-box",box).plateShadow(6,3).outline(BB_PAPER,6).padding(12.dp,8.dp),Alignment.Center) {Title(tx("Box score"),21,BB_INK)}
            Box(Modifier.weight(1f).heightIn(min=48.dp).fillMaxHeight().focusRequester(first).press(true,"half-go",go).plateShadow(6,3).outline(BB_GOLD,6)
                .drawBehind {if(ms!=null)drawRect(Color.White.copy(.45f),size=Size(size.width*full.value,size.height))}.padding(12.dp,8.dp),Alignment.Center) {
                Text(card.go.uppercase(tx.locale),fontFamily=Head,fontSize=21.sp,lineHeight=22.sp,textAlign=TextAlign.Center,color=BB_INK)
            }
        }
    }
}

// ---------- the whole pages: the final and the box score ----------

@Composable internal fun Scores(g:Game,v:JSONObject) {
    val tx=LocalPhrases.current
    Box(Modifier.fillMaxWidth().drawBehind {
        val d=3.dp.toPx()
        drawRoundRect(Color(0x5916130f),Offset(d,d),size,CornerRadius(8.dp.toPx()))
    }.background(BB_INK,plateShape).padding(8.dp,7.dp)) {FixedType {LineTable(g,v,29.dp,20.dp,20f)}}
    val decided=onKings(v)
    val columns=listOf("batons" to "B","hits" to "H","runs" to "R","kings" to "K","strikeouts" to "SO","left" to "LS")
    Column(Modifier.fillMaxWidth().padding(end=5.dp).drawBehind {
        val d=5.dp.toPx()
        drawRoundRect(BB_INK,Offset(d,d),size,CornerRadius(8.dp.toPx()))
    }.background(Color.White,plateShape).border(3.dp,BB_INK,plateShape).padding(15.dp,5.dp)) {FixedType {
        @Composable fun RowScope.cell(t:String,bold:Boolean,size:Int=16,line:Boolean=false)=Text(t,Modifier.weight(1f),fontFamily=Body,
            fontWeight=if(bold)FontWeight.Bold else FontWeight.Normal,fontSize=size.sp,textAlign=TextAlign.Center,color=BB_INK,maxLines=1,softWrap=false,
            textDecoration=if(line)TextDecoration.Underline else null)
        Row(Modifier.padding(vertical=8.dp)) {
            Text(tx("Player"),Modifier.weight(5.3f),fontFamily=Body,fontWeight=FontWeight.Bold,fontSize=14.sp,color=BB_INK)
            for((_,k) in columns)cell(k,true,14)
        }
        for(side in listOf(v.str("away","A"),BaseballWords.home(v))) {
            Box(Modifier.fillMaxWidth().height(2.dp).background(BB_INK))
            Row(Modifier.padding(vertical=8.dp),verticalAlignment=Alignment.CenterVertically) {
                Row(Modifier.weight(5.3f),Arrangement.spacedBy(8.dp),Alignment.CenterVertically) {
                    WhoFace(g.batterFace(side),30.dp,if(side=="A")BB_GOLD else BB_LILAC)
                    Text(g.batter(side,tx),fontFamily=Body,fontWeight=FontWeight.Bold,fontSize=16.sp,color=BB_INK,maxLines=1,overflow=TextOverflow.Ellipsis)
                }
                for((k,_) in columns)cell("${v.child("box").child(side).optInt(k)}",k=="runs" || k=="kings" && decided==side,line=k=="kings" && decided==side)
            }
        }
    }}
    Copy(tx("B batons thrown · H batons that toppled wood · R runs · K kings · SO halves ended by three strikes · LS field kubbs left standing"),color=BB_SOFT,size=14)
}
/** A side's picture: the player's own, a bot's by its level, the member's, or a guest's in grey. */
internal fun Game.batterFace(side:String):Who {
    val room=pitch ?: return if(side!="A")Who.bot(localGames?.bot ?: session.computer ?: "beginner") else if(signed)Who("Art/avatars/$face-256.png") else Who.GUEST
    val person=room.match.child("players").items(side).singleOrNull()
    if(person==null || person.optBoolean("cpu"))return Who.bot(person?.str("level")?.ifEmpty {null} ?: room.computerLevel)
    return memberWho(room,person.str("id"))
}
/** A page of its own height on a wide screen, the whole screen on a phone. */
@Composable private fun ParkPage(eyebrow:String,title:String,line:String,body:@Composable ColumnScope.()->Unit,foot:@Composable RowScope.()->Unit) {
    val safe=WindowInsets.safeDrawing.asPaddingValues()
    BoxWithConstraints(Modifier.fillMaxSize().background(Color(0x7316130f)).pointerInput(Unit) {detectTapGestures {}},Alignment.Center) {
        val card=maxWidth>=700.dp && maxHeight>=600.dp
        val low=!card && maxHeight<=480.dp && maxWidth>maxHeight
        val top=if(card)0.dp else safe.calculateTopPadding()
        val end=if(card)0.dp else safe.calculateBottomPadding()
        val side=if(card)0.dp else maxOf(safe.calculateLeftPadding(LayoutDirection.Ltr),safe.calculateRightPadding(LayoutDirection.Ltr))
        val shape=RoundedCornerShape(10.dp)
        Column((if(card)Modifier.width(600.dp).heightIn(max=maxHeight-48.dp).drawBehind {
            val d=6.dp.toPx()
            drawRoundRect(BB_INK,Offset(d,d),size,CornerRadius(10.dp.toPx()))
        }.clip(shape).border(3.dp,BB_INK,shape) else Modifier.fillMaxSize()).background(Color(0xfff7f0de))) {
            Column(Modifier.fillMaxWidth().background(BB_WOOD).padding(top=top+if(low)8.dp else 16.dp,bottom=if(low)8.dp else 16.dp,start=side+16.dp,end=side+16.dp),
                Arrangement.spacedBy(if(low)2.dp else 5.dp)) {
                Eyebrow(eyebrow)
                CardHead(title,if(low)27 else 38)
                Copy(line,color=BB_INK,size=16)
            }
            Box(Modifier.fillMaxWidth().height(3.dp).background(BB_INK))
            Column(Modifier.weight(1f,fill=!card).fillMaxWidth().verticalScroll(rememberScrollState()).padding(side+14.dp,if(low)10.dp else 16.dp),
                Arrangement.spacedBy(16.dp),content=body)
            Row(Modifier.fillMaxWidth().padding(top=if(low)8.dp else 12.dp,bottom=end+if(low)8.dp else 16.dp,start=side+16.dp,end=side+16.dp),
                Arrangement.spacedBy(12.dp),Alignment.CenterVertically,content=foot)
        }
    }
}
@Composable internal fun BoxScore(g:Game,v:JSONObject,close:()->Unit) {
    val tx=LocalPhrases.current
    val back=remember {FocusRequester()}
    LaunchedEffect(Unit) {runCatching {back.requestFocus()}}
    ParkPage("Baseball Kubb",tx("Box score"),g.baseballWords().status(v,null),{Scores(g,v)}) {
        Act(tx("Back to the game"),"box-back",Modifier.weight(1f).focusRequester(back),BB_GOLD) {close()}
    }
}
/** The final: who won and how, the line score, the box score and what to do next. */
@NonSkippableComposable
@Composable internal fun BaseballEnd(g:Game) {
    g.revision
    val s=g.session
    val v=s.variant
    val tx=LocalPhrases.current
    val said=g.baseballWords().finish(v,s.winner,if(g.pitch==null)"A" else g.pitch?.playingSide)
    val n=BaseballWords.innings(v)
    ParkPage(if(n==6)tx("Final · Baseball Kubb") else tx("Final · Baseball Kubb · {0} innings",n),said.title,said.line,{
        Scores(g,v)
        ModePayment(g)
        GuestStrip(g)
        g.pitch?.status?.ifBlank {null}?.let {Copy(tx(it))}
        OtherGames(g)
    }) {
        Quiet(tx("Home"),"home",back=true) {g.home()}
        Act(tx("Games"),"end-games",Modifier) {g.matchGames()}
        val room=g.pitch
        when {
            room==null -> Act(tx("Play again"),"play-again",Modifier.weight(1f),BB_GOLD) {g.again()}
            room.observer -> Copy(tx("The players start the next game."),Modifier.weight(1f))
            g.modeAccess(room.mode) -> Act(tx("Play again"),"play-again",Modifier.weight(1f),BB_GOLD,enabled=room.canWrite) {g.baseballAgain()}
            else -> Copy(tx(com.throwingwood.pitch.ModePitch.PAUSED),Modifier.weight(1f))
        }
    }
}
