package com.throwingwood.app

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import com.throwingwood.engine.*
import com.throwingwood.pitch.Counts
import com.throwingwood.pitch.KubbMode
import com.throwingwood.pitch.feedback
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.util.Locale

/** Account preference is private and never copied into the device's guest settings. */
class LanguagePreference(
    private val scope:CoroutineScope,
    private val put:suspend (JSONObject)->JSONObject,
    private val requestFailed:(Exception)->Unit
) {
    companion object {
        val choices=listOf("en","sv","de","es","da","fr","nl")
        fun supported(value:String?)=value?.takeIf { it in choices }
        fun desktopLanguages()=listOf(Locale.getDefault(Locale.Category.DISPLAY),Locale.getDefault())
            .map { it.toLanguageTag() }
        fun resolve(tags:List<String>):String=tags.firstNotNullOfOrNull { tag ->
            val normalized=tag.replace('_','-').lowercase()
            supported(normalized) ?: supported(normalized.substringBefore('-'))
        } ?: "en"
    }

    var guest by mutableStateOf<String?>(null)
        private set
    private var owner by mutableStateOf<String?>(null)
    private var explicit by mutableStateOf<String?>(null)
    private var device by mutableStateOf(resolve(desktopLanguages()))
    val choice get()=if(owner==null) guest else explicit
    val effective get()=choice ?: device
    var saving by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set

    // An old GET, a response for another player or a late failure after sign-out
    // cannot replace a more recent choice, even when the same person signs in again.
    private var revision=0L
    private var latestRead=0L
    private var serverDevice:String?=null
    private val reports=Mutex()
    fun restoreGuest(saved:String?) { guest=supported(saved) }
    fun deviceChanged(tags:List<String>) {
        val next=resolve(tags)
        if(next==device)return
        device=next
        reportAutomatic()
    }
    fun beginRead():Long=++latestRead

    fun load(account:JSONObject?,read:Long?=null) {
        val id=account?.str("id")?.takeIf { it.isNotEmpty() }
        if(read!=null && (latestRead!=read || saving))return
        if(owner!=id) {
            saving=false
        } else if(saving)return
        latestRead++
        revision++
        owner=id
        failed=false
        explicit=supported(account?.str("language"))
        serverDevice=supported(account?.str("deviceLanguage"))
        reportAutomatic()
    }

    /** A device-only write can never reset a choice made on another device. A server
     *  without this endpoint must not hold up opening a session. */
    private fun reportAutomatic() {
        val id=owner ?: return
        if(explicit!=null || saving || serverDevice==device)return
        val language=device
        val version=revision
        scope.launch {
            try {
                reports.withLock {
                    if(version!=revision || owner!=id || explicit!=null || device!=language ||
                        saving || serverDevice==language)return@withLock
                    // Only a read or a successful reply confirms the stored language.
                    // A failed request stays retryable on the next session refresh.
                    serverDevice=null
                    val account=put(obj("account" to id,"deviceLanguage" to language))
                    if(version==revision && device==language && account.str("id")==id) {
                        serverDevice=supported(account.str("deviceLanguage"))
                        explicit=supported(account.str("language"))
                    }
                }
            } catch(e:CancellationException) { throw e }
            catch(e:Exception) { if(version==revision)requestFailed(e) }
        }
    }

    fun choose(value:String?,persistGuest:suspend ()->Unit) {
        if(saving || value==choice || value!=null && value !in choices)return
        failed=false
        val id=owner
        if(id==null) {
            val previous=guest
            guest=value
            saving=true
            val version=revision
            scope.launch(start=CoroutineStart.UNDISPATCHED) {
                try { persistGuest() }
                catch(e:CancellationException) { throw e }
                catch(_:Exception) {
                    if(guest==value)guest=previous
                    if(version==revision)failed=true
                } finally {
                    if(version==revision)saving=false
                }
            }
            return
        }
        val previous=explicit
        val language=device
        latestRead++
        val version=++revision
        explicit=value
        saving=true
        scope.launch {
            if(version!=revision)return@launch
            var saved=false
            try {
                val account=put(obj("account" to id,"language" to (value ?: JSONObject.NULL),"deviceLanguage" to language))
                saved=account.str("id")==id && account.str("language").ifBlank { null }==value
            } catch(e:CancellationException) { throw e }
            catch(e:Exception) { if(version==revision)requestFailed(e) }
            finally {
                if(version==revision) {
                    latestRead++
                    revision++
                    saving=false
                    failed=!saved
                    if(saved)serverDevice=language else explicit=previous
                    reportAutomatic()
                }
            }
        }
    }
}

@Composable internal fun LanguageRow(g:Game) {
    val state=g.language
    val say=messages()
    LaunchedEffect(g,g.accountId) { g.refreshLanguage() }
    Heading(say("language.title"),24)
    FlowRow(Modifier.fillMaxWidth(),maxItemsInEachRow=2,horizontalArrangement=Arrangement.spacedBy(6.dp),
        verticalArrangement=Arrangement.spacedBy(6.dp)) {
        for(value in listOf(null)+LanguagePreference.choices) {
            val active=state.choice==value
            val label=say("language."+(value ?: "automatic"))
            val width=if(value==null)Modifier.fillMaxWidth() else Modifier.weight(1f)
            Act(label,mod=width.semantics { selected=active },color=if(active)Gold else Paper,
                enabled=!state.saving) { state.choose(value) { g.saveGuestLanguage() } }
        }
    }
    val note=when {
        state.saving -> "saving"
        state.failed -> "failed"
        g.signed -> "account"
        else -> "guest"
    }
    Copy(say("language.$note"),Modifier.semantics { liveRegion=LiveRegionMode.Polite },
        color=if(state.failed)Red else Muted,size=14)
    // English is what the game is written in: nothing is translated there
    if(state.effective!="en")MenuRow(LocalPhrases.current("Does a translation sound wrong? Tell us."),id="translation-wrong") { g.push(Page.TRANSLATION) }
}

/** Feedback on the words themselves, from Settings, so it goes without a game (the web's report card). */
@Composable internal fun TranslationReport(g:Game) {
    val tx=LocalPhrases.current
    var text by remember { mutableStateOf("") }
    Column(verticalArrangement=Arrangement.spacedBy(12.dp)) {
        Copy(tx("Which words are wrong, and what would you say instead?"))
        Field(tx("Feedback"),text,5) { text=it.take(1000) }
        Copy(tx("This sends what you typed, your language and the game's version. It is kept privately and not published."),color=Muted,size=14)
        Act(tx("Send"),id="send",color=Gold,enabled=text.isNotBlank() && !g.busy) {
            g.runTask {
                g.api.send("report","POST",feedback(text,"settings",KubbMode.KUBB,g.engine.version,g.api.client,g.language.effective))
                g.counts.add(Counts.Event.SENT);g.back();g.toast=tx("Thanks for the feedback!")
            }
        }
    }
}
