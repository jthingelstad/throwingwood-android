package com.throwingwood.app

import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import com.throwingwood.engine.*
import com.throwingwood.pitch.*
import com.throwingwood.renderer.stamp
import org.json.JSONObject

@Composable private fun PinField(pin:String,label:String="Four-digit PIN (optional)",change:(String)->Unit) {
    Field(LocalPhrases.current(label),pin,type=KeyboardType.NumberPassword) { value ->
        change(value.filter { it in '0'..'9' }.take(4))
    }
}

/** The pitch asks for its PIN, or the one given was wrong: another try. */
@Composable internal fun PinAgain(g:Game,r:Pitch) {
    var pin by remember(r){mutableStateOf("")}
    PinField(pin,"PIN, four numbers"){pin=it}
    Act(LocalPhrases.current("Join"),color=Gold,enabled=pin.length==4 && !g.busy) {
        g.runTask {g.openInvitation(r.code,r.observer,pin,requireMode=if(r.modePitch)r.mode else null)}
    }
}

@Composable internal fun BaseballInvitations(g:Game) {
    val tx=LocalPhrases.current
    val stage=checkNotNull(g.localGames)
    val mode=stage.selection
    Line {
        Heading(g.title(mode),30,Modifier.weight(1f))
        Quiet(tx("Back")){g.back()}
    }
    if(!g.signed || !g.friends) {
        Copy(tx(ModePitch.SIGN_IN))
        if(g.friends && g.accounts)Act(tx("Sign in"),"friend-sign-in",color=Gold) {g.push(Page.ACCOUNT)}
        return
    }
    val last=remember(g.accountId,mode) { g.lastMode(mode) }
    if(last!=null) {
        Act(tx("Resume")+" · "+last.uppercase(),"resume-invite",enabled=!g.busy) {
            g.runTask {g.openInvitation(last,requireMode=mode)}
        }
    }
    if(!g.modeAccess(mode)) {
        Copy(tx(ModePitch.PAUSED))
        return
    }
    if(!mode.race)ThrowRow(g.backyard.level) {g.backyard=g.backyard.copy(level=it);g.persist()}
    if(mode==KubbMode.BASEBALL) {
        Label(tx("Innings"))
        Segments((6..9).map {it.toString()},stage.innings.toString(),Modifier.fillMaxWidth()){stage.innings=it.toInt()}
    }
    Act(tx("Invite"),"baseball-create",color=Gold,enabled=!g.busy) {
        val innings=stage.innings
        g.beforeHosting(mode) {g.runTask {g.createPitch(mode,innings)}}
    }
    Copy(tx("The game starts when both players join."),color=Muted)
    var input by remember(g.accountId) {mutableStateOf("")}
    Field(tx("Pitch code or link"),input){input=it.take(200)}
    val code=invitationCode(input)
    BaseballEntry(g,mode,code!=null) {watch->
        if(code!=null)g.runTask { g.openInvitation(code,watch,requireMode=mode) }
    }
    YourPitches(g,mode)
}

/** The way back to a running match without its code: the account's own pitches in [mode], asked for on a press. */
@Composable internal fun YourPitches(g:Game,mode:KubbMode) {
    val tx=LocalPhrases.current
    var history by remember(g.accountId,mode){mutableStateOf<List<JSONObject>?>(null)}
    val owner=g.accountId
    val kubb=mode==KubbMode.KUBB
    Quiet(tx("Your pitches"),"baseball-history",enabled=!g.busy) {
        g.runTask {
            val entries=g.api.send("account/pitches"+if(kubb)"" else "?variant=${mode.id}").items("pitches")
            if(g.accountId==owner) history=entries.filter {
                (if(kubb)it.isNull("variant") else mode.validRecord(it)) && Transport.validCode(it.str("code"))
            }
        }
    }
    history?.let { entries ->
        if(entries.isEmpty())Copy(tx("No pitches found."))
        entries.forEach { p ->
            val code=p.str("code")
            Act(p.str("name").ifBlank {code.uppercase()},"baseball-resume",enabled=!g.busy) {
                g.runTask {if(kubb)g.openInvitation(code) else g.openInvitation(code,requireMode=mode)}
            }
        }
    }
}

@Composable private fun BaseballEntry(g:Game,mode:KubbMode,valid:Boolean,go:(watch:Boolean)->Unit) {
    val tx=LocalPhrases.current
    Line {
        Act(tx("Join"),"baseball-join",Modifier.weight(1f),Gold,enabled=valid && !g.busy){go(false)}
        Act(tx("Watch"),"baseball-watch",Modifier.weight(1f),enabled=valid && !g.busy){go(true)}
    }
}

/** [signIn] is what a player who is not signed in is offered: the invitation stays under it. */
@Composable internal fun BaseballInvitation(g:Game,p:JSONObject,signIn:@Composable ()->Unit) {
    val tx=LocalPhrases.current
    val mode=KubbMode.of(p.str("variant"),p.str("game"))
    if(mode==null || g.localGames==null || !mode.validRecord(p)) {Copy(tx(ModePitch.UPDATE));return}
    Heading(g.title(mode),28)
    Strong(p.label(tx))
    // found by its tag: the answer never says the code
    if(p.str("code").isBlank()) {Copy(tx("An invitation is needed to join this pitch."));return}
    if(!g.signed) {signIn();return}
    var pin by remember(p,g.accountId){mutableStateOf(p.str("pinCode"))}
    if(p.optBoolean("pin"))PinField(pin){pin=it}
    BaseballEntry(g,mode,pin.isEmpty() || pin.length==4){watch->g.enterBaseball(p,watch,pin,mode=mode)}
}

@Suppress("DEPRECATION")
@Composable internal fun BaseballLobby(g:Game,r:Pitch,share:((String)->Unit)?=null) {
    // Pitch mutates in place. Read its revision inside the shared lobby
    // itself, since the containing card can keep the same content lambda.
    g.revision
    val tx=LocalPhrases.current
    val m=messages()
    val mode=r.mode
    Heading(g.title(mode),30)
    Strong(r.code.uppercase())
    if(r.status.isNotBlank())Copy(tx(r.status))
    if(r.status==ModePitch.NO_CARD)Copy(tx("Check your connection, then try again."))
    if(r.elsewhere) {
        Copy(tx(ACTIVE_LINE))
        Act(tx(ACTIVE_USE_HERE),enabled=!g.busy){g.runTask {r.useHere()}}
    } else if(!r.connected) {
        if(r.status==ModePitch.PIN) PinAgain(g,r)
        else if(r.stopped)Act(tx("Reconnect")){r.connect()}
    } else if(r.settingOut)Copy(tx("Setting out the pitch..."))
    else if(r.n==0) {
        val count=r.doc.child("variantOptions").optInt("innings",6)
        val waiting=listOf("A","B").any {ModePitch.seats(r.doc,it).isBlank()}
        val canHost=r.mine && r.canWrite && g.modeAccess(mode)
        if(mode==KubbMode.BASEBALL && waiting && canHost) {
            Label(tx("Innings"))
            Segments((6..9).map {it.toString()},count.toString(),Modifier.fillMaxWidth()) {
                if(r.n==0 && r.mine && r.canWrite)r.edit("setOptions",ModePitch.options(it.toInt()))
            }
        } else if(mode==KubbMode.BASEBALL)Copy(tx("Innings")+" · "+count)
        for(side in listOf("A","B")) {
            val seat=ModePitch.seats(r.doc,side)
            val member=r.members.objects().find {it.str("id")==seat}
            val name=if(seat==r.you)tx("You") else member?.child("me")?.str("name").orEmpty()
            Line {
                Label(tx("Team {0}",side))
                Copy(name.ifBlank {tx("Waiting for a friend")},Modifier.weight(1f))
            }
        }
        // a race starts with both there: who is missing, and the link to send them again
        val away=r.waitingFor
        if(away!=null) {
            Copy(tx("Waiting for {0}",away))
            Copy(tx("The race starts when you are both here."))
        }
        if(r.observer)Copy(tx("Watching"))
        else if((waiting || away!=null) && g.modeAccess(mode)) {
            if(waiting)Copy(m("sharePitch.modeTitle"))
            val clipboard=LocalClipboardManager.current
            var copied by remember(r){mutableStateOf(false)}
            Act(if(share!=null)m("sharePitch.modeShare") else tx("Copy link"),"baseball-invite",color=Gold,
                enabled=r.live && ModePitch.seats(r.doc,"A").isNotBlank()) {
                if(share!=null)share(g.baseballInvite(r.code)) else {
                    clipboard.setText(AnnotatedString(g.baseballLink(r.code)))
                    copied=true
                }
            }
            if(copied)Copy(m("sharePitch.copied"))
            if(waiting)Copy(tx("The game starts when both players join."))
        } else if(canHost) Act(tx("Play"),color=Gold){g.runTask {r.start(stamp())}}
    }
    TransferPicker(g,r)
    // a player keeps their seat: only a watcher leaves
    Quiet(tx(if(r.observer)"Leave pitch" else "Home")){g.home()}
}

@Composable internal fun BaseballRematch(g:Game) {
    g.revision
    val r=g.pitch ?: return
    val mode=r.mode
    val tx=LocalPhrases.current
    if(r.status.isNotEmpty())Copy(tx(r.status))
    if(r.playingSide==null)Copy(tx("The players start the next game."))
    else if(g.modeAccess(mode))Act(tx("Play again"),"play-again",color=Gold,enabled=r.canWrite){g.baseballAgain()}
    else Copy(tx(ModePitch.PAUSED))
}

/** PLAY AGAIN and LOBBY after a shared Kubb match are every player's (engine 1.13.1): AGAIN asks the
 *  host to start the next one at once, as on the web and the iPhone. */
/** The lobby's line while Play again waits for somebody who has gone. */
@Composable internal fun AgainWaits(r:Pitch) {
    r.waitingFor?.let { Copy(LocalPhrases.current("Waiting for {0}. The next match starts when they are back.",it)) }
}
/** How many are on the pitch now, not away. */
internal val Pitch.here get()=members.objects().count { it.optBoolean("connected") }
@Composable internal fun KubbRematch(g:Game,r:Pitch) {
    val tx=LocalPhrases.current
    if(r.observer) {Copy(tx("The players start the next game."));return}
    fun back()=obj("n" to r.n,"win" to g.session.winner)
    Act(tx("Play again"),"play-again",color=Gold) {r.edit("backToLobby",back().put("again",true))}
    Act(tx("Lobby"),"lobby") {r.edit("backToLobby",back())}
}
