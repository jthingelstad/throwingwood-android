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

/** EndWords on iPhone. The early king and resignation phrases belong to the losing side. */
internal fun endSentence(need: JSONObject, name: (String) -> String): String {
    val result = need.child("winner")
    val winner = result.str("winner")
    val how = need.str("how")
    if (winner !in listOf("A","B")) return how
    val loser = if (winner=="A") "B" else "A"
    val turn = result.optInt("turns",need.optInt("turn"))
    val tail = if (turn>0) " on turn $turn." else "."
    val phrase = listOf(" toppled the king with a kubb"," hit the king too soon",
        " resigned"," toppled the king").firstOrNull { how.endsWith(it) }
        ?: return if (how.isEmpty()) "" else how+tail
    val win = phrase==" toppled the king"
    val text = name(if (win) winner else loser)+phrase+tail
    val left = need.child("standing").optInt(winner)
    return if (win && left>0) text+" "+name(loser)+" had $left "+(if(left==1)"kubb" else "kubbs")+" left."
        else text
}

@Composable
fun EndCard(g:Game) {
    val ctx = LocalContext.current
    val pitch = g.pitch
    val need = g.session.need
    val winner = need.child("winner").str("winner")
    val players = pitch?.match?.child("players")
    val me = if (pitch==null) "A" else listOf("A","B").firstOrNull { side ->
        players?.items(side)?.any { it.str("id")==pitch.you } == true
    }
    val teams = need.child("teams")
    val soloBot = g.backyard.b.first()
    fun name(side:String):String {
        if (side==me) return "You"
        val team = teams.str(side,"Team $side")
        if (pitch==null && team=="Computer") return soloBot.title()+" Bot"
        return players?.items(side)?.singleOrNull()?.str("name",team) ?: team
    }
    val title = when {
        winner.isEmpty() -> "Game over"
        winner==me -> "You win!"
        else -> name(winner)+" wins"
    }
    val faces = if (pitch==null) {
        val levels = if(winner=="A") g.backyard.a else g.backyard.b
        (if(winner=="A") listOf("Art/avatars/${g.face}-256.png") else emptyList()) +
            levels.map { "Art/bots/bot-$it-256.png" }
    } else players?.items(winner).orEmpty().map { person ->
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
                    Copy(if(pitch==null) "Backyard" else if(g.detail.optBoolean("quick"))
                        "Quick Pitch · today only" else g.detail.label(),Modifier.weight(1f))
                    if(g.signed && g.enabled("emotes")) Art("emotes.png",
                        Modifier.size(48.dp).clickable {g.push(Page.PICK)},"Emotes")
                }
                PopTitle(title.uppercase(),if(wide)38 else 44,Modifier.fillMaxWidth(),TextAlign.Center)
                Line {
                    Row(Modifier.widthIn(max=136.dp).horizontalScroll(rememberScrollState()),
                        horizontalArrangement=Arrangement.spacedBy((-12).dp)) {
                        for (face in faces) Art(face,Modifier.size(48.dp).border(3.dp,Gold,CircleShape),name(winner))
                    }
                    Text(endSentence(need,::name),Modifier.weight(1f),fontFamily=Head,fontSize=19.sp)
                }
                if (g.prize.has("amount")) Row(Modifier.fillMaxWidth().boxed(Color(0xffecd09d)).padding(10.dp),
                    gap,Alignment.CenterVertically) {
                    val amount = g.prize.optInt("amount")
                    Art("chip.png",Modifier.size(40.dp))
                    Title("+$amount "+if(amount==1)"chip" else "chips",21,Ink,Modifier.weight(1f))
                    Copy(g.prize.optInt("balance").toString())
                }
                val earned=g.badges.items("badges").filter {it.str("level").isNotEmpty() &&
                    it.str("id")+"-"+it.str("level") !in g.earnedBefore}
                if(earned.isNotEmpty()) Column(Modifier.fillMaxWidth().boxed(Color.White).padding(12.dp),gap) {
                    Copy("New badge levels · ${earned.size}")
                    Row(Modifier.horizontalScroll(rememberScrollState()),Arrangement.spacedBy(10.dp)) {
                        for (badge in earned) {
                            val id=badge.str("id")
                            val level=badge.str("level")
                            Column(Modifier.width(80.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                                Art("Art/badges/$id-$level-256.png",Modifier.size(60.dp))
                                Text(g.definitions.items("badges").find {it.str("id")==id}?.str("name") ?: id.title(),
                                    fontFamily=Body,fontSize=14.sp,textAlign=TextAlign.Center)
                                Copy(level.title(),size=13)
                            }
                        }
                    }
                }
                // a guest: one wood strip, the web's and the iPhone's words (EndWords.guest)
                if(!g.signed && pitch?.observer!=true && g.enabled("accounts"))
                    Row(Modifier.fillMaxWidth().boxed(Color(0xffecd09d)).padding(10.dp),gap,Alignment.CenterVertically) {
                        Copy("Sign in and games like this earn badges.",Modifier.weight(1f))
                        Act("Sign in",id="sign-in",Modifier) { g.push(Page.ACCOUNT) }
                    }
                if (pitch==null) {
                    Act("Play again",id="play-again",color=Gold) {g.play(false)}
                    Line {
                        Act("Replay",id="replay",Modifier.weight(1f)) {g.runTask {g.replay()}}
                        if(g.feature("share"))Act("Share",id="share",Modifier.weight(1f)) {g.shareGame(ctx)}
                    }
                } else {
                    // PLAY AGAIN and LOBBY are every player's (engine 1.13.1): AGAIN asks the
                    // host to start the next match at once, as on the web and the iPhone
                    if(!pitch.observer) {
                        Act("Play again",id="play-again",color=Gold) {
                            pitch.edit("backToLobby",obj("n" to pitch.n,"win" to winner,"again" to true))
                        }
                        Act("Lobby",id="lobby") { pitch.edit("backToLobby",obj("n" to pitch.n,"win" to winner)) }
                    } else Copy("The players start the next game.")
                    Act("Share game",id="share-game") {ctx.share("https://play.throwingwood.com/p/${pitch.code}#${pitch.n}")}
                }
                Act("Home",id="home") {g.home()}
            }
        }
        g.bubble?.let { (id,role) -> g.known.find {it.str("id")==id}?.let {
            Emote(g,it,role,true,Modifier.align(Alignment.Center).width(210.dp))
        } }
    }
}
