package com.throwingwood.app

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.draw.*
import androidx.compose.ui.focus.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.semantics.*
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import com.throwingwood.engine.*
import com.throwingwood.pitch.*
import com.throwingwood.pitch.Counts.Event
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject

// Signing in and the profile, as the web's cards (src/ui/account.js, new-player.jsx, typed-name.js,
// king-picker.js): each over the page it was opened from.

/** Drawn as a card over the page under them. */
internal val accountPages=setOf(Page.ACCOUNT,Page.EDIT)

/** The card over the page. Where the phone's bars stand ([bars]) it keeps clear of them. */
@Composable internal fun AccountOver(g:Game,bars:Boolean,content:@Composable ColumnScope.()->Unit) {
    val bare=WindowInsets.systemBars.union(WindowInsets.displayCutout)
    // the keyboard covers the lower bar, so there is no need to clear both
    val clear=(if(bars)bare.add(WindowInsets(top=60.dp,bottom=94.dp)) else bare).union(WindowInsets.ime)
    BoxWithConstraints(Modifier.fillMaxSize().background(Color(0x7316130f)).pointerInput(Unit) {detectTapGestures {g.back()}}
        .windowInsetsPadding(clear)) {
        Box(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min=maxHeight).padding(14.dp),Alignment.Center) {
            Column(Modifier.padding(end=4.dp).widthIn(max=460.dp).fillMaxWidth().pointerInput(Unit) {detectTapGestures {}}.appear()
                .plateShadow(8,5).outline(Paper).padding(20.dp,18.dp,20.dp,20.dp),content=content)
        }
    }
}
@Composable internal fun CardTitle(words:String) {
    Heading(words,34,Modifier.semantics {heading()})
}
@Composable internal fun Note(words:String,modifier:Modifier=Modifier)=
    Text(words,modifier,fontFamily=Body,fontSize=14.sp,lineHeight=20.sp,color=Muted)
/** What the card has to say now, read out as it changes; nothing takes no room. */
@Composable internal fun Said(words:String,top:Dp=10.dp) {
    if(words.isNotEmpty())Text(words,Modifier.padding(top=top).semantics {liveRegion=LiveRegionMode.Polite},
        fontFamily=Body,fontWeight=FontWeight.Bold,fontSize=15.sp,lineHeight=21.sp,color=Ink)
}
/** A card's foot: what is quiet at the left, the button at the right. */
@Composable internal fun CardFoot(quiet:String,quietId:String,leave:()->Unit,button:@Composable ()->Unit) {
    Row(Modifier.fillMaxWidth().padding(top=16.dp),Arrangement.SpaceBetween,Alignment.CenterVertically) {
        Quiet(quiet,quietId,Modifier.padding(horizontal=10.dp),action=leave)
        button()
    }
}
/** The foot's button: marigold ([go]) with a shadow, else plain; faint until it can be pressed. */
@Composable internal fun FootButton(words:String,id:String,go:Boolean=true,enabled:Boolean=true,onTap:()->Unit) {
    val skin=LocalSkin.current
    Box(Modifier.graphicsLayer {alpha=if(enabled)1f else .55f}.heightIn(min=48.dp).press(enabled,id,onTap).then(if(go)Modifier.plateShadow(6,3) else Modifier)
        .outline(if(go)Gold else Paper,6).padding(18.dp,8.dp),Alignment.Center) {
        Text(words.uppercase(),fontFamily=Head,fontSize=21.sp,lineHeight=23.sp,textAlign=TextAlign.Center,color=if(go)skin.onGold else Ink)
    }
}
/** A word in a line that does something: "Send a new one". */
@Composable internal fun InlineAct(words:String,id:String,onTap:()->Unit)=
    Box(Modifier.heightIn(min=40.dp).press(id=id,onClick=onTap),Alignment.CenterStart) {
        Text(words,fontFamily=Body,fontWeight=FontWeight.Bold,fontSize=15.sp,lineHeight=21.sp,textDecoration=TextDecoration.Underline,color=Ink)
    }
@Composable private fun CheckRow(words:String,on:Boolean,id:String,change:(Boolean)->Unit) {
    val ink=Ink
    val paper=Paper
    Row(Modifier.fillMaxWidth().padding(top=6.dp).heightIn(min=48.dp).press(id=id) {change(!on)}
        .semantics(mergeDescendants=true) {role=Role.Checkbox;toggleableState=ToggleableState(on)},
        Arrangement.spacedBy(10.dp),Alignment.CenterVertically) {
        Canvas(Modifier.size(24.dp)) {
            val corner=CornerRadius(4.dp.toPx())
            val edge=if(on)2.dp.toPx() else 1.5.dp.toPx()
            drawRoundRect(if(on)ink else Color.White,cornerRadius=corner)
            drawRoundRect(ink,Offset(edge/2,edge/2),Size(size.width-edge,size.height-edge),corner,Stroke(edge))
            if(on) {
                val tick=Path().apply {moveTo(size.width*.22f,size.height*.52f);lineTo(size.width*.42f,size.height*.72f);lineTo(size.width*.79f,size.height*.3f)}
                drawPath(tick,paper,style=Stroke(3.dp.toPx(),cap=StrokeCap.Round,join=StrokeJoin.Round))
            }
        }
        Text(words,fontFamily=Body,fontSize=16.sp,lineHeight=21.sp,color=Ink)
    }
}
/** Ready to type in as it opens, unless a controller is in use or [first] is false. */
@Composable internal fun Modifier.typedFirst(g:Game,first:Boolean=true):Modifier {
    val field=remember {FocusRequester()}
    LaunchedEffect(Unit) {if(first && g.controls.glyphs==null)runCatching {field.requestFocus()}}
    return focusRequester(field)
}
/** The button a card opens on, for keys and a controller: the web's data-default. */
@Composable internal fun Modifier.firstChosen(g:Game):Modifier {
    val button=remember {FocusRequester()}
    LaunchedEffect(Unit) {if(g.controls.source==com.throwingwood.input.Source.KEYBOARD || g.controls.glyphs!=null)runCatching {button.requestFocus()}}
    return focusRequester(button)
}
/** Six boxes over one real field, which takes a paste and the code a phone offers; the next box is ringed. */
@Composable internal fun CodeBoxes(value:String,label:String,modifier:Modifier=Modifier,count:Int=6,done:()->Unit,change:(String)->Unit) {
    var focused by remember {mutableStateOf(false)}
    val gold=Gold
    BasicTextField(TextFieldValue(value,TextRange(value.length)),{next->change(next.text.filter {it in '0'..'9'}.take(count))},
        Modifier.typedField(done).then(modifier).onFocusChanged {focused=it.isFocused}.fillMaxWidth()
            .semantics {contentDescription=label;contentType=ContentType.SmsOtpCode},
        singleLine=true,textStyle=TextStyle(color=Color.Transparent),cursorBrush=SolidColor(Color.Transparent),
        keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.NumberPassword,imeAction=ImeAction.Go),keyboardActions=KeyboardActions(onGo={done()}),
        decorationBox={field->
            Box {
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    repeat(count) {i->
                        val next=focused && i==value.length.coerceAtMost(count-1)
                        Box(Modifier.weight(1f).height(56.dp).drawBehind {
                            if(next) {
                                val out=2.5.dp.toPx()
                                drawRoundRect(gold,Offset(-out,-out),Size(size.width+2*out,size.height+2*out),CornerRadius(8.dp.toPx()),Stroke(3.dp.toPx()))
                            }
                        }.outline(LocalSkin.current.field,6),Alignment.Center) {
                            Text(value.getOrNull(i)?.toString().orEmpty(),Modifier.clearAndSetSemantics {},fontFamily=Head,fontSize=28.sp,lineHeight=30.sp,color=Ink)
                        }
                    }
                }
                Box(Modifier.matchParentSize().alpha(0f)) {field()}
            }
        })
}

// ---------- signing in ----------

/**
 * The email's part of signing in: the address, the six digits and, for an address nobody plays
 * by, whether to make a player. [entered] is called with the account once the api has let them in.
 */
internal class EmailSteps(private val g:Game,private val entered:(JSONObject)->Unit) {
    private val api=EmailAccount(g.api)
    var email by mutableStateOf("")
    var news by mutableStateOf(false)
    var code by mutableStateOf("")
        private set
    var sent by mutableStateOf(false)
        private set
    var choice by mutableStateOf<NewPlayer?>(null)
        private set
    /** A code was refused: the link under the boxes says so. */
    var refused by mutableStateOf(false)
        private set
    var ended by mutableStateOf(false)
        private set
    var busy by mutableStateOf(false)
        private set
    var said by mutableStateOf("")
        private set
    val canSend get()=!busy && EmailAccount.valid(email)
    val canEnter get()=!busy && code.length==6

    fun type(digits:String) {
        if(busy)return
        // the wrong code's words stay until another is typed
        if(digits!=code && digits.isNotEmpty())said=""
        val full=digits.length==6 && code.length<6
        code=digits
        // the sixth digit signs in by itself, as on the web; the button tries the same code again
        if(full)enter()
    }
    fun again() {if(!busy) {sent=false;choice=null;code="";said="";refused=false;ended=false}}
    private fun ask(waiting:String,failed:(Refusal)->Unit={},work:suspend ()->Unit) {
        if(busy)return
        busy=true;said=waiting
        g.signingIn {
            try {work();said=""}
            catch(e:CancellationException) {throw e}
            catch(e:NewPlayer) {choice=e;code="";said=""}
            catch(e:Exception) {
                said=(e as? Refusal)?.let {AccountWords.of(it)} ?: NO_SERVER
                if(e is Refusal)failed(e)
            } finally {busy=false}
        }
    }
    fun send() {if(canSend)ask("Sending...") {
        api.start(email,news,g.language.effective)
        sent=true;code="";refused=false
    }}
    fun enter() {if(canEnter)ask("Signing in...",{
        if(it.message=="bad-code" || it.message=="expired") {said=WRONG_CODE;code="";refused=true}
    }) {done(api.verify(email,code))}}
    fun create() {
        val made=choice ?: return
        ask("",{ended=it.message=="expired"}) {done(api.create(made))}
    }
    private fun done(answer:JSONObject) {
        if(answer.optBoolean("made"))g.counts.add(Event.ACCOUNT)
        entered(answer.getJSONObject("account"))
    }
}
private const val WRONG_CODE="That code didn't work. Check the newest email."
internal const val NO_SERVER="Could not reach the server. Check the connection and try again."

/** The step the player is on. [above] is what a platform offers before the address (Steam). */
@Composable internal fun ColumnScope.EmailCard(g:Game,s:EmailSteps,first:Boolean=true,leave:()->Unit,above:(@Composable ColumnScope.()->Unit)?=null) {
    val tx=LocalPhrases.current
    val choice=s.choice
    if(choice!=null) {
        CardTitle(tx("Create a player?"))
        Copy(tx("No player uses")+" "+choice.address+".",Modifier.padding(top=6.dp),size=16)
        Note(tx("Already play? Go back and try the email you used before."),Modifier.padding(top=12.dp))
        Said(tx(s.said))
        CardFoot(tx("BACK"),"player-back",s::again) {FootButton(tx("CREATE PLAYER"),"player-create",enabled=!s.busy && !s.ended,onTap=s::create)}
    } else if(!s.sent) {
        CardTitle(tx("Sign in"))
        if(above!=null)above()
        Note(tx("We send a six-digit code to your email. No player ever sees your email."))
        Label(tx("Email"),Modifier.padding(top=12.dp,bottom=6.dp))
        InkField(s.email,tx("Email"),Modifier.typedFirst(g,first).semantics {contentType=ContentType.EmailAddress},type=KeyboardType.Email,done=s::send) {
            if(!s.busy)s.email=it.trim().take(254)
        }
        CheckRow(tx("Send me the newsletter"),s.news,"signin-newsletter") {if(!s.busy)s.news=it}
        Said(tx(s.said))
        CardFoot(tx("NOT NOW"),"signin-back",leave) {FootButton(tx("SEND CODE"),"signin-send",go=s.canSend,enabled=s.canSend,onTap=s::send)}
    } else {
        CardTitle(tx("Check your email"))
        // not the web's "or tap the link in the email": that link signs in the browser, not this app
        Note(tx("Enter the six-digit code sent to {0}.",s.email))
        CodeBoxes(s.code,tx("Six-digit code"),Modifier.padding(top=12.dp).typedFirst(g),done=s::enter,change=s::type)
        Said(tx(s.said),8.dp)
        if(!s.refused)Note(tx("The code works for 15 minutes."),Modifier.padding(top=6.dp))
        InlineAct(tx(if(s.refused)"Send a new code" else "Send a new one"),"signin-again",s::again)
        CardFoot(tx("BACK"),"signin-code-back",s::again) {FootButton(tx("SIGN IN"),"signin-verify",enabled=s.canEnter,onTap=s::enter)}
    }
}

// ---------- the profile ----------

/** Why a typed name will not do (the web's TYPED_WORDS, with the profile's own words for an unkind one). */
internal val nameWords=mapOf(
    "short" to "That name is too short.","long" to "That name is too long.","handle" to "A name cannot be an email or a handle.",
    "link" to "A name cannot be a link.","character" to "Use letters, numbers, spaces and ' - . & only.","letter" to "A name needs a letter.",
    "digits" to "That is a lot of numbers for a name.","punctuation" to "Put ' - . & between letters.","clean" to "Take out the extra spaces.",
    "text" to "That is not a name.","default" to "That name is the game's own.","bot" to "Only bots are bots.",
    "staff" to "That name sounds like it runs the game.","game" to "That name sounds like the game itself.",
    "house" to "That is a house pitch's name.","unavailable" to "Names cannot be checked right now. Pick one instead.",
    "off" to "Pick a name the game makes.")
internal const val UNKIND="Pick another name. That one isn't kind."
internal const val NAME_MAX=24

/** "Snow king", "Techno kubb B". */
internal fun Game.faceName(face:String,tx:Phrases):String {
    val parts=face.split('-')
    val scene=tx(sceneName(parts.first()))
    val piece=parts.getOrNull(1) ?: "king"
    val named=when(piece) {"king"->tx("{0} king",scene);"kubb"->tx("{0} kubb",scene);"baton"->tx("{0} baton",scene);else->scene}
    return named+parts.drop(2).joinToString("") {" "+it.uppercase()}
}
/** The player's card kept by the api, and what waited for it goes on. The city stays when it is not given. */
suspend fun Game.saveCard(name:String,king:String,city:JSONObject?=card.optJSONObject("city")) {
    val saved=api.send("account/card","PUT",obj("name" to name.trim(),"king" to king,"city" to (city ?: JSONObject.NULL))).getJSONObject("account")
    val go=afterCard
    accountSaved(saved)
    if(page==Page.EDIT)back()
    loadRewards()
    go?.invoke()
}

@Composable internal fun ColumnScope.EditCard(g:Game) {
    val tx=LocalPhrases.current
    val typed=g.enabled("typedNames")
    // the switches may answer with the card open: a name the game made is no longer the one to save
    var name by remember(typed) {mutableStateOf(if(typed)g.card.str("name") else g.name)}
    var king by remember {mutableStateOf(if(g.card.has("king"))g.face else "")}
    var city by remember {mutableStateOf(g.card.optJSONObject("city")?.takeIf {it.has("name")})}
    var refused by remember {mutableStateOf("")}
    var offers by remember {mutableStateOf(emptyList<String>())}
    var said by remember {mutableStateOf("")}
    var busy by remember {mutableStateOf(false)}
    val faces=remember {g.avatars()}
    val shape=remember(name,typed) {if(!typed || name.isBlank())null else g.engine.call("names.typed",obj("kind" to "player","text" to name))}
    val named=if(typed)shape?.optBoolean("ok")==true else name.isNotBlank()
    fun save() {
        if(busy || king.isEmpty())return
        if(!named) {refused=nameWords[shape?.str("why") ?: "short"] ?: UNKIND;return}
        busy=true;said="Saving..."
        g.runTask(false) {
            try {g.saveCard(if(typed)shape!!.str("text",name) else name,king,city);said=""}
            catch(e:CancellationException) {throw e}
            catch(e:Refusal) {
                val why=e.payload.str("why")
                if(e.message=="bad-name" && why.isNotEmpty()) {
                    said="";refused=nameWords[why] ?: UNKIND
                    offers=(e.payload.optJSONArray("suggestions") ?: JSONArray()).let {a->(0 until a.length()).map(a::optString)}.filter(String::isNotEmpty).take(3)
                } else said=AccountWords.of(e) ?: if(e.status==401)"You are signed out." else NO_SERVER
            } catch(_:Exception) {said=NO_SERVER}
            finally {busy=false}
        }
    }
    CardTitle(tx("Your profile"))
    Note(tx("This is what other players see."))

    Label(tx("Your name"),Modifier.padding(top=12.dp,bottom=6.dp))
    if(typed) {
        InkField(name,tx("Your name"),placeholder=tx("Type your name"),words=true,done={save()}) {name=it.take(NAME_MAX);refused="";offers=emptyList()}
        Note(tx(when {
            refused.isNotEmpty() -> refused
            shape==null -> "Your real name or a nickname. We check every name is kind."
            named -> "Looks good. It is checked when you save."
            else -> nameWords[shape.str("why")] ?: UNKIND
        }),Modifier.padding(top=6.dp).semantics {liveRegion=LiveRegionMode.Polite})
        NameOffers(offers) {name=it;refused="";offers=emptyList()}
    } else Heading(name,24)
    // the game's own names, where nothing can be typed: with them alone, or on a controller
    if(!typed || g.controls.glyphs!=null)
        Act(tx("SHUFFLE"),"card-name-shuffle",Modifier.padding(top=8.dp)) {name=g.randomName();refused="";offers=emptyList()}

    Label(tx("Your king"),Modifier.padding(top=14.dp,bottom=4.dp))
    KingRow(g,faces.map {it.str("id")},king) {king=it;if(said=="Pick a king to save.")said=""}
    Note(if(king.isEmpty())tx("{0} to pick from, swipe for more.",faces.size) else tx("{0}. {1} to pick from, swipe for more.",g.faceName(king,tx),faces.size),Modifier.padding(top=4.dp))

    CityPart(g,city,{Row(verticalAlignment=Alignment.CenterVertically) {
        Label(tx("City"));Copy(" "+tx("(you can skip it)"),size=14)
    }}) {city=it}
    Said(tx(if(said.isEmpty() && named && king.isEmpty())"Pick a king to save." else said))
    CardFoot(tx(if(g.card.length()==0)"LATER" else "BACK"),"card-back",{g.back()}) {
        FootButton(tx("SAVE"),"card-save",go=king.isNotEmpty() && named,enabled=king.isNotEmpty() && !busy) {save()}
    }
}
/** The names the api offers in place of one it refused. */
@Composable internal fun NameOffers(offers:List<String>,pick:(String)->Unit) {
    if(offers.isEmpty())return
    val tx=LocalPhrases.current
    FlowRow(Modifier.padding(top=6.dp),horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(6.dp),itemVerticalAlignment=Alignment.CenterVertically) {
        Strong(tx("Try one of these:"),size=14)
        for(offer in offers)Act(offer,"card-name-offer",Modifier) {pick(offer)}
    }
}
/** The faces in one row to swipe, or to drag with a mouse; the picked one ringed and in view. */
@Composable private fun KingRow(g:Game,faces:List<String>,picked:String,pick:(String)->Unit) {
    val tx=LocalPhrases.current
    val scroll=rememberScrollState()
    val gold=Gold
    var room by remember {mutableIntStateOf(0)}
    var at by remember {mutableIntStateOf(-1)}
    LaunchedEffect(room,at>=0) {if(room>0 && at>=0)scroll.scrollTo((at-room/2).coerceAtLeast(0))}
    Row(Modifier.fillMaxWidth().draggable(rememberDraggableState {scroll.dispatchRawDelta(-it)},Orientation.Horizontal)
        .onGloballyPositioned {room=it.size.width}.horizontalScroll(scroll).padding(2.dp,6.dp).selectableGroup(),Arrangement.spacedBy(8.dp)) {
        for(id in faces) {
            val on=id==picked
            Box(Modifier.size(56.dp).then(if(on && at<0)Modifier.onGloballyPositioned {at=(it.positionInParent().x+it.size.width/2).toInt()} else Modifier)
                .drawBehind {if(on)drawCircle(gold,size.width/2+1.dp.toPx(),style=Stroke(3.dp.toPx()))}
                .press(id="king-$id") {pick(id)}.semantics {selected=on;role=Role.RadioButton},Alignment.Center) {
                Art("Art/avatars/$id-256.png",Modifier.size(52.dp).clip(CircleShape),g.faceName(id,tx))
            }
        }
    }
}
/** The city: only an answer picked from the api's search is kept, and it can be taken off. */
@Composable internal fun CityPart(g:Game,city:JSONObject?,name:@Composable ()->Unit,top:Dp=18.dp,pick:(JSONObject?)->Unit) {
    val tx=LocalPhrases.current
    var query by remember {mutableStateOf("")}
    var places by remember {mutableStateOf(emptyList<JSONObject>())}
    var said by remember {mutableStateOf("")}
    LaunchedEffect(query) {
        delay(300)
        if(query.trim().length<2) {places=emptyList();said="";return@LaunchedEffect}
        try {
            places=g.api.send("places?q="+java.net.URLEncoder.encode(query.trim(),"UTF-8").replace("+","%20")).items("places")
            said=if(places.isEmpty())"No city by that name. Try another spelling." else ""
        } catch(e:CancellationException) {throw e}
        catch(e:Exception) {places=emptyList();said=(e as? Refusal)?.let {AccountWords.of(it)} ?: NO_SERVER}
    }
    FlowRow(Modifier.fillMaxWidth().padding(top=top),Arrangement.SpaceBetween,Arrangement.spacedBy(8.dp),itemVerticalAlignment=Alignment.CenterVertically) {
        name()
        Column {
            if(city!=null)Row(verticalAlignment=Alignment.CenterVertically) {
                Copy(cityWords(city),Modifier.weight(1f,false),size=16)
                Quiet(tx("REMOVE"),"card-city-remove",Modifier.padding(start=8.dp)) {pick(null)}
            }
            InkField(query,tx("Search for your city"),Modifier.widthIn(max=240.dp),placeholder=tx("Search for your city"),words=true) {query=it.take(80)}
        }
    }
    Said(tx(said),6.dp)
    if(places.isNotEmpty())FlowRow(Modifier.padding(top=8.dp),Arrangement.spacedBy(8.dp),Arrangement.spacedBy(8.dp)) {
        for(place in places)Box(Modifier.heightIn(min=44.dp).press(id="card-place") {pick(place);query="";places=emptyList()}.plateShadow(6,3).outline(Paper,6).padding(12.dp,8.dp),
            Alignment.Center) {Text(cityWords(place).uppercase(),fontFamily=Head,fontSize=17.sp,lineHeight=19.sp,color=Ink)}
    }
}
private fun cityWords(c:JSONObject)=PitchSocial.place(c.str("name"),c.str("region"),c.str("country"))

// ---------- asking first ----------

/** Asks before something that cannot be undone, as the web's confirm: CANCEL quiet, and the act a plain button, never marigold. */
internal fun GameCore.ask(title:String,lines:List<String>,act:String,id:String,yes:()->Unit)=show(title,foot=true) {
    val tx=LocalPhrases.current
    Heading(title,28,Modifier.semantics {heading()})
    for(line in lines)Copy(line,Modifier.padding(top=12.dp),size=16)
    CardFoot(tx("CANCEL"),"$id-no",{over=null}) {FootButton(act,"$id-yes",go=false) {over=null;yes()}}
}
