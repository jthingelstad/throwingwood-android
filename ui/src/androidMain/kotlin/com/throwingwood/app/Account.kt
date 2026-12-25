package com.throwingwood.app

import com.throwingwood.pitch.Counts.Event
import com.throwingwood.pitch.KubbMode
import com.throwingwood.pitch.feedback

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

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable fun Account(g:Game) {
    val tx=LocalPhrases.current
    val ctx=LocalContext.current
    when(g.page) {
        Page.FEEDBACK -> {
            var msg by remember {mutableStateOf("")}
            Column(verticalArrangement=gap) {
                Copy(tx("A problem, an idea, something you liked or did not. Anything."))
                Field(tx("What would you like to tell us?"),msg,5){msg=it.take(1000)}
                Copy(tx("Please leave out personal details."))
                Act(tx("Send"),id="send",color=Gold,enabled=msg.isNotBlank() && !g.busy) {
                    val mode=if(g.pitch!=null)"pitch" else if(g.session.mode==Session.Mode.PRACTICE)"practice" else "solo"
                    val played=g.pitch?.mode ?: if(g.overBoard)g.session.gameMode else KubbMode.KUBB
                    g.runTask {
                        g.api.send("report","POST",feedback(msg,mode,played,g.engine.version,"android",g.language.effective))
                        g.counts.add(Event.SENT);g.back();g.toast=tx("Thanks for the feedback!")
                    }
                }
            }
        }
        else -> Alerts(g)
    }
}
/** Signed in, a player without a profile is asked for one. */
@Composable internal fun ColumnScope.SignInCard(g:Game) {
    val steps=remember {EmailSteps(g) {account->
        g.account=account
        g.language.load(account)
        g.refreshAccount()
        // the card may have been closed while the api answered
        if(g.page==Page.ACCOUNT)g.back()
        if(g.card.length()==0)g.push(Page.EDIT)
    }}
    if(g.enabled("accounts"))EmailCard(g,steps,leave={g.back()})
    else {
        val tx=LocalPhrases.current
        CardTitle(tx("Sign in"))
        Said(tx("Sign-in is temporarily unavailable."))
        CardFoot(tx("BACK"),"signin-back",{g.back()}) {}
    }
}
internal fun Game.signingIn(work:suspend ()->Unit)=runTask(false,work)
internal fun Game.avatars()=avatarChoices(context.assets.open("Art/manifest.json").bufferedReader().use{JSONObject(it.readText()).items("avatars")})
/** Its link shared, its data saved in a file, signed out and deleted. */
@Composable internal fun accountDesk(g:Game):AccountDesk {
    val tx=LocalPhrases.current
    val ctx=LocalContext.current
    val export=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri->
        if(uri!=null) g.runTask {
            val content=g.api.send("account/export").toString(2)
            withContext(Dispatchers.IO){checkNotNull(ctx.contentResolver.openOutputStream(uri)).bufferedWriter().use{it.write(content)}}
            g.toast=tx("Export saved")
        }
    }
    fun leave(work:suspend ()->Unit)=g.runTask {g.disablePush();work();g.clearAccount();g.home()}
    return AccountDesk({ctx.share(g.tagLink(g.account.str("tag")))},{export.launch("throwing-wood.json")},
        {all->leave {g.api.send("account/signout","POST",obj("everywhere" to all))}},{leave {g.api.send("account","DELETE")}})
}
@Composable internal fun DeviceRows(g:Game) {
    val tx=LocalPhrases.current
    fun word(on:Boolean)=tx(if(on)"On" else "Off")
    SettingRow(tx("Sound"),word(g.sound),"sound") {g.onOff(tx("Sound"),g.sound) {g.sound=it;g.persist()}}
    SettingRow(tx("Haptics"),word(g.haptics),"haptics") {g.onOff(tx("Haptics"),g.haptics) {g.haptics=it;g.persist()}}
    SettingRow(tx("Throw side"),tx(if(g.left)"Left" else "Right"),"throw-side") {
        g.choose(tx("Throw side"),listOf("left" to tx("Left"),"right" to tx("Right")),if(g.left)"left" else "right") {g.left=it=="left";g.persist()}
    }
}
@Composable internal fun MethodsRow(g:Game,methods:String) {
    val tx=LocalPhrases.current
    SettingRow(tx("Sign-in methods"),methods,"sign-in-methods") {g.show(tx("Sign-in methods")) {SignInMethods(g)}}
}
/** What this app has beside the web's Settings. */
@Composable internal fun MoreRows(g:Game) {
    val tx=LocalPhrases.current
    val ctx=LocalContext.current
    MotionRow(g,g.reduced) {g.reduced=it;g.persist()}
    if(g.signed) {
        SettingRow(tx("Pitch alerts"),"","pitch-alerts") {g.push(Page.ALERTS)}
        SettingRow(tx("Sign in on TV"),"","sign-in-on-tv") {g.show(tx("Sign in on TV"),tx("Sign in on TV")) {TvCode(g)}}
    }
    SettingRow(tx("How to throw"),"","how-to-throw") {g.push(Page.GUIDE)}
    SettingRow(tx("Feedback"),"","feedback") {g.push(Page.FEEDBACK)}
    if(g.local)Copy(tx("Local play · services on this computer only"),Modifier.padding(14.dp,8.dp),Muted)
    else SettingRow(tx("Privacy"),"","privacy") {ctx.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("https://throwingwood.com/privacy/")))}
    SettingRow(tx(NOTICES),"","licenses") {g.push(Page.NOTICES)}
    SettingRow(tx("About"),"","about") {g.push(Page.ABOUT)}
}
@Composable private fun TvCode(g:Game) {
    val tx=LocalPhrases.current
    var tv by remember {mutableStateOf("")}
    Copy(tx("Sign in on the screen showing {0}?",tv.ifEmpty {"…"}))
    Field(tx("TV code"),tv) {tv=it.uppercase().trim()}
    Act(tx("Confirm TV"),"confirm-tv",color=Gold,enabled=tv.isNotEmpty() && !g.busy) {
        g.runTask {g.api.send("account/tv/confirm","POST",obj("code" to tv));g.over=null;g.toast=tx("TV confirmed")}
    }
}
/** assets/third-party-notices.txt, which ThirdPartyNotices writes into every variant. */
@Composable fun notices():String? {
    val ctx=LocalContext.current
    return remember { runCatching { ctx.assets.open("third-party-notices.txt").use { it.readBytes().decodeToString() } }.getOrNull() }
}
