package com.throwingwood.app

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import com.throwingwood.engine.*
import org.json.JSONObject

@Composable
fun EndCard(g:Game) {
    val tx=LocalPhrases.current
    val ctx = LocalContext.current
    val pitch = g.pitch
    val s=g.session
    val need = s.need
    val winner = s.winner
    val players = pitch?.match?.child("players")
    val me = if (pitch==null) "A" else listOf("A","B").firstOrNull { side ->
        players?.items(side)?.any { it.str("id")==pitch.you } == true
    }
    val teams = need.child("teams")
    val bot = if (pitch==null) g.backyard.b.first() else pitch.computerLevel
    fun name(side:String):String {
        if (side==me) return tx("You")
        if (s.gameMode.race)return g.racerName(side,tx)
        if (s.baseball || s.power) return g.baseballName(side,tx)
        val team = teams.str(side,tx("Team {0}",side))
        if (team=="Computer") return shownSide(team,bot,tx)
        return players?.items(side)?.singleOrNull()?.str("name",team) ?: team
    }
    val title = when {
        winner.isEmpty() -> tx("Game over")
        winner==me -> tx("You win!")
        else -> tx("{0} wins",name(winner))
    }
    val faces = if (pitch==null) {
        val levels = if(winner=="A") g.backyard.a else g.backyard.b
        (if(winner=="A") listOf("Art/avatars/${g.face}-256.png") else emptyList()) +
            levels.map { "Art/bots/bot-$it-256.png" }
    } else if (teams.str(winner)=="Computer") listOf("Art/bots/bot-$bot-256.png")
    else players?.items(winner).orEmpty().map { person ->
        val id = person.str("id")
        val member = pitch.members.objects().find { it.str("id")==id }
        val face = member?.child("me")?.child("card")?.str("king","day") ?: "day"
        when {
            id==pitch.you -> "Art/avatars/${g.face}-256.png"
            person.optBoolean("cpu") || person.str("name").endsWith(" Bot") ->
                "Art/bots/bot-${person.str("level","club")}-256.png"
            else -> "Art/avatars/"+(if('-' in face)face else "$face-king")+"-256.png"
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal=14.dp,vertical=10.dp)) {
        val wide = maxWidth>maxHeight
        val beside = wide && maxWidth>=700.dp
        val width = if(beside) minOf(390.dp,maxWidth*.49f) else minOf(440.dp,maxWidth)
        Box(Modifier.fillMaxSize().padding(top=if(beside)0.dp else if(wide)72.dp else 100.dp),
            if(beside)Alignment.CenterEnd else Alignment.Center) {
            Column(Modifier.width(width).appear().plateShadow(14,5).outline(Paper,14)
                .verticalScroll(rememberScrollState()).padding(17.dp),Arrangement.spacedBy(12.dp)) {
                Line {
                    Copy(if(s.variant.has("id"))tx(s.gameMode.title) else if(pitch==null) tx("Backyard") else if(g.detail.optBoolean("quick"))
                        "${tx(com.throwingwood.pitch.LobbyWords.QUICK)} · ${tx(com.throwingwood.pitch.LobbyWords.QUICK_LINE)}" else g.detail.label(tx),Modifier.weight(1f))
                    if(g.signed && g.enabled("emotes")) Art("emotes.png",
                        Modifier.size(48.dp).woodClick {g.push(Page.PICK)},tx("Emotes"))
                }
                PopTitle(title.uppercase(),if(wide)38 else 44,Modifier.fillMaxWidth(),TextAlign.Center)
                if(s.gameMode.race)RaceFinal(g) else if(s.baseball) BaseballFinal(g) else Line {
                    Row(Modifier.widthIn(max=136.dp).horizontalScroll(rememberScrollState()),
                        horizontalArrangement=Arrangement.spacedBy((-12).dp)) {
                        for (face in faces) Art(face,Modifier.size(48.dp).border(3.dp,Gold,CircleShape),name(winner))
                    }
                    Text(endSentence(need,tx,me,::name),Modifier.weight(1f),fontFamily=Head,fontSize=19.sp)
                }
                if(s.variant.has("id"))ModePayment(g)
                if (!s.variant.has("id") && g.prize.optInt("amount")>0 &&
            com.throwingwood.pitch.MatchEnd.showPrize(g.enabled("chips"),g.prize.optBoolean("preview",g.chips.optBoolean("preview")))) Row(Modifier.fillMaxWidth().boxed(Color(0xffecd09d)).padding(10.dp),
                    gap,Alignment.CenterVertically) {
                    val amount = g.prize.optInt("amount")
                    Art("chip.png",Modifier.size(40.dp))
                    Title(tx.chips(amount),21,Ink,Modifier.weight(1f))
                    Copy(tx.count(g.prize.optInt("balance")))
                }
                val earned=g.badges.items("badges").filter {it.str("level").isNotEmpty() &&
                    it.str("id")+"-"+it.str("level") !in g.earnedBefore}
                if(!s.variant.has("id") && earned.isNotEmpty()) Column(Modifier.fillMaxWidth().boxed(Color.White).padding(12.dp),gap) {
                    Copy(tx("New badge levels · {0}",earned.size))
                    Row(Modifier.horizontalScroll(rememberScrollState()),Arrangement.spacedBy(10.dp)) {
                        for (badge in earned) {
                            val id=badge.str("id")
                            val level=badge.str("level")
                            Column(Modifier.width(80.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                                BadgeImage(g,id,level,Modifier.size(60.dp))
                                Text(tx(g.definitions.items("badges").find {it.str("id")==id}?.str("name") ?: id.title()),
                                    fontFamily=Body,fontSize=14.sp,textAlign=TextAlign.Center)
                                Copy(tx(level.title()),size=13)
                            }
                        }
                    }
                }
                // a guest: one wood strip, the web's and the iPhone's words (EndWords.guest)
                if(!g.signed && pitch?.observer!=true && g.enabled("accounts"))
                    Row(Modifier.fillMaxWidth().boxed(Color(0xffecd09d)).padding(10.dp),gap,Alignment.CenterVertically) {
                        Copy(tx("Sign in and games like this earn badges."),Modifier.weight(1f))
                        Act(tx("Sign in"),id="sign-in",Modifier) { g.push(Page.ACCOUNT) }
                    }
                if (pitch==null) {
                    Act(tx("Play again"),id="play-again",color=Gold) {g.again()}
                    Line {
                        Act(tx("Replay"),id="replay",Modifier.weight(1f)) {g.runTask {g.replay()}}
                        if(!s.variant.has("id") && g.feature("share"))Act(tx("Share"),id="share",Modifier.weight(1f)) {g.shareGame(ctx)}
                    }
                } else if(pitch.modePitch) {
                    BaseballRematch(g)
                } else {
                    // PLAY AGAIN and LOBBY are every player's (engine 1.13.1): AGAIN asks the
                    // host to start the next match at once, as on the web and the iPhone
                    if(!pitch.observer) {
                        Act(tx("Play again"),id="play-again",color=Gold) {
                            pitch.edit("backToLobby",obj("n" to pitch.n,"win" to winner,"again" to true))
                        }
                        Act(tx("Lobby"),id="lobby") { pitch.edit("backToLobby",obj("n" to pitch.n,"win" to winner)) }
                    } else Copy(tx("The players start the next game."))
                    Act(tx("Share game"),id="share-game") {ctx.share("https://play.throwingwood.com/p/${pitch.code}#${pitch.n}")}
                }
                OtherGames(g)
                Act(tx("Home"),id="home") {g.home()}
            }
        }
        g.bubble?.let { ShowBubble(g,it,210.dp) }
    }
}
