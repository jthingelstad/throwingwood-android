package com.throwingwood.app

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import com.throwingwood.engine.*
import com.throwingwood.pitch.*
import com.throwingwood.renderer.Session
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

internal const val OTHERS_LEFT="The others went to play something else"
internal const val FAILED="That did not work. Try again in a moment."
private const val SLOW="You have made a lot of games just now. Try again in a while."

/** One pitch has one game mode for life. A transfer creates a different
 * invitation, never edits the current pitch's document or match. */
private fun GameCore.canChange(room:Pitch,mode:KubbMode)=localGames!=null && room===pitch &&
    signed && accountId.isNotBlank() && api.signedIn && onlineRefusal()==null && room.connected &&
    !room.elsewhere && !room.oldMatch && room.doc.isNull("house") &&
    (room.n==0 || session.mode==Session.Mode.ONLINE && session.kind=="over") &&
    room.mode!=mode && mode!=KubbMode.MANY && modeAccess(mode)

internal fun GameCore.canFollow(room:Pitch,mode:KubbMode,code:String)=
    moving!==room && Transport.validCode(code) && code!=room.code && canChange(room,mode)

fun GameCore.transferChoices(room:Pitch):List<KubbMode> {
    if(moving===room || !room.mayMove)return emptyList()
    return KubbMode.entries.filter {canChange(room,it)}
}

private fun destination(data:JSONObject,source:String,target:KubbMode):Boolean {
    val code=data.str("code")
    if(!Transport.validCode(code) || code==source || data.str("mode")!="invite")return false
    if(listOf("pin","quick","faded","house").any {!data.isNull(it) && data.opt(it)!=false})return false
    return if(target==KubbMode.KUBB)data.isNull("variant") && data.str("scene")=="day"
        else target.validRecord(data)
}

/** Ordinary Kubb keeps its open team lists and explicit host Play action.
 * ModePitch opts into the separate two-seat automatic start. */
private fun GameCore.transferJoin(owner:String,mode:KubbMode,code:String,observer:Boolean) {
    val invite=if(mode==KubbMode.KUBB)null else ModePitch(owner,mode)
    val go={ join(code,watch=observer,make=!observer,invite=invite,moved=true) }
    if(mode==KubbMode.KUBB)go() else withCard(go)
}

/** The host waits for the exact unsequenced move acknowledgement before
 * leaving. A stale creation, refusal, network loss or new match stays here. */
suspend fun GameCore.moveEveryone(target:KubbMode):String? {
    val source=pitch ?: return null
    if(target !in transferChoices(source))return null
    val owner=accountId
    val n=source.n
    moving=source
    fun current()=owner==accountId && source.n==n && canChange(source,target) && source.mayMove
    try {
        val body=obj("mode" to "invite")
        if(target==KubbMode.KUBB)body.put("scene","day") else body.put("variant",target.id)
        val record=api.send("pitches","POST",body).getJSONObject("pitch")
        val code=record.str("code")
        if(!current())return null
        if(!destination(record,source.code,target) || !source.transfer(code,target) || !current()) {
            if(owner==accountId && pitch===source)toast=FAILED
            return null
        }
        transferJoin(owner,target,code,false)
        return code.takeIf {pitch?.code==it}
    } catch(e:CancellationException) {throw e}
      catch(e:Exception) {
        if(owner==accountId && pitch===source)toast=if(e is Refusal && e.status==429)SLOW else FAILED
        return null
    } finally { if(moving===source)moving=null }
}

/** A move frame is a hint. Verify the destination with the normal API
 * before leaving. Rejoin with the same role and a fresh signed card. */
internal suspend fun GameCore.followHost(room:Pitch,owner:String,target:KubbMode,code:String) {
    if(owner!=accountId || !canFollow(room,target,code))return
    val n=room.n
    moving=room
    try {
        val record=api.send("pitch/$code?variant=any").getJSONObject("pitch")
        if(room!==pitch || owner!=accountId || room.n!=n)return
        if(!canChange(room,target) || code!=record.str("code") || !destination(record,room.code,target)) {
            toast=OTHERS_LEFT
            return
        }
        transferJoin(owner,target,code,room.observer)
    } catch(e:CancellationException) {throw e}
      catch(_:Exception) { if(room===pitch && owner==accountId)toast=OTHERS_LEFT }
      finally { if(moving===room)moving=null }
}

/** [moveEveryone], after the card a mode's pitch asks for: a host without one makes it, joins this pitch
 * again with it, and the move they chose goes on. */
fun Game.takeEveryone(room:Pitch,target:KubbMode) {
    if(!signed || card.length()>0) {runTask(false) {moveEveryone(target)};return}
    withCard {
        room.connect()
        runTask(false) {
            withTimeoutOrNull(15_000) {while(room===pitch && target !in transferChoices(room))delay(50)}
            if(room===pitch && moveEveryone(target)==null && toast.isBlank())toast=FAILED
        }
    }
}

@NonSkippableComposable
@Composable internal fun TransferPicker(g:Game,r:Pitch) {
    g.revision
    val tx=LocalPhrases.current
    if(g.moving===r) {Copy(tx("Taking everyone there…"));return}
    if(g.transferChoices(r).isEmpty())return
    Act(tx("Play something else"),"take-everyone",enabled=!g.busy){g.elseCard(r)}
}
/** Another game, for everybody here (the web's src/modes/other.js): the other modes, one tap each. Who cannot
 *  come along is named before anybody leaves. */
internal fun Game.elseCard(r:Pitch) {
    var picked by mutableStateOf<KubbMode?>(null)
    var staying by mutableStateOf<List<String>?>(null)
    val choices=transferChoices(r)
    fun go(target:KubbMode) {over=null;if(pitch===r)takeEveryone(r,target)}
    show(phrases("Play something else"),phrases("Play something else")) {
        revision
        val tx=LocalPhrases.current
        val names=staying.orEmpty()
        if(names.isEmpty())Copy(tx("Everyone here comes along."))
        if(pitch!==r)return@show
        for(target in choices)ModeRow(HomeMode.of(target),"take-${target.id}",picked==null || staying!=null) {
            picked=target
            staying=null
            runTask(false) {
                val who=r.whoStays(target)
                if(who.isEmpty())go(target) else staying=who
            }
        }
        if(names.isNotEmpty()) {
            Strong(tx("Cannot come along: {0}. That takes the newest version of the game and being signed in.",names.joinToString(", ")),
                Modifier.semantics {liveRegion=LiveRegionMode.Polite},size=15)
            LobbyButton(tx("GO WITHOUT THEM"),"take-without") {picked?.let(::go)}
        }
    }
}
/** A mode to pick: its picture, its name and its line. */
@Composable private fun Game.ModeRow(mode:HomeMode,id:String,enabled:Boolean,onTap:()->Unit) {
    val tx=LocalPhrases.current
    Row(Modifier.graphicsLayer {alpha=if(enabled)1f else .5f}.fillMaxWidth().heightIn(min=72.dp).press(enabled,id,onTap)
        .background(Ink.copy(alpha=.06f),RoundedCornerShape(12.dp)).padding(12.dp,6.dp),Arrangement.spacedBy(12.dp),Alignment.CenterVertically) {
        Art("modes/${mode.id}.webp",Modifier.size(64.dp,48.dp))
        Column(Modifier.weight(1f)) {
            Strong(mode.title+if(beta(mode))" · "+tx("Beta") else "")
            Copy(tx(mode.line))
        }
    }
}
