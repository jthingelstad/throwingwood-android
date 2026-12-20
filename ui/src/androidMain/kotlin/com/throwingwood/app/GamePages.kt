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

@Composable fun GamePages(g:Game) {
    val s=g.session
    val ctx=LocalContext.current
    when(g.page) {
        Page.GUIDE -> {
            Column(verticalArrangement=gap) {
                Heading("Knock down the king last",23)
                Copy("Each team starts with five base kubbs. Throw your batons underhand, end over end. Clear the other team’s kubbs, then hit the king to win. Hit it too soon and you lose.")
                Title("Make a throw")
                Copy("Tap a target. Drag to fine-tune your aim or slide with two fingers to move your feet. Tap THROW, tap POWER at the white stripes, then RELEASE at the gold mark.")
                Title("Throw for first")
                Copy("Land closest to the king without knocking it down. The winner starts with two batons, the next team gets four, then each gets six.")
                Title("Field kubbs")
                Copy("Throw any kubbs you lost into the far half. Your opponent stands them up. Clear field kubbs before base kubbs or those base hits come back. If you miss a field kubb, the other side can step up to it.")
                Title("Out twice")
                Copy("You get one rethrow. Miss again and your opponent places the kubb, at least a baton away from the king and corner stakes.")
            }
            if(g.pitch==null) Act("Go to practice",id="go-to-practice",color=Gold){g.practice()}
        }
        else -> {
            val online=s.mode==Session.Mode.ONLINE
            val practice=s.mode==Session.Mode.PRACTICE
            Heading("Menu")
            Act("Back to the pitch",id="back-to-the-pitch",color=Gold){g.back()}
            MenuRow("Settings",id="settings"){g.push(Page.SETTINGS)}
            if(!practice)MenuRow("Score sheet",id="score-sheet"){g.runTask {g.sheet=g.session.engine.call("sheet");g.push(Page.SHEET)}}
            MenuRow("How to throw",id="how-to-throw"){g.push(Page.GUIDE)}
            MenuRow("Feedback",id="feedback"){g.push(Page.FEEDBACK)}
            if(online)MenuRow("Invite",id="invite"){ctx.share("https://play.throwingwood.com/p/${g.code}")}
            if(practice) {
                var level by remember {mutableStateOf(s.stroke.level)}
                if(s.ready)ThrowRow(level) {
                        s.aim("setLevel",obj("level" to it))
                        s.stroke.level=it;level=it
                }
                Label("Scene")
                ScenePlate(g,s.scene){g.chooseScene {g.practice(it)}}
            }
        }
    }
}
@Composable fun MenuFoot(g:Game) {
    val s=g.session
    val online=s.mode==Session.Mode.ONLINE
    val practice=s.mode==Session.Mode.PRACTICE
    val end=s.kind=="over"
    var resign by remember {mutableStateOf(false)}
    Line {
        if(!end && (s.mode==Session.Mode.BACKYARD || online && s.local))Quiet("Resign",id="resign",enabled=!s.busy){resign=true}
        if(practice)Quiet("Reset",id="reset"){g.practice(s.scene)}
        Spacer(Modifier.weight(1f))
        Quiet(if(online)"Leave pitch" else "Home"){g.home()}
    }
    if(resign) Confirm("Resign?","The other team wins this match.","Resign",{resign=false}){
        g.back();g.counts.add(Event.RESIGN);g.runTask{s.act(obj("type" to "resign","side" to if(online)s.need.str("side") else "A"))}
    }
}

fun Game.shareGame(ctx:android.content.Context) = runTask {
    val t=session.track
    val board=session.engine
    val out=board.call("renameStart",obj("start" to t.str("start"),"names" to obj("A" to name),"log" to t.getJSONArray("log")))
    val game=obj("client" to "android","engine" to board.version,"start" to out.str("start"),"log" to JSONArray(out.items("log").map {obj("a" to it.opt("a"))}),
        "end" to obj("winner" to session.need.child("winner").str("winner"),"throws" to session.need.optInt("throws")))
    val result=api.send("share","POST",obj("g" to game))
    if(result.str("code").isNotBlank()) {counts.add(Event.SHARED);ctx.share("https://play.throwingwood.com/p/"+result.str("code"))} else error="Replay unavailable. "+result.str("why").title()
}

@Composable internal fun BotMenu(open:Boolean,dismiss:()->Unit,remove:Boolean,choose:(String?)->Unit) {
    DropdownMenu(open,dismiss) {
        ranks.forEach { next -> DropdownMenuItem({Strong(next.title())},{choose(next)}) }
        if(remove)DropdownMenuItem({Strong("Remove",color=Red)},{choose(null)})
    }
}
