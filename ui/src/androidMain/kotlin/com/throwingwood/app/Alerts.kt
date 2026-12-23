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
private fun device(token:String)=obj("platform" to com.throwingwood.pitch.ApiNames.ANDROID_DEVICE,"token" to token)
internal fun Context.messagingReady()=FirebaseApp.getApps(this).isNotEmpty()
private suspend fun token()=suspendCancellableCoroutine<String>{c->
    FirebaseMessaging.getInstance().token.addOnSuccessListener {c.resume(it)}.addOnFailureListener {c.resumeWithException(it)}
}
/** Pushes can reach this build: Firebase configured, not a local build. */
val Game.pushConfigured get()=!local && context.messagingReady()
/** Registers this device's FCM token with the api (`account/device`), once permission is given. */
suspend fun Game.enablePush() {
    val t=token()
    api.send("account/device","PUT",device(t).put("modeTurns",true))
    api.vault.put("push",t)
}
suspend fun Game.disablePush() {
    val old=api.vault.read("push") ?: return
    api.send("account/device","DELETE",device(old))
    api.vault.put("push",null)
    if(!local && context.messagingReady()) FirebaseMessaging.getInstance().deleteToken()
    context.getSystemService(NotificationManager::class.java).cancelAll()
}
@Composable fun Alerts(g:Game) {
    val tx=LocalPhrases.current
    var on by remember {mutableStateOf(g.api.vault.read("push")!=null)}
    var watching by remember {mutableStateOf(obj())}
    val ctx=LocalContext.current
    val configured=!g.local && ctx.messagingReady()
    fun reload(){g.runTask{watching=g.api.send("account/watch")}}
    LaunchedEffect(g.signed){if(g.signed)reload()}
    fun enable() {
        g.runTask { g.enablePush();on=true }
    }
    val ask=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){if(it)enable() else g.toast=tx("Alerts are off.")}
    CardBox {
        Title(tx("Pitch alerts"))
        Copy(tx("Get a notification when people gather at a pitch you follow."))
        if(!configured) Copy(tx("Notifications are unavailable in this build. You can still follow pitches."))
        else Act(if(on)tx("Turn off") else tx("Turn on"),color=Gold,enabled=!g.busy){
            if(on)g.runTask{g.disablePush();on=false} else if(ctx.allowed())enable() else ask.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        if(g.signed && g.account.has("turnNotices")) {
            val owner=g.accountId
            val turns=g.account.optBoolean("turnNotices")
            Title(tx("Your turn"))
            Copy(tx(if(turns)"You get a note when it is your turn." else "Get a note when it is your turn."))
            Act(tx(if(turns)"Turn off" else "Turn on"),id="turn-notices",enabled=!g.busy) {
                g.runTask {
                    val account=g.api.send("account/turn-notices","PUT",obj("on" to !turns)).child("account")
                    if(owner==g.accountId && account.str("id")==owner)g.refreshAccount()
                }
            }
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
        context.alertSettings().edit().putString("language",choice).apply()
        if(context.getSystemService(NotificationManager::class.java).getNotificationChannel(CHANNEL)!=null)context.nameChannel()
    }
}
class PitchNotifications:FirebaseMessagingService() {
    override fun onNewToken(token:String) {
        if(AndroidBuild.DEBUG || localDevice())return
        val vault=Vault(this)
        val old=vault.read("push") ?: return
        val api=Transport(Endpoints.production,vault,AndroidBuild.VERSION_NAME,AndroidBuild.BETA)
        if(!api.signedIn || !allowed() || old==token)return
        runBlocking {
            runCatching {
                api.send("account/device","PUT",device(token).put("modeTurns",true))
                if(vault.read("push")==old) vault.put("push",token)
                api.send("account/device","DELETE",device(old))
            }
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

/**
 * FOLLOW / FOLLOWING in a pitch lobby's head (web 3.2.24, API.md "Watch a pitch"): shown
 * signed in on another person's open pitch (PitchSocial.followShown). The first follow asks
 * for notifications (Android 13 on) and registers the device; it follows whatever the answer.
 */
@Composable fun FollowButton(g:Game,code:String) {
    val tx=LocalPhrases.current
    var following by remember(code) { mutableStateOf<Boolean?>(null) }
    val ctx=LocalContext.current
    LaunchedEffect(code,g.signed) {
        if(g.signed) g.runTask(false) {
            following=g.api.send("account/watch").items("watching").any { it.str("code")==code && !it.optBoolean("auto") }
        }
    }
    fun said(push:Boolean?) { g.toast=PitchSocial.followSaid(push) }
    fun registered(push:Boolean) {
        if(!push) return said(false)
        g.runTask(false) { runCatching { g.enablePush() }.onFailure { said(null) }.onSuccess { said(true) } }
    }
    val ask=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { registered(it) }
    fun failed(e:Throwable) {
        g.toast=if(e is Refusal && e.status==400 && e.payload.str("error")=="too-many") PitchSocial.FOLLOW_TOO_MANY else PitchSocial.FOLLOW_FAILED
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
                    when {
                        !g.pushConfigured -> said(null)
                        // a token kept from before counts only while notifications are still allowed
                        !ctx.allowed() -> ask.launch(Manifest.permission.POST_NOTIFICATIONS)
                        g.api.vault.read("push")!=null -> said(true)
                        else -> registered(true)
                    }
                }
            } catch(e:CancellationException) { throw e } catch(e:Exception) { failed(e) }
        }
    }
}
