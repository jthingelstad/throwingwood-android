package com.throwingwood.app

import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.*
import com.throwingwood.engine.*
import com.throwingwood.pitch.*
import kotlinx.coroutines.*
import org.json.JSONObject

/** Local account page. Both the ticket provider and rollout switch are required for QR. */
@Composable internal fun DesktopAccount(g:Game, login:SteamAccount) {
    val tx=LocalPhrases.current
    val scope=rememberCoroutineScope()
    var address by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var sent by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    // the offer to link Steam lasts while the player is here or making their card
    DisposableEffect(g) { onDispose { if(g.page!=Page.EDIT)g.linkCandidate=null } }
    var pair by remember { mutableStateOf<SteamPair?>(null) }
    var unlinked by remember { mutableStateOf(false) }
    var choice by remember { mutableStateOf<SteamAccount.NewPlayer?>(null) }
    val busy=g.authenticating
    val steam=g.steam
    val canPair=steam!=null && g.enabled("steamPair")
    fun accepted(player:JSONObject, email:Boolean=false) {
        pair=null
        g.linkCandidate=if(email)player.getString("id") else null
        sent=false; address=""; code=""; choice=null; unlinked=false
        g.setAccount(player)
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
            catch(e:SteamAccount.NewPlayer) { choice=e; code="" }
            catch(e:Exception) {
                val finishing=pair!=null
                if(finishing || (e as? Refusal)?.message=="steam-linked")unlinked=false
                pair=null
                if(choice!=null) { choice=null; sent=false }
                message=when((e as? Refusal)?.message) {
                    "steam-unlinked" -> tx("Sign in by email, then choose Link Steam.")
                    "steam-linked" -> tx("One of these accounts is already linked. Try signing in with Steam.")
                    "email-required" -> tx("Sign out and verify your email again to link Steam.")
                    "account-changed" -> tx("The player changed. Check the Steam user and sign in again.")
                    "pair-expired" -> tx("This request is no longer available. Start again on Steam.")
                    "expired" -> tx("Request a new email code.")
                    "slow-down" -> tx("Please wait before trying again.")
                    "bad-email","bad-code","bad-name","bad-king","bad-city","accounts-off" -> AccountWords.of(e as Refusal){tx(it)}!!
                    else -> if(finishing) tx("Couldn’t confirm the result. Sign in with Steam to check.")
                        else tx("Could not finish. Check your connection and try again.")
                }
            } finally { g.refreshPlayer(); g.authenticating=false }
        }
    }
    val player=g.player
    val pending=pair
    val create=choice
    SideEffect { g.editingAccount=player==null && pending==null && create==null && !login.hasSession }
    DisposableEffect(g) { onDispose { g.editingAccount=false } }
    if(pending!=null && steam!=null) {
        SteamPhone(pending,steam.name,busy,
            close={ pair=null; message=it },
            cancel={ request { pending.cancel(); pair=null; message=tx("Request cancelled.") } },
            finish={ tag -> request {
                check(g.enabled("steamPair"))
                unlinked=false
                accepted(pending.finish(tag))
                message=tx("Steam linked. Either sign-in now opens this player.")
            } })
        return
    }
    if(player!=null) {
        Heading(tx("Account"))
        Copy(listOf(player.child("card").str("name",tx("Signed in")),player.str("tag")).joinToString(" "))
        Copy(player.str("email"))
        Act(tx("Edit player card"),enabled=!busy){g.push(Page.EDIT)}
        if(g.enabled("emotes")) Act(tx("Locker · ")+com.throwingwood.pitch.Gifts.balance(g.chips.optInt("balance")),enabled=!busy){g.push(Page.LOCKER)}
        if(g.enabled("badges")) Act(tx("Badges"),enabled=!busy){g.push(Page.BADGES)}
        val id=player.getString("id")
        if(steam!=null && g.linkCandidate==id && "steam" !in player.strings("linked")) {
            Copy(tx("Link Steam user {0} to this player to use either sign-in.",steam.name.take(40)))
            Act(tx("Link Steam"),color=Gold,enabled=!busy) {
                request {
                    login.link(id)
                    g.linkCandidate=null
                    message=tx("Steam linked. Either sign-in now opens this player.")
                }
            }
        }
        Act(tx("Sign out"),enabled=!busy) {
            request { login.signOut(); g.linkCandidate=null; g.setAccount(null) }
        }
    } else if(login.hasSession) {
        Heading(tx("Account"))
        if(busy) Copy(tx("Checking your player…"))
        else {
            Act(tx("Try again"),color=Gold) { g.restoreLogin() }
            Act(tx("Sign out")) { request { login.signOut() } }
        }
    } else if(create!=null) {
        Heading(tx("Create a player?"))
        Copy(tx("No player uses this email. Already play? Go back and use your other sign-in to keep your games."))
        Copy(create.address)
        Act(tx("Use another email"),enabled=!busy) { choice=null; sent=false; address=""; message="" }
        Act(tx("Create player"),enabled=!busy) { request { accepted(login.create(create),true) } }
    } else {
        Heading(tx("Sign in"))
        if(!sent) {
            if(steam!=null) {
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
            }
            Copy(tx("Use your Throwing Wood email to keep your existing player."))
            val canSend=!busy && '@' in address
            fun send() { if(canSend) request { login.start(address,g.language.effective); sent=true } }
            Field(tx("Email"),address,modifier=Modifier.typedFirst(g,steam==null).submits(g) { send() }) { if(!busy)address=it.take(254) }
            Act(tx("Send code"),color=if(steam==null) Gold else Paper,enabled=canSend) { send() }
        } else {
            Copy(tx("Enter the six-digit code sent to {0}.",address))
            val canVerify=!busy && code.length==6
            fun verify() { if(canVerify) request { accepted(login.verify(address,code),true) } }
            Field(tx("Code"),code,modifier=Modifier.typedFirst(g).submits(g) { verify() }) { if(!busy)code=it.filter { digit->digit in '0'..'9' }.take(6) }
            Act(tx("Verify"),color=Gold,enabled=canVerify) { verify() }
            Act(tx("Change email"),enabled=!busy) { sent=false; code=""; message="" }
        }
    }
    if(message.isNotEmpty()) Copy(message)
    Act(tx("Back"),enabled=!busy) { g.back() }
}

/** Ready to type in as it opens, unless a controller is in use or something else comes first. */
@Composable private fun Modifier.typedFirst(g:Game, first:Boolean=true):Modifier {
    val field=remember { FocusRequester() }
    LaunchedEffect(Unit) { if(first && g.controls.playing==null)field.requestFocus() }
    return focusRequester(field)
}

/**
 * Enter in this field calls [go], as the web's account forms send on Enter (its `submit` key).
 * Main's key dispatcher runs [Game.submit] while the field has focus. Pass a lambda, not a local
 * function's reference: those compare equal whatever they captured, so the first stays for good.
 */
@Composable private fun Modifier.submits(g:Game, go:()->Unit):Modifier {
    val current by rememberUpdatedState(go)
    val action=remember(g) { { current() } }
    DisposableEffect(g) { onDispose { if(g.submit===action)g.submit=null } }
    return onFocusChanged {
        if(it.isFocused)g.submit=action
        else if(g.submit===action)g.submit=null
    }
}
