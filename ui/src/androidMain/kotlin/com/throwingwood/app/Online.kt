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
    return PitchDesk({ctx.share(it);false},notify)
}
internal fun Game.playTagged(replay:JSONObject)=runTask {
    try {watch(replay)} catch(_:EngineException) {error=NO_REPLAY_HERE}
}
/** The lobby: a Kubb pitch's fills the window, another mode's is a card in front of its scenery. */
@Composable fun Lobby(g:Game) {
    g.revision
    val r=g.pitch ?: return
    val ctx=LocalContext.current
    if(r.modePitch)ModeLobby(g,r) {ctx.share(it);false}
    else KubbLobby(g,r,LobbyDoor({ctx.share("https://play.throwingwood.com/p/${r.code}")},{g.openPlayer(it)}) {FollowButton(g,r.code)})
}
fun Game.watch(r:JSONObject) {
    if(!r.has("start") && !r.has("setup")){error="Replay unavailable.";return}
    replay(r.put("names","check"))
}
fun Game.fetchReplay(code:String,n:Int?=null)=runTask {
    val data=api.replay(code,n,"any")
    watch(data.child("replay"))
}

