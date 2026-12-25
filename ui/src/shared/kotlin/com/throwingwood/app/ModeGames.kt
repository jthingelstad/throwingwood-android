package com.throwingwood.app

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.*
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.*
import com.throwingwood.engine.*
import com.throwingwood.pitch.*
import com.throwingwood.renderer.*
import kotlinx.coroutines.CancellationException
import org.json.JSONObject
import java.time.*
import java.time.format.DateTimeFormatter
import kotlin.math.*

// A mode's Games (docs/MODES.md "Games"), in Pitches' place while Home is in that mode: the web's
// GamesScreen (src/ui/look/modes.jsx) and its rows (src/modes/online-games.js).

/** The api's lists of one mode, [owner]'s: the matches with other people and the pitches of it. */
data class ModeOnline(val owner:String,val games:List<JSONObject>,val pitches:List<JSONObject>)

/** A game's line. An [open] one is to finish, and [yours] when it waits for this player. */
data class GameRow(val key:String,val at:Long,val open:Boolean,val yours:Boolean,val name:String,val line:String,
                   val go:String?=null,val play:(()->Unit)?=null)

/** A game in a few words, from its own view: what the web keeps as `brief`. */
fun modeBrief(view:JSONObject,winner:String?,tx:Phrases,m:Messages):String=when(view.str("id")) {
    "baseball" -> {
        val a=view.child("line").child("A").optInt("R")
        val b=view.child("line").child("B").optInt("R")
        val runs=tx("{0} to {1}",a,b)
        when(view.str("phase")) {
            "lag","choose" -> tx("The lag")
            "throwoff" -> tx("Throw-off, {0}",runs)
            "over" -> m("baseball.final","a" to a,"b" to b)
            else -> tx("{0} of the {1}, {2}",tx(if(view.str("half")=="bottom")"Bottom" else "Top"),tx.place(view.optInt("inning",1)),runs)
        }
    }
    "power" -> if(winner!=null)when(winner) {"A"->tx("You won");"B"->tx("You lost");else->""}
        else tx("Power {0} to {1}",view.child("power").optInt("A"),view.child("power").optInt("B"))
    "speed" -> {
        // a lane's `out` is the reason it is out ("early", "cracked"), or null
        val lanes=view.child("lanes")
        val me=lanes.child(view.str("lane","A"))
        val all=lanes.keys().asSequence().map(lanes::child).toList()
        val left=all.count {it.isNull("out")}
        val kubbs=view.optInt("kubbs",5)
        when {
            view.has("many") && !view.isNull("many") -> if(!me.isNull("out"))tx("Out, {0} of {1} in",left,all.size)
                else tx("{0} of {1} cracks, {2} of {3} in",me.optInt("cracks"),view.child("many").optInt("cracksOut",3),left,all.size)
            me.has("time") && !me.isNull("time") -> tx("King down in {0}",raceTime(me.optLong("time"),tx))
            !me.isNull("out") -> tx("Out")
            else -> tx("{0} of {1} down",min(kubbs,max(me.optJSONArray("splits")?.length() ?: 0,kubbs-me.optInt("left",kubbs))),kubbs)
        }
    }
    else -> ""
}
private fun raceTime(ms:Long,tx:Phrases):String {
    val t=ms.coerceAtLeast(0)
    val seconds=if(t>=60000)(t/1000%60).toString().padStart(2,'0') else (t/1000).toString()
    return (if(t>=60000)"${t/60000}:" else "")+seconds+(if(tx.language=="en")"." else ",")+(t/10%100).toString().padStart(2,'0')
}

/** "Dec 2", as the web writes a game's day. */
private fun day(at:Long,tx:Phrases)=if(at<=0)"" else
    DateTimeFormatter.ofPattern(if(tx.language=="en")"MMM d" else if(tx.language=="de" || tx.language=="da")"d. MMM" else "d MMM",tx.locale)
        .format(Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()))

/** The rows with other people, newest first. Only a pitch's newest match can be opened; a game from
 *  Home in [here], the ids this device lists itself, is left to it. */
fun onlineRows(online:ModeOnline,here:Set<String>,tx:Phrases,open:(String,KubbMode)->Unit,replay:(JSONObject,KubbMode)->Unit):List<GameRow> {
    val newest=mutableMapOf<String,Int>()
    for(g in online.games) {
        val code=g.child("pitch").str("code")
        if(code.isNotEmpty())newest[code]=max(newest[code] ?: 0,g.optInt("n"))
    }
    fun ended(g:JSONObject):String {
        val line=tx(if(g.isNull("won") || !g.has("won"))"Finished" else if(g.optBoolean("won"))"You won" else "You lost")
        return if(g.optBoolean("old"))tx("{0} · Old rules, no chips",line) else line
    }
    val rows=online.games.mapNotNull {g->
        val mode=KubbMode.of(g.str("variant"),g.str("game")) ?: return@mapNotNull null
        val at=if(g.isNull("at") || !g.has("at"))g.optLong("started") else g.optLong("at")
        val them=g.items("vs").firstOrNull() ?: obj()
        if(g.isNull("pitch") || !g.has("pitch"))return@mapNotNull if(g.str("id").isEmpty() || g.str("id") in here)null
            else GameRow(g.str("id"),at,false,false,versus(g.items("vs"),tx),ended(g))
        val pitch=g.child("pitch")
        val code=pitch.str("code")
        val name=them.str("name").ifBlank {tx("somebody")}
        val current=!pitch.optBoolean("faded") && Transport.validCode(code) && newest[code]==g.optInt("n")
        val over=g.optBoolean("over")
        val turn=if(g.isNull("turn"))"" else g.str("turn")
        val yours=!over && turn.isNotEmpty() && turn==g.str("side")
        val line=if(over)ended(g) else if(yours)tx("Your turn") else if(turn.isNotEmpty())tx("{0}'s turn",name) else tx("Under way")
        GameRow("$code:${g.optInt("n")}",at,!over && current,yours,versus(g.items("vs"),tx),line,
            if(over)tx("REPLAY") else tx(if(yours)"PLAY" else "OPEN (action)"),
            when {over && Transport.validCode(code) && g.optInt("n")>0 -> ({replay(g,mode)});!over && current -> ({open(code,mode)});else -> null})
    }
    val waiting=online.pitches.mapNotNull {p->
        val mode=KubbMode.of(p.str("variant"),p.str("game")) ?: return@mapNotNull null
        val code=p.str("code")
        if(!Transport.validCode(code) || code in newest || p.has("faded") && !p.isNull("faded") || p.optInt("games")>0)null
        else GameRow(code,p.optLong("made"),true,false,tx("Waiting for a friend"),tx("Send the link again, or play when they come."),
            tx("OPEN (action)")) {open(code,mode)}
    }
    return (rows+waiting).sortedByDescending {it.at}
}

/** "You vs Kai", and in a game of more than two "You vs Kai and 2 more": the people in it, or the computers
 *  when nobody else was there. */
internal fun versus(vs:List<JSONObject>,tx:Phrases):String {
    val people=vs.filter {it.str("name").isNotBlank() && it.str("bot").isEmpty()}
    val first=people.firstOrNull()?.str("name") ?: vs.firstOrNull()?.str("bot")?.takeIf {it in ranks}?.let(tx::bot) ?: tx("somebody")
    val more=people.size.let {if(it>0)it else vs.size}-1
    return tx("You vs {0}",first)+if(more>0)" "+tx("and {0} more",more) else ""
}

/** Every game of [home] for its Games, newest first: this device's own, then those with others. */
internal fun Game.gameRows(home:HomeMode,tx:Phrases):List<GameRow> {
    val games=localGames ?: return emptyList()
    fun named(t:JSONObject):String {
        val bot=t.str("computer").takeIf {it in ranks} ?: return tx("You vs {0}",tx("somebody"))
        val rivals=t.optInt("rivals",1)
        return if(rivals>1)tx("You vs {0} {1}s",rivals,tx.bot(bot)) else tx("You vs {0}",tx.bot(bot))
    }
    val here=mutableSetOf<String>()
    val own=home.games.flatMap {mode->
        val open=games.kept(mode,gameOwner)?.let {t->
            GameRow("open-${mode.name}",t.optLong("played"),true,true,named(t),t.str("brief"),tx("RESUME")) {startMode(mode,true)}
        }
        listOfNotNull(open)+games.recent(mode,gameOwner).map {t->
            here+=t.str("modeGameId")
            // what became of its chips, while they are not on the account
            val note=when {
                t.optBoolean("refused") -> tx("This game could not be counted.")
                sending(t.str("uuid")) -> tx("Counting your chips…")
                t.str("modeGameId").isEmpty() && queued(t.str("uuid")) -> tx("Not sent yet. It goes by itself the next time you are here online.")
                else -> ""
            }
            val line=t.str("brief").ifEmpty {tx(if(t.str("winner")=="A")"You won" else "Finished")}
            GameRow(t.str("uuid"),t.optLong("played"),false,false,named(t),listOf(line,note).filter {it.isNotEmpty()}.joinToString(" · "),tx("REPLAY")) {
                runTask {replayLocal(t)}
            }
        }
    }
    val others=modeOnline[home.id]?.takeIf {signed && it.owner==accountId}?.let {onlineRows(it,here,tx,
        {code,mode->runTask {openInvitation(code,requireMode=mode)}},{g,mode->runTask {replayOnline(g,mode)}})}.orEmpty()
    return (own+others).sortedByDescending {it.at}
}
/** The games that wait for this player in the mode Home shows: the count on the Games tab. */
internal val Game.toFinish:Int get() {
    val mode=modeWithGames ?: return 0
    localGames?.revision
    return gameRows(mode,phrases).count {it.open && it.yours}
}

private suspend fun Game.replayOnline(row:JSONObject,mode:KubbMode) {
    val owner=accountId
    val data=api.replay(row.child("pitch").str("code"),row.getInt("n"),mode.id)
    if(owner!=accountId || page!=Page.MODE_GAMES)return
    val replay=data.child("replay")
    when {
        !replay.has("start") && !replay.has("setup") -> error="Replay unavailable."
        data.str("variant")!=mode.id -> error=ModePitch.UPDATE
        else -> replayLocal(replay.put("names","check"))
    }
}

/** Asks the api for [home]'s matches and pitches. What it had stays when the answer does not come. */
internal suspend fun Game.askGames(home:HomeMode) {
    if(!signed || !friends || home==HomeMode.KUBB)return
    val owner=accountId
    try {
        val games=mutableListOf<JSONObject>()
        var cursor=""
        // a game that waits for this player may have begun long before the last ones
        for(i in 0 until 5) {
            val page=try {api.send("account/games?variant=${home.id}"+if(cursor.isEmpty())"" else "&cursor="+java.net.URLEncoder.encode(cursor,"UTF-8"))}
                catch(e:CancellationException) {throw e} catch(e:Exception) {if(i==0)throw e else break}
            games+=page.items("games")
            val next=if(page.isNull("next"))"" else page.str("next")
            if(next.isEmpty() || next==cursor)break
            cursor=next
        }
        val pitches=try {api.send("account/pitches?variant=${home.id}").items("pitches")}
            catch(e:CancellationException) {throw e} catch(_:Exception) {emptyList()}
        if(owner==accountId)modeOnline[home.id]=ModeOnline(owner,games,pitches)
    } catch(e:CancellationException) {throw e} catch(_:Exception) { /* asked again the next time */ }
}
/** The count on the tab, and the page, follow the mode, the account and coming back here. */
@Composable internal fun AskGames(g:Game) {
    val mode=g.modeWithGames
    LaunchedEffect(mode,g.accountId,g.signed,g.page==Page.PLAY,g.page==Page.MODE_GAMES) {
        if(mode!=null && (g.page==Page.PLAY || g.page==Page.MODE_GAMES))g.askGames(mode)
    }
}

/** A mode's games: the ones to go back to, then the finished ones. */
@Composable internal fun ModeGames(g:Game,modifier:Modifier=Modifier) {
    val mode=g.modeWithGames ?: return
    g.localGames?.revision
    val tx=LocalPhrases.current
    val rows=g.gameRows(mode,tx)
    Column(modifier.widthIn(max=640.dp).fillMaxWidth()) {
        PopTitle(tx("Games"),44)
        if(rows.isEmpty())Column(Modifier.padding(top=24.dp),Arrangement.spacedBy(16.dp)) {
            Copy(tx("No games of {0} yet.",mode.title),size=17)
            BigGo(tx(mode.go),"games-play",enabled=!g.busy && g.offer(mode)==Offer.OPEN) {g.playHome(mode)}
        }
        GamesPart(g,tx("To finish"),rows.filter {it.open})
        GamesPart(g,tx("Finished"),rows.filterNot {it.open})
        TurnNotices(g)
    }
}
@Composable private fun GamesPart(g:Game,title:String,rows:List<GameRow>) {
    if(rows.isEmpty())return
    val tx=LocalPhrases.current
    val ink=Ink
    fun Modifier.line(foot:Boolean)=drawBehind {
        val y=if(foot)size.height-1.dp.toPx() else 1.dp.toPx()
        drawLine(ink,Offset(0f,y),Offset(size.width,y),2.dp.toPx())
    }
    Heading(title,22,Modifier.padding(top=24.dp,bottom=8.dp))
    Column(Modifier.fillMaxWidth().line(false)) {
        for(row in rows)key(row.key) {
            val go=row.play
            Row((if(go!=null)Modifier.press(!g.busy,"mode-game",go) else Modifier).fillMaxWidth().heightIn(min=60.dp).line(true).padding(vertical=6.dp),
                Arrangement.spacedBy(12.dp),Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Heading(row.name,20)
                    Copy(listOf(row.line,day(row.at,tx)).filter {it.isNotEmpty()}.joinToString(" · "))
                }
                if(go!=null && row.go!=null)Text(row.go,fontFamily=Head,fontSize=18.sp,color=Ink,textDecoration=TextDecoration.Underline)
            }
        }
    }
}
/** The "your turn" notices under a mode's games: what they are now and the way to change it. */
@Composable internal fun NoticesRow(words:String,go:String,enabled:Boolean,set:()->Unit)=
    Row(Modifier.fillMaxWidth().padding(top=24.dp),Arrangement.spacedBy(12.dp),Alignment.CenterVertically) {
        Copy(words,Modifier.weight(1f),size=16)
        Quiet(go,"turn-notices",enabled=enabled,action=set)
    }
