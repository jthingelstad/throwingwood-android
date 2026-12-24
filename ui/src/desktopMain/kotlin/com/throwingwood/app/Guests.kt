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
@Composable internal fun ColumnScope.Join(g:Game,tab:Boolean=false) {
    val tx=LocalPhrases.current
    var code by remember { mutableStateOf("") }
    if(!tab)Heading(tx("Play a friend"))
    Copy(tx(LobbyWords.QUICK)+" · "+(if(g.signed)tx("signed in") else tx("guest")))
    Act(if(g.busy)tx("Connecting…") else tx("Make a pitch"),color=Gold,enabled=!g.busy){g.make()}
    if(g.signed)Column(if(tab)Modifier else Modifier.weight(1f,false).verticalScroll(rememberScrollState()).padding(bottom=3.dp),gap) {YourPitches(g,KubbMode.KUBB)}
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
        if(!tab)Quiet(tx("Back")){g.back()}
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
