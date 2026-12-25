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
        Page.LOBBY->Lobby(g)
        Page.LOOKUP->Lookup(g)
        else->Unit
    }
}
/** This device can say where it is. */
internal const val LOCATES=true
/** A phone has no keys: a PIN is typed on the gate's own pad. */
internal const val PIN_PAD=true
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
/** A link goes to the phone's share sheet; the first follow asks for notifications. */
@Composable internal fun pitchDesk(g:Game):PitchDesk {
    val ctx=LocalContext.current
    val notify=rememberNotify(g)
    return PitchDesk({ctx.share(it);false},g::findAccount,notify)
}
/** A game found by its tag: who played and its replay. */
internal fun Game.openTaggedGame(found:JSONObject) {lookup=found;push(Page.LOOKUP)}
/** The lobby: a Kubb pitch's fills the window, another mode's is a card in front of its scenery. */
@Composable fun Lobby(g:Game) {
    g.revision
    val r=g.pitch ?: return
    val ctx=LocalContext.current
    if(r.modePitch)ModeLobby(g,r) {ctx.share(it);false}
    else KubbLobby(g,r,LobbyDoor({ctx.share("https://play.throwingwood.com/p/${r.code}")},{g.openPlayer(it)}) {FollowButton(g,r.code)})
}
@Composable fun Lookup(g:Game) {
    val tx=LocalPhrases.current
    val result=g.lookup
    val p=result.child("game")
    val ctx=LocalContext.current
    CardBox {
        Title(result.str("tag"))
        Copy(p.child("pitch").label(tx))
        p.items("players").forEach {u->Act(u.str("side")+" · "+u.label(tx),enabled=u.str("tag").isNotBlank()){g.openPlayer(u.str("tag"))}}
        if(result.isNull("replay")) Copy(tx("Replay unavailable")) else Act(tx("Watch replay"),id="watch-replay",color=Gold){g.runTask{g.watch(result.child("replay"))}}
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
        if(tag.isNotBlank()) g.openPlayer(tag) else g.toast=tx("{0}, watching",w.str("name"))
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
