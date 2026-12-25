package com.throwingwood.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.throwingwood.engine.*
import com.throwingwood.pitch.KubbMode
import com.throwingwood.renderer.*
import org.json.JSONObject

@Composable internal fun BaseballGuide() {
    val tx=LocalPhrases.current
    Heading(tx("How Baseball Kubb plays"),23)
    Copy(tx("The closest throw to the king gets to choose who bats first."))
    Copy(tx("Six to nine innings. Every base kubb is a run."))
    Title(tx("King: a run and a reset"))
    Copy(tx("Once your targets are down, even on a rebound: a run, a king, the pitch stands again and your half goes on."))
    Copy(tx("Too soon, and the other side gets the run and the king. The pitch stands again and your half is over."))
    Copy(tx("The last inning never runs dry: batons keep coming until three strikes."))
}

@Composable internal fun BaseballChoice(s:Session,first:Modifier=Modifier) {
    val tx=LocalPhrases.current
    fun choose(bat:String) {
        if(s.local && !s.busy && s.kind=="variant" && s.need.child("variant").str("phase")=="choose")
            s.act(obj("type" to "variant","act" to "choose","bat" to bat))
    }
    Act(tx("Bat first"),id="bat-first",mod=first,color=Gold){choose("first")}
    Act(tx("Bat last"),id="bat-last",mod=Modifier){choose("last")}
}

/** What a throw meant in Baseball, in the web's words (src/modes/baseball/words.js `flash`),
 * from the [mode]'s events: it goes beside what the throw knocked down. The engine's own short
 * text is Kubb's, which ends the game on an early king. Null when there is nothing to add. */
fun baseballCall(mode:JSONObject,tx:Phrases,m:Messages):String? {
    val events=mode.items("events")
    fun event(kind:String)=events.firstOrNull {it.str("kind")==kind}
    if(event("half")?.str("why")=="walkoff")return tx("Walk-off!")
    if(event("early")!=null)return tx("Early king")
    if(event("king")!=null)return tx("King!")
    event("run")?.let {
        val n=it.optInt("count",1)
        return if(n==1 && tx.language=="en")tx("Run!") else m("baseball.runs","count" to n)+"!"
    }
    event("strike")?.let {return tx("Strike {0}",it.optInt("n"))}
    event("returned")?.let {return tx(if(it.str("why")=="order")"No run" else "Too soon")}
    return null
}

/** Names supplied by other players must pass through verbatim. */
internal fun Game.baseballName(side:String,tx:Phrases):String {
    val room=pitch ?: return if(side=="A")tx("You") else tx.bot(localGames?.bot ?: session.computer ?: "beginner")
    if(room.playingSide==side)return tx("You")
    return room.match.child("players").items(side).singleOrNull()?.str("name")?.takeIf {it.isNotBlank()}
        ?: session.need.child("teams").str(side,tx("Team {0}",side))
}

@NonSkippableComposable
@Composable internal fun BaseballScore(g:Game) {
    g.revision
    val s=g.session
    val mode=s.need.child("variant")
    val tx=LocalPhrases.current
    val lines=mode.child("line")
    Column(Modifier.fillMaxWidth().semantics(mergeDescendants=true) {},verticalArrangement=Arrangement.spacedBy(2.dp)) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            Text(g.baseballName("A",tx),Modifier.weight(1f),fontFamily=Head,fontSize=19.sp,maxLines=1,overflow=TextOverflow.Ellipsis,color=Ink)
            Title("${lines.child("A").optInt("R")}  –  ${lines.child("B").optInt("R")}",24)
            Text(g.baseballName("B",tx),Modifier.weight(1f),fontFamily=Head,fontSize=19.sp,maxLines=1,overflow=TextOverflow.Ellipsis,color=Ink,
                textAlign=androidx.compose.ui.text.style.TextAlign.End)
        }
        val inning=tx.inning(mode.optInt("inning",1))
        val half=if(mode.str("half")=="top")tx("Top") else tx("Bottom")
        val detail=when(mode.str("phase")) {
            "lag" -> tx("Throw for first")
            "choose" -> if(!s.local)tx("Waiting for the other side") else tx("Choose the batting order")
            "throwoff" -> tx("Throw-off")
            "place" -> tx("{0} · {1} places a kubb",tx.half(half,mode.optInt("inning",1)),g.placerName(mode.child("place").str("side"),tx))
            else -> "$half $inning / ${mode.optInt("innings",6)}   ·   ${tx("Strikes")} ${mode.optInt("strikes")}/3"
        }
        Copy(detail,size=14)
    }
}

@Composable internal fun BaseballFinal(g:Game) {
    g.revision
    val v=g.session.need.child("variant")
    val line=v.child("line")
    val tx=LocalPhrases.current
    val m=messages()
    Title(g.title(KubbMode.BASEBALL),22)
    if(g.session.kind=="over")Heading(m("baseball.final","a" to line.child("A").optInt("R"),"b" to line.child("B").optInt("R")),27)
    for(side in listOf("A","B")) {
        val team=line.child(side)
        val name=g.baseballName(side,tx)
        val values=team.optJSONArray("innings")
        Line {
            Strong(name,Modifier.weight(1f))
            if(values!=null) Copy((0 until values.length()).joinToString("  "){if(values.isNull(it))"–" else values.optInt(it).toString()})
        }
    }
}

/** The side that puts a kubb down, by its own name: "You" takes another verb. */
internal fun Game.placerName(side:String,tx:Phrases):String {
    val shown=baseballName(side,tx)
    return if(shown!=tx("You"))shown else session.need.child("teams").str(side).ifBlank {shown}
}

/** Under the board while the other side acts: what a mode waits for. */
fun waitingWord(g:Game,tx:Phrases):String {
    val hand=Placement.of(g.session.need) ?: return tx("Waiting for the other side")
    return tx("{0} PLACES A KUBB",g.placerName(hand.side,tx).uppercase())
}

/** Beside the red kubb: what the batter must know before the throw, or null (the web's
 *  modes/baseball/words.js `firstLine`). Kubbs being thrown in have no order. */
fun firstLine(s:Session,tx:Phrases):String? {
    val n=mustFallFirst(s.need).size
    if(!s.baseball || s.busy || n==0 || s.kind!="throw" || s.need.child("setup").str("projectile")!="baton")return null
    return tx(if(n==1)"Hit the red kubb first" else "Hit the red kubbs first")
}
@Composable internal fun FirstPill(s:Session) {
    val words=firstLine(s,LocalPhrases.current) ?: return
    Box(Modifier.background(Color(0xffa92d26),Round).padding(11.dp,4.dp)) {
        Text(words,fontFamily=Head,fontSize=16.sp,lineHeight=18.sp,color=Color.White)
    }
}

/** A mode's kubb to place on a line (the web's cards.js placePanel). It slides along the free
 *  stretches only, so there is never a wrong spot to explain. */
@Composable internal fun PlacePanel(g:Game,mod:Modifier=Modifier,first:FocusRequester?=null) {
    g.revision
    val s=g.session
    val hand=s.hand ?: return
    val tx=LocalPhrases.current
    val team=g.placerName(hand.side,tx).uppercase()
    val kicker=if(hand.left>1)tx("{0}  {1} KUBBS TO PLACE",team,hand.left) else tx("{0}  ONE KUBB TO PLACE",team)
    val put:@Composable ()->Unit={
        Act(tx("PLACE IT"),"place",Modifier.widthIn(min=88.dp).then(if(first==null)Modifier else Modifier.focusRequester(first)),Gold) {s.putDown()}
    }
    // the pitch keeps the baseline over the panel, however tall the words make it
    DisposableEffect(g) { onDispose {g.drawing.panel=0f} }
    // a phone on its side has no room for the button under the words
    val low=with(LocalDensity.current) {LocalWindowInfo.current.containerSize.height.toDp()}<460.dp
    val words:@Composable (Modifier)->Unit={m->
        Column(m,Arrangement.spacedBy(6.dp)) {
            Text(kicker,fontFamily=Body,fontWeight=androidx.compose.ui.text.font.FontWeight.ExtraBold,fontSize=14.sp,lineHeight=17.sp,color=Muted)
            Strong(tx("Drag or tap along your baseline. It can’t touch another kubb."))
        }
    }
    Box(mod.widthIn(max=if(low)760.dp else 520.dp).fillMaxWidth().onGloballyPositioned {
        val covered=it.findRootCoordinates().size.height-it.positionInRoot().y
        if(covered!=g.drawing.panel) {g.drawing.panel=covered;s.changed()}
    }.plateShadow(8,5).boxed(Paper).padding(14.dp,if(low)8.dp else 12.dp)) {
        if(low)Row(horizontalArrangement=Arrangement.spacedBy(12.dp),verticalAlignment=Alignment.CenterVertically) {words(Modifier.weight(1f));put()}
        else Column(Modifier.fillMaxWidth(),Arrangement.spacedBy(8.dp)) {
            words(Modifier)
            Box(Modifier.align(Alignment.End)) {put()}
        }
    }
}

/** Launch a new game only after the live field shot lands, or Skip. The first hit
 * and the live repeat use independent practice fields. No match action is consumed. */
/** The lesson's way out, small at the bottom left as the web's; a second miss offers the guided throw again. */
@Composable internal fun LessonActions(g:Game,wide:Boolean,modifier:Modifier=Modifier) {
    val stage=g.localGames ?: return
    val s=g.session
    val m=messages()
    g.revision
    val lesson=stage.lesson ?: return
    val result=s.lessonResult
    LaunchedEffect(s.matchKey(),result,s.busy,g.page) {
        if(result!=null && !s.busy && g.page==Page.BOARD) {
            // A deferred invitation owns its busy flag until the POST ends.
            g.runTask(show=!stage.hosting) {
                if(lesson==LocalGames.Lesson.GUIDED) stage.field(g,LocalGames.Lesson.LIVE)
                else if(result) stage.finishLesson(g)
            }
        }
    }
    val swinging=s.stroke.phase!=com.throwingwood.renderer.TimedThrow.Phase.THROW
    var swung by remember(lesson) {mutableStateOf(false)}
    var misses by remember(lesson) {mutableIntStateOf(0)}
    LaunchedEffect(swinging,lesson) {
        if(swung && !swinging && s.stroke.hand.miss!=null)misses++
        swung=swinging
    }
    if(!s.ready)return
    val small:@Composable (String,String,()->Unit)->Unit={words,id,tap->
        Box(Modifier.heightIn(min=44.dp).press(id=id,onClick=tap).outline(Paper,22,2).padding(14.dp,6.dp),Alignment.Center) {Strong(words,size=15)}
    }
    val both:@Composable ()->Unit={
        if(lesson==LocalGames.Lesson.LIVE && misses>=2)
            small(m("timedHand.again"),"hand-again") {stage.field(g,LocalGames.Lesson.GUIDED)}
        small(m("timedHand.skip"),"hand-skip") {stage.finishLesson(g,skip=true)}
    }
    if(wide)Row(modifier,Arrangement.spacedBy(6.dp)) {both()} else Column(modifier,Arrangement.spacedBy(6.dp)) {both()}
}
