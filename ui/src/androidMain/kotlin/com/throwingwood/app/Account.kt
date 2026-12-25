package com.throwingwood.app

import androidx.compose.ui.text.input.KeyboardType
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
                Field(tx("What happened?"),msg,5){msg=it.take(1000)}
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
        Page.EDIT -> EditCard(g)
        Page.ALERTS -> Alerts(g)
        else -> SignIn(g)
    }
}
@Composable fun SignIn(g:Game) {
    val tx=LocalPhrases.current
    var email by remember {mutableStateOf("")}
    var code by remember {mutableStateOf("")}
    var sent by remember {mutableStateOf(false)}
    var news by remember {mutableStateOf(false)}
    CardBox {
        Title(tx("Sign in or join"))
        if(!g.enabled("accounts")) Copy(tx("Sign-in is temporarily unavailable."))
        else if(!sent) {
            Copy(tx("Use the same email on every device to keep your chips, badges and pitches together."))
            val ready='@' in email && !g.busy
            fun ask() = g.runTask {g.api.send("account/start","POST",obj("email" to email,"newsletter" to news,"language" to g.language.effective));sent=true}
            Field(tx("Email"),email,type=KeyboardType.Email,done={if(ready)ask()}){email=it.trim()}
            Toggle(tx("Send me Throwing Wood news"),news){news=it}
            Act(tx("Email a code"),id="email-a-code",color=Gold,enabled=ready){ask()}
        } else {
            Copy(tx("Enter the code sent to {0}. Signing in ends your other session.",email))
            val ready=code.isNotBlank() && !g.busy
            fun enter() = g.runTask {
                val result=g.api.send("account/verify","POST",obj("email" to email,"code" to code))
                if(result.optBoolean("made"))g.counts.add(Event.ACCOUNT)
                g.account=result.getJSONObject("account")
                g.language.load(g.account)
                g.refreshAccount()
                g.back()
                if(g.card.length()==0) g.push(Page.EDIT)
            }
            Field(tx("Sign-in code"),code,type=KeyboardType.Number,done={if(ready)enter()}){code=it.trim()}
            Act(tx("Sign in"),id="sign-in",color=Gold,enabled=ready){enter()}
            Act(tx("Request a new code"),id="request-a-new-code"){sent=false;code=""}
        }
    }
}
@Composable fun EditCard(g:Game) {
    val tx=LocalPhrases.current
    var name by remember {mutableStateOf(g.name)}
    var avatar by remember {mutableStateOf(g.face)}
    var city by remember {mutableStateOf(g.card.child("city"))}
    var query by remember {mutableStateOf("")}
    var results by remember {mutableStateOf(listOf<JSONObject>())}
    val faces=remember {avatarChoices(g.context.assets.open("Art/manifest.json").bufferedReader().use{JSONObject(it.readText()).items("avatars")})}
    CardBox {
        Title(tx("Player card"))
        if(g.enabled("typedNames")) Field(tx("Player name"),name){name=it.take(36)} else Copy(name)
        Act(tx("Roll another name"),id="roll-another-name"){name=g.randomName()}
        FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
            faces.forEach {f->
                val id=f.str("id")
                Art("Art/avatars/$id-256.png",Modifier.size(55.dp).boxed(if(avatar==id) Gold else Paper).woodClick {avatar=id}.padding(4.dp),
                    listOfNotNull(g.sceneName(f.str("scene")),f.str("piece"),f.optString("team").ifEmpty{null}).joinToString(" "))
            }
        }
        if(city.has("name")) Act(city.str("name")+tx(" · Remove")){city=obj()}
        else {
            Field(tx("City (optional)"),query){query=it}
            Act(tx("Find city"),id="find-city",enabled=query.trim().length>=2){
                g.runTask {results=g.api.send("places?q="+Uri.encode(query.trim())).items("places"); if(results.isEmpty())g.toast=tx("No cities found.")}
            }
            results.forEach { c->Act(com.throwingwood.pitch.PitchSocial.place(c.str("name"),c.str("region"),c.str("country"))){city=c;results=emptyList()} }
        }
        Act(tx("Save card"),id="save-card",color=Gold,enabled=name.isNotBlank() && !g.busy){
            g.runTask {
                val data=obj("name" to name.trim(),"king" to avatar,"city" to if(city.has("name")) city else JSONObject.NULL)
                g.account=g.api.send("account/card","PUT",data).getJSONObject("account")
                val go=g.afterCard
                g.back();g.loadRewards();go?.invoke()
            }
        }
    }
}
/** Its link shared, its data saved in a file, signed out and deleted, each asked first where it cannot be undone. */
@Composable internal fun accountDesk(g:Game):AccountDesk {
    val tx=LocalPhrases.current
    val ctx=LocalContext.current
    var confirm by remember {mutableStateOf("")}
    val export=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri->
        if(uri!=null) g.runTask {
            val content=g.api.send("account/export").toString(2)
            withContext(Dispatchers.IO){checkNotNull(ctx.contentResolver.openOutputStream(uri)).bufferedWriter().use{it.write(content)}}
            g.toast=tx("Export saved")
        }
    }
    if(confirm.isNotEmpty()) {
        val action=confirm
        val erase=action=="Delete account"
        Confirm(tx(action)+"?",if(erase)tx("Permanently delete this account, its player card and progress. This can’t be undone.")
            else tx("You can sign back in with an email code."),tx(action),{confirm=""}) {
            g.runTask {
                g.disablePush()
                if(erase)g.api.send("account","DELETE") else g.api.send("account/signout","POST",obj("everywhere" to action.endsWith("everywhere")))
                g.clearAccount();g.home()
            }
        }
    }
    return AccountDesk({ctx.share(g.tagLink(g.account.str("tag")))},{export.launch("throwing-wood.json")},
        {confirm=if(it)"Sign out everywhere" else "Sign out"},{confirm="Delete account"})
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
@Composable internal fun MethodsRow(g:Game,methods:String)=SettingRow(LocalPhrases.current("Sign-in methods"),methods,"sign-in-methods",open=null)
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
