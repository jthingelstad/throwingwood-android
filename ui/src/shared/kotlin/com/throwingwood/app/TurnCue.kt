package com.throwingwood.app

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.unit.*
import com.throwingwood.engine.*
import com.throwingwood.renderer.*
import org.json.JSONObject

// Said at the start of a turn, never asked: a short plate the pitch stays live under, gone by itself or with the
// player's first move (the web's status cue, src/ui/cards.js and src/ui/handoff-words.js).

class TurnCue(val title:String,val line:String,val kicker:String="",val more:String="")

private const val CUE_MS=2500L
private val COUNTS=listOf("no","one","two","three","four","five","six","seven","eight","nine","ten")
private fun Phrases.many(n:Int,one:String,more:String)=(COUNTS.getOrNull(n)?.let {this(it)} ?: "$n")+" "+this(if(n==1)one else more)
private fun String.cap()=replaceFirstChar {it.titlecase()}

/** "Your turn", or the name's: "Lucky Larch’s turn". */
fun turnTitle(name:String,mine:Boolean,tx:Phrases)=when {
    mine -> tx("Your turn")
    name.isBlank() -> tx("Their turn")
    else -> tx("{0}{1} turn",name.trim(),if(name.trim().endsWith("s",true))"’" else "’s")
}
/** The one line under it: what whoever is up faces, from the engine's own state. */
fun turnLine(need:JSONObject,tx:Phrases):String {
    val setup=need.child("setup")
    return when(need.str("kind")) {
        "raise" -> tx("Stand your kubbs up.")
        "punish" -> tx("Place {0}.",tx.many(need.child("card").child("settle").optInt("punish").coerceAtLeast(1),"punishment kubb","punishment kubbs"))
        "throw" -> {
            val card=need.child("card").child("handoff")
            if(setup.str("kind")=="toss" || setup.str("projectile")=="kubb")
                return tx("Throw {0} into the other half.",tx.many(setup.optInt("of",card.optInt("kubbs")),"kubb","kubbs"))
            val batons=tx.many(setup.optInt("of",card.optInt("batons",6)),"baton","batons").cap()+". "
            // the card's pieces are seen from the thrower's end: the other half is past the middle
            val field=card.items("pieces").count {it.str("kind")=="field" && !it.optBoolean("down") && it.num("y")>4}
            batons+when {
                setup.optBoolean("kingShot") -> tx("Go for the king.")
                field>0 -> tx("{0} to clear first.",tx.many(field,"field kubb","field kubbs")).cap()
                else -> tx("Aim for the base kubbs.")
            }
        }
        else -> ""
    }
}
fun turnCue(need:JSONObject,mine:Boolean,tx:Phrases,name:(String)->String={it}):TurnCue? {
    if(need.str("kind")=="togo") {
        val side=need.str("side")
        val again=need.optBoolean("again")
        val lag=need.child("variant").str("id")=="baseball"
        return TurnCue(turnTitle(need.child("throwers").child(side).str("name").ifBlank {need.child("teams").str(side)},mine,tx),
            tx(if(lag)(if(again)"Throw again. Closest to the king bats first or last, their choice." else "One baton each. Closest to the king bats first or last, their choice.")
                else if(again)"Throw again. Closest to the king goes first." else "Throw to go. Closest to the king goes first."))
    }
    val card=need.child("card")
    val c=card.child(card.str("kind"))
    val kid=if(!need.optBoolean("kid"))"" else tx(when {
        need.str("kind")!="throw" -> "Kid match"
        need.child("setup").optBoolean("kingShot") -> "Kid match · the king from your line"
        else -> "Kid match · throw from the cones"
    })
    return when(card.str("kind")) {
        "handoff" -> TurnCue(turnTitle(name(c.str("toName")),mine,tx),turnLine(need,tx),kid,
            if(c.optBoolean("throwerCpu"))tx("{0} throws first",tx.botName(c.str("thrower"),c.str("throwerLevel","club"))) else "")
        "settle" -> TurnCue(turnTitle(name(c.str("toName")),mine,tx),turnLine(need,tx),kid)
        "pass" -> TurnCue(tx("Over to {0}",c.str("name")),tx("{0} throws {1}",c.str("name"),
            if(c.str("kind")=="kubbs")tx("the kubbs in") else if(c.optInt("from")==c.optInt("to"))tx("baton {0}",c.optInt("from"))
                else tx("batons {0} to {1}",c.optInt("from"),c.optInt("to"))),c.str("team").uppercase(tx.locale))
        else -> null
    }
}
/** Where a throw's verdict stands, once that has gone. */
@NonSkippableComposable
@Composable internal fun TurnCard(g:Game,mod:Modifier=Modifier) {
    val s=g.session;g.revision
    val need=s.cue ?: return
    if(s.verdict!=null)return
    val tx=LocalPhrases.current
    LaunchedEffect(need) {kotlinx.coroutines.delay(CUE_MS);if(s.cue===need)s.dropCue()}
    // against the computer the only turns with a card are the player's own; a watcher is never told it is theirs
    val room=g.pitch?.takeIf {s.mode==Session.Mode.ONLINE}
    val mine=if(room!=null)room.turn?.mine==true else s.viewerSide!=null
    val cue=turnCue(need,mine,tx) {shownSide(it,room?.computerLevel ?: s.computer,tx)} ?: return
    Box(mod.appear().semantics(mergeDescendants=true) {liveRegion=LiveRegionMode.Polite},Alignment.Center) {
        Column(Modifier.widthIn(max=380.dp).fillMaxWidth().plateShadow().outline(Paper).padding(16.dp,10.dp,16.dp,12.dp)) {
            if(cue.kicker.isNotEmpty())Copy(cue.kicker,Modifier.padding(bottom=4.dp),color=Muted,size=14)
            Text(cue.title,Modifier.padding(bottom=4.dp),fontFamily=Head,fontWeight=FontWeight.Black,fontSize=28.sp,lineHeight=28.sp,color=Ink)
            if(cue.line.isNotEmpty())Copy(cue.line,size=16)
            if(cue.more.isNotEmpty())Strong(cue.more,Modifier.padding(top=4.dp),16,Muted)
        }
    }
}
