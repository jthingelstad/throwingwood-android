package com.throwingwood.app

import com.throwingwood.pitch.Counts.Event
import com.throwingwood.pitch.KubbMode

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

@Composable fun GamePages(g:Game) {
    val tx=LocalPhrases.current
    val s=g.session
    val ctx=LocalContext.current
    when(g.page) {
        Page.GUIDE -> {
            // from the home's Settings it is Kubb's: the board keeps the game played last
            val mode=g.pitch?.mode ?: if(g.overBoard)s.gameMode else KubbMode.KUBB
            Column(verticalArrangement=gap) {
                if(mode!=KubbMode.KUBB)ModeGuide(mode) else {
                    Heading(tx("Knock down the king last"),23)
                    Copy(tx("Each team starts with five base kubbs. Throw your batons underhand, end over end. Clear the other team’s kubbs, then hit the king to win. Hit it too soon and you lose."))
                }
                Title(tx("Make a throw"))
                Copy(tx("Tap a target. Drag to fine-tune your aim or slide with two fingers to move your feet. Tap THROW, tap POWER at the white stripes, then RELEASE at the gold mark."))
                if(mode!=KubbMode.BASEBALL && !mode.race) {
                    Title(tx("Throw for first"))
                    Copy(tx("Land closest to the king without knocking it down. The winner starts with two batons, the next team gets four, then each gets six."))
                    Title(tx("Field kubbs"))
                    Copy(tx("Throw any kubbs you lost into the far half. Your opponent stands them up. Clear field kubbs before base kubbs or those base hits come back. If you miss a field kubb, the other side can step up to it."))
                    Title(tx("Out twice"))
                    Copy(tx("You get one rethrow. Miss again and your opponent places the kubb, at least a baton away from the king and corner stakes."))
                }
            }
            // a practice or a lesson is already open: this would throw it away
            if(g.pitch==null && !(g.overBoard && s.mode==Session.Mode.PRACTICE)) Act(tx("Go to practice"),id="go-to-practice",color=Gold){g.practice()}
        }
        else -> {
            val online=s.mode==Session.Mode.ONLINE
            val practice=s.mode==Session.Mode.PRACTICE
            Heading(tx("Menu"))
            if(s.power && s.ready && s.stroke.phase==TimedThrow.Phase.THROW)Act(tx("Power moves")) {g.back();g.push(Page.MOVES)}
            Act(tx("Back to the pitch"),id="back-to-the-pitch",color=Gold){g.back()}
            MenuRow(tx("Settings"),id="settings"){g.push(Page.SETTINGS)}
            if(!practice)MenuRow(tx("Score sheet"),id="score-sheet"){g.openSheet()}
            MenuRow(tx("How to throw"),id="how-to-throw"){g.push(Page.GUIDE)}
            MenuRow(tx("Feedback"),id="feedback"){g.push(Page.FEEDBACK)}
            if(online)MenuRow(tx("Invite"),id="invite"){ctx.share(if(g.pitch?.modePitch==true)g.baseballInvite(g.code) else "https://play.throwingwood.com/p/${g.code}")}
            if(practice && !s.lesson) {
                var level by remember {mutableStateOf(s.stroke.level)}
                if(s.ready)ThrowRow(level) {
                        s.aim("setLevel",obj("level" to it))
                        s.stroke.level=it;level=it
                }
                Label(tx("Scene"))
                ScenePlate(g,s.scene){g.chooseScene {g.practice(it)}}
            }
        }
    }
}
@Composable fun MenuFoot(g:Game) {
    val tx=LocalPhrases.current
    val s=g.session
    val online=s.mode==Session.Mode.ONLINE
    val practice=s.mode==Session.Mode.PRACTICE
    val end=s.kind=="over"
    var resign by remember {mutableStateOf(false)}
    Line {
        if(!end && (s.mode==Session.Mode.BACKYARD || online && g.pitch?.playingSide!=null && g.pitch?.canWrite==true))Quiet(tx("Resign"),id="resign",enabled=!s.busy){resign=true}
        if(practice && !s.lesson)Quiet(tx("Reset"),id="reset"){g.practice(s.scene)}
        Spacer(Modifier.weight(1f))
        Quiet(if(online && g.pitch?.observer==true)tx("Leave pitch") else tx("Home")){g.home()}
    }
    if(resign) Confirm(tx("Resign this game?"),tx("This cannot be undone."),tx("Resign"),{resign=false}){
        g.back();g.counts.add(Event.RESIGN);g.resign()
    }
}

fun Game.shareGame(ctx:android.content.Context) = runTask {
    val t=session.track
    val board=session.engine
    val out=board.call("renameStart",obj("start" to t.str("start"),"names" to obj("A" to name),"log" to t.getJSONArray("log")))
    val game=obj("client" to "android","engine" to board.version,"start" to out.str("start"),"log" to JSONArray(out.items("log").map {obj("a" to it.opt("a"))}),
        "end" to obj("winner" to session.need.child("winner").str("winner"),"throws" to session.need.optInt("throws")))
    val result=api.send("share","POST",obj("g" to game))
    if(result.str("code").isNotBlank()) {counts.add(Event.SHARED);ctx.share("https://play.throwingwood.com/p/"+result.str("code"))} else error=phrases(shareRefused(result.str("why")))
}
/** The web's words (src/net/share.js SHARE_WORDS.why) for the api's reason a match was not shared. */
fun shareRefused(why:String)=when(why) {
    "name" -> "Pick a name for your side."
    "engine" -> "This match was played on another version of the game, so it cannot be shared."
    "does-not-replay" -> "This match did not pass the check, so it cannot be shared."
    "busy" -> "Sharing is busy right now. Try again later."
    "too-long" -> "This match is too long to share."
    "unavailable" -> "Matches cannot be shared right now."
    else -> "This match could not be shared."
}

@Composable internal fun BotMenu(open:Boolean,dismiss:()->Unit,remove:Boolean,choose:(String?)->Unit) {
    val tx=LocalPhrases.current
    DropdownMenu(open,dismiss) {
        ranks.forEach { next -> DropdownMenuItem({Strong(tx(next.title()))},{choose(next)}) }
        if(remove)DropdownMenuItem({Strong(tx("Remove"),color=Red)},{choose(null)})
    }
}

/** The score sheet of the match on the board. A mode's own page reads its result itself. */
internal fun Game.openSheet()=runTask {
    if(!session.baseball && !session.gameMode.race)sheet=session.engine.call("sheet")
    push(Page.SHEET)
}
