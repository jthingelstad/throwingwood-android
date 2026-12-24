package com.throwingwood.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.throwingwood.engine.*
import com.throwingwood.pitch.KubbMode
import com.throwingwood.pitch.LobbyWords
import com.throwingwood.pitch.ModePitch
import com.throwingwood.pitch.Transport
import com.throwingwood.pitch.ACTIVE_LINE
import com.throwingwood.pitch.ACTIVE_USE_HERE
import com.throwingwood.renderer.stamp

/** Deliberately loopback-only in this build. All code entry works on a D-pad. */
@Composable internal fun ColumnScope.Join(g:Game) {
    val tx=LocalPhrases.current
    var code by remember { mutableStateOf("") }
    Heading(tx("Play a friend"))
    Copy(tx(LobbyWords.QUICK)+" · "+(if(g.signed)tx("signed in") else tx("guest")))
    Act(if(g.busy)tx("Connecting…") else tx("Make a pitch"),color=Gold,enabled=!g.busy){g.make()}
    if(g.signed)Column(Modifier.weight(1f,false).verticalScroll(rememberScrollState()).padding(bottom=3.dp),gap) {YourPitches(g,KubbMode.KUBB)}
    Label(tx("Join by code"))
    // a keyboard types or pastes the code or the whole link; a controller has the letters
    val letters=g.controls.glyphs!=null
    if(letters) {
        Strong(code.uppercase().ifEmpty { tx("Enter a pitch code") })
        for(row in "23456789abcdefghjkmnpqrstuvwxyz".chunked(8)) Line {
            for(key in row) Act(key.toString(),mod=Modifier.weight(1f),enabled=!g.busy) {
                if(code.length<24)code+=key
            }
        }
    } else {
        var input by remember { mutableStateOf(code) }
        Field(tx("Pitch code or link"),input) { input=it.take(200);code=invitationCode(input).orEmpty() }
    }
    Line {
        Quiet(tx("Back")){g.back()}
        if(letters)Quiet(tx("Delete")){code=code.dropLast(1)}
        Act(tx("Watch"),mod=Modifier.weight(1f),enabled=!g.busy && Transport.validCode(code)){g.runTask {g.openInvitation(code,watch=true)}}
        Act(tx("Join"),mod=Modifier.weight(1f),color=Gold,enabled=!g.busy && Transport.validCode(code)){g.runTask {g.openInvitation(code)}}
    }
}

@Suppress("DEPRECATION")
@Composable internal fun ColumnScope.Lobby(g:Game) {
    val tx=LocalPhrases.current
    g.revision
    val r=g.pitch ?: return
    if(r.modePitch) {
        Column(Modifier.weight(1f,false).verticalScroll(rememberScrollState()),gap) {
            BaseballLobby(g,r)
        }
        return
    }
    Heading(tx(LobbyWords.QUICK))
    Line {
        Strong(r.code.uppercase())
        // a friend who came by the link and has not sat yet is in no team below
        if(r.connected && !r.elsewhere)Copy(tx("{0} · {1} here",g.sceneName(r.sceneOf("day")),r.here))
    }
    if(r.status.isNotBlank())Copy(tx(r.status))
    AgainWaits(r)
    if(r.elsewhere) {
        Copy(tx(ACTIVE_LINE))
        Act(tx(ACTIVE_USE_HERE),enabled=!g.busy){g.runTask { r.useHere() }}
    } else if(r.status==ModePitch.PIN) PinAgain(g,r)
    else if(!r.connected) Act(tx("Reconnect")){r.connect()}
    else if(r.settingOut) Copy(tx("Setting out the pitch..."))
    else {
        Column(Modifier.weight(1f,false).verticalScroll(rememberScrollState()),gap) {
            for(side in listOf("A","B")) {
                Label(tx("Team {0}",side))
                val team=r.doc.child("teams").strings(side)
                for(id in team) {
                    val player=r.members.objects().find { it.str("id")==id }?.child("me")
                    Copy(player?.str("name") ?: r.doc.child("computers").child(id).let { tx.botName(it.str("name"),it.str("level","club")) })
                    // each person's throw on a line of its own, live with each `member`
                    if(player!=null) Copy(tx(com.throwingwood.pitch.PitchSocial.throwLine(player.str("throw"))),color=Muted,size=13)
                }
                if(!r.observer && r.you !in team) Act(tx("Join team {0}",side),enabled=r.canWrite) {
                    g.attempt { r.edit("joinTeam",obj("id" to r.you,"side" to side)) }
                }
            }
        }
        // the link the friend opens, as a mode's lobby gives it
        val clipboard=LocalClipboardManager.current
        var copied by remember(r) { mutableStateOf(false) }
        if(!r.observer) Act(if(copied)tx("Copied the link.") else tx("Copy link")) {
            clipboard.setText(androidx.compose.ui.text.AnnotatedString(g.baseballLink(r.code)))
            copied=true
        }
        // a newer setting this game cannot play, and why (docs/ENGINES.md)
        NewerOff(r)
        NewerSettings(r)
        TransferPicker(g,r)
        if(r.mine) Act(tx("Play"),color=Gold,enabled=r.canWrite){g.attempt {r.start(stamp())}}
        else Copy(tx(LobbyWords.HOST_STARTS))
    }
    Quiet(tx(if(r.observer)"Leave pitch" else "Home")){g.home()}
}

/** NEW PITCH: a quick one, its lobby holds the rest. */
fun Game.newPitch()=make()
/** This computer is not asked where it is: near means near the player card's city. */
@Composable internal fun Nearby(g:Game,got:(org.json.JSONObject)->Unit) {
    if(!g.card.has("city") || g.card.isNull("city"))Copy(LocalPhrases.current("No location yet. Try setting your city on your player card."))
}
/** A pitch's card, over the list it was opened from: what it is, and JOIN or WATCH. */
fun Game.pitchCard(code:String) {
    if(!Transport.validCode(code)) { error="Check the pitch code."; return }
    runTask { openCode(code,true) }
}
internal suspend fun Game.openCode(code:String,reportMissing:Boolean) {
    val from=page
    val p=try { pitchRecord(code) } catch(e:com.throwingwood.pitch.Refusal) {
        if(e.status!=404)throw e
        // a house is a lobby with no card of its own
        val house=api.send("pitches/list?filter=house").items("pitches").any { it.optBoolean("house") && it.str("code")==code }
        if(house)join(code) else if(reportMissing)error="Check the pitch code."
        return
    }
    if(page==from)show(p.label(phrases),p.label(phrases)) { PitchCard(this@openCode,p) }
}
@Composable private fun PitchCard(g:Game,p:org.json.JSONObject) {
    val tx=LocalPhrases.current
    val code=p.str("code")
    val scene=p.str("scene","day")
    var pin by remember { mutableStateOf(p.str("pinCode")) }
    SceneArt(scene,Modifier.fillMaxWidth().aspectRatio(2.4f).outline(Mint,6,2))
    Copy(listOf(g.sceneName(scene),tx.games(p.optInt("games")),p.str("tag")).filter { it.isNotEmpty() }.joinToString(" · "))
    if(p.optBoolean("pin"))Field(tx("Pitch PIN"),pin) { pin=it.filter(Char::isDigit).take(4) }
    fun go(watch:Boolean) { g.over=null;g.runTask { g.openInvitation(code,watch,pin) } }
    Line {
        Act(tx("Watch"),mod=Modifier.weight(1f),enabled=!g.busy) { go(true) }
        Act(tx("Join"),mod=Modifier.weight(1f),color=Gold,enabled=!g.busy) { go(false) }
    }
}
/** A #tag: a pitch's card or a game's replay. The desktop has no page for a player. */
fun Game.byTag(tag:String) {
    val id=tag.trim().removePrefix("#").uppercase()
    if(!id.matches(Regex("[A-Z0-9]{8}"))) { error="Check the tag.";return }
    runTask {
        val found=tagRecord(id)
        val replay=found.child("replay")
        val code=found.child("pitch").str("code")
        when {
            replay.has("start") || replay.has("setup") -> attempt { replayLocal(replay.put("names","check")) }
            Transport.validCode(code) -> openCode(code,true)
            else -> error="Check the tag."
        }
    }
}
