package com.throwingwood.app

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.*
import androidx.compose.ui.unit.*
import com.throwingwood.engine.*
import com.throwingwood.pitch.Pitch
import com.throwingwood.pitch.PitchSocial
import com.throwingwood.renderer.*
import org.json.JSONArray
import kotlinx.coroutines.delay
import org.json.JSONObject

import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.*
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import kotlin.math.*
import androidx.compose.foundation.shape.CircleShape

/** Whose turn the header names: the throw's side, or the side that raises or places a kubb (no throw is set up then). */
fun hudSide(need:JSONObject)=need.child("setup").str("side").ifEmpty {need.str("side")}

val Round=RoundedCornerShape(50)
/** Settings' gear, drawn: the character came from the system's emoji font on a Mac, in grey. */
@Composable internal fun Gear()=Drawing(listOf(
    "M9.671 4.136a2.34 2.34 0 0 1 4.659 0 2.34 2.34 0 0 0 3.319 1.915 2.34 2.34 0 0 1 2.33 4.033 2.34 2.34 0 0 0 0 3.831 2.34 2.34 0 0 1-2.33 4.033 2.34 2.34 0 0 0-3.319 1.915 2.34 2.34 0 0 1-4.659 0 2.34 2.34 0 0 0-3.32-1.915 2.34 2.34 0 0 1-2.33-4.033 2.34 2.34 0 0 0 0-3.831A2.34 2.34 0 0 1 6.35 6.051a2.34 2.34 0 0 0 3.319-1.915",
    "M9 12a3 3 0 1 0 6 0a3 3 0 1 0-6 0"),22.dp,weight=2.25f)
val DarkPlate:Color @Composable get()=LocalSkin.current.plate
@Composable fun HudWords(words:String, mod:Modifier) {
    val edge = with(androidx.compose.ui.platform.LocalDensity.current) { 3.5.dp.toPx() }
    Box(mod) {
        Text(words, fontFamily=Head, fontSize=19.sp, lineHeight=20.sp, color=Color.Black,
            style=TextStyle(drawStyle=Stroke(width=edge,join=StrokeJoin.Round)))
        Title(words,19,Color.White)
    }
}

/** What a thrower aims at when it is not the kubbs the plates count: " · 2 field kubbs", " · at the king". */
/** What Practice's baton or kubb goes at (the web's railCount). */
private fun practised(state:JSONObject,tx:Phrases):String {
    val at=state.child("aim").child("rail").str("r1")
    val n=at.removePrefix("BASE ").takeIf {it!=at}?.toIntOrNull()
    if(n!=null)return tx("{0} BASE {1}",n,tx(if(n==1)"KUBB" else "KUBBS"))
    if(Regex("""\d+\.\d M""").matches(at))return tx("LANDING {0}",at)
    return aimed(state,tx).removePrefix(" · ").ifEmpty {at}
}
/** Practice's buttons: BATONS and KUBBS joined, the one thrown pressed, and RESET (the web's tray). */
@Composable private fun PracticeTray(s:Session) {
    val tx=LocalPhrases.current
    val drill=s.need.optBoolean("drill")
    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        Row(Modifier.plateShadow()) {
            listOf("Batons","Kubbs").forEachIndexed {i,t->
                val on=drill==(i==1)
                val shape=if(i==0)RoundedCornerShape(topStart=10.dp,bottomStart=10.dp) else RoundedCornerShape(topEnd=10.dp,bottomEnd=10.dp)
                Box(Modifier.height(44.dp).background(if(on)Ink else Paper,shape).border(3.dp,Ink,shape).semantics {selected=on}
                    .woodClick {if(!on)s.aim("setDrill",obj("on" to (i==1)))}.padding(horizontal=12.dp),Alignment.Center) {Title(tx(t),16,if(on)Paper else Ink)}
            }
        }
        Box(Modifier.height(44.dp).plateShadow().outline(Paper).woodClick {s.aim("reset")}.padding(horizontal=12.dp),Alignment.Center) {Title(tx("Reset"),16)}
    }
}
private fun aimed(state:JSONObject,tx:Phrases):String {
    val at=state.child("aim").child("rail").str("r1")
    if(at=="KING")return " · "+tx("AT THE KING")
    val n=at.removePrefix("FIELD ").takeIf {it!=at}?.toIntOrNull() ?: return ""
    return " · "+tx("{0} FIELD {1}",n,tx(if(n==1)"KUBB" else "KUBBS"))
}
@NonSkippableComposable
/** Under the turn: a side that has resigned while it waits for its turn, else the player whose
 *  turn it is and who has gone, in the web's words (its src/net/away-words.js). */
/** What a page with no place in the match is told as it opens on it (the web's watchingLine). */
internal fun watchingLine(room:Pitch,tx:Phrases):String? = when {
    !room.watching -> null
    room.observer -> tx("YOU ARE WATCHING THIS MATCH.")
    room.many -> tx("THE RACE IS ON: YOU ARE WATCHING. YOU ARE IN THE NEXT ONE.")
    else -> tx("THE MATCH IS UNDER WAY: YOU ARE WATCHING. PICK A SIDE FOR THE NEXT ONE.")
}
/** How long it stands. */
private const val WATCH_NOTE_MS=7_000L
/** It, for a moment only, and never over a finished game. */
@Composable internal fun openingNote(g:Game,room:Pitch?):String? {
    var opening by remember(room,room?.n) {mutableStateOf(true)}
    LaunchedEffect(room,room?.n) {delay(WATCH_NOTE_MS);opening=false}
    return if(opening && room!=null && g.session.mode==Session.Mode.ONLINE && g.session.kind!="over")watchingLine(room,LocalPhrases.current) else null
}
@Composable internal fun OpeningNote(line:String)=
    Box(Modifier.outline(Paper,4,2).padding(11.dp,5.dp).semantics { liveRegion=LiveRegionMode.Polite }) {
        Text(line,fontFamily=Body,fontSize=14.sp,lineHeight=18.sp,letterSpacing=.7.sp,fontWeight=androidx.compose.ui.text.font.FontWeight.ExtraBold,
            textAlign=androidx.compose.ui.text.style.TextAlign.Center,color=Ink)
    }
fun waitingLine(room:Pitch,need:JSONObject,tx:Phrases):String? {
    val side=need.str("resignPending")
    if(side.isNotEmpty()) {
        if(room.playingSide==side && room.match.child("players").items(side).size<=1)
            return tx("YOU RESIGNED. THE GAME ENDS ON YOUR TURN.")
        val team=need.child("teams").str(side).ifBlank { tx(if(side=="A")"Team A" else "Team B") }
        return tx("{0} RESIGNED. THE GAME ENDS ON THEIR TURN.",team.uppercase())
    }
    val away=room.away ?: return null
    // a mode's turn is its player's alone
    if(room.modePitch)return tx("{0} is away. It is their turn: it keeps for a week.",away.name)
    val act=tx(when(away.kind) { "throw" -> "THROW"; "raise" -> "RAISE"; "punish" -> "PLACE"; else -> "PLAY" })
    val actor=away.actor
    return tx("{0} IS AWAY.",away.name.uppercase())+" "+when {
        actor==null -> tx("WAITING FOR THEM TO COME BACK.")
        away.mine -> tx("YOU {0} FOR THEM.",act)
        else -> tx("{0} {1}S FOR THEM.",actor.uppercase(),act)
    }
}
/** Whose turn it is on a shared pitch, and whether it is this player's (the web's whoWords). */
internal fun turnWords(room:Pitch,need:JSONObject,tx:Phrases):Pair<String,Boolean>? {
    val turn=room.turn ?: return null
    val up=turn.name.uppercase(tx.locale)
    fun team(side:String)=need.child("teams").str(side).ifBlank {tx("Team {0}",side)}.uppercase(tx.locale)
    return when {
        turn.kind=="togo" -> if(turn.mine)tx("YOUR THROW TO GO") to true
            else turn.owe.takeIf {it.isNotEmpty()}?.let {tx("WAITING FOR {0}",it.joinToString(tx(" AND "),transform=::team)) to false}
        turn.bot!=null -> tx("{0} THROWS",turn.bot!!.uppercase(tx.locale)) to false
        turn.cpu -> tx("COMPUTER THROWS") to false
        turn.kind=="throw" -> if(!turn.mine)tx("{0} THROWS",up) to false
            else if(turn.owner.isNotEmpty())tx("YOUR THROW FOR {0}",turn.owner.uppercase(tx.locale)) to true else tx("YOUR THROW") to true
        else -> {
            val choice=turn.kind=="variant" && Placement.of(need)==null
            if(turn.mine)tx(if(choice)"YOUR CHOICE" else if(turn.kind=="raise")"YOUR RAISE" else "PLACE YOUR KUBB") to true
            else (if(turn.many)team(need.str("side")) else up)+" "+tx(if(choice)"IS CHOOSING" else if(turn.kind=="raise")"RAISES" else "PLACES A KUBB") to false
        }
    }
}
/** Who acts in a replay, as the web's player says it. */
private fun replayTurn(s:Session,thrower:String,a:String,b:String,tx:Phrases):Pair<String,Boolean>? {
    val team=(if(s.need.str("side")=="B")b else a).uppercase(tx.locale)
    return when {
        s.gameMode.race || s.kind=="over" -> null
        s.kind=="throw" -> tx("{0} THROWS",thrower.uppercase(tx.locale)) to false
        s.kind=="raise" -> tx("{0} RAISES",team) to false
        s.kind=="punish" -> tx("{0} PLACES A KUBB",team) to false
        else -> null
    }
}
@Composable fun Score(g:Game,mod:Modifier,wide:Boolean,aiming:Boolean,cue:@Composable ()->Unit={}) {
    val tx=LocalPhrases.current
    val skin=LocalSkin.current
    val Ink=Ink
    val s=g.session;g.revision
    val n=s.need
    val setup=n.child("setup")
    val practice=s.mode==Session.Mode.PRACTICE
    val solo=s.mode==Session.Mode.BACKYARD
    val opponent=s.computer ?: g.backyard.b.first()
    val names=n.child("teams")
    val red=mustFallFirst(n)
    val phase=s.stroke.phase
    val watch=s.mode==Session.Mode.WATCH
    val race=s.gameMode.race
    val replayBot=if(s.mode==Session.Mode.REPLAY) g.replayBot() else null
    // a bot's side by its level ("Club Bot"), in a match, on a pitch and in a replay, as the web's
    val level=if(solo)opponent else replayBot ?: g.pitch?.takeIf { s.mode==Session.Mode.ONLINE }?.computerLevel
    val left=s.leftSide
    val right=if(left=="A")"B" else "A"
    val sides=if(practice)emptyMap() else listOf("A","B").associateWith {g.sideLook(it,level,tx)}
    val first=sides["A"]?.first ?: ""
    val other=sides["B"]?.first ?: ""
    // the thrower, as the iPhone's header names it: a bot partner by its level, and in a side of several
    // the one who throws, not the side
    val thrower=setup.optJSONObject("thrower")
    val up=hudSide(n)
    val room0=g.pitch?.takeIf {s.mode==Session.Mode.ONLINE}
    // (a replay has no players of its own to count: somebody not of their side's name throws for it)
    val several=(room0?.match?.child("players")?.items(up)?.size ?: 0)>1 ||
        s.mode==Session.Mode.REPLAY && thrower?.str("name").orEmpty().let {it.isNotBlank() && it!=n.child("teams").str(up)}
    val me=if(!watch && thrower?.optBoolean("cpu")==true) tx.botName(thrower.str("name"),thrower.str("level","club"))
        else if(several && s.kind=="throw")thrower?.str("name").orEmpty().ifBlank {n.child("teams").str(up)}
        else if(room0!=null)shownSide(n.child("teams").str(up),level,tx) else sides[up]?.first ?: first
    // a throw level other than Standard is said, as the web's header does
    val swing=when(if(s.kind=="togo")n.child("throwers").child(n.str("side")).str("throw") else if(s.kind=="throw")thrower?.str("throw") else null) {"easy"->" · "+tx("Easy throw");"hard"->" · "+tx("Hard throw");else->""}
    // the name as it is written, and what they are at in capitals after it
    val named:String?=when {
        s.lesson || practice -> tx("Practice")
        s.kind=="over" -> null
        // only somebody whose own baton is next is named at the throw for first: both sides throw it
        s.kind=="togo" -> if(n.str("side").isEmpty() || room0!=null && !s.ready)null
            else n.child("throwers").child(n.str("side")).str("name").takeIf {room0!=null && it.isNotBlank()} ?: me
        else -> me
    }
    val line=when {
        s.lesson -> messages()(if(s.guided)"timedHand.guided" else "timedHand.field")
        practice -> listOf(tx(if(n.optBoolean("drill"))"Kubbs" else "Batons"),practised(s.state,tx)).filter(String::isNotEmpty).joinToString(" · ")
        s.kind=="over" -> tx("Game over")
        s.kind=="togo" -> tx(if(n.optBoolean("again"))"Throw to go again" else "Throw to go")+swing
        s.kind=="throw" -> tx("{0} · Turn {1} · {2} {3} of {4}","",n.optInt("turn"),tx(if(setup.optBoolean("rethrow"))"Rethrow" else setup.str("projectile","baton")),setup.optInt("n"),setup.optInt("of")).trimStart(' ','·')+aimed(s.state,tx)+swing
        else -> tx(s.kind)
    }
    ClearOfBars(g)
    // a wide screen's map stands at the top left, with everything else beside it
    val beside=wide && s.kind!="over" && s.free.lens==null
    val window=with(LocalDensity.current) {LocalWindowInfo.current.containerSize.let {it.width.toDp() to it.height.toDp()}}
    val low=wide && window.second<=500.dp
    // an upright tablet's plate is no wider than the web's, with MENU right beside it
    val broad=!wide && window.first>=600.dp
    // the pitch seen close, to raise or to place a kubb, has no map and no turn over it
    val still=s.raise.lifting || !s.busy && (s.kind=="raise" || s.kind=="punish" || s.placing)
    Row(mod,Arrangement.spacedBy(12.dp)) {
    // no map of a lane somebody else throws in: it goes from one to the next
    if(beside && s.watched==null)if(still)Spacer(Modifier.width(mapWidth())) else PitchMap(s,mapWidth(),red)
    val inset=with(LocalDensity.current) {if(beside && s.watched==null)(mapWidth()+12.dp).roundToPx() else 0}
    Column((if(beside)Modifier.weight(1f) else Modifier.fillMaxWidth()).onSizeChanged {g.headerWords=IntOffset(inset,it.height)},Arrangement.spacedBy(9.dp)) {
        Row(Modifier.fillMaxWidth(),Arrangement.spacedBy(8.dp),if(s.baseball)Alignment.Top else Alignment.CenterVertically) {
            if(s.baseball)LineScore(g,Modifier.weight(1f,fill=!wide && !broad).widthIn(max=330.dp))
            // a wide window's plate is as wide as a phone's; a mode's score takes what it needs
            // a race has its own words over the pitch (RaceHud): MENU at the edge of an upright screen, by the
            // map on a wide one, with the clock's or the rivals' place kept beside it on a phone held sideways
            else if(race)Spacer(when {
                !wide -> Modifier.weight(1f)
                low -> Modifier.width(if(s.variant.isMany)min(340.dp,mapWidth()*5) else 116.dp)
                else -> Modifier
            })
            else Row((if(practice && wide)Modifier else Modifier.weight(1f,fill=!wide && !broad)).then(if(wide || broad)Modifier.width(330.dp) else Modifier)
                .plateShadow().outline(Paper).padding(9.dp,11.dp),Arrangement.spacedBy(6.dp),Alignment.CenterVertically) {
                if(practice) {
                    WhoFace(if(g.signed)Who("Art/avatars/${g.face}-256.png") else Who.GUEST,39.dp,Gold)
                    Heading(tx("Practice"),16,Modifier.weight(1f))
                } else {
                    // this player's own side at the left, each in its own colour whichever side it stands
                    val hues=mapOf("A" to Gold,"B" to Lilac)
                    fun hue(k:String)=hues.getValue(k)
                    WhoFace(sides.getValue(left).second,39.dp,hue(left))
                    Team(sides.getValue(left).first,n.child("standing").optInt(left,5),hue(left),Modifier.weight(1f))
                    Title(tx("vs"),13)
                    Team(sides.getValue(right).first,n.child("standing").optInt(right,5),hue(right),Modifier.weight(1f),true)
                    WhoFace(sides.getValue(right).second,39.dp,hue(right))
                }
            }
            Box { Box(Modifier.onGloballyPositioned {val at=it.positionInRoot();g.strip=IntSize((at.x+it.size.width).toInt(),(at.y+it.size.height).toInt())}.size(48.dp).plateShadow(24).outline(Paper,24).woodClick {g.push(Page.MENU)}.semantics{contentDescription=tx("Menu")},Alignment.Center){
                Canvas(Modifier.size(18.dp)){ for(i in 1..3)drawLine(Ink,Offset(0f,size.height*i/4),Offset(size.width,size.height*i/4),2.7.dp.toPx()) }
            }
                g.controls.mark("Esc") {it.menu}?.let {KeyCap(it,Modifier.align(Alignment.Center).wrapContentSize(unbounded=true).offset(20.dp,(-19).dp))}
            }
            // on a wide window there is room beside MENU for the camera's key, while nothing is said there
            if(wide && !low && s.verdict==null && s.cue==null)g.controls.mark("V") {it.north}?.let {key->
                Row(Modifier.padding(start=14.dp).background(Paper,Round).border(2.dp,Ink,Round).padding(12.dp,5.dp),
                    Arrangement.spacedBy(8.dp),Alignment.CenterVertically) {
                    KeyFace(key) {Strong(key,size=15)};Strong(tx("VIEW"),size=15)
                }
            }
            if(practice && aiming && !s.lesson && wide && !low) {
                Spacer(Modifier.weight(1f))
                Box(Modifier.onGloballyPositioned {g.tray=it.positionInRoot().x.toInt()}) {PracticeTray(s)}
            }
        }
        if(s.kind=="over")return@Column
        val room=g.pitch
        val lost=if(s.mode==Session.Mode.ONLINE && !s.busy && s.kind=="togo")room?.lostOpening(n) else null
        if(room!=null && lost!=null) {
            val game=room.n
            val round=n.optInt("round")
            Column(Modifier.outline(Paper).padding(12.dp),Arrangement.spacedBy(8.dp)) {
                Title(tx("Opening throw lost"),20)
                Copy(tx("The other team wins this match."))
                Line {
                    Act(tx("Resign"),mod=Modifier.weight(1f),color=Gold) {
                        if(g.pitch===room && room.n==game && s.need.optInt("round")==round &&
                            !s.busy && room.lostOpening(s.need)==lost) {
                            s.act(obj("type" to "resign","side" to lost))
                        }
                    }
                    Quiet(tx("Home")){g.home()}
                }
            }
            return@Column
        }
        if(room!=null && room.modePitch && !room.race && room.live && room.playingSide!=null &&
            s.mode==Session.Mode.ONLINE && !s.busy && s.kind in listOf("togo","throw","variant")) {
            WeekChoice(g,room)
        }
        if(s.baseball) {
            DisposableEffect(g) {onDispose {g.drawing.board=0f}}
            Column(Modifier.onGloballyPositioned {
                val foot=it.positionInRoot().y+it.size.height
                if(foot!=g.drawing.board) {g.drawing.board=foot;s.changed()}
            },Arrangement.spacedBy(9.dp)) {BaseballPills(g)}
        }
        val turn=if(s.mode==Session.Mode.REPLAY)replayTurn(s,me,first,other,tx)
            else if(room!=null && s.mode==Session.Mode.ONLINE && !s.busy && !race)turnWords(room,n,tx)
            else if(s.local && !s.busy && s.kind=="variant" && s.hand==null && !race)tx("YOUR CHOICE") to true else null
        // Baseball's lines above already say the turn, so its pill stands alone: beside the map,
        // which would move down and up again with each slow motion under a row of its own
        // (one row, and a second only when they do not fit: the web's .strip-label)
        val status:@Composable ()->Unit={if(!race)FlowRow(if(wide || broad)Modifier.widthIn(max=386.dp) else Modifier,Arrangement.spacedBy(6.dp),Arrangement.spacedBy(6.dp)) {
            val pill=if(s.slow)"SLOW MOTION" else if(turn!=null)turn.first else if(watch || s.isCpu)"WATCH" else ""
            val mine=s.slow || turn?.second!=false
            if(pill.isNotEmpty())Row(Modifier.background(if(mine)Gold else Paper,Round).padding(11.dp,4.dp),Arrangement.spacedBy(5.dp),Alignment.CenterVertically) {
                if(!mine && room0!=null)g.turnWho(room0,owner=false)?.let {WhoFace(it,20.dp)}
                Title(tx(pill),15,if(mine)skin.onGold else Ink)
            }
            if(!s.baseball && !still)Box(Modifier.background(if(skin.dark)Ink else DarkPlate,Round).padding(11.dp,4.dp)){
                Row(horizontalArrangement=Arrangement.spacedBy(5.dp),verticalAlignment=Alignment.CenterVertically) {
                    if(named!=null && room0!=null)g.turnWho(room0,owner=true)?.let {WhoFace(it,22.dp)}
                    Text(listOfNotNull(named,line.uppercase(tx.locale)).joinToString(" · "),fontFamily=Head,fontSize=15.sp,lineHeight=16.sp,color=if(skin.dark)Paper else skin.plateText)
                }
        } }}
        if(!s.baseball)status()
        // the map, and the throw's verdict, under King Race's clock and lanes
        if(race && !wide && !s.variant.isMany)Spacer(Modifier.height((raceClock(window.first)+8).dp))
        if(s.observed && window.second>window.first && !s.variant.isMany)ViewButton()
        val waits=if(room!=null && s.mode==Session.Mode.ONLINE)waitingLine(room,n,tx)
            else if(solo && s.kind=="togo" && n.str("resignPending").isNotEmpty())tx("YOU RESIGNED. THE GAME ENDS ON YOUR TURN.") else null
        val note=waits ?: if(room?.many==true)null else openingNote(g,room)
        if(wide)note?.let {OpeningNote(it)}
        var rowTop by remember {mutableIntStateOf(0)}
        DisposableEffect(g) {onDispose {g.wordsFoot=null}}
        // the faces of who watches stand under these words: still while the hand swings, its cue beside them
        val faces=!wide && room!=null && s.mode==Session.Mode.ONLINE && PitchSocial.watchers(room.members,room.you).isNotEmpty()
        val above=with(LocalDensity.current) {9.dp.roundToPx()}
        Row(Modifier.fillMaxWidth().onPlaced {rowTop=it.positionInParent().y.roundToInt()},Arrangement.SpaceBetween) {
            Column(Modifier.weight(1f).onGloballyPositioned {
                if(wide)g.wordsFoot=null else if(phase==TimedThrow.Phase.THROW)g.wordsFoot=rowTop+if(it.size.height>0)it.size.height else -above
            },Arrangement.spacedBy(6.dp)) {
                // beside the map, which stays where it is
                if(!wide)note?.let {OpeningNote(it)}
                // beside the map, and nothing moves down for it
                if(aiming && !wide)Box(Modifier.fillMaxWidth().height(0.dp).wrapContentHeight(Alignment.Top,true).padding(end=8.dp),Alignment.TopEnd) {AdvLine(s)}
                if(s.baseball)status()
                if(practice && aiming && !s.lesson && !(wide && !low))PracticeTray(s)
                // (a throw's words stand under the race, never on it)
                if(race && !wide)Spacer(Modifier.height(if(s.variant.isMany)172.dp else 74.dp))
                if(!wide)Box(Modifier.fillMaxWidth().padding(start=if(faces)60.dp else 0.dp,end=8.dp),Alignment.TopCenter) {cue()}
                val verdict=s.verdict
                // clear of THROWER'S VIEW, which stands here while the bots are watched
                if(verdict!=null && !wide && s.mode==Session.Mode.WATCH)Spacer(Modifier.height(50.dp))
                // and under the advantage line's words, where they show (the web's verdictBox)
                if(verdict!=null && !wide && aiming && s.state.child("aim").str("advText").isNotEmpty())Spacer(Modifier.height(24.dp))
                if(verdict!=null && !wide)Verdicts(g,false,Modifier.fillMaxWidth().padding(end=8.dp))
                if(!wide && g.onScreen==Page.BOARD)TurnCard(g,Modifier.fillMaxWidth().padding(end=8.dp))
                if(aiming && !wide && !s.usesHand && verdict==null && !(race && (s.variant.isMany || window.first<400.dp))) FixedType {
                    TimedThrow.Phase.entries.forEachIndexed {i,step->
                        Row(Modifier.height(30.dp).outline(if(step==phase)Gold else Paper.copy(.5f),20).padding(start=4.dp,end=10.dp),
                            Arrangement.spacedBy(6.dp),Alignment.CenterVertically){
                            Box(Modifier.size(21.dp).background(if(step==phase)skin.onGold else Ink,CircleShape),Alignment.Center){Title((i+1).toString(),14,if(step==phase)Gold else Paper)}
                            Title(s.stepLabel(step),15,if(step==phase)skin.onGold else Ink)
                        }
                    }
                }
                if(aiming && verdict==null) {
                    val wind=s.state.child("aim").child("wind").str("text")
                    if(wind.isNotBlank())Strong(tx.wind(wind),Modifier.outline(Paper,6,2).padding(6.dp),14)
                }
                // what was refused; a throw's own word goes with its verdict
                val msg=g.pitch?.status?.ifBlank {null} ?: s.notice.takeIf {it.isNotEmpty() && it!=s.stroke.message && it!=n.child("last").str("short")}
                if(msg!=null && verdict==null && (!s.watchedWide || s.observed))Box(Modifier.background(DarkPlate,Round).padding(10.dp,5.dp)){Title(tx.verdict(msg),17,skin.plateText)}
            }
            if(!wide && !still && s.watched==null && s.free.lens==null) PitchMap(s,mapWidth(),red)
        }
    }
    }
}
@Composable private fun Team(name:String,n:Int,color:Color,mod:Modifier,end:Boolean=false){
    Column(mod,horizontalAlignment=if(end)Alignment.End else Alignment.Start) {
        Text(name,fontFamily=Head,fontSize=16.sp,maxLines=1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        // every kubb that stands in that half: a field kubb is one more, and they stand closer
        val all=maxOf(5,n)
        Row(horizontalArrangement=Arrangement.spacedBy(if(all>5)2.dp else 3.dp)) {
            // a share each at most: on a narrow phone a kubb shrinks and none is cut off
            repeat(all){Box(Modifier.weight(1f,fill=false).size(if(all>5)7.dp else 10.dp,10.dp).outline(if(it<n)color else Paper,1))}
        }
    }
}
@NonSkippableComposable
@Composable fun Meter(s:Session,mod:Modifier,left:Boolean,watching:Boolean,distance:String,angle:()->Double) {
    val tx=LocalPhrases.current
    val Ink=Ink
    val d=s.state.child("dial")
    val swing=if(watching)distance=="RELEASE" || d.str("phase")=="swinging" else s.stroke.phase!=TimedThrow.Phase.POWER
    BoxWithConstraints(mod){
        // LinearMeter's channel, frame, shadow and cap in iPhone points.
        val body=minOf(88.dp,maxWidth*.92f)
        val x=if(left) body*.35f else maxWidth-body*.425f
        val home=(maxHeight-body*.075f)*.5f
        val travel=(maxHeight-body*.815f).coerceAtLeast(1.dp)
        Canvas(Modifier.fillMaxSize()) {
            val cx=x.toPx()
            fun y(a:Double)=home.toPx()-travel.toPx()*a.toFloat()/360f
            val white=Color.White.copy(if(watching).55f else .96f)
            fun mark(at:Double,w:Float,color:Color=white) {
                val r=w.dp.toPx()
                drawLine(color,Offset(cx-r,y(at)),Offset(cx+r,y(at)),2.dp.toPx())
            }
            val topEnd = min(180.0,d.num("releaseHi",90.0)+50)
            val back = if (swing) s.stroke.armed else -angle()
            val foot = -min(180.0,max(d.num("powerHi",120.0),back)+20)
            drawLine(white.copy(.45f),Offset(cx,y(topEnd)),Offset(cx,y(foot)),6.dp.toPx(),StrokeCap.Round)
            mark(0.0,14f)
            val lo=d.num("powerLo")
            val hi=d.num("powerHi")
            val count=max(2,((y(-hi)-y(-lo))/5.dp.toPx()).roundToInt())
            for(i in 0..count)mark(-lo-(hi-lo)*i/count,if(i==0||i==count)21f else 14f,if(back>=lo)white else white.copy(.72f))
            val top=y(d.num("releaseHi"))
            drawRoundRect(if(s.scene=="bw")white else Color(0xffffd23f),Offset(cx-15.dp.toPx(),top),Size(30.dp.toPx(),y(d.num("releaseLo"))-top),CornerRadius(3.dp.toPx()))
            if(swing)mark(-s.stroke.armed,17f)
            val knob=Offset(cx,y(angle()))
            if(swing)drawCircle(white,14.dp.toPx(),knob) else drawCircle(white,12.dp.toPx(),knob,style=Stroke(4.dp.toPx()))
            drawCircle(Ink,14.dp.toPx(),knob,style=Stroke(1.5.dp.toPx()))
            if(!swing) drawCircle(Ink,10.dp.toPx(),knob,style=Stroke(1.dp.toPx()))
        }
        HudWords(if(watching)tx(distance) else distance,Modifier.wrapContentWidth(unbounded=true).layout { measurable, constraints ->
            val label=measurable.measure(constraints)
            layout(label.width,label.height) {
                val dx=if(left) 38.dp.roundToPx() else -38.dp.roundToPx()-label.width
                label.place(x.roundToPx()+dx,(home.toPx()-travel.toPx()*angle()/360-label.height/2).roundToInt())
            }
        })
    }
}

@NonSkippableComposable
@Composable fun Speed(g:Game) {
    val tx=LocalPhrases.current
    val s=g.session
    // "1x" as the iPhone writes it: the display face has no ×
    val faster={s.speed=if(s.speed==4)1 else s.speed*2;s.pace=s.speed;g.persist();g.revision++}
    Act("${s.speed}x","speed",Modifier.clearAndSetSemantics {contentDescription=tx("Speed {0} times",s.speed);role=Role.Button
        onClick {faster();true}}){faster()}
}
