package com.throwingwood.app

import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import com.throwingwood.engine.*
import com.throwingwood.pitch.*
import com.throwingwood.renderer.*
import org.json.JSONObject

internal val Session.gameMode get()=KubbMode.of(variant.str("id"),variant.str("game")) ?: KubbMode.KUBB
internal val Session.power get()=gameMode==KubbMode.POWER
internal fun Game.again() {
    val mode=session.gameMode
    if(mode==KubbMode.KUBB)play(false) else startMode(mode)
}
/** Power is a beta whatever the policy says, as on the web; another mode when it is listed. */
internal fun Phrases.title(mode:KubbMode,beta:Boolean=false)=
    (if(mode==KubbMode.SPEED)this("King Race") else mode.title)+if(beta || mode==KubbMode.POWER)" · "+this("Beta") else ""
fun GameCore.title(mode:KubbMode)=phrases.title(mode,localGames?.public?.beta(mode)==true)

/** How Home shows a mode: ready to play, only its game under way, or locked. */
enum class Offer { OPEN, RESUME, LOCKED }
/** The modes Home shows, in order (the web's docs/MODES.md "Who may open one"). A new player has
 * each one Home would offer them later, locked, and goes back to a game under way; a paused one is
 * left out. Speed Kubb's two games are one mode while they are locked. */
fun Game.offers():List<Pair<KubbMode,Offer>> {
    val games=localGames ?: return emptyList()
    val open=games.progress.returning
    val all=KubbMode.entries.drop(1).mapNotNull {mode->
        val underWay=games.saved(mode) || lastMode(mode)!=null
        when {
            open -> Offer.OPEN.takeIf {underWay || mayStart(mode)}
            underWay -> Offer.RESUME
            mayStart(mode) -> Offer.LOCKED
            else -> null
        }?.let {mode to it}
    }
    val speed=setOf(KubbMode.SPEED,KubbMode.MANY)
    val resumes=all.any {it.first in speed && it.second==Offer.RESUME}
    return all.filterNot {(mode,offer)-> offer==Offer.LOCKED && (mode==KubbMode.MANY || mode==KubbMode.SPEED && resumes)}
}

@Composable internal fun OtherGames(g:Game) {
    g.pitch?.let {TransferPicker(g,it);return}
    val tx=LocalPhrases.current
    if(g.offers().isNotEmpty())Act(tx("Play something else"),"other-games") {g.push(Page.MODES)}
}

@Composable internal fun ModePicker(g:Game) {
    val games=checkNotNull(g.localGames)
    val tx=LocalPhrases.current
    Line {
        Heading(tx("Play something else"),28,Modifier.weight(1f))
        Quiet(tx("Back")){g.back()}
    }
    Act("Kubb","kubb"){g.home()}
    for((mode,offer) in g.offers()) {
        val saved=games.saved(mode)
        val title=g.title(mode)
        if(offer==Offer.LOCKED) {
            ModeTile(mode,if(mode==KubbMode.SPEED)"Speed Kubb" else title,locked=true) {}
            continue
        }
        if(mode==KubbMode.SPEED)Label("Speed Kubb")
        ModeTile(mode,if(saved || offer==Offer.RESUME)tx("Resume")+" · "+title else title) {
            when {
                offer==Offer.OPEN -> {games.selection=mode;g.push(Page.BASEBALL)}
                saved -> g.startMode(mode,true)
                else -> g.lastMode(mode)?.let {code-> g.runTask {g.openInvitation(code,requireMode=mode)}}
            }
        }
    }
}

/** A mode in the picker: its picture, name and what it is. A [locked] one says what opens it. The
 * keyboard, a controller and a screen reader reach it, and it does nothing: off, and why. */
@Composable private fun ModeTile(mode:KubbMode,title:String,locked:Boolean=false,onTap:()->Unit) {
    val tx=LocalPhrases.current
    val id="mode-${mode.name.lowercase()}"
    val about=tx(when(mode) {
        KubbMode.BASEBALL -> "Six to nine innings. Every base kubb is a run."
        KubbMode.POWER -> "Every kubb you topple earns power. Spend it on a move for your next baton."
        KubbMode.SPEED -> "Race the other player down your own pitch: five kubbs, then the king."
        else -> "Outlast seven bots. Three cracks and you’re out."
    })
    // a screen reader hears a locked card as one item: its name, that it is locked, and why
    val spoken="$title. ${tx("Locked")}. ${tx(LOCKED)} $about"
    val inside=if(locked)Modifier.clearAndSetSemantics {} else Modifier
    val tap=if(locked)Modifier.ring {}.clickable(remember {MutableInteractionSource()},null,role=Role.Button) {}
        .semantics {contentDescription=spoken;disabled()} else Modifier.press(id=id,onClick=onTap)
    Row(Modifier.fillMaxWidth().then(tap).plateShadow(6,3).outline(if(locked)LocalSkin.current.header else Paper,6)
        .padding(12.dp,10.dp),Arrangement.spacedBy(12.dp),Alignment.CenterVertically) {
        Box(inside,contentAlignment=Alignment.Center) {
            Art("modes/${mode.variant}.webp",Modifier.size(92.dp,69.dp).alpha(if(locked).45f else 1f))
            if(locked)Lock()
        }
        Column(Modifier.weight(1f).then(inside),Arrangement.spacedBy(3.dp)) {
            Title(title,21)
            Copy(about,color=Muted,size=14)
            if(locked)Strong(tx(LOCKED),size=14)
        }
    }
}
internal const val LOCKED="Finish a game of Kubb to open this mode."

@Composable private fun Lock() {
    val ink=Ink
    Canvas(Modifier.outline(Paper,10).padding(8.dp,6.dp).size(20.dp,24.dp)) {
        val u=size.width/20
        drawRoundRect(ink,Offset(2*u,10*u),Size(16*u,12*u),CornerRadius(2*u))
        drawPath(Path().apply {
            moveTo(6*u,10*u);lineTo(6*u,7*u);cubicTo(6*u,1.7f*u,14*u,1.7f*u,14*u,7*u);lineTo(14*u,10*u)
        },ink,style=Stroke(3*u))
    }
}

@Composable internal fun GameSetup(g:Game) {
    val games=checkNotNull(g.localGames)
    val tx=LocalPhrases.current
    val mode=games.selection
    if(mode==KubbMode.BASEBALL)BaseballSetup(g) else {
        Line {
            Heading(g.title(mode),28,Modifier.weight(1f))
            Quiet(tx("Back")){g.back()}
        }
        ModeGuide(mode)
        if(mode!=KubbMode.MANY && g.friends && (g.modeAccess(mode) || g.lastMode(mode)!=null))
            Act(tx("Play a friend"),"mode-friend"){g.push(Page.BASEBALL_PITCH)}
        if(!games.saved(mode)) {
            if(!mode.race)ThrowRow(g.backyard.level) {g.backyard=g.backyard.copy(level=it);g.persist()}
            Label(tx("Play a bot"))
            Segments(ranks,games.bot,Modifier.fillMaxWidth()){games.bot=it}
        }
    }
    if(mode!=KubbMode.MANY && g.friends && !g.signed) {
        Copy(tx(ModePitch.SIGN_IN))
        if(g.accounts)Quiet(tx("Sign in")) {g.push(Page.ACCOUNT)}
    }
    if(!g.mayStart(mode))Copy(tx(ModePitch.PAUSED))
    ModeHistory(g,mode)
    ModeBook(g,mode)
}

@Composable private fun ModeHistory(g:Game,mode:KubbMode) {
    val tx=LocalPhrases.current
    val owner=g.accountId
    val recent=remember(mode,owner,g.localGames?.revision) {g.localGames?.recent(mode,g.gameOwner).orEmpty()}
    val access=g.badgeAccess()
    // a paused mode's matches too: one being played is finished from here
    val online=g.signed && g.friends
    var loaded by remember(mode,owner,online){mutableStateOf<List<JSONObject>?>(null)}
    var badges by remember(mode,owner,access){mutableStateOf(obj())}
    var show by remember(mode,owner,online){mutableStateOf(false)}
    if(recent.isEmpty() && !online)return
    Quiet(tx("Your games"),"mode-history",enabled=!g.busy) {
        show=!show
        if(show && online)g.runTask(false) {
            val linked=g.api.send("account/games?variant=${mode.id}").items("games").filter {ModeLedger.belongs(it,mode)}
            if(owner!=g.accountId)return@runTask
            loaded=linked
            if(mode.id in access && linked.any {it.items("badges").isNotEmpty()}) {
                val list=g.api.send("account/badges?variant=any")
                if(owner==g.accountId && access==g.badgeAccess())badges=list
            }
        }
    }
    if(!show)return
    val ids=recent.map {it.str("modeGameId")}.filter {ModeLedger.gameId.matches(it)}.toSet()
    for(t in recent) {
        val id=t.str("modeGameId")
        val mine=loaded?.find {it.str("id")==id && id in ids}
        val won=mine?.optBoolean("won") ?: (t.str("winner")=="A")
        val summary=if(won)tx("You won!") else tx("Game over")
        Act("$summary · "+tx("Replay")){g.runTask {g.replayLocal(t)}}
        if(mode.id in access)when {
            mine!=null -> ModePaymentLine(g,mine,badges)
            t.optBoolean("refused") -> Copy(tx("This game could not be counted."),size=14)
            g.sending(t.str("uuid")) -> Copy(tx("Counting your chips…"),size=14)
            id.isBlank() && g.queued(t.str("uuid")) ->
                Copy(tx("Not sent yet. It goes by itself the next time you are here online."),size=14)
        }
    }
    loaded?.let { rows ->
        if(recent.isEmpty() && rows.isEmpty())Copy(tx("No games yet."))
        rows.filterNot {it.str("id") in ids}.forEach {row->
            val code=row.child("pitch").str("code")
            val status=when {
                !row.optBoolean("over")->tx("Resume")
                row.optBoolean("won")->tx("You won!")
                else->tx("Game over")
            }
            Line {
                val tag=row.child("pitch").str("tag",code.uppercase()).ifBlank {tx("Play a bot")}
                Copy("$status · $tag",Modifier.weight(1f))
                if(Transport.validCode(code) && !row.optBoolean("over"))Quiet(tx("Join")) {
                    g.runTask {g.openInvitation(code,requireMode=mode)}
                } else if(Transport.validCode(code) && row.optBoolean("over") && row.optInt("n")>0)
                    Quiet(tx("Replay")) {
                        g.runTask {
                            val data=g.api.replay(code,row.getInt("n"),mode.id)
                            if(owner!=g.accountId || g.page!=Page.BASEBALL)return@runTask
                            val replay=data.child("replay")
                            when {
                                !replay.has("start") && !replay.has("setup") -> g.error="Replay unavailable."
                                data.str("variant")!=mode.id -> g.error=ModePitch.UPDATE
                                else -> g.replayLocal(replay.put("names","check"))
                            }
                        }
                    }
            }
            if(row.optBoolean("over") && mode.id in access)ModePaymentLine(g,row,badges)
        }
    }
}

@Composable internal fun StartGame(g:Game) {
    val stage=checkNotNull(g.localGames)
    val tx=LocalPhrases.current
    val mode=stage.selection
    val saved=stage.saved(mode)
    Act(tx(if(saved)"Resume" else "Play"),"${mode.id}-play",color=Gold,enabled=saved || g.mayStart(mode)){
        g.startMode(mode,saved)
    }
}

@Composable internal fun ModeGuide(mode:KubbMode) {
    val tx=LocalPhrases.current
    when(mode) {
        KubbMode.SPEED -> Copy(tx("Race the other player down your own pitch: five kubbs, then the king."))
        KubbMode.MANY -> {
            Copy(tx("Outlast seven bots. Three cracks and you’re out."))
            Copy(tx("Knock down kubbs to send them to a rival. Clear incoming kubbs before they crack your king."))
        }
        KubbMode.POWER -> {
            Copy(tx("Moves and balance may change."),color=Muted)
            Copy(tx("Every kubb you topple earns power. Spend it on a move for your next baton."))
            Copy(tx("Every baton earns power. Kubbs earn more."))
        }
        KubbMode.BASEBALL -> BaseballGuide()
        else -> Unit
    }
    if(mode.race)Copy(tx("Everyone races on Standard."),color=Muted)
}

/** The engine's move list owns eligibility, costs, targets and frame. The
 * same controls can be reached by D-pad in the pause menu and by pointer. */
@Composable internal fun PowerMoves(g:Game) {
    g.revision
    val s=g.session
    val tx=LocalPhrases.current
    val v=s.variant
    val side=s.need.str("side")
    val power=v.child("power").optInt(side)
    var select by remember(s.matchKey(),s.need.optInt("throws"),s.need.optInt("turn")) {mutableStateOf("")}
    val moves=v.items("moves")
    val move=moves.firstOrNull {it.str("id")==select && it.optBoolean("ok")}
    fun buy(id:String,args:JSONObject=obj()) {
        if(!s.ready || !s.power || s.stroke.phase!=TimedThrow.Phase.THROW)return
        g.back()
        s.act(args.put("type","variant").put("act","buy").put("move",id).put("frame",v.opt("frame")))
    }
    Line {
        Heading(tx("Power moves")+" · "+power,25,Modifier.weight(1f))
        Quiet(tx("Back")){if(move==null)g.back() else select=""}
    }
    if(move!=null) {
        Strong(tx(move.str("name")))
        Copy(tx(move.str("words")))
        if(move.str("aim")=="kubb") {
            val choices=move.items("targets").sortedBy {it.num("x")}
            choices.forEachIndexed {i,spot->
                Act(tx("Kubb {0} from the left",i+1),"target-$i") {
                    buy(select,obj("kubb" to spot.str("kubb")))
                }
            }
        } else {
            val area=move.child("targets")
            Label(tx("Choose a spot on your half"))
            for(row in 4 downTo 0) Line {
                for(col in 0..4) {
                    val x=area.num("x0")+(col+.5)*(area.num("x1")-area.num("x0"))/5
                    val y=area.num("y0")+(row+.5)*(area.num("y1")-area.num("y0"))/5
                    val free=area.items("keep").none {k->
                        kotlin.math.hypot(k.num("x")-x,k.num("y")-y)<area.num("r")+k.num("r")
                    }
                    Act(if(free)"${'A'+col}${row+1}" else "×",mod=Modifier.weight(1f),enabled=free){
                        buy(select,obj("x" to x,"y" to y))
                    }
                }
            }
        }
    } else for(m in moves) {
        val name=tx(m.str("name"))
        val id=m.str("id")
        Act("$name · ${m.optInt("cost")}","buy-$id",enabled=m.optBoolean("ok") && s.ready) {
            if(m.str("aim").isBlank())buy(id) else select=id
        }
        Copy(tx(m.str("words")),size=14,color=Muted)
    }
}

@Composable internal fun PowerBar(g:Game) {
    g.revision
    val s=g.session
    val tx=LocalPhrases.current
    val v=s.variant
    val a=v.child("power").optInt("A")
    val b=v.child("power").optInt("B")
    val label=tx("Power")+" · $a / $b"
    if(s.ready && s.stroke.phase==TimedThrow.Phase.THROW)
        Act(label+" · "+tx("Power moves"),"moves",Modifier,color=if(v.items("moves").any {it.optBoolean("ok")})Gold else Paper){g.push(Page.MOVES)}
    else Box(Modifier.background(if(LocalSkin.current.dark)Ink else DarkPlate,Round).padding(11.dp,4.dp)) {
        Title(label,15,if(LocalSkin.current.dark)Paper else LocalSkin.current.plateText)
    }
    val active=v.items("effects").mapNotNull {e->v.items("moves").find {it.str("id")==e.str("move")}?.str("name")?.let {tx(it)} }
    if(active.isNotEmpty())Box(Modifier.outline(Paper).padding(11.dp,5.dp)) { Copy(active.joinToString(" · "),size=14) }
}

private fun timer(ms:Long,tx:Phrases):String {
    val t=ms.coerceAtLeast(0)
    return "${t/60000}:${(t/1000%60).toString().padStart(2,'0')}"+(if(tx.language=="en")"." else ",")+(t/100%10)
}

/** Another player's clock is provisional even after a photo finish. The
 * server alone can tell if a throw arrived late. No client-side records. */
private fun Game.finishText(id:String,lane:JSONObject,tx:Phrases):String {
    val own=if(session.mode==Session.Mode.BACKYARD)"A" else pitch?.playingSide
    return if(id==own || lane.optBoolean("cpu"))timer(lane.optLong("time"),tx) else tx("Finished")
}

internal fun Game.racerName(side:String,tx:Phrases):String {
    val racer=session.variant.child("lanes").child(side)
    if(racer.optBoolean("cpu"))return tx.botName(racer.str("name"),session.computer ?: "beginner")
    if(side==(pitch?.playingSide ?: "A".takeIf {pitch==null}))return tx("You")
    return racer.str("name",side)
}

@NonSkippableComposable
@Composable internal fun RaceScore(g:Game) {
    val s=g.session
    val v=s.variant
    val tx=LocalPhrases.current
    val me=s.laneState
    val clock=s.raceTime
    val many=v.has("many")
    val lanes=v.child("lanes")
    val names=lanes.keys().asSequence().sorted().toList()
    val status=when {
        s.kind=="over" -> tx("Game over")
        s.mode==Session.Mode.REPLAY -> tx("Replay")
        clock<0 -> ((-clock+999)/1000).toString()
        v.str("phase")=="photo" -> tx("Finishing the race…")
        else -> timer(clock,tx)
    }
    Column {
        Line {
            Title(if(many)"Kubb 99" else tx("King Race"),18)
            Title(status,21)
        }
        if(many) {
            val left=names.count {lanes.child(it).isNull("out")}
            val cracks=me.optInt("cracks")
            Copy(tx(if(cracks==1)"{0} left · {1} crack · {2} incoming" else "{0} left · {1} cracks · {2} incoming",
                left,cracks,me.optInt("incoming")),size=14)
        } else for(name in names) {
            val lane=lanes.child(name)
            val suffix=if(!lane.isNull("time"))g.finishText(name,lane,tx)
                else if(lane.optBoolean("kingOpen"))tx("King") else "${lane.optInt("left")}/${v.optInt("kubbs",5)}"
            val batons=lane.optInt("batons")
            val unit=tx(if(batons==1)"Baton" else "Batons").let {if(tx.language=="de")it else it.lowercase()}
            Copy("${g.racerName(name,tx)} · $suffix · $batons $unit",size=14)
        }
    }
}

@Composable internal fun RaceFinal(g:Game) {
    g.revision
    val s=g.session
    val v=s.variant
    val tx=LocalPhrases.current
    val lanes=v.child("lanes")
    Heading(tx("Final standings"),21)
    if(g.pitch==null && !v.has("many") && s.mode==Session.Mode.BACKYARD)
        Copy(tx("Your time is private. It won’t count toward records."),color=Muted,size=14)
    for(id in lanes.keys().asSequence().sortedBy {name->
        if(name==s.winner)0 else lanes.child(name).optInt("place",2)
    }) {
        val lane=lanes.child(id)
        val mark=if(v.has("many"))tx(if(lane.optInt("cracks")==1)"{0} crack" else "{0} cracks",lane.optInt("cracks"))
            else if(!lane.isNull("time"))g.finishText(id,lane,tx) else tx("{0} left",lane.optInt("left"))
        Line {
            Copy(g.racerName(id,tx),Modifier.weight(1f),size=15)
            Copy(mark,size=15)
        }
    }
}

/** The server only grants a deadline on join or resync. An open game asks
 * again after a day if the other side still owes the same action. */
@NonSkippableComposable
@Composable internal fun WeekChoice(g:Game,room:Pitch) {
    val n=room.n
    val seq=room.seq
    val offer=room.offeredClaim()
    var due by remember(room,n,seq,offer){mutableStateOf(false)}
    LaunchedEffect(room,n,seq,offer) {
        val day=86_400_000L
        if(offer==null) {
            if(room.playingSide!=g.session.need.str("side")) {
                kotlinx.coroutines.delay(day)
                room.checkTurn(n,seq)
            }
        } else {
            while(room.untilClaim(offer)>0)kotlinx.coroutines.delay(minOf(day,room.untilClaim(offer)))
            due=room.claimStillDue(offer)
        }
    }
    if(!due || offer==null)return
    val tx=LocalPhrases.current
    val opponent=room.match.child("players").items(offer.side).firstOrNull()?.str("name")
        ?.ifBlank {null} ?: tx(if(offer.side=="A")"Team A" else "Team B")
    Column(Modifier.outline(Paper).padding(12.dp),Arrangement.spacedBy(8.dp)) {
        Title(tx("{0} has not thrown for a week",opponent),20)
        Copy(tx("You can keep waiting, or end the game now. It counts as a win for you, as if {0} had resigned.",opponent))
        Line {
            Quiet(tx("WAIT")){ due=false;room.waitForTurn(offer) }
            Act(tx("END THE GAME"),mod=Modifier.weight(1f),color=Gold) {
                due=false
                if(g.pitch===room && !g.session.busy)room.endForAbsence(offer)
            }
        }
    }
}
