package com.throwingwood.app

import com.throwingwood.ui.R

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.throwingwood.engine.*
import com.throwingwood.renderer.*
import org.json.JSONArray
import org.json.JSONObject

import android.Manifest
import android.app.*
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.*
import com.throwingwood.pitch.*
import kotlinx.coroutines.*
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private const val CHANNEL="pitch"
internal fun Context.allowed()=Build.VERSION.SDK_INT<33 || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED
internal fun Context.messagingReady()=FirebaseApp.getApps(this).isNotEmpty()
private suspend fun token()=suspendCancellableCoroutine<String>{c->
    FirebaseMessaging.getInstance().token.addOnSuccessListener {c.resume(it)}.addOnFailureListener {c.resumeWithException(it)}
}
/** Pushes can reach this build: Firebase configured, not a local build. */
val Game.pushConfigured get()=!local && context.messagingReady()
private val Game.pushDevice get()=PushDevice(api.vault) { path,method,body->api.send(path,method,body) }
/** Registers this device's FCM token with the api (`account/device`), once permission is given. */
suspend fun Game.enablePush()=pushDevice.register(token())
suspend fun Game.disablePush() {
    if(pushDevice.token==null)return
    pushDevice.remove()
    if(!local && context.messagingReady()) FirebaseMessaging.getInstance().deleteToken()
    context.getSystemService(NotificationManager::class.java).cancelAll()
}
/** This device's alerts and the account's "your turn" notes: what they are now, and [set] to change one. */
private class AlertSwitch(val configured:Boolean,val on:Boolean,val turns:Boolean,val set:(turns:Boolean,to:Boolean)->Unit)
@Composable private fun alertSwitch(g:Game):AlertSwitch {
    val tx=LocalPhrases.current
    val ctx=LocalContext.current
    // read again on coming back: the permission can be taken away in the system's settings
    var allowed by remember {mutableStateOf(ctx.allowed())}
    var on by remember {mutableStateOf(g.pushDevice.on(allowed))}
    fun look() {allowed=ctx.allowed();on=g.pushDevice.on(allowed)}
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {look()}
    fun switchTurns(to:Boolean) {
        val owner=g.accountId
        g.runTask {
            if(to && !on) {g.enablePush();look()}
            if(owner!=g.accountId || g.account.optBoolean("turnNotices")==to)return@runTask
            val account=g.api.send("account/turn-notices","PUT",obj("on" to to)).child("account")
            if(owner==g.accountId && account.str("id")==owner)g.refreshAccount()
        }
    }
    fun enable()=g.runTask {g.enablePush();look()}
    var forTurns by remember {mutableStateOf(false)}
    val ask=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if(!it)g.toast=tx("Alerts are off.") else if(forTurns)switchTurns(true) else enable()
    }
    return AlertSwitch(g.pushConfigured,on,on && g.account.optBoolean("turnNotices")) {turns,to->
        when {
            !to && turns -> switchTurns(false)
            !to -> g.runTask {g.disablePush();look()}
            !ctx.allowed() -> {forTurns=turns;ask.launch(Manifest.permission.POST_NOTIFICATIONS)}
            turns -> switchTurns(true)
            else -> enable()
        }
    }
}
/** Under a mode's games, where this build can be told of a turn. */
@Composable internal fun TurnNotices(g:Game) {
    if(!g.signed || !g.pushConfigured || !g.account.has("turnNotices"))return
    val tx=LocalPhrases.current
    val alerts=alertSwitch(g)
    NoticesRow(tx(if(alerts.turns)"You get a note when it is your turn." else "Get a note when it is your turn."),
        tx(if(alerts.turns)"TURN OFF" else "TURN ON"),!g.busy) {alerts.set(true,!alerts.turns)}
}
@Composable fun Alerts(g:Game) {
    val tx=LocalPhrases.current
    var watching by remember {mutableStateOf(obj())}
    val alerts=alertSwitch(g)
    fun reload(){g.runTask{watching=g.api.send("account/watch")}}
    LaunchedEffect(g.signed){if(g.signed)reload()}
    CardBox {
        Title(tx("Pitch alerts"))
        Copy(tx("Get a notification when people gather at a pitch you follow."))
        if(!alerts.configured) Copy(tx("Notifications are unavailable in this build. You can still follow pitches."))
        else Act(if(alerts.on)tx("Turn off") else tx("Turn on"),color=Gold,enabled=!g.busy){alerts.set(false,!alerts.on)}
        if(alerts.configured && g.signed && g.account.has("turnNotices")) {
            Title(tx("Your turn"))
            Copy(tx(if(alerts.turns)"You get a note when it is your turn." else "Get a note when it is your turn."))
            Act(tx(if(alerts.turns)"Turn off" else "Turn on"),id="turn-notices",enabled=!g.busy) {alerts.set(true,!alerts.turns)}
        }
        Title(tx("Following"))
        watching.items("watching").forEach {p->
            Line {
                Copy(p.label(tx),Modifier.weight(1f))
                Act(tx("Unfollow"),id="unfollow",Modifier){g.runTask{g.api.send("account/watch/${p.str("code")}","DELETE");reload()}}
            }
        }
    }
}
/** The language chosen in the app, where a push that starts no game can read it. Null: the device's. */
private fun Context.alertSettings()=getSharedPreferences("alerts",Context.MODE_PRIVATE)
fun Context.alertWords()=Phrases(alertSettings().getString("language",null)
    ?: LanguagePreference.resolve(resources.configuration.locales.toLanguageTags().split(',')))
/** Made again under its own id, a channel only takes the new name: the player's settings for it stay. */
fun Context.nameChannel() {
    getSystemService(NotificationManager::class.java).createNotificationChannel(
        NotificationChannel(CHANNEL,alertWords()("Pitches you follow"),NotificationManager.IMPORTANCE_DEFAULT))
}
/** Follows the app's language for as long as the game runs. Nothing changes while a signed-in
 *  player's account, which holds their choice, is still to be read. */
internal suspend fun Game.keepAlertLanguage() {
    snapshotFlow { Triple(api.signedIn && !signed,language.choice,language.effective) }.collect { (waiting,choice,_) ->
        if(waiting)return@collect
        // a phone 3.x registered says once that it takes the turn notices of every mode
        if(signed && pushConfigured)runTask(false) {pushDevice.renew(context.allowed())}
        context.alertSettings().edit().putString("language",choice).apply()
        if(context.getSystemService(NotificationManager::class.java).getNotificationChannel(CHANNEL)!=null)context.nameChannel()
    }
}
class PitchNotifications:FirebaseMessagingService() {
    override fun onNewToken(token:String) {
        if(AndroidBuild.DEBUG || localDevice())return
        val vault=Vault(this)
        if(vault.read("push")==null)return
        val api=Transport(Endpoints.production,vault,AndroidBuild.VERSION_NAME,AndroidBuild.BETA)
        if(!api.signedIn || !allowed())return
        runBlocking {
            runCatching { PushDevice(vault) { path,method,body->api.send(path,method,body) }.replace(token) }
        }
    }
    override fun onMessageReceived(message:RemoteMessage) {
        val id=message.data["pitch"] ?: return
        if(AndroidBuild.DEBUG || localDevice() || !Transport.validCode(id) || !allowed() || Vault(this).read("push")==null)return
        val manager=getSystemService(NotificationManager::class.java)
        nameChannel()
        // the pitch's lobby, as a player (counted as push_opened when it opens)
        val intent=Intent().setClassName(this,"com.throwingwood.app.MainActivity").setData(Uri.parse(PitchSocial.pushLink(id)))
        val pending=PendingIntent.getActivity(this,id.hashCode(),intent,PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        manager.notify(id,1,Notification.Builder(this,CHANNEL).setSmallIcon(R.drawable.notification)
            .setContentTitle("Kubb: Throwing Wood").setContentText(message.data["text"]).setContentIntent(pending).setAutoCancel(true).build())
    }
}
fun localDevice()=Build.FINGERPRINT.contains("generic") || Build.MODEL.startsWith("sdk_") || Build.HARDWARE in listOf("ranchu","goldfish")

/** After a follow: asks for notifications where they are not allowed yet, registers the device and says how it went (null: there are none to have). */
@Composable internal fun rememberNotify(g:Game):((Boolean?)->Unit)->Unit {
    val ctx=LocalContext.current
    var said by remember { mutableStateOf<(Boolean?)->Unit>({}) }
    fun registered(push:Boolean) {
        val say=said
        if(!push) return say(false)
        g.runTask(false) { runCatching { g.enablePush() }.onFailure { say(null) }.onSuccess { say(true) } }
    }
    val ask=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { registered(it) }
    return { say->
        said=say
        when {
            !g.pushConfigured -> say(null)
            // a token kept from before counts only while notifications are still allowed
            !ctx.allowed() -> ask.launch(Manifest.permission.POST_NOTIFICATIONS)
            g.api.vault.read("push")!=null -> say(true)
            else -> registered(true)
        }
    }
}
/**
 * FOLLOW / FOLLOWING in a pitch lobby's head (web 3.2.24, API.md "Watch a pitch"): shown
 * signed in on another person's open pitch (PitchSocial.followShown). The first follow asks
 * for notifications (Android 13 on) and registers the device; it follows whatever the answer.
 * On an end card ([end]) it is only offered: nothing where the pitch is already followed.
 */
@Composable fun FollowButton(g:Game,code:String,end:Boolean=false) {
    val tx=LocalPhrases.current
    var following by remember(code) { mutableStateOf<Boolean?>(null) }
    var offered by remember(code) { mutableStateOf(false) }
    LaunchedEffect(code,g.signed) {
        if(g.signed) g.runTask(false) {
            following=g.api.send("account/watch").items("watching").any { it.str("code")==code && (end || !it.optBoolean("auto")) }
            offered=following==false
        }
    }
    val notify=rememberNotify(g)
    if(end && !offered)return
    fun failed(e:Throwable) {
        g.toast=PitchSocial.followRefused((e as? Refusal)?.payload?.str("error"))
    }
    val on=following==true
    Act(tx(if(on) PitchSocial.FOLLOWING else PitchSocial.FOLLOW),id="follow",Modifier,if(on) Gold else Paper,following!=null) {
        g.runTask(false) {
            try {
                if(on) {
                    g.api.send("account/watch/$code","DELETE"); following=false; g.toast=PitchSocial.UNFOLLOWED
                } else {
                    g.api.send("account/watch/$code","PUT"); following=true
                    g.counts.add(com.throwingwood.pitch.Counts.Event.FOLLOWED)
                    notify { g.toast=PitchSocial.followSaid(it) }
                }
            } catch(e:CancellationException) { throw e } catch(e:Exception) { failed(e) }
        }
    }
}
