package com.throwingwood.app

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.unit.*
import com.throwingwood.engine.*
import com.throwingwood.pitch.*
import com.throwingwood.renderer.*
import org.json.JSONObject

/** A picture beside a name where a player acts: an avatar, a bot, or the guest's king in grey (the web's faceImg). */
internal data class Who(val art:String,val guest:Boolean=false,val bot:Boolean=false) {
    companion object {
        val GUEST=Who(memberFace(null),guest=true)
        fun bot(level:String)=Who("Art/bots/bot-$level-256.png",bot=true)
    }
}
@Composable internal fun WhoFace(who:Who,size:Dp,ring:Color?=null) {
    val shape=if(who.bot && ring==null)RoundedCornerShape(size/6) else CircleShape
    Box(Modifier.size(size).then(if(ring!=null)Modifier.border(2.dp,ring,CircleShape) else Modifier)) {
        Art(who.art,Modifier.fillMaxSize().padding(if(ring!=null)2.dp else 0.dp).clip(shape).then(if(who.guest)Modifier.greyed() else Modifier))
    }
}
/** A member of this pitch as the others see them. */
internal fun Game.memberWho(room:Pitch,id:String):Who {
    if(id==room.you && signed)return Who("Art/avatars/$face-256.png")
    val m=room.members.objects().find {it.str("id")==id}
    return if(m?.optJSONObject("card")==null)Who.GUEST else Who(memberFace(m))
}
/** The side whose score stands at the left: this player's own, and A's for whoever plays neither. */
internal val Session.leftSide get()=if(mode!=Session.Mode.REPLAY && viewerSide=="B")"B" else "A"

/** One side of the score: its name and picture (the web's sideLook). [level]: the computer's, for the side it plays whole. */
private val BOT_NAME=Regex("^(Beginner|Club|Pro) Bot$")
internal fun Game.sideLook(k:String,level:String?,tx:Phrases):Pair<String,Who> {
    val s=session
    val solo=s.mode==Session.Mode.BACKYARD
    val room=pitch?.takeIf {s.mode==Session.Mode.ONLINE}
    val team=s.need.child("teams").str(k).ifBlank {tx("Team {0}",k)}
    val mine=s.viewerSide
    val players=room?.match?.child("players")?.items(k).orEmpty()
    val bots=if(k=="A")backyard.a else backyard.b
    val many=if(solo)s.gameMode==KubbMode.KUBB && bots.size+(if(k=="A")1 else 0)>1 else players.size>1
    val whole=if(solo)k!="A" else if(room!=null)team=="Computer" || players.size==1 && players[0].optBoolean("cpu") else level!=null && team=="Computer"
    val who=when {
        s.mode==Session.Mode.WATCH -> Who.bot(s.computer ?: "club")
        solo && k!="A" -> Who.bot(bots.firstOrNull() ?: level ?: "club")
        whole -> Who.bot(players.firstOrNull()?.str("level").orEmpty().ifBlank {level ?: "club"})
        // Power Kubb keeps its bot under the name it was shown by
        s.mode==Session.Mode.REPLAY && BOT_NAME.matches(team) -> Who.bot(team.substringBefore(' ').lowercase())
        k==mine && signed -> Who("Art/avatars/$face-256.png")
        room!=null -> players.firstOrNull()?.let {if(it.optBoolean("cpu"))Who.bot(it.str("level","club")) else memberWho(room,it.str("id"))} ?: Who.GUEST
        else -> Who.GUEST
    }
    val name=when {
        s.mode==Session.Mode.WATCH -> tx(team)
        many && mine!=null -> tx(if(k==mine)"Us" else "Them")
        solo && k=="A" -> this@sideLook.name.ifBlank {tx("You")}
        solo && s.power -> tx.bot(level ?: "club")
        else -> shownSide(team,level,tx)
    }
    return name to who
}

/** Whose turn it is as the header's two lines picture it: who acts, and whose throw it is (the web's actorFace). */
internal fun Game.turnWho(room:Pitch,owner:Boolean):Who? {
    val t=room.turn ?: return null
    return when {
        t.kind=="togo" -> null
        t.cpu -> Who.bot(t.level.ifBlank {"club"})
        t.kind=="throw" && owner && t.thrower.isNotEmpty() -> memberWho(room,t.thrower)
        t.kind!="throw" && t.many -> null
        t.actor.isNotEmpty() -> memberWho(room,t.actor)
        else -> null
    }
}
