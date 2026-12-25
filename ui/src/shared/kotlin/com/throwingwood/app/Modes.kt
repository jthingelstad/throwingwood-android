package com.throwingwood.app

import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import com.throwingwood.engine.*
import com.throwingwood.pitch.*
import com.throwingwood.renderer.*
import org.json.JSONObject

internal val Session.gameMode get()=KubbMode.of(variant.str("id"),variant.str("game")) ?: KubbMode.KUBB
internal val Session.power get()=gameMode==KubbMode.POWER
internal fun Game.again() {
    val mode=session.gameMode
    if(mode==KubbMode.KUBB)play(false) else startMode(mode)
}
/** Power is a beta whatever the policy says, as on the web; another mode when it is listed. */
internal fun Phrases.title(mode:KubbMode,beta:Boolean=false)=
    (if(mode==KubbMode.SPEED)this("King Race") else mode.title)+if(beta || mode==KubbMode.POWER)" · "+this("Beta") else ""
fun GameCore.title(mode:KubbMode)=phrases.title(mode,localGames?.public?.beta(mode)==true)

/** How Home shows a mode: ready to play, only its game under way, or locked. */
enum class Offer { OPEN, RESUME, LOCKED }
/** The modes Home shows, in order (the web's docs/MODES.md "Who may open one"). A new player has
 * each one Home would offer them later, locked, and goes back to a game under way; a paused one is
 * left out. Speed Kubb's two games are one mode while they are locked. */
fun Game.offers():List<Pair<KubbMode,Offer>> {
    val games=localGames ?: return emptyList()
    val open=games.progress.returning
    val all=KubbMode.entries.drop(1).mapNotNull {mode->
        val underWay=games.saved(mode) || lastMode(mode)!=null
        when {
            open -> Offer.OPEN.takeIf {underWay || mayStart(mode)}
            underWay -> Offer.RESUME
            mayStart(mode) -> Offer.LOCKED
            else -> null
        }?.let {mode to it}
    }
    val speed=setOf(KubbMode.SPEED,KubbMode.MANY)
    val resumes=all.any {it.first in speed && it.second==Offer.RESUME}
    return all.filterNot {(mode,offer)-> offer==Offer.LOCKED && (mode==KubbMode.MANY || mode==KubbMode.SPEED && resumes)}
}

@Composable internal fun OtherGames(g:Game) {
    g.pitch?.let {TransferPicker(g,it);return}
    val tx=LocalPhrases.current
    if(g.offers().isNotEmpty())Act(tx("Play something else"),"other-games") {g.home();g.push(Page.MODES)}
}

internal const val LOCKED="Finish a game of Kubb to open this mode."

/** The web's padlock, in a box of 20 by 24. */
@Composable internal fun Lock(width:Dp,height:Dp) {
    val ink=Ink
    Canvas(Modifier.size(width,height)) {
        val u=size.width/20
        drawRoundRect(ink,Offset(2*u,10*u),Size(16*u,12*u),CornerRadius(2*u))
        drawPath(Path().apply {
            moveTo(6*u,10*u);lineTo(6*u,7*u);cubicTo(6*u,1.7f*u,14*u,1.7f*u,14*u,7*u);lineTo(14*u,10*u)
        },ink,style=Stroke(3*u))
    }
}

@Composable internal fun ModeGuide(mode:KubbMode) {
    val tx=LocalPhrases.current
    when(mode) {
        KubbMode.SPEED -> Copy(tx("Race the other player down your own pitch: five kubbs, then the king."))
        KubbMode.MANY -> {
            Copy(tx("Outlast seven bots. Three cracks and you’re out."))
            Copy(tx("Knock down kubbs to send them to a rival. Clear incoming kubbs before they crack your king."))
        }
        KubbMode.POWER -> {
            Copy(tx("Moves and balance may change."),color=Muted)
            Copy(tx("Every kubb you topple earns power. Spend it on a move for your next baton."))
            Copy(tx("Every baton earns power. Kubbs earn more."))
        }
        KubbMode.BASEBALL -> BaseballGuide()
        else -> Unit
    }
    if(mode.race)Copy(tx("Everyone races on Standard."),color=Muted)
}

private fun timer(ms:Long,tx:Phrases):String {
    val t=ms.coerceAtLeast(0)
    return "${t/60000}:${(t/1000%60).toString().padStart(2,'0')}"+(if(tx.language=="en")"." else ",")+(t/100%10)
}

/** Another player's clock is provisional even after a photo finish. The
 * server alone can tell if a throw arrived late. No client-side records. */
private fun Game.finishText(id:String,lane:JSONObject,tx:Phrases):String {
    val own=if(session.mode==Session.Mode.BACKYARD)"A" else pitch?.playingSide
    return if(id==own || lane.optBoolean("cpu"))timer(lane.optLong("time"),tx) else tx("Finished")
}

internal fun Game.racerName(side:String,tx:Phrases):String {
    val racer=session.variant.child("lanes").child(side)
    if(racer.optBoolean("cpu"))return tx.botName(racer.str("name"),session.computer ?: "beginner")
    if(side==(pitch?.playingSide ?: "A".takeIf {pitch==null}))return tx("You")
    return racer.str("name",side)
}

@NonSkippableComposable
@Composable internal fun RaceScore(g:Game) {
    val s=g.session
    val v=s.variant
    val tx=LocalPhrases.current
    val me=s.laneState
    val clock=s.raceTime
    val many=v.has("many")
    val lanes=v.child("lanes")
    val names=lanes.keys().asSequence().sorted().toList()
    val status=when {
        s.kind=="over" -> tx("Game over")
        s.mode==Session.Mode.REPLAY -> tx("Replay")
        clock<0 -> ((-clock+999)/1000).toString()
        v.str("phase")=="photo" -> tx("Finishing the race…")
        else -> timer(clock,tx)
    }
    Column {
        Line {
            Title(if(many)"Kubb 99" else tx("King Race"),18)
            Title(status,21)
        }
        if(many) {
            val left=names.count {lanes.child(it).isNull("out")}
            val cracks=me.optInt("cracks")
            Copy(tx(if(cracks==1)"{0} left · {1} crack · {2} incoming" else "{0} left · {1} cracks · {2} incoming",
                left,cracks,me.optInt("incoming")),size=14)
        } else for(name in names) {
            val lane=lanes.child(name)
            val suffix=if(!lane.isNull("time"))g.finishText(name,lane,tx)
                else if(lane.optBoolean("kingOpen"))tx("King") else "${lane.optInt("left")}/${v.optInt("kubbs",5)}"
            val batons=lane.optInt("batons")
            val unit=tx(if(batons==1)"Baton" else "Batons").let {if(tx.language=="de")it else it.lowercase()}
            Copy("${g.racerName(name,tx)} · $suffix · $batons $unit",size=14)
        }
    }
}

@Composable internal fun RaceFinal(g:Game) {
    g.revision
    val s=g.session
    val v=s.variant
    val tx=LocalPhrases.current
    val lanes=v.child("lanes")
    Heading(tx("Final standings"),21)
    if(g.pitch==null && !v.has("many") && s.mode==Session.Mode.BACKYARD)
        Copy(tx("Your time is private. It won’t count toward records."),color=Muted,size=14)
    for(id in lanes.keys().asSequence().sortedBy {name->
        if(name==s.winner)0 else lanes.child(name).optInt("place",2)
    }) {
        val lane=lanes.child(id)
        val mark=if(v.has("many"))tx(if(lane.optInt("cracks")==1)"{0} crack" else "{0} cracks",lane.optInt("cracks"))
            else if(!lane.isNull("time"))g.finishText(id,lane,tx) else tx("{0} left",lane.optInt("left"))
        Line {
            Copy(g.racerName(id,tx),Modifier.weight(1f),size=15)
            Copy(mark,size=15)
        }
    }
}

/** The server only grants a deadline on join or resync. An open game asks
 * again after a day if the other side still owes the same action. */
@NonSkippableComposable
@Composable internal fun WeekChoice(g:Game,room:Pitch) {
    val n=room.n
    val seq=room.seq
    val offer=room.offeredClaim()
    var due by remember(room,n,seq,offer){mutableStateOf(false)}
    LaunchedEffect(room,n,seq,offer) {
        val day=86_400_000L
        if(offer==null) {
            if(room.playingSide!=g.session.need.str("side")) {
                kotlinx.coroutines.delay(day)
                room.checkTurn(n,seq)
            }
        } else {
            while(room.untilClaim(offer)>0)kotlinx.coroutines.delay(minOf(day,room.untilClaim(offer)))
            due=room.claimStillDue(offer)
        }
    }
    if(!due || offer==null)return
    val tx=LocalPhrases.current
    val opponent=room.match.child("players").items(offer.side).firstOrNull()?.str("name")
        ?.ifBlank {null} ?: tx(if(offer.side=="A")"Team A" else "Team B")
    Column(Modifier.outline(Paper).padding(12.dp),Arrangement.spacedBy(8.dp)) {
        Title(tx("{0} has not thrown for a week",opponent),20)
        Copy(tx("You can keep waiting, or end the game now. It counts as a win for you, as if {0} had resigned.",opponent))
        Line {
            Quiet(tx("WAIT")){ due=false;room.waitForTurn(offer) }
            Act(tx("END THE GAME"),mod=Modifier.weight(1f),color=Gold) {
                due=false
                if(g.pitch===room && !g.session.busy)room.endForAbsence(offer)
            }
        }
    }
}
