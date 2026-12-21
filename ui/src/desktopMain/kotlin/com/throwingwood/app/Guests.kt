package com.throwingwood.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.throwingwood.engine.*
import com.throwingwood.pitch.LobbyWords
import com.throwingwood.pitch.Transport
import com.throwingwood.pitch.ACTIVE_LINE
import com.throwingwood.pitch.ACTIVE_USE_HERE
import com.throwingwood.renderer.stamp

/** Deliberately loopback-only in this build. All code entry works on a D-pad. */
@Composable internal fun Join(g:Game) {
    var code by remember { mutableStateOf("") }
    Heading("Play a friend")
    Copy("Local Quick Pitch · "+(if(g.signed)"signed in" else "guest"))
    Act(if(g.busy)"Connecting…" else "Make a pitch",color=Gold,enabled=!g.busy){g.make()}
    Label("Join by code")
    Strong(code.uppercase().ifEmpty { "Enter a pitch code" })
    for(row in "23456789abcdefghjkmnpqrstuvwxyz".chunked(6)) Line {
        for(key in row) Act(key.toString(),mod=Modifier.weight(1f),enabled=!g.busy) {
            if(code.length<24)code+=key
        }
    }
    Line {
        Quiet("Back"){g.back()}
        Quiet("Delete"){code=code.dropLast(1)}
        Act("Watch",mod=Modifier.weight(1f),enabled=!g.busy && Transport.validCode(code)){g.join(code,watch=true)}
        Act("Join",mod=Modifier.weight(1f),color=Gold,enabled=!g.busy && Transport.validCode(code)){g.join(code)}
    }
}

@Composable internal fun ColumnScope.Lobby(g:Game) {
    g.revision
    val r=g.pitch ?: return
    Heading(LobbyWords.QUICK)
    Strong(r.code.uppercase())
    if(r.status.isNotBlank())Copy(r.status)
    if(r.elsewhere) {
        Copy(ACTIVE_LINE)
        Act(ACTIVE_USE_HERE,enabled=!g.busy){g.runTask { r.useHere() }}
    } else if(!r.connected) Act("Reconnect"){r.connect()}
    else {
        Column(Modifier.weight(1f,false).verticalScroll(rememberScrollState()),gap) {
            for(side in listOf("A","B")) {
                Label("Team $side")
                val team=r.doc.child("teams").strings(side)
                for(id in team) {
                    val player=r.members.objects().find { it.str("id")==id }?.child("me")
                    Copy(player?.str("name") ?: r.doc.child("computers").child(id).str("name","Bot"))
                    // each person's throw on a line of its own, live with each `member`
                    if(player!=null) Copy(com.throwingwood.pitch.PitchSocial.throwLine(player.str("throw")),color=Muted,size=13)
                }
                if(!r.observer && r.you !in team) Act("Join team $side",enabled=r.canWrite) {
                    g.attempt { r.edit("joinTeam",obj("id" to r.you,"side" to side)) }
                }
            }
        }
        // a newer setting this game cannot play, and why (docs/ENGINES.md)
        NewerOff(r)
        NewerSettings(r)
        if(r.mine) Act("Play",color=Gold,enabled=r.canWrite){g.attempt {r.start(stamp())}}
        else Copy(LobbyWords.HOST_STARTS)
    }
    Quiet("Leave pitch"){g.home()}
}
