package com.throwingwood.app

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.*
import com.throwingwood.engine.*
import com.throwingwood.pitch.*
import kotlinx.coroutines.CancellationException

private val linkedNames=mapOf("apple" to "Apple","steam" to "Steam")
private const val UNFINISHED="Couldn’t finish. Try again in a moment."
private val methodWords=mapOf(
    "email-required" to "Sign in again by email, then return to Settings within ten minutes.",
    "independent-email" to "Sign in with your recovery email first. An Apple relay needs Apple to keep working.",
    "account-changed" to "Check the player and email address. Each address can belong to one player.",
    "bad-email" to "Use a separate email address that works without Apple.",
    "bad-code" to "Check the six digits or go back and request a new code.",
    "unavailable" to UNFINISHED)

/**
 * The ways into this player, as the web's card (src/ui/look/recovery.jsx): the addresses, a recovery
 * email, and what is linked. The api checks the player and the session again on every one.
 * [more] is what a platform can link itself.
 */
@Composable internal fun ColumnScope.SignInMethods(g:Game,more:@Composable ColumnScope.()->Unit={}) {
    val tx=LocalPhrases.current
    @Suppress("DEPRECATION") // the clipboard that replaces it suspends and is made of each platform's own clip
    val clipboard=LocalClipboardManager.current
    var step by remember {mutableStateOf("methods")}
    var email by remember {mutableStateOf("")}
    var code by remember {mutableStateOf("")}
    var busy by remember {mutableStateOf(false)}
    var said by remember {mutableStateOf("")}
    val me=g.me
    val id=g.accountId
    val player=listOf(g.card.str("name").ifEmpty {tx("your player")},me.str("tag")).filter {it.isNotEmpty()}.joinToString(" ")
    val linked=me.strings("linked")
    fun show(to:String,words:String="") {step=to;code="";said=words}
    fun ask(waiting:String="",work:suspend ()->Unit) {
        if(busy)return
        busy=true;said=waiting
        g.runTask(false) {
            try {work()}
            catch(e:CancellationException) {throw e}
            catch(e:Exception) {said=(e as? Refusal)?.let {methodWords[it.message] ?: AccountWords.of(it)} ?: NO_SERVER}
            finally {busy=false}
        }
    }
    /** The account the api answers with, if it is still this player's. */
    suspend fun reread() {
        val account=g.api.send("account").getJSONObject("account")
        if(account.str("id")==id && id==g.accountId)g.accountSaved(account)
    }
    fun manage(method:String)=ask("Checking sign-in methods…") {
        val answer=g.api.send("account/disconnect/check","POST",obj("account" to id,"method" to method))
        if(answer.optBoolean("ready"))show(method)
        else said=if(method=="apple" && me.str("email").endsWith("@privaterelay.appleid.com"))
            if(me.str("recoveryEmail").isNotEmpty())methodWords.getValue("independent-email")
            else "Add a recovery email and sign in with it before disconnecting Apple."
        else methodWords[answer.str("reason")] ?: UNFINISHED
    }
    val canSend=!busy && EmailAccount.valid(email) && !email.trim().equals(me.str("email"),true)
    val canVerify=!busy && code.length==6
    fun start() {if(canSend)ask {
        g.api.send("account/recovery/start","POST",obj("account" to id,"email" to email.trim()))
        show("code")
    }}
    fun verify() {if(canVerify)ask {
        g.api.send("account/recovery/verify","POST",obj("account" to id,"email" to email.trim(),"code" to code))
        reread()
        show("methods","Recovery email verified.")
    }}
    @Composable fun address(label:String,value:String)=
        Column(Modifier.fillMaxWidth().outline(LocalSkin.current.field,12).padding(start=12.dp,end=6.dp,bottom=10.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Strong(label,Modifier.weight(1f))
                Box(Modifier.heightIn(min=44.dp).press(id="copy-email") {clipboard.setText(AnnotatedString(value));said="Email copied."}
                    .semantics {contentDescription=tx("Copy")+" "+label.lowercase()}.padding(horizontal=6.dp),Alignment.Center) {
                    Text(tx("Copy"),fontFamily=Body,fontWeight=FontWeight.Bold,fontSize=16.sp,textDecoration=TextDecoration.Underline,color=Ink)
                }
            }
            Copy(value,size=16)
        }
    Heading(tx(when(step) {"methods"->"Sign-in methods";"email"->"Recovery email";"code"->"Check your email";else->"Disconnect"})+
        if(step in linkedNames)" "+linkedNames[step]+"?" else "",28,Modifier.padding(end=30.dp).semantics {heading()})
    when(step) {
        "methods" -> {
            Copy(player,size=16)
            if(me.optBoolean("emailDisabled"))Copy(tx("Email forwarding is off for this player."),size=16)
            else if(me.str("email").isNotEmpty())address(tx("Sign-in email"),me.str("email"))
            val spare=me.str("recoveryEmail")
            if(spare.isNotEmpty())address(tx("Recovery email"),spare)
            else if(g.enabled("accountRecovery")) {
                Copy(tx("Keep a way back to this player if you lose access to your sign-in email."),size=16)
                Act(tx("Add recovery email"),"recovery-add",caps=false,color=Gold,enabled=!busy) {show("email")}
            }
            if(me.optBoolean("appleInactive"))Copy(tx("Apple sign-in is paused."),size=16)
            for((method,name) in linkedNames)if(method in linked && (g.enabled("accountRecovery") || method=="apple" && (g.enabled("appleLink") || g.enabled("appleSignIn"))))
                Act(tx("Manage {0}",name),"manage-$method",caps=false,enabled=!busy) {manage(method)}
            more()
        }
        "email" -> {
            Copy(tx("Enter another address you can use without Apple. We’ll send a code to verify it. Your newsletter choice stays the same."),size=16)
            Column(verticalArrangement=Arrangement.spacedBy(6.dp)) {
                Strong(tx("Recovery email"))
                InkField(email,tx("Recovery email"),Modifier.typedFirst(g).semantics {contentType=ContentType.EmailAddress},type=KeyboardType.Email,done={start()}) {
                    if(!busy)email=it.trim().take(254)
                }
            }
            Act(tx("Back"),"recovery-back",caps=false,enabled=!busy) {show("methods")}
            Act(tx(if(busy)"Please wait…" else "Send code"),"recovery-confirm",caps=false,color=Gold,enabled=canSend) {start()}
        }
        "code" -> {
            Copy(tx("Enter the six digits we sent to")+" "+email.trim()+".",size=16)
            Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                Strong(tx("Verification code"))
                CodeBoxes(code,tx("Verification code"),Modifier.typedFirst(g),done={verify()}) {if(!busy)code=it}
            }
            Act(tx("Back"),"recovery-back",caps=false,enabled=!busy) {show("email")}
            Act(tx(if(busy)"Please wait…" else "Verify email"),"recovery-confirm",caps=false,color=Gold,enabled=canVerify) {verify()}
        }
        else -> {
            val name=linkedNames.getValue(step)
            Copy(tx("Disconnect {0} from {1}? This signs out devices that use {2}. Your games, card and chips stay with this player.",name,player,name),size=16)
            Act(tx("Cancel"),"recovery-back",caps=false,enabled=!busy) {show("methods")}
            Act(if(busy)tx("Please wait…") else tx("Disconnect")+" "+name,"recovery-confirm",caps=false,enabled=!busy) {
                val method=step
                ask {
                    g.api.send("account/disconnect","POST",obj("account" to id,"method" to method))
                    reread()
                    show("methods",name+" "+tx("disconnected."))
                }
            }
        }
    }
    Said(tx(said),0.dp)
}
