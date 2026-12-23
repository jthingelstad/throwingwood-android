package com.throwingwood.app

import com.throwingwood.pitch.Counts.Event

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
    val ctx=LocalContext.current
    when(g.page) {
        Page.SETTINGS -> {
            Heading("Settings")
            LanguageRow(g)
            Copy("Game options are in each game’s lobby.",color=Muted,size=14)
            if(!g.signed) {
                Strong("Your name for now",color=Muted)
                Line {
                    Art("Art/avatars/${g.face}-256.png",Modifier.size(40.dp))
                    Heading(g.guest,25,Modifier.weight(1f))
                    Act("Shuffle",id="shuffle",Modifier){g.guest=g.randomName();g.persist()}
                }
                Copy("A name we picked for you. Players see it on the pitch.",color=Muted,size=14)
                HorizontalDivider(color=Ink.copy(.2f),thickness=2.dp)
            }
            Heading("This device",24)
            SwitchRow("Sound",g.sound){g.sound=it;g.persist()}
            SwitchRow("Haptics",g.haptics){g.haptics=it;g.persist()}
            ThrowRow(g.backyard.level,g.throwLocked){g.chooseThrow(it)}
            Copy("Easy swings slower. Hard has smaller targets.",color=Muted,size=14)
            SwitchRow("Reduce motion",g.reduced){g.reduced=it;g.persist()}
            SwitchRow("Left hand",g.left){g.left=it;g.persist()}
            if(!g.signed && g.pitch==null)MenuRow("Sign in",id="sign-in"){g.push(Page.ACCOUNT)}
            if(g.signed)MenuRow("Pitch alerts",id="pitch-alerts"){g.push(Page.ALERTS)}
            MenuRow("How to throw",id="how-to-throw"){g.push(Page.GUIDE)}
            MenuRow("Feedback",id="feedback"){g.push(Page.FEEDBACK)}
            if(g.local)Copy("Local play · services on this computer only",color=Muted)
            else MenuRow("Privacy",id="privacy"){ctx.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("https://throwingwood.com/privacy/")))}
            MenuRow(NOTICES,id="licenses"){g.push(Page.NOTICES)}
        }
        Page.FEEDBACK -> {
            var msg by remember {mutableStateOf("")}
            Column(verticalArrangement=gap) {
                Field("What happened?",msg,5){msg=it.take(1000)}
                Copy("Please leave out personal details.")
                Act("Send",id="send",color=Gold,enabled=msg.isNotBlank() && !g.busy) {
                    val mode=if(g.pitch!=null)"pitch" else if(g.session.mode==Session.Mode.PRACTICE)"practice" else "solo"
                    g.runTask {
                        g.api.send("report","POST",obj("r" to obj("kind" to "feedback","mode" to mode,"text" to msg.trim(),"engine" to g.engine.version,"client" to "android")))
                        g.counts.add(Event.SENT);g.back();g.toast="Thanks for the feedback!"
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
    var email by remember {mutableStateOf("")}
    var code by remember {mutableStateOf("")}
    var sent by remember {mutableStateOf(false)}
    var news by remember {mutableStateOf(false)}
    CardBox {
        Title("Sign in or join")
        if(!g.enabled("accounts")) Copy("Sign-in is temporarily unavailable.")
        else if(!sent) {
            Copy("Use the same email on every device to keep your chips, badges and pitches together.")
            Field("Email",email){email=it.trim()}
            Toggle("Send me Throwing Wood news",news){news=it}
            Act("Email a code",id="email-a-code",color=Gold,enabled='@' in email && !g.busy) {
                g.runTask {g.api.send("account/start","POST",obj("email" to email,"newsletter" to news));sent=true}
            }
        } else {
            Copy("Enter the code sent to $email. Signing in ends your other session.")
            Field("Sign-in code",code){code=it.trim()}
            Act("Sign in",id="sign-in",color=Gold,enabled=code.isNotBlank() && !g.busy) {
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
            Act("Request a new code",id="request-a-new-code"){sent=false;code=""}
        }
    }
}
@Composable fun EditCard(g:Game) {
    var name by remember {mutableStateOf(g.name)}
    var avatar by remember {mutableStateOf(g.face)}
    var city by remember {mutableStateOf(g.card.child("city"))}
    var query by remember {mutableStateOf("")}
    var results by remember {mutableStateOf(listOf<JSONObject>())}
    val faces=remember {avatarChoices(g.context.assets.open("Art/manifest.json").bufferedReader().use{JSONObject(it.readText()).items("avatars")})}
    CardBox {
        Title("Player card")
        if(g.enabled("typedNames")) Field("Player name",name){name=it.take(36)} else Copy(name)
        Act("Roll another name",id="roll-another-name"){name=g.randomName()}
        FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
            faces.forEach {f->
                val id=f.str("id")
                Art("Art/avatars/$id-256.png",Modifier.size(55.dp).boxed(if(avatar==id) Gold else Paper).woodClick {avatar=id}.padding(4.dp),
                    listOfNotNull(g.sceneName(f.str("scene")),f.str("piece"),f.optString("team").ifEmpty{null}).joinToString(" "))
            }
        }
        if(city.has("name")) Act(city.str("name")+" · Remove"){city=obj()}
        else {
            Field("City (optional)",query){query=it}
            Act("Find city",id="find-city",enabled=query.trim().length>=2){
                g.runTask {results=g.api.send("places?q="+Uri.encode(query.trim())).items("places"); if(results.isEmpty())g.toast="No cities found."}
            }
            results.forEach { c->Act(com.throwingwood.pitch.PitchSocial.place(c.str("name"),c.str("region"),c.str("country"))){city=c;results=emptyList()} }
        }
        Act("Save card",id="save-card",color=Gold,enabled=name.isNotBlank() && !g.busy){
            g.runTask {
                val data=obj("name" to name.trim(),"king" to avatar,"city" to if(city.has("name")) city else JSONObject.NULL)
                g.account=g.api.send("account/card","PUT",data).getJSONObject("account");g.back();g.loadRewards()
            }
        }
    }
}
@Composable fun Profile(g:Game) {
    val ctx=LocalContext.current
    var confirm by remember {mutableStateOf("")}
    var tv by remember {mutableStateOf("")}
    val export=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri->
        if(uri!=null) g.runTask {
            val content=g.api.send("account/export").toString(2)
            withContext(Dispatchers.IO){checkNotNull(ctx.contentResolver.openOutputStream(uri)).bufferedWriter().use{it.write(content)}}
            g.toast="Export saved"
        }
    }
    CardBox {
        Line {
            Art("Art/avatars/${g.face}-256.png",Modifier.size(86.dp))
            Column(Modifier.weight(1f)) {Title(g.name);Copy(g.account.str("tag")+" "+g.card.child("city").str("name"))}
        }
        Act("Edit player card",id="edit-player-card",color=Gold){g.push(Page.EDIT)}
        Act("Share card",id="share-card"){ctx.share(g.tagLink(g.account.str("tag")))}
        Act("Your games",id="your-games"){g.runTask{g.games=g.api.send("account/games");g.push(Page.GAMES)}}
        Act("Pitch alerts",id="pitch-alerts"){g.push(Page.ALERTS)}
    }
    CardBox {
        Title("Sign in on TV")
        Field("TV code",tv){tv=it.uppercase().trim()}
        Act("Confirm TV",id="confirm-tv",enabled=tv.isNotEmpty()){confirm="Confirm TV"}
    }
    CardBox {
        Title("Account")
        Copy(g.account.str("email"))
        Toggle("Throwing Wood news",g.account.optBoolean("newsletter")) {
            g.runTask {g.account=g.api.send("account/newsletter","PUT",obj("on" to it)).getJSONObject("account")}
        }
        Act("Export account",id="export-account"){export.launch("throwing-wood.json")}
        Act("Sign out",id="sign-out"){confirm="Sign out"}
        Act("Sign out everywhere",id="sign-out-everywhere"){confirm="Sign out everywhere"}
        Act("Delete account",id="delete-account",color=Red){confirm="Delete account"}
    }
    if(confirm.isNotEmpty()) {
        val action=confirm
        val erase=action=="Delete account"
        Confirm("$action?",when {erase->"Permanently delete this account, its player card and progress. This can’t be undone."
            action=="Confirm TV"->"Sign in on the screen showing $tv?";else->"You can sign back in with an email code."},action,{confirm=""}) {
            g.runTask {
                if(action=="Confirm TV") {
                    g.api.send("account/tv/confirm","POST",obj("code" to tv));tv="";g.toast="TV confirmed"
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
