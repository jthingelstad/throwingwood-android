package com.throwingwood.app

import androidx.compose.runtime.*
import com.throwingwood.engine.*
import com.throwingwood.pitch.Refusal
import com.throwingwood.pitch.SteamAccount
import kotlinx.coroutines.*

/** Local account page. Steam buttons require a real ticket provider. */
@Composable internal fun DesktopAccount(g:Game, login:SteamAccount) {
    val scope=rememberCoroutineScope()
    var address by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var sent by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var linkCandidate by remember { mutableStateOf<String?>(null) }
    val busy=g.authenticating
    fun request(action:suspend ()->Unit) {
        if(g.authenticating)return
        g.authenticating=true
        message=""
        scope.launch {
            try { action() }
            catch(e:CancellationException) { throw e }
            catch(e:Exception) {
                message=when((e as? Refusal)?.message) {
                    "steam-unlinked" -> "Sign in by email, then choose Link Steam."
                    "steam-linked" -> "One of these accounts is already linked. No changes were made."
                    "email-required" -> "Sign out and verify your email again to link Steam."
                    "expired" -> "Request a new email code."
                    else -> "Could not finish. Check the local service and try again."
                }
            } finally { g.refreshPlayer(); g.authenticating=false }
        }
    }
    val player=g.player
    if(player!=null) {
        Heading("Account")
        Copy(player.child("card").str("name","Signed in"))
        Copy(player.str("email"))
        if(g.enabled("emotes")) Act("Locker · "+g.chips.optInt("balance")+" chips",enabled=!busy){g.push(Page.LOCKER)}
        if(g.enabled("badges")) Act("Badges",enabled=!busy){g.push(Page.BADGES)}
        val id=player.getString("id")
        if(login.available && linkCandidate==id) {
            Copy("Link the current Steam user to this account to use the same player with either sign-in.")
            Act("Link Steam",color=Gold,enabled=!busy) {
                request {
                    login.link(id)
                    linkCandidate=null
                    message="Steam linked. Either sign-in now opens this account."
                }
            }
        }
        Act("Sign out",enabled=!busy) {
            request {
                login.signOut()
                linkCandidate=null
                g.setAccount(null)
            }
        }
    } else {
        Heading("Sign in")
        if(!sent) {
            if(login.available) Act("Sign in with Steam",enabled=!busy) {
                request { g.setAccount(login.signIn()); linkCandidate=null }
            }
            Copy("Use your Throwing Wood email to keep your existing player.")
            Field("Email",address) { if(!busy)address=it.take(254) }
            Act("Send code",color=Gold,enabled=!busy && '@' in address) {
                request { login.start(address); sent=true }
            }
        } else {
            Copy("Enter the six-digit code sent to $address.")
            Field("Code",code) { if(!busy)code=it.filter { digit->digit in '0'..'9' }.take(6) }
            Act("Verify",color=Gold,enabled=!busy && code.length==6) {
                request {
                    val account=login.verify(address,code)
                    g.setAccount(account)
                    linkCandidate=account.getString("id")
                    sent=false
                    code=""
                    address=""
                }
            }
            Act("Change email",enabled=!busy) { sent=false; code=""; message="" }
        }
    }
    if(message.isNotEmpty()) Copy(message)
    Act("Back",enabled=!busy) { g.back() }
}
