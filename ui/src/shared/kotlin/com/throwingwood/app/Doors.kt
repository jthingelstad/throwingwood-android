package com.throwingwood.app

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.keyframes
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.focus.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import com.throwingwood.engine.*
import com.throwingwood.pitch.*
import kotlinx.coroutines.delay
import org.json.JSONObject

// The ways into a pitch, as the web's src/net/pitch-doors.js: its PIN (src/ui/pin.js) and, for somebody who has
// never thrown, the welcome (src/ui/welcome.js). Both stand in front of the lobby.

/** Somebody new at the pitch [code] by its link: the welcome is shown until they choose. [signed] is who they are there as. */
internal class Arriving(val code:String,var signed:Boolean)

/** A pitch's link: the pitch itself, as on the web. One that has faded shows its card. */
internal fun Game.arrive(p:JSONObject,mode:KubbMode) {
    if(p.faded)return showPitch(p)
    if(mode!=KubbMode.KUBB)return enterBaseball(p,mode=mode)
    detail=p
    join(p.str("code"),pin=p.str("pinCode"))
}
/** The same pitch as a watcher: the player's place there is given up first. */
internal fun Game.justWatch(r:Pitch) {
    r.leave(true)
    if(r.modePitch)runTask {openInvitation(r.code,true,requireMode=r.mode)} else join(r.code,true)
}

/** JOIN THIS PITCH: the watcher leaves, and comes back to play (the web's joinPitch). */
internal fun Game.joinToPlay(r:Pitch) {
    r.leave(true)
    if(r.modePitch)runTask {openInvitation(r.code,requireMode=r.mode)} else join(r.code)
}

/** In front of the lobby, which is dimmed. */
@Composable internal fun Door(label:String,width:Dp=440.dp,content:@Composable ColumnScope.()->Unit)=
    Box(Modifier.fillMaxSize().background(Color(0x7316130f)).pointerInput(Unit) {detectTapGestures {}}.safeDrawingPadding().imePadding(),Alignment.Center) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(14.dp,14.dp,18.dp,18.dp).widthIn(max=width).fillMaxWidth()
            .semantics {paneTitle=label}.plateShadow(8,5).outline(Paper,8).padding(20.dp,14.dp,20.dp,14.dp),Arrangement.spacedBy(12.dp),content=content)
    }
/** The pitch first: its picture, its name and a line, with a lock before PIN. */
@Composable private fun DoorPitch(g:Game,scene:String,name:String,pin:Boolean,rest:String?,mode:HomeMode?=null) {
    val tx=LocalPhrases.current
    Row(Modifier.fillMaxWidth(),Arrangement.spacedBy(12.dp),Alignment.CenterVertically) {
        // a mode's pitch shows the mode: its picture, and the place it is played in
        if(mode!=null)Box(Modifier.size(88.dp,56.dp).outline(Mint,6,2).background(Brush.verticalGradient(0f to Color(0xff9fd3ea),.45f to Color(0xff9fd3ea),.45f to Color(0xff4f9a3b),1f to Color(0xff4f9a3b))),Alignment.Center) {
            Art("modes/${mode.id}.webp",Modifier.fillMaxSize().padding(2.dp))
        } else SceneArt(scene,Modifier.size(88.dp,56.dp).outline(Mint,6,2))
        val place=if(mode!=null)mode.place.takeIf {it.isNotEmpty()}?.let {tx(it)} else g.sceneName(scene)
        Column(Modifier.weight(1f),Arrangement.spacedBy(2.dp)) {
            Heading(name,26,Modifier.semantics {heading()})
            if(!pin)Copy(listOfNotNull(place,rest).joinToString(" · "),size=14)
            else FlowRow(verticalArrangement=Arrangement.Center,itemVerticalAlignment=Alignment.CenterVertically) {
                if(place!=null)Copy("$place · ",size=14)
                Box {Drawing(LOCK.take(1),13.dp,Ink,2.5f,filled=true);Drawing(LOCK.drop(1),13.dp,Ink,2.5f)}
                Copy(" "+listOfNotNull(tx("PIN"),rest).joinToString(" · "),size=14)
            }
        }
    }
}

/** The one way on. */
@Composable private fun DoorGo(words:String,id:String,enabled:Boolean=true,onTap:()->Unit)=
    Box(Modifier.graphicsLayer {alpha=if(enabled)1f else .55f}.fillMaxWidth().heightIn(min=56.dp).press(enabled,id,onTap).plateShadow(6,3).outline(Gold,6).padding(14.dp,8.dp),Alignment.Center) {
        Text(words.uppercase(),fontFamily=Head,fontSize=26.sp,lineHeight=28.sp,color=LocalSkin.current.onGold)
    }

/** The PIN, when the link has none: four boxes, a pad of numbers, JOIN and JUST WATCH. */
@Composable internal fun ColumnScope.PinGate(g:Game,r:Pitch) {
    val tx=LocalPhrases.current
    g.revision
    val asked=r.asksPin ?: return
    val pitch=asked.child("pitch")
    val record=g.detail.takeIf {it.str("code")==r.code} ?: JSONObject()
    val host=remember(asked) {r.asksHost}
    var digits by remember(r) {mutableStateOf("")}
    var waits by remember(asked) {mutableStateOf(r.pinWaits)}
    LaunchedEffect(asked) {while(r.pinWaits)delay(500);waits=false}
    // an answer is on its way until the pitch lets us in or refuses again
    val ready=digits.length==4 && !waits && r.stopped
    val why=asked.str("why")
    // the four a wrong answer left in the boxes: DELETE corrects them, a number starts over
    var sent by remember(r) {mutableStateOf("")}
    val refused=if(why=="wrong")sent else ""
    fun press(k:String) {digits=if(k=="back")digits.dropLast(1) else ((if(refused!="" && digits==refused)"" else digits)+k).take(4)}
    fun go() {if(ready) {sent=digits;r.joinWithPin(digits)}}
    val slide=remember {Animatable(0f)}
    LaunchedEffect(asked) {
        if(why=="wrong" && !g.reduced)slide.animateTo(0f,keyframes {durationMillis=400;-8f at 80;8f at 160;-8f at 240;8f at 320})
    }
    val field=remember {FocusRequester()}
    val pad=PIN_PAD || g.controls.glyphs!=null
    LaunchedEffect(Unit) {if(g.controls.glyphs==null)runCatching {field.requestFocus()}}
    val boxes=tx("PIN, four numbers")
    val ring=Ink
    Column(Modifier.fillMaxWidth().onPreviewKeyEvent {e->
        val digit=(e.utf16CodePoint.toChar()).takeIf {it in '0'..'9'}
        when {
            e.type!=KeyEventType.KeyDown || digit==null && e.key!=Key.Backspace -> false
            else -> {press(digit?.toString() ?: "back");true}
        }
    },Arrangement.spacedBy(12.dp)) {
        Quiet(tx("BACK"),"pin-cancel") {g.home()}
        DoorPitch(g,pitch.str("scene").ifEmpty {record.str("scene","day")},record.str("name").ifEmpty {tx("A pitch with a PIN")},true,host?.let {tx("{0} playing",it)})
        Strong(tx("PIN"),Modifier.offset(y=6.dp),size=15)
        var focused by remember {mutableStateOf(false)}
        Row(Modifier.offset {IntOffset(slide.value.dp.roundToPx(),0)}.focusRequester(field).typedField {go()}.onFocusChanged {focused=it.isFocused}
            .onKeyEvent {e->(e.type==KeyEventType.KeyDown && e.key in listOf(Key.Enter,Key.NumPadEnter)).also {if(it)go()}}.focusable()
            .drawBehind {
                if(!focused)return@drawBehind
                val out=5.5.dp.toPx()
                drawRoundRect(ring,Offset(-out,-out),Size(size.width+2*out,size.height+2*out),CornerRadius(10.dp.toPx()),Stroke(3.dp.toPx()))
            }.clearAndSetSemantics {contentDescription=boxes;stateDescription=digits.length.toString()},Arrangement.spacedBy(10.dp)) {
            repeat(4) {i->
                Box(Modifier.size(50.dp,58.dp).outline(LocalSkin.current.field,6),Alignment.Center) {
                    if(i==digits.length)Box(Modifier.align(Alignment.BottomCenter).padding(3.dp).fillMaxWidth().height(4.dp).background(Gold))
                    Text(digits.getOrNull(i)?.toString().orEmpty(),fontFamily=Head,fontSize=28.sp,lineHeight=30.sp,color=Ink)
                }
            }
        }
        val left=((asked.optLong("retry",600_000)+59_999)/60_000).coerceAtLeast(1).toInt()
        val said=when {
            why=="wrong"->tx("That is not it.")
            why=="wait" && waits->tx(if(left==1)"Too many tries. Try again in {0} minute." else "Too many tries. Try again in {0} minutes.",tx.count(left))
            else->null
        }
        if(said!=null)Strong(said,Modifier.semantics {liveRegion=LiveRegionMode.Polite},size=15)
        else Copy(if(host==null)tx("Ask the host for it.") else tx("Ask {0} for it.",host),color=Muted,size=14)
        if(pad)Column(verticalArrangement=Arrangement.spacedBy(12.dp)) {
            for(row in listOf("123","456","789","_0<"))Row(horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                for(k in row) {
                    if(k=='_')Spacer(Modifier.weight(1f))
                    else Box(Modifier.weight(1f).height(56.dp).press(id="pin-key") {press(if(k=='<')"back" else k.toString())}.outline(Paper,8),Alignment.Center) {
                        Text(if(k=='<')tx("DELETE") else k.toString(),fontFamily=Head,fontSize=if(k=='<')16.sp else 26.sp,lineHeight=28.sp,color=Ink,maxLines=1)
                    }
                }
            }
        }
        DoorGo(tx("JOIN"),"pin-join",ready) {go()}
        if(!r.observer)Quiet(tx("JUST WATCH"),"pin-watch") {g.justWatch(r)}
    }
}

/** What the lobby knows of the pitch somebody new comes to. */
internal class DoorPitchView(val title:String,val named:String,val scene:String,val pin:Boolean,val people:List<String>,val host:String?,val mode:HomeMode?=null)

/** "Jump in as a guest?": the pitch, the name picked for them, PLAY AS GUEST and SIGN IN. */
@Composable internal fun ColumnScope.Welcome(g:Game,r:Pitch,a:Arriving,v:DoorPitchView) {
    val tx=LocalPhrases.current
    // signed in from here: the pitch meets them again as themselves
    LaunchedEffect(g.signed) {
        if(g.signed && !a.signed) {
            a.signed=true
            r.leave(true)
            g.join(r.code,pin=r.pin,invite=r.invite?.copy(account=g.accountId))
        }
    }
    val profile=if(g.signed)g.card.str("name") else ""
    val mine=profile.isNotEmpty()
    Quiet(tx("BACK"),"welcome-back") {g.home()}
    val people=v.people
    DoorPitch(g,v.scene,v.title,v.pin,when {
        people.size>2->tx("{0} and {1} more playing",people[0],tx.count(people.size-1))
        people.isNotEmpty()->tx("{0} playing",people.joinToString(tx(" and ")))
        v.host!=null->tx("{0}'s pitch",v.host)
        else->null
    },v.mode)
    Heading(tx(if(mine)"Jump in?" else "Jump in as a guest?"),28,Modifier.padding(top=4.dp).semantics {heading()})
    Row(horizontalArrangement=Arrangement.spacedBy(12.dp),verticalAlignment=Alignment.CenterVertically) {
        val face=Modifier.size(40.dp).clip(CircleShape)
        Box(Modifier.size(40.dp).border(3.dp,if(mine)Ink else Muted,CircleShape)) {Art("Art/avatars/${g.face}-256.png",if(mine)face.border(3.dp,Ink,CircleShape) else face.padding(3.dp).clip(CircleShape).greyed())}
        Column {
            Heading(if(mine)profile else g.name,17)
            Copy(tx(if(mine)"Your profile's name." else "A name we picked for you."),color=Muted,size=14)
        }
    }
    DoorGo(tx(if(mine)"PLAY" else "PLAY AS GUEST"),"welcome-join") {g.enter()}
    if(!mine && g.accounts && g.enabled("accounts")) {
        Box(Modifier.fillMaxWidth().heightIn(min=48.dp).press(id="welcome-signin") {g.push(Page.ACCOUNT)}.outline(Paper,6).padding(14.dp,8.dp),Alignment.Center) {Heading(tx("SIGN IN"),20)}
        Copy(if(v.named.isEmpty())tx("Sign in to keep this game and earn badges.") else tx("Sign in to keep this game, earn badges and follow {0}.",v.named),color=Muted,size=14)
    }
    Row(Modifier.fillMaxWidth(),Arrangement.SpaceBetween) {
        Quiet(tx("JUST WATCH"),"welcome-watch") {g.arriving=null;g.justWatch(r)}
        Quiet(tx("HOW TO THROW"),"welcome-howto") {g.push(Page.GUIDE)}
    }
}
