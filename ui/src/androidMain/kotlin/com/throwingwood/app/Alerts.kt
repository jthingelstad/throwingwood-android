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
private fun Context.allowed()=Build.VERSION.SDK_INT<33 || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED
private fun device(token:String)=obj("platform" to "android","token" to token)
private fun Context.messagingReady()=FirebaseApp.getApps(this).isNotEmpty()
private suspend fun token()=suspendCancellableCoroutine<String>{c->
    FirebaseMessaging.getInstance().token.addOnSuccessListener {c.resume(it)}.addOnFailureListener {c.resumeWithException(it)}
}
suspend fun Game.disablePush() {
    val old=api.vault.read("push") ?: return
    api.send("account/device","DELETE",device(old))
    api.vault.put("push",null)
    if(!local && context.messagingReady()) FirebaseMessaging.getInstance().deleteToken()
    context.getSystemService(NotificationManager::class.java).cancelAll()
}
@Composable fun Alerts(g:Game) {
    var on by remember {mutableStateOf(g.api.vault.read("push")!=null)}
    var watching by remember {mutableStateOf(obj())}
    val ctx=LocalContext.current
    val configured=!g.local && ctx.messagingReady()
    fun reload(){g.runTask{watching=g.api.send("account/watch")}}
    LaunchedEffect(g.signed){if(g.signed)reload()}
    fun enable() {
        g.runTask {
            val t=token()
            g.api.send("account/device","PUT",device(t))
            g.api.vault.put("push",t);on=true
        }
    }
    val ask=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){if(it)enable() else g.toast="Alerts are off."}
    CardBox {
        Title("Pitch alerts")
        Copy("Get a notification when people gather at a pitch you follow.")
        if(!configured) Copy("Notifications are unavailable in this build. You can still follow pitches.")
        else Act(if(on)"Turn off" else "Turn on",color=Gold,enabled=!g.busy){
            if(on)g.runTask{g.disablePush();on=false} else if(ctx.allowed())enable() else ask.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        Title("Following")
        watching.items("watching").forEach {p->
            Line {
                Copy(p.label(),Modifier.weight(1f))
                Act("Unfollow",id="unfollow",Modifier){g.runTask{g.api.send("account/watch/${p.str("code")}","DELETE");reload()}}
            }
        }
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
                api.send("account/device","PUT",device(token))
                if(vault.read("push")==old) vault.put("push",token)
                api.send("account/device","DELETE",device(old))
            }
        }
    }
    override fun onMessageReceived(message:RemoteMessage) {
        val id=message.data["pitch"] ?: return
        if(AndroidBuild.DEBUG || localDevice() || !Transport.validCode(id) || !allowed() || Vault(this).read("push")==null)return
        val manager=getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL,"Pitch alerts",NotificationManager.IMPORTANCE_DEFAULT))
        val intent=Intent().setClassName(this,"com.throwingwood.app.MainActivity").setData(Uri.parse("https://play.throwingwood.com/p/$id"))
        val pending=PendingIntent.getActivity(this,0,intent,PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        manager.notify(id,1,Notification.Builder(this,CHANNEL).setSmallIcon(R.drawable.notification)
            .setContentTitle("Throwing Wood").setContentText(message.data["text"]).setContentIntent(pending).setAutoCancel(true).build())
    }
}
fun localDevice()=Build.FINGERPRINT.contains("generic") || Build.MODEL.startsWith("sdk_") || Build.HARDWARE in listOf("ranchu","goldfish")
