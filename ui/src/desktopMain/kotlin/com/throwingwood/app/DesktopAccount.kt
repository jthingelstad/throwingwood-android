package com.throwingwood.app

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.throwingwood.engine.*
import com.throwingwood.pitch.*
import kotlinx.coroutines.*
import org.json.JSONObject

/**
 * Signing in, over the page it was opened from. Signed in it closes, as the phones' does, and a new
 * player is asked for their card; it stays only to offer linking Steam. Both the ticket provider and
 * the rollout switch are required for QR.
 */
@Composable internal fun ColumnScope.DesktopAccount(g:Game, login:SteamAccount) {
    val tx=LocalPhrases.current
    val scope=rememberCoroutineScope()
    var message by remember { mutableStateOf("") }
    // the offer to link Steam lasts while the player is here or making their card
    DisposableEffect(g) { onDispose { if(g.page!=Page.EDIT)g.linkCandidate=null } }
    var pair by remember { mutableStateOf<SteamPair?>(null) }
    var unlinked by remember { mutableStateOf(false) }
    val busy=g.authenticating
    val steam=g.steam
    val canPair=steam!=null && g.enabled("steamPair")
    fun accepted(player:JSONObject, email:Boolean=false) {
        pair=null
        val offer=email && steam!=null && "steam" !in player.strings("linked")
        g.linkCandidate=if(offer)player.getString("id") else null
        unlinked=false
        g.setAccount(player)
        if(!offer)g.signInDone()
        // as the web and the phones: a new player has no name until the card is saved
        if(g.card.length()==0)g.push(Page.EDIT)
    }
    fun request(action:suspend ()->Unit) {
        if(g.authenticating)return
        g.authenticating=true
        message=""
        scope.launch {
            try { action() }
            catch(e:CancellationException) { throw e }
            catch(e:Exception) {
                val finishing=pair!=null
                if(finishing || (e as? Refusal)?.message=="steam-linked")unlinked=false
                pair=null
                message=when((e as? Refusal)?.message) {
                    "steam-unlinked" -> tx("Sign in by email, then choose Link Steam.")
                    "steam-linked" -> tx("One of these accounts is already linked. Try signing in with Steam.")
                    "email-required" -> tx("Sign out and verify your email again to link Steam.")
                    "account-changed" -> tx("The player changed. Check the Steam user and sign in again.")
                    "pair-expired" -> tx("This request is no longer available. Start again on Steam.")
                    "slow-down" -> tx("Please wait before trying again.")
                    "accounts-off" -> AccountWords.of(e as Refusal){tx(it)}!!
                    else -> if(finishing) tx("Couldn’t confirm the result. Sign in with Steam to check.")
                        else tx("Could not finish. Check your connection and try again.")
                }
            } finally { g.refreshPlayer(); g.authenticating=false }
        }
    }
    val player=g.player
    val pending=pair
    val steps=remember(g.accountId) { EmailSteps(g) { accepted(it,true) } }
    if(pending!=null && steam!=null) {
        SteamPhone(pending,steam.name,busy,
            close={ pair=null; message=it },
            cancel={ request { pending.drop(); pair=null; message=tx("Request cancelled.") } },
            finish={ tag -> request {
                check(g.enabled("steamPair"))
                unlinked=false
                accepted(pending.finish(tag))
                g.toast=tx("Steam linked. Either sign-in now opens this player.")
            } })
        return
    }
    if(player!=null) {
        val id=player.getString("id")
        val offer=steam!=null && g.linkCandidate==id && "steam" !in player.strings("linked")
        CardTitle(tx("Link Steam"))
        Note(tx(if(offer)"Link Steam user {0} to this player to use either sign-in." else "Sign out and verify your email again to link Steam.",
            steam?.name.orEmpty().take(40)))
        Said(message)
        CardFoot(tx(if(offer)"LATER" else "BACK"),"steam-link-later",{if(!busy)g.back()}) {
            if(offer)FootButton(tx("Link Steam"),"steam-link",enabled=!busy) {
                request {
                    login.link(id)
                    g.linkCandidate=null
                    g.toast=tx("Steam linked. Either sign-in now opens this player.")
                    g.signInDone()
                }
            } else FootButton(tx("Sign out"),"steam-sign-out",go=false,enabled=!busy) {
                request { login.signOut(); g.linkCandidate=null; g.setAccount(null) }
            }
        }
    } else if(login.hasSession) {
        CardTitle(tx("Sign in"))
        Note(tx(if(busy)"Checking your player…" else NO_SERVER))
        Said(message)
        if(!busy)InlineAct(tx("Sign out"),"session-sign-out") { request { login.signOut() } }
        CardFoot(tx("BACK"),"session-back",{g.back()}) {FootButton(tx("Try again"),"session-again",enabled=!busy) { g.restoreLogin() }}
    } else {
        EmailCard(g,steps,steam==null,{ g.back() }) {
            if(steam!=null) Column(Modifier.padding(top=8.dp,bottom=14.dp),gap) {
                Copy(tx("Steam user · ")+steam.name.take(40))
                Act(if(unlinked && canPair)tx("Link with phone") else tx("Sign in with Steam"),color=Gold,enabled=!busy) {
                    request {
                        if(unlinked && canPair)pair=login.startPair()
                        else try { accepted(login.signIn()) }
                        catch(e:Refusal) {
                            if(e.message!="steam-unlinked" || !g.enabled("steamPair"))throw e
                            unlinked=true
                            pair=login.startPair()
                        }
                    }
                }
                if(message.isNotEmpty())Copy(message)
                Copy(tx("Use your Throwing Wood email to keep your existing player."))
            }
        }
    }
}
