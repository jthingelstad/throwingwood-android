package com.throwingwood.app

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.*
import com.throwingwood.engine.*
import com.throwingwood.pitch.*
import com.throwingwood.renderer.*
import kotlinx.coroutines.CancellationException
import org.json.JSONObject

/** A guest at the end of a game: one wood strip, the web's and the iPhone's words. The game goes
 *  with them when it is waiting here (GameCore.retryResults); else only the next ones count. */
@Composable internal fun GuestStrip(g:Game) {
    if(!g.asksGuest())return
    val tx=LocalPhrases.current
    val kept=g.pitch==null && g.session.mode==Session.Mode.BACKYARD && g.queued(g.session.track.str("uuid"))
    Row(Modifier.fillMaxWidth().boxed(Color(0xffecd09d)).padding(10.dp),gap,Alignment.CenterVertically) {
        Copy(tx(if(kept)"Sign in to keep this game and earn badges." else "Sign in and games like this earn badges."),Modifier.weight(1f))
        Act(tx("Sign in"),id="sign-in",Modifier) { g.push(Page.ACCOUNT) }
    }
}

/** Signed in with no signal is not a guest: the account is only still to be heard. */
fun Game.asksGuest()=accounts && enabled("accounts") && !signed && !api.signedIn && pitch?.observer!=true

/** Mode results are checked after play. A POST /game acknowledgment only
 * identifies the row to ask for; it is never itself a chip or badge grant. */
@Composable internal fun ModePayment(g:Game,told:(JSONObject)->Unit={}) {
    val s=g.session
    val mode=s.gameMode
    val access=g.badgeAccess()
    if(mode.id !in access || s.kind!="over")return
    val owner=g.gameOwner
    val games=g.localGames ?: return
    val room=g.pitch
    val tx=LocalPhrases.current
    val uuid=s.track.str("uuid")
    val lookup=when {
        room!=null && room.invite?.account==owner && room.mode==mode && room.playingSide!=null &&
            room.n>0 && !room.elsewhere && s.mode==Session.Mode.ONLINE ->
            ModeLedger.Key(mode,code=room.code,n=room.n)
        room==null && s.mode==Session.Mode.BACKYARD && uuid.isNotBlank() && s.track.str("owner")==owner -> {
            val local=remember(owner,uuid,games.revision) {
                games.recent(mode,owner).find {it.str("owner")==owner && it.str("uuid")==uuid}
            }
            val id=local?.str("modeGameId").orEmpty()
            if(!ModeLedger.gameId.matches(id)) {
                when {
                    local?.optBoolean("refused")==true -> Copy(tx("This game could not be counted."))
                    g.sending(uuid) -> Copy(tx("Counting your chips…"))
                    else -> Copy(tx("Not sent yet. It goes by itself the next time you are here online."))
                }
                return
            }
            ModeLedger.Key(mode,id=id)
        }
        else -> return
    }
    key(owner,access,room,lookup) {
        var row by remember {mutableStateOf<JSONObject?>(null)}
        var ended by remember {mutableStateOf(false)}
        LaunchedEffect(Unit) {
            val live={ owner==g.gameOwner && access==g.badgeAccess() && g.page==Page.END &&
                g.pitch===room && if(room!=null)room.n==lookup.n && !room.elsewhere && room.playingSide!=null
                else s.track.str("uuid")==uuid }
            ModeLedger.follow(lookup,{g.api.send(it)},live) { row=it;told(it) }
            if(live()) {
                ended=true
                if(row!=null)g.loadRewards()
            }
        }
        if(row==null && !ended)Copy(tx("Counting your chips…"))
        else ModePaymentLine(g,row)
    }
}

@Composable internal fun ModePaymentLine(g:Game,row:JSONObject?,catalog:JSONObject?=null) {
    val tx=LocalPhrases.current
    val status=ModeLedger.status(row)
    val chips=MatchEnd.showPrize(g.enabled("chips"),g.chips.optBoolean("preview"))
    when(status) {
        ModeLedger.Status.WAITING -> Copy(tx("Not counted yet. Any chips it pays go on your account."),size=14)
        ModeLedger.Status.OLD -> Copy(tx("The rules changed after this game began, so it pays no chips."),size=14)
        ModeLedger.Status.REFUSED -> Copy(tx("This game could not be counted."),size=14)
        else -> {
            val paid=checkNotNull(row)
            val amount=paid.optInt("chips")
            if(chips) {
                if(amount>0)Title(tx.chips(amount),19) else Copy(tx("No chips for this one."),size=14)
            }
            if(status==ModeLedger.Status.COUNTING_BADGES)Copy(tx("Counting your badges…"),size=14)
            else if(paid.items("badges").isNotEmpty()) {
                val owner=g.accountId
                val access=g.badgeAccess()
                var list by remember(owner,access,paid) {mutableStateOf<JSONObject?>(null)}
                if(catalog==null)LaunchedEffect(owner,access,paid) {
                    try {
                        val fresh=g.api.send("account/badges?variant=any")
                        if(owner==g.accountId && access==g.badgeAccess())list=fresh
                    } catch(e:CancellationException) {throw e}
                      catch(_:Exception) { /* The badge book can be opened later. */ }
                }
                val earned=ModeLedger.awards(paid,catalog ?: list ?: return,access)
                if(earned.isNotEmpty()) {
                    Label(tx("New badge levels"))
                    // many at once go two to a line
                    for(line in earned.chunked(if(earned.size>3)2 else 1))Line {
                        for((badge,level) in line)Row(Modifier.weight(1f),gap,Alignment.CenterVertically) {
                            ModeCoin(g,badge,level)
                            Copy(tx(badge.str("name"))+" · "+tx(if(level=="one")"Earned" else level.title()),Modifier.weight(1f))
                        }
                        if(line.size==1 && earned.size>3)Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}
