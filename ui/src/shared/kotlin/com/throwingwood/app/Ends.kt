package com.throwingwood.app

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import com.throwingwood.engine.*
import com.throwingwood.pitch.*
import org.json.JSONObject

/** A finished game's card, by its mode: the web's `end-card.js` and each mode's own page. [share] is a
 *  platform's own way to share, or null, and [follow] its FOLLOW beside a pitch's name. */
@Composable internal fun GameEnd(g:Game,share:(()->Unit)?,follow:@Composable (String)->Unit={}) {
    when {
        g.session.mode==com.throwingwood.renderer.Session.Mode.WATCH -> BotsEnd(g,Modifier.safeDrawingPadding())
        g.session.baseball -> BaseballEnd(g)
        g.session.gameMode.race -> RaceEnd(g)
        g.session.power -> PowerEnd(g)
        else -> KubbEnd(g,share,follow)
    }
}

/** The side this device played: null for somebody watching. */
private val Game.endSide get()=if(pitch==null)"A" else pitch?.playingSide

@Composable private fun KubbEnd(g:Game,share:(()->Unit)?,follow:@Composable (String)->Unit) {
    g.revision
    val tx=LocalPhrases.current
    val pitch=g.pitch
    val s=g.session
    val need=s.need
    val winner=s.winner
    val me=g.endSide
    val players=pitch?.match?.child("players")
    val bot=if(pitch==null)g.backyard.b.first() else pitch.computerLevel
    fun name(side:String):String {
        if(side==me)return tx("You")
        val team=need.child("teams").str(side,tx("Team {0}",side))
        if(team=="Computer")return shownSide(team,bot,tx)
        return players?.items(side)?.singleOrNull()?.str("name",team) ?: team
    }
    fun faces(side:String)=when {
        pitch==null -> {
            val levels=if(side=="A")g.backyard.a else g.backyard.b
            (if(side=="A")listOf(if(g.signed)Who("Art/avatars/${g.face}-256.png") else Who.GUEST) else emptyList())+levels.map(Who::bot)
        }
        need.child("teams").str(side)=="Computer" -> listOf(Who.bot(bot))
        else -> players?.items(side).orEmpty().map {person->
            val id=person.str("id")
            when {
                person.optBoolean("cpu") || person.str("name").endsWith(" Bot") -> Who.bot(person.str("level","club"))
                else -> g.memberWho(pitch,id)
            }
        }
    }
    val title=when(winner) {
        "" -> tx("Game over")
        me -> tx("You win!")
        else -> tx("{0} wins",name(winner))
    }
    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal=8.dp),Alignment.Center) {
        // the score and MENU stay above the card where there is room for both
        val tall=maxHeight>maxWidth
        Column(Modifier.padding(top=if(tall)100.dp else 6.dp,bottom=10.dp).widthIn(max=440.dp).fillMaxWidth().appear().plateShadow(14,6).outline(Paper,14)
            .pointerInput(Unit) {detectTapGestures {}}.verticalScroll(rememberScrollState()).padding(18.dp),Arrangement.spacedBy(12.dp)) {
            Column(horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(10.dp)) {
                Line {
                    Strong(if(pitch==null)tx("Backyard") else if(g.detail.optBoolean("quick"))"${tx(LobbyWords.QUICK)} · ${tx(LobbyWords.QUICK_LINE)}"
                        else g.detail.label(tx),Modifier.weight(1f),15,Muted)
                    if(pitch!=null && PitchSocial.followAtEnd(g.signed,g.detail,pitch.code))follow(pitch.code)
                    if(g.signed && g.enabled("emotes"))Box(Modifier.size(48.dp).press(id="emotes") {g.push(Page.PICK)}.clip(CircleShape)
                        .background(Paper).border(3.dp,Ink,CircleShape),Alignment.Center) {Art("emotes.png",Modifier.size(32.dp,29.dp),tx("Emotes"))}
                }
                PopTitle(title.uppercase(),46,Modifier.fillMaxWidth(),TextAlign.Center)
                val shown=(if(winner.isEmpty())listOf("A","B") else listOf(winner)).flatMap {side->faces(side).map {it to name(side)}}
                val how=endSentence(need,tx,me,::name)
                val row:@Composable ()->Unit={
                    Row(horizontalArrangement=Arrangement.spacedBy((-12).dp)) {
                        for((face,who) in shown)Art(face.art,Modifier.size(48.dp).then(if(face.guest)Modifier.greyed() else Modifier).border(3.dp,Gold,CircleShape).clip(CircleShape),who)
                    }
                }
                // four faces and more leave the sentence no room beside them
                if(shown.size>3) {
                    row()
                    Text(how,fontFamily=Head,fontSize=19.sp,lineHeight=22.sp,textAlign=TextAlign.Center,color=Ink)
                } else Row(horizontalArrangement=Arrangement.spacedBy(12.dp),verticalAlignment=Alignment.CenterVertically) {
                    row()
                    Text(how,Modifier.weight(1f,false),fontFamily=Head,fontSize=19.sp,lineHeight=22.sp,color=Ink)
                }
                if(pitch?.observer==true)Copy(tx("The players start the next game."),color=Muted)
            }
            if(g.prize.optInt("amount")>0 && MatchEnd.showPrize(g.enabled("chips"),g.prize.optBoolean("preview",g.chips.optBoolean("preview"))))
                Row(Modifier.fillMaxWidth().outline(Color(0xffecd09d),10).padding(start=10.dp,end=14.dp,top=8.dp,bottom=8.dp),Arrangement.spacedBy(10.dp),Alignment.CenterVertically) {
                    Chip(40.dp)
                    Text(tx.chips(g.prize.optInt("amount")),Modifier.weight(1f),fontFamily=Head,fontSize=21.sp,color=Color(0xff16130f))
                    Strong(tx.count(g.prize.optInt("balance")),size=14,color=Color(0xff16130f))
                }
            val earned=g.newBadges
            if(earned.isNotEmpty())EarnedCard(earned.map {b->EarnedBadge(b.name,b.level) {BadgeImage(g,b.id,b.level,Modifier.size(60.dp))}})
            GuestStrip(g)
            Column(verticalArrangement=Arrangement.spacedBy(10.dp)) {
                val back=pitch?.let {obj("n" to it.n,"win" to winner)}
                if(pitch==null)BigGo(tx("Play again"),"play-again") {g.again()}
                else if(!pitch.observer)BigGo(tx("Play again"),"play-again") {pitch.edit("backToLobby",back!!.put("again",true))}
                val pair=buildList<Triple<String,String,()->Unit>> {
                    if(pitch==null)add(Triple(tx("Replay"),"replay") {g.runTask {g.replayLocal(s.track)}})
                    else if(pitch.replay!=null)add(Triple(tx("Replay"),"replay") {g.runTask {g.replayPitch()}})
                    share?.let {add(Triple(tx("Share"),"share",it))}
                    if(pitch!=null && !pitch.observer)add(Triple(tx("Lobby"),"lobby") {pitch.edit("backToLobby",back!!)})
                }
                val other=pitch!=null && g.moving!==pitch && g.transferChoices(pitch).isNotEmpty()
                val ways=if(other)pair+Triple(tx("Something else"),"take-everyone",{if(!g.busy)g.elseCard(pitch!!)}) else pair
                // four stand two by two, as the web's do
                for(row in ways.chunked(if(ways.size==4)2 else 3))Line {for((t,id,go) in row)Act(t,id,Modifier.weight(1f)) {go()}}
                if(pitch!=null && g.moving===pitch)TransferPicker(g,pitch)
                Act(tx("Home"),"home",back=true) {g.home()}
            }
        }
    }
}

internal class EarnedBadge(val name:String,val level:String,val coin:@Composable ()->Unit)
/** The badge levels a game brought: how many, and each with its name and level. */
@Composable internal fun EarnedCard(earned:List<EarnedBadge>) {
    val tx=LocalPhrases.current
    Column(Modifier.fillMaxWidth().outline(LocalSkin.current.field,10).padding(14.dp,10.dp),Arrangement.spacedBy(8.dp)) {
        Line {
            Strong(tx("New badge levels"),Modifier.weight(1f),15,Muted)
            Copy(earned.size.toString(),size=14,color=Muted)
        }
        Row(Modifier.align(Alignment.CenterHorizontally).horizontalScroll(rememberScrollState()),Arrangement.spacedBy(10.dp)) {
            // as wide as its longest word, so none is cut in two ("All-rounder" is one word: its hyphen does not break)
            for(badge in earned)Column(Modifier.widthIn(min=72.dp).width(IntrinsicSize.Min),Arrangement.spacedBy(3.dp),Alignment.CenterHorizontally) {
                badge.coin()
                Text(tx(badge.name).replace('-','\u2011'),fontFamily=Body,fontWeight=FontWeight.Bold,fontSize=14.sp,lineHeight=17.sp,textAlign=TextAlign.Center,color=Ink)
                Copy(if(badge.level=="one")tx("Earned") else tx.level(badge.level),size=14,color=Muted)
            }
        }
    }
}
/** What a mode's game paid. */
@Composable internal fun PaidCard(words:String)=Row(Modifier.outline(Color(0xffecd09d),10).padding(start=12.dp,end=16.dp,top=6.dp,bottom=6.dp),
    Arrangement.spacedBy(10.dp),Alignment.CenterVertically) {
    Chip(40.dp)
    Text(words,fontFamily=Head,fontSize=21.sp,color=Color(0xff16130f))
}

/** Who won, what each side earned and spent, and the move that did the most (the web's modes/power/pages.js). */
@Composable private fun PowerEnd(g:Game) {
    g.revision
    val tx=LocalPhrases.current
    val s=g.session
    val need=s.need
    val room=g.pitch
    val me=g.endSide
    val won=s.winner
    val title=when(won) {"" -> tx("Game over");me -> tx("You win");else -> tx("{0} wins",g.powerName(won,tx))}
    val totals=s.variant.child("totals")
    val best=totals.child("best").takeIf {it.str("move").isNotEmpty() && it.optInt("felled")>1}
    val most=maxOf(totals.child("A").optInt("earned"),totals.child("B").optInt("earned"),1)
    Box(Modifier.fillMaxSize().background(Color(0x9e160f12)).pointerInput(Unit) {detectTapGestures {}}.safeDrawingPadding().padding(14.dp),Alignment.Center) {
        Column(Modifier.widthIn(max=480.dp).fillMaxWidth().appear().clip(RoundedCornerShape(22.dp)).background(POWER_PAPER)) {
            CompositionLocalProvider(LocalSkin provides LocalSkin.current.copy(ink=POWER_INK,muted=Color(0xff5f5646))) {
                // a long end (chips, badges) on a phone: the ways on stay on the screen, the rest scrolls above them
                Column(Modifier.weight(1f,false).verticalScroll(rememberScrollState()).padding(22.dp,22.dp,22.dp,8.dp),Arrangement.spacedBy(18.dp)) {
                    Text(title,Modifier.semantics {heading()},fontFamily=Head,fontWeight=FontWeight.Black,fontSize=44.sp,lineHeight=44.sp,color=POWER_INK)
                    g.powerHow(tx,me)?.let {Copy(it,color=POWER_INK,size=16)}
                    if(totals.has("A") && totals.has("B"))Column(verticalArrangement=Arrangement.spacedBy(14.dp)) {
                        for(side in if(me=="B")listOf("B","A") else listOf("A","B")) {
                            val t=totals.child(side)
                            Column(verticalArrangement=Arrangement.spacedBy(4.dp)) {
                                Line {
                                    Strong(g.powerName(side,tx),Modifier.weight(1f),16,POWER_INK)
                                    Copy(tx("earned {0}, spent {1}",t.optInt("earned"),t.optInt("spent")),color=POWER_INK,size=16)
                                }
                                Earned(powerColor(side),t.optInt("earned").toFloat()/most,t.optInt("spent").toFloat()/maxOf(1,t.optInt("earned")))
                            }
                        }
                    }
                    if(best!=null)Row(horizontalArrangement=Arrangement.spacedBy(12.dp),verticalAlignment=Alignment.CenterVertically) {
                        MoveIcon(best.str("move"),Modifier.size(60.dp))
                        Column {
                            Text(tx(s.variant.items("moves").find {it.str("id")==best.str("move")}?.str("name") ?: best.str("move")),
                                fontFamily=Head,fontWeight=FontWeight.Black,fontSize=26.sp,lineHeight=27.sp,color=POWER_INK)
                            Copy(if(best.str("side")==me)tx("Your best move took {0} kubbs",best.optInt("felled"))
                                else tx("{0}'s best move took {1} kubbs",g.powerName(best.str("side"),tx),best.optInt("felled")),color=POWER_INK,size=16)
                        }
                    }
                    ModePayment(g)
                    GuestStrip(g)
                    room?.status?.ifBlank {null}?.let {Copy(tx(it))}
                    if(room!=null && g.transferChoices(room).isNotEmpty())Quiet(tx("Play something else"),"take-everyone",enabled=!g.busy) {g.elseCard(room)}
                }
                FlowRow(Modifier.fillMaxWidth().padding(22.dp,10.dp,22.dp,22.dp),Arrangement.spacedBy(10.dp,Alignment.End),Arrangement.spacedBy(10.dp),
                    itemVerticalAlignment=Alignment.CenterVertically) {
                    Quiet(tx("Home"),"home",back=true) {g.home()}
                    Act(tx("Games"),"end-games",Modifier) {g.matchGames()}
                    val wide=Modifier.weight(1f).widthIn(min=150.dp)
                    when {
                        room==null -> Act(tx("Play again"),"play-again",wide,Gold) {g.again()}
                        room.observer -> Copy(tx("The players start the next game."),wide)
                        g.modeAccess(room.mode) -> Act(tx("Play again"),"play-again",wide,Gold,enabled=room.canWrite) {g.baseballAgain()}
                        else -> Copy(tx(ModePitch.PAUSED),wide)
                    }
                }
            }
        }
    }
}
/** As long as what the side earned, solid as far as what it spent. */
@Composable private fun Earned(color:Color,earned:Float,spent:Float) {
    Canvas(Modifier.fillMaxWidth().height(26.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xffe9dfc8)).border(3.dp,POWER_INK,RoundedCornerShape(8.dp))) {
        val edge=3.dp.toPx()
        val room=size.width-2*edge
        val to=room*earned.coerceIn(0f,1f)
        val h=androidx.compose.ui.geometry.Size(to,size.height-2*edge)
        val at=androidx.compose.ui.geometry.Offset(edge,edge)
        drawRect(color,at,h)
        val solid=to*spent.coerceIn(0f,1f)
        drawRect(POWER_PAPER.copy(alpha=.62f),at.copy(x=edge+solid),h.copy(width=to-solid))
        if(to>0)drawRect(POWER_INK,at.copy(x=edge+to-minOf(edge,to)),h.copy(width=minOf(edge,to)))
    }
}
/** How it ended when the king did not simply fall at the end; null for the plain win. */
private fun Game.powerHow(tx:Phrases,me:String?):String? {
    val need=session.need
    val lines=need.optJSONArray("lines")?.let {a->(0 until a.length()).map {a.optString(it)}}.orEmpty()
    for(side in listOf("A","B")) {
        val said=need.child("teams").str(side).ifEmpty {continue}
        val shown=powerName(side,tx)
        if("$said resigned" in lines)return tx("{0} resigned",shown)
        if("$said's bomb took the king" in lines)return tx("{0}'s bomb took the king",shown)
        if("$said's bomb took the king too soon" in lines)return tx("{0}'s bomb took the king too soon",shown)
    }
    return if(need.str("how").endsWith(" hit the king too soon"))endSentence(need,tx,me) {powerName(it,tx)} else null
}
