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
        Page.SETTINGS -> {
            Heading(tx("Settings"))
            LanguageRow(g)
            Copy(tx("Game options are in each game’s lobby."),color=Muted,size=14)
            if(!g.signed) {
                Strong(tx("Your name for now"),color=Muted)
                Line {
                    Art("Art/avatars/${g.face}-256.png",Modifier.size(40.dp))
                    Heading(g.guest,25,Modifier.weight(1f))
                    Act(tx("Shuffle"),id="shuffle",Modifier){g.guest=g.randomName();g.persist()}
                }
                Copy(tx("A name we picked for you. Players see it on the pitch."),color=Muted,size=14)
                HorizontalDivider(color=Ink.copy(.2f),thickness=2.dp)
            }
            Heading(tx("This device"),24)
            SwitchRow(tx("Sound"),g.sound){g.sound=it;g.persist()}
            SwitchRow(tx("Haptics"),g.haptics){g.haptics=it;g.persist()}
            ThrowRow(g.backyard.level,g.throwLocked){g.chooseThrow(it)}
            Copy(tx("Easy swings slower. Hard has smaller targets."),color=Muted,size=14)
            SwitchRow(tx("Reduce motion"),g.reduced){g.reduced=it;g.persist()}
            SwitchRow(tx("Left hand"),g.left){g.left=it;g.persist()}
            if(!g.signed && g.pitch==null)MenuRow(tx("Sign in"),id="sign-in"){g.push(Page.ACCOUNT)}
            if(g.signed)MenuRow(tx("Pitch alerts"),id="pitch-alerts"){g.push(Page.ALERTS)}
            MenuRow(tx("How to throw"),id="how-to-throw"){g.push(Page.GUIDE)}
            MenuRow(tx("Feedback"),id="feedback"){g.push(Page.FEEDBACK)}
            if(g.local)Copy(tx("Local play · services on this computer only"),color=Muted)
            else MenuRow(tx("Privacy"),id="privacy"){ctx.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("https://throwingwood.com/privacy/")))}
            MenuRow(tx(NOTICES),id="licenses"){g.push(Page.NOTICES)}
        }
        Page.FEEDBACK -> {
            var msg by remember {mutableStateOf("")}
            Column(verticalArrangement=gap) {
                Field(tx("What happened?"),msg,5){msg=it.take(1000)}
                Copy(tx("Please leave out personal details."))
                Act(tx("Send"),id="send",color=Gold,enabled=msg.isNotBlank() && !g.busy) {
                    val mode=if(g.pitch!=null)"pitch" else if(g.session.mode==Session.Mode.PRACTICE)"practice" else "solo"
                    val played=g.pitch?.mode ?: if(g.overBoard)g.session.gameMode else KubbMode.KUBB
                    g.runTask {
                        g.api.send("report","POST",feedback(msg,mode,played,g.engine.version,"android"))
                        g.counts.add(Event.SENT);g.back();g.toast=tx("Thanks for the feedback!")
                    }
                }
            }
        }
        Page.EDIT -> EditCard(g)
        Page.ALERTS -> Alerts(g)
        Page.YOU -> Profile(g)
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
            Field(tx("Email"),email){email=it.trim()}
            Toggle(tx("Send me Throwing Wood news"),news){news=it}
            Act(tx("Email a code"),id="email-a-code",color=Gold,enabled='@' in email && !g.busy) {
                g.runTask {g.api.send("account/start","POST",obj("email" to email,"newsletter" to news,"language" to g.language.effective));sent=true}
            }
        } else {
            Copy(tx("Enter the code sent to {0}. Signing in ends your other session.",email))
            Field(tx("Sign-in code"),code){code=it.trim()}
            Act(tx("Sign in"),id="sign-in",color=Gold,enabled=code.isNotBlank() && !g.busy) {
                g.runTask {
                    val result=g.api.send("account/verify","POST",obj("email" to email,"code" to code))
                    if(result.optBoolean("made"))g.counts.add(Event.ACCOUNT)
                    g.account=result.getJSONObject("account")
                    g.language.load(g.account)
                    g.refreshAccount()
                    g.back()
                    if(g.card.length()==0) g.push(Page.EDIT)
                }
            }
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
                g.account=g.api.send("account/card","PUT",data).getJSONObject("account");g.back();g.loadRewards()
            }
        }
    }
}
@Composable fun Profile(g:Game) {
    val tx=LocalPhrases.current
    val ctx=LocalContext.current
    var confirm by remember {mutableStateOf("")}
    var tv by remember {mutableStateOf("")}
    val export=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri->
        if(uri!=null) g.runTask {
            val content=g.api.send("account/export").toString(2)
            withContext(Dispatchers.IO){checkNotNull(ctx.contentResolver.openOutputStream(uri)).bufferedWriter().use{it.write(content)}}
            g.toast=tx("Export saved")
        }
    }
    CardBox {
        Line {
            Art("Art/avatars/${g.face}-256.png",Modifier.size(86.dp))
            Column(Modifier.weight(1f)) {Title(g.name);Copy(g.account.str("tag")+" "+g.card.child("city").str("name"))}
        }
        Act(tx("Edit player card"),id="edit-player-card",color=Gold){g.push(Page.EDIT)}
        Act(tx("Share card"),id="share-card"){ctx.share(g.tagLink(g.account.str("tag")))}
        Act(tx("Your games"),id="your-games"){g.runTask{g.games=g.api.send("account/games");g.push(Page.GAMES)}}
        Act(tx("Pitch alerts"),id="pitch-alerts"){g.push(Page.ALERTS)}
    }
    CardBox {
        Title(tx("Sign in on TV"))
        Field(tx("TV code"),tv){tv=it.uppercase().trim()}
        Act(tx("Confirm TV"),id="confirm-tv",enabled=tv.isNotEmpty()){confirm="Confirm TV"}
    }
    CardBox {
        Title(tx("Account"))
        Copy(g.account.str("email"))
        Toggle(tx("Throwing Wood news"),g.account.optBoolean("newsletter")) {
            g.runTask {g.account=g.api.send("account/newsletter","PUT",obj("on" to it)).getJSONObject("account")}
        }
        Act(tx("Export account"),id="export-account"){export.launch("throwing-wood.json")}
        Act(tx("Sign out"),id="sign-out"){confirm="Sign out"}
        Act(tx("Sign out everywhere"),id="sign-out-everywhere"){confirm="Sign out everywhere"}
        Act(tx("Delete account"),id="delete-account",color=Red){confirm="Delete account"}
    }
    if(confirm.isNotEmpty()) {
        val action=confirm
        val erase=action=="Delete account"
        Confirm(tx(action)+"?",when {erase->tx("Permanently delete this account, its player card and progress. This can’t be undone.")
            action=="Confirm TV"->tx("Sign in on the screen showing {0}?",tv);else->tx("You can sign back in with an email code.")},tx(action),{confirm=""}) {
            g.runTask {
                if(action=="Confirm TV") {
                    g.api.send("account/tv/confirm","POST",obj("code" to tv));tv="";g.toast=tx("TV confirmed")
                } else {
                    g.disablePush()
                    if(erase)g.api.send("account","DELETE") else g.api.send("account/signout","POST",obj("everywhere" to action.endsWith("everywhere")))
                    g.clearAccount();g.home()
                }
            }
        }
    }
}
fun Game.tagLink(tag:String)="https://play.throwingwood.com/t/"+tag.removePrefix("#")
/** The picker's order, the web's and the iPhone's: a scene's king, kubb and baton together,
 *  and Techno, the one scene with two kubbs, last so its kubbs stand side by side. */
fun avatarChoices(all:List<JSONObject>):List<JSONObject> {
    val four=all.filter{it.has("team")}.map{it.str("scene")}.toSet()
    return all.filter{it.str("scene") !in four}+all.filter{it.str("scene") in four}
}

/** assets/third-party-notices.txt, which ThirdPartyNotices writes into every variant. */
@Composable fun notices():String? {
    val ctx=LocalContext.current
    return remember { runCatching { ctx.assets.open("third-party-notices.txt").use { it.readBytes().decodeToString() } }.getOrNull() }
}
