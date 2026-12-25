package com.throwingwood.app

import androidx.compose.ui.text.input.KeyboardType
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*
import com.throwingwood.engine.*
import com.throwingwood.renderer.*
import org.json.JSONArray
import org.json.JSONObject

import android.Manifest
import android.annotation.SuppressLint
import android.location.LocationManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.throwingwood.pitch.*
import kotlin.random.Random

@Composable fun Online(g:Game) {
    val tx=LocalPhrases.current
    when(g.page) {
        Page.PITCH->PitchPage(g,g.detail)
        Page.LOBBY->Lobby(g)
        Page.LOOKUP->Lookup(g)
        else->Unit
    }
}
/** This device can say where it is. */
internal const val LOCATES=true
@SuppressLint("MissingPermission")
@Composable fun Nearby(g:Game,failed:(String)->Unit={g.error=it},got:(JSONObject)->Unit) {
    val tx=LocalPhrases.current
    val location=g.context.getSystemService(LocationManager::class.java)
    val ask=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){allowed->
        if(allowed) {
            val fix=location.getProviders(true).mapNotNull {runCatching {location.getLastKnownLocation(it)}.getOrNull()}.maxByOrNull{it.time}
            if(fix!=null) got(obj("lat" to fix.latitude,"lon" to fix.longitude)) else failed("Your location could not be found just now. Try again, or pick a town.")
        } else failed("Allow approximate location, or pick a town.")
    }
    Act(tx("USE MY LOCATION"),"use-approximate-location",Modifier,LocalSkin.current.field){ask.launch(Manifest.permission.ACCESS_COARSE_LOCATION)}
}
@Composable fun PitchPage(g:Game,p:JSONObject){
    val tx=LocalPhrases.current
    val ctx=LocalContext.current
    val code=p.str("code")
    if(!p.isNull("variant")) {
        CardBox {
            BaseballInvitation(g,p) {
                if(g.api.signedIn) {
                    // signed in, and the account is still to be read
                    Copy(tx("Connecting…"))
                    Act(tx("Try again"),id="invite-again"){g.findAccount()}
                } else {
                    Copy(tx("Sign in to play with a friend."))
                    if(g.accounts)Act(tx("Sign in"),id="invite-sign-in",color=Gold){g.push(Page.ACCOUNT)}
                }
            }
        }
        return
    }
    val owner=p.optBoolean("mine")
    val scene=p.str("scene","day")
    var pin by remember(code){mutableStateOf(p.str("pinCode"))}
    var follow by remember(code){mutableStateOf(p.optBoolean("followed"))}
    LaunchedEffect(code,g.signed){
        if(g.signed && code.isNotBlank())g.runTask(false){
            follow=g.api.send("account/watch").items("watching").any{it.str("code")==code && !it.optBoolean("auto")}
        }
    }
    var remove by remember {mutableStateOf(false)}
    var players by remember {mutableStateOf(obj())}
    Banner(scene,p.label(tx))
    CardBox {
        Copy("${g.sceneName(scene)} · ${tx(p.str("mode").title())} · ${tx.games(p.optInt("games"))}  ${p.str("tag")}")
        if(code.isBlank()) { Copy(tx("An invitation is needed to join this pitch."));return@CardBox }
        if(p.optBoolean("pin")) Field(tx("Pitch PIN"),pin,type=KeyboardType.NumberPassword){pin=it.take(4)}
        if(p.isNull("faded") || p.opt("faded")==false || p.optBoolean("house")) Line {
            Act(tx("Join"),id="join",Modifier.weight(1f),Gold){g.join(code,pin=pin)}
            Act(tx("Watch"),id="watch",Modifier.weight(1f)){g.join(code,true,pin)}
        }
        Act(tx("Invite"),id="invite"){ctx.share("https://play.throwingwood.com/p/$code")}
        if(PitchSocial.cardFollowShown(g.signed,p)) {
            // a PIN that has not let this player in: the api refuses the follow, so the card says why
            if(!follow && (p.optBoolean("playersHidden") || players.optBoolean("hidden"))) Copy(tx(PitchSocial.FOLLOW_PIN))
            else Act(if(follow)tx("Unfollow") else tx("Follow")){g.runTask{
                try {g.api.send("account/watch/$code",if(follow)"DELETE" else "PUT");follow=!follow}
                catch(e:Refusal) {if(e.status==401)throw e;g.toast=PitchSocial.followRefused(e.payload.str("error"))}
            }}
        }
        Act(tx("Who played here"),id="who-played-here"){g.runTask {players=g.api.send("pitch/$code/players?sort=games")}}
        if(players.optBoolean("hidden")) Copy(tx(PitchSocial.PLAYED_HIDDEN))
        else if(players.has("total")) Copy(tx(if(players.optInt("total")==1)"1 player" else "{0} players",players.optInt("total")))
        players.items("players").forEach {u->Act(u.label(tx)+" · "+u.optInt("games"),enabled=u.str("tag").isNotBlank()){g.byTag(u.str("tag"))}}
        if(p.optInt("games")>0) Act(tx("Watch last game"),id="watch-last-game"){g.fetchReplay(code)}
        if(owner) {
            if(!p.isNull("faded"))Act(tx("Open again"),id="open-again"){g.runTask{g.detail=g.api.send("pitch/$code/open-again","POST").child("pitch")}}
            Act(tx(LobbyWords.CHANGE_SCENE),id="change-scene"){g.chooseScene {id->g.runTask{g.detail=g.api.send("pitch/$code/scene","PUT",obj("scene" to id)).child("pitch")}}}
            Act(tx("Pull up stakes"),id="pull-up-stakes",color=Red){remove=true}
        }
    }
    if(remove)Confirm(tx("Pull up stakes?"),tx("This removes the pitch from the directory."),tx("Remove"),{remove=false}){
        g.runTask {g.api.send("pitch/$code","DELETE");g.tab(Page.PITCHES)}
    }
}
/** The lobby: a Kubb pitch's fills the window, another mode's is a card. */
@Composable fun Lobby(g:Game) {
    g.revision
    val r=g.pitch ?: return
    val ctx=LocalContext.current
    if(r.modePitch)CardBox { BaseballLobby(g,r) {ctx.share(it)} }
    else KubbLobby(g,r,LobbyDoor({ctx.share("https://play.throwingwood.com/p/${r.code}")},{g.byTag(it)}) {FollowButton(g,r.code)})
}
@Composable fun Lookup(g:Game) {
    val tx=LocalPhrases.current
    val result=g.lookup
    val kind=result.str("kind")
    val p=result.child(kind)
    val ctx=LocalContext.current
    if(kind=="pitch") PitchPage(g,p)
    else CardBox {
        Title(p.str("name",result.str("tag")))
        if(kind=="player") {
            Art("Art/avatars/"+p.str("king","day-king")+"-256.png",Modifier.size(96.dp))
            PitchSocial.place(p.child("city").str("name"),p.str("country")).ifEmpty { null }?.let { Copy(tx(it)) }
            if(p.has("withYou"))Copy(tx(if(p.optInt("withYou")==1)"1 game with you" else "{0} games with you",p.optInt("withYou")))
            p.items("pitchList").forEach {q->Act(q.label(tx)){g.pitchCard(q.str("code"))}}
            FlowRow {com.throwingwood.pitch.ApiReaders.earnedBadges(p).forEach {(id,rank)->
                val single=g.definitions.items("badges").find {it.str("id")==id}?.child("levels")?.has("one") ?: carriesBadge(id,"one")
                BadgeImage(g,id,com.throwingwood.pitch.Catalogs.level(rank,single))
            }}
        } else {
            Copy(p.child("pitch").label(tx))
            p.items("players").forEach {u->Act(u.str("side")+" · "+u.label(tx),enabled=u.str("tag").isNotBlank()){g.byTag(u.str("tag"))}}
            if(result.isNull("replay")) Copy(tx("Replay unavailable")) else Act(tx("Watch replay"),id="watch-replay",color=Gold){g.runTask{g.watch(result.child("replay"))}}
        }
        Act(tx("Share"),id="share"){ctx.share(g.tagLink(result.str("tag")))}
    }
}
fun Game.watch(r:JSONObject) {
    if(!r.has("start") && !r.has("setup")){error="Replay unavailable.";return}
    replay(r.put("names","check"))
}
fun Game.fetchReplay(code:String,n:Int?=null)=runTask {
    val data=api.replay(code,n,"any")
    watch(data.child("replay"))
}

/**
 * Who is watching, over a match (web 3.2.22, PROTOCOL.md section 12 item 20a): the
 * connected observers' faces under the header, at most four then how many more, each
 * opening that member's player card (a guest, who has none, says who it is).
 */
@Composable fun WatchersRow(g:Game,r:Pitch,mod:Modifier) {
    val tx=LocalPhrases.current
    val list=PitchSocial.watchers(r.members,r.you)
    if(list.isEmpty()) return
    fun open(w:JSONObject) {
        val tag=w.child("card").str("tag")
        if(tag.isNotBlank()) g.byTag(tag) else g.toast=tx("{0}, watching",w.str("name"))
    }
    Row(mod.boxed(Paper).padding(8.dp,4.dp),Arrangement.spacedBy(4.dp),Alignment.CenterVertically) {
        Copy(tx(PitchSocial.WATCHING),size=13)
        for(w in list.take(PitchSocial.FACES)) {
            val king=w.child("card").str("king")
            val face=if(king.isEmpty()) "day-king" else if('-' in king) king else "$king-king"
            Art("Art/avatars/$face-256.png",Modifier.size(30.dp).alpha(if(king.isEmpty()) .5f else 1f)
                .border(2.dp,if(w.optBoolean("you")) Gold else Ink,CircleShape).woodClick { open(w) },tx("{0}, watching",w.str("name")))
        }
        val rest=list.drop(PitchSocial.FACES)
        if(rest.isNotEmpty()) Box(Modifier.size(30.dp).border(2.dp,Ink,CircleShape).woodClick { open(rest.first()) },Alignment.Center) {
            Copy("+${rest.size}",size=13)
        }
    }
}
