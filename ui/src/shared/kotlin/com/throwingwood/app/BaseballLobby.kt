package com.throwingwood.app

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import com.throwingwood.engine.*
import com.throwingwood.pitch.*
import com.throwingwood.renderer.stamp
import org.json.JSONObject

@Composable private fun PinField(pin:String,change:(String)->Unit) {
    Field(LocalPhrases.current("Four-digit PIN (optional)"),pin) { value ->
        change(value.filter { it in '0'..'9' }.take(4))
    }
}

@Composable internal fun BaseballInvitations(g:Game) {
    val tx=LocalPhrases.current
    val stage=checkNotNull(g.localGames)
    Line {
        Heading("Baseball Kubb",30,Modifier.weight(1f))
        Quiet(tx("Back")){g.back()}
    }
    if(!g.signed || !g.friends || !g.api.endpoints.local) {
        Copy(tx(BaseballPitch.ACCESS))
        return
    }
    val last=remember(g.accountId) { g.lastBaseballCode() }
    var pin by remember(g.accountId) {mutableStateOf("")}
    if(last!=null) {
        Act(tx("Resume")+" · "+last.uppercase(),"resume-invite",enabled=!g.busy) {
            g.runTask {g.openInvitation(last,pin=pin,requireBaseball=true)}
        }
    }
    if(!g.baseballAccess) {
        Copy(tx(BaseballPitch.ACCESS))
        return
    }
    var make by remember(g.accountId) {mutableStateOf(last==null)}
    Line {
        Act(tx("New pitch"),"baseball-new",Modifier.weight(1f),if(make)Gold else Paper){make=true;pin=""}
        Act(tx("Join by code"),"baseball-code",Modifier.weight(1f),if(make)Paper else Gold){make=false;pin=""}
    }
    ThrowRow(g.backyard.level) {g.backyard=g.backyard.copy(level=it);g.persist()}
    if(make) {
        var title by remember(g.accountId) {mutableStateOf("")}
        Label(tx("Innings"))
        Segments((6..9).map {it.toString()},stage.innings.toString(),Modifier.fillMaxWidth()){stage.innings=it.toInt()}
        Field(tx("Pitch name (optional)"),title){title=it.take(40)}
        PinField(pin){pin=it}
        Act(tx("Make pitch"),"baseball-create",color=Gold,enabled=!g.busy && (pin.isEmpty() || pin.length==4)) {
            g.runTask {g.createBaseballPitch(stage.innings,title,pin)}
        }
    } else {
        var input by remember(g.accountId) {mutableStateOf("")}
        Field(tx("Pitch code or link"),input){input=it.take(200)}
        PinField(pin){pin=it}
        val code=invitationCode(input)
        BaseballEntry(g,code!=null && (pin.isEmpty() || pin.length==4)) {watch->
            if(code!=null)g.runTask { g.openInvitation(code,watch,pin,requireBaseball=true) }
        }
    }
    Copy(tx("The game starts when both players join."),color=Muted)
    var history by remember(g.accountId){mutableStateOf<List<JSONObject>?>(null)}
    val owner=g.accountId
    Quiet(tx("Your pitches"),"baseball-history",enabled=!g.busy) {
        g.runTask {
            val entries=g.api.send("account/pitches?variant=baseball").items("pitches")
            if(g.accountId==owner) history=entries.filter {
                BaseballPitch.validRecord(it) && Transport.validCode(it.str("code"))
            }
        }
    }
    history?.let { entries ->
        if(entries.isEmpty())Copy(tx("No pitches found."))
        entries.forEach { p ->
            val code=p.str("code")
            Act(p.str("name").ifBlank {code.uppercase()},"baseball-resume",enabled=!g.busy) {
                g.runTask {g.openInvitation(code,requireBaseball=true)}
            }
        }
    }
}

@Composable private fun BaseballEntry(g:Game,valid:Boolean,go:(watch:Boolean)->Unit) {
    val tx=LocalPhrases.current
    Line {
        Act(tx("Join"),"baseball-join",Modifier.weight(1f),Gold,enabled=valid && !g.busy){go(false)}
        Act(tx("Watch"),"baseball-watch",Modifier.weight(1f),enabled=valid && !g.busy && g.baseballAccess){go(true)}
    }
}

@Composable internal fun BaseballInvitation(g:Game,p:JSONObject) {
    val tx=LocalPhrases.current
    Heading("Baseball Kubb",28)
    if(!BaseballPitch.validRecord(p)) {Copy(tx(BaseballPitch.UPDATE));return}
    if(!g.signed || g.localGames==null || !g.api.endpoints.local) {Copy(tx(BaseballPitch.ACCESS));return}
    Strong(p.label(tx))
    var pin by remember(p,g.accountId){mutableStateOf(p.str("pinCode"))}
    if(p.optBoolean("pin"))PinField(pin){pin=it}
    BaseballEntry(g,pin.isEmpty() || pin.length==4){watch->g.enterBaseball(p,watch,pin)}
}

@Suppress("DEPRECATION")
@Composable internal fun BaseballLobby(g:Game,r:Pitch,share:((String)->Unit)?=null) {
    val tx=LocalPhrases.current
    val m=messages()
    Heading("Baseball Kubb",30)
    Strong(r.code.uppercase())
    if(r.status.isNotBlank())Copy(tx(r.status))
    if(r.elsewhere) {
        Copy(tx(ACTIVE_LINE))
        Act(tx(ACTIVE_USE_HERE),enabled=!g.busy){g.runTask {r.useHere()}}
    } else if(!r.connected) {
        if(r.status==BaseballPitch.PIN) {
            var pin by remember(r){mutableStateOf("")}
            PinField(pin){pin=it}
            Act(tx("Reconnect"),enabled=pin.length==4 && !g.busy) {
                g.runTask {g.openInvitation(r.code,r.observer,pin,requireBaseball=true)}
            }
        } else if(r.stopped)Act(tx("Reconnect")){r.connect()}
    } else if(r.n==0) {
        val count=r.doc.child("variantOptions").optInt("innings",6)
        val waiting=listOf("A","B").any {BaseballPitch.seats(r.doc,it).isBlank()}
        val canHost=r.mine && r.canWrite && g.baseballAccess
        if(waiting && canHost) {
            Label(tx("Innings"))
            Segments((6..9).map {it.toString()},count.toString(),Modifier.fillMaxWidth()) {
                if(r.n==0 && r.mine && r.canWrite)r.edit("setOptions",BaseballPitch.options(it.toInt()))
            }
        } else Copy(tx("Innings")+" · "+count)
        for(side in listOf("A","B")) {
            val seat=BaseballPitch.seats(r.doc,side)
            val member=r.members.objects().find {it.str("id")==seat}
            val name=if(seat==r.you)tx("You") else member?.child("me")?.str("name").orEmpty()
            Line {
                Label(tx("Team {0}",side))
                Copy(name.ifBlank {tx("Waiting for a friend")},Modifier.weight(1f))
            }
        }
        if(r.observer)Copy(tx("Watching"))
        else if(waiting && g.baseballAccess) {
            Copy(m("sharePitch.modeTitle"))
            val clipboard=LocalClipboardManager.current
            var copied by remember(r){mutableStateOf(false)}
            Act(if(share!=null)m("sharePitch.modeShare") else tx("Copy link"),"baseball-invite",color=Gold,
                enabled=r.live && BaseballPitch.seats(r.doc,"A").isNotBlank()) {
                if(share!=null)share(g.baseballInvite(r.code)) else {
                    clipboard.setText(AnnotatedString(g.baseballLink(r.code)))
                    copied=true
                }
            }
            if(copied)Copy(m("sharePitch.copied"))
            Copy(tx("The game starts when both players join."))
        } else if(canHost) Act(tx("Play"),color=Gold){g.runTask {r.start(stamp())}}
    }
    Quiet(tx("Leave pitch")){g.home()}
}

@Composable internal fun BaseballRematch(g:Game) {
    g.revision
    val r=g.pitch ?: return
    val tx=LocalPhrases.current
    if(r.status.isNotEmpty())Copy(tx(r.status))
    if(r.playingSide==null)Copy(tx("The players start the next game."))
    else if(g.baseballAccess)Act(tx("Play again"),"play-again",color=Gold,enabled=r.canWrite){g.baseballAgain()}
    else Copy(tx(BaseballPitch.ACCESS))
}
