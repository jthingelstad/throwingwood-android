package com.throwingwood.app

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.unit.*
import com.throwingwood.engine.*
import com.throwingwood.input.*
import com.throwingwood.renderer.*
import org.jetbrains.skia.Image
import org.json.JSONObject
import kotlin.math.roundToInt

val Head=FontFamily(Font("londrina.ttf"))
val Body=FontFamily(Font("inter.ttf"),Font("inter.ttf",FontWeight.Bold,
    variationSettings=FontVariation.Settings(FontVariation.weight(700))))

internal fun drawingCanvas(canvas:Canvas,size:androidx.compose.ui.geometry.Size)=
    com.throwingwood.renderer.graphics.Canvas(canvas.nativeCanvas,size.width.roundToInt(),size.height.roundToInt())

@Composable fun Art(path:String,mod:Modifier=Modifier.size(62.dp),desc:String?=null,scale:ContentScale=ContentScale.Fit) {
    val bmp=remember(path) {
        val bytes=checkNotNull(Game::class.java.getResourceAsStream("/$path")) { path }.use { it.readBytes() }
        Image.makeFromEncoded(bytes).toComposeImageBitmap()
    }
    Image(bmp,desc,mod,contentScale=scale)
}

@Composable fun DesktopUI(g:Game,modifier:Modifier=Modifier) {
    val tx=g.phrases
    val focus=LocalFocusManager.current
    val c=g.controls
    val skin=Skin.of(if(g.overBoard || g.page==Page.BOARD || g.page==Page.END)g.session.scene else "day")
    SideEffect {
        c.clear={focus.clearFocus(true)}
        c.focus={focus.moveFocus(it)}
        g.session.reduced=g.reduced
    }
    // each page's screen count, as Android's (counted only by a production build)
    LaunchedEffect(g.page) { g.screen()?.let(g.counts::add) }
    WoodTheme(skin) {
        CompositionLocalProvider(LocalPhrases provides tx,LocalSkin provides skin,LocalGame provides g,LocalControls provides c,
            LocalStill provides g.reduced,LocalContentColor provides skin.ink) {
            val s=g.session
            g.revision
            val menu=g.page!=Page.BOARD || !s.busy && !s.isCpu && !s.ready
            val confirm=g.confirmed
            // Waiting for the other side there is nothing to choose, so nothing takes the focus by
            // itself. It would be the menu's button, and Space would open the menu; when the turn
            // comes the focus goes, so that Space is THROW again.
            val waiting=g.page==Page.BOARD && !s.local
            var before by remember { mutableStateOf(menu) }
            LaunchedEffect(g.page,g.overNow,menu,waiting,confirm,g.gift!=null,g.botMenu,g.check,g.error,c.source) {
                val turn=before && !menu && confirm==null && g.botMenu==null && g.check==null
                before=menu
                if(c.typing!=null) return@LaunchedEffect // a field being typed in keeps the focus
                if(c.source==Source.MOUSE || turn || !menu && c.source!=Source.KEYBOARD) focus.clearFocus(true)
                else if(menu && !waiting && c.select==null) {
                    withFrameNanos { }
                    if(c.select==null && c.typing==null) c.move(Direction.FORWARD)
                }
            }
            Box(modifier.fillMaxSize().background(Sky)) {
                when {
                    g.check!=null -> Latency(g,g.check!!)
                    g.error.isNotEmpty() -> CenterCard {
                        Heading(tx("Game paused"))
                        Copy(tx(g.error))
                        Act(tx("Back"),color=Gold) { g.back() }
                    }
                    g.botMenu!=null -> CenterCard {
                        val menu=g.botMenu!!
                        Heading(tx("Bot level"))
                        for(level in ranks) Act(tx(level)){ g.botMenu=null;menu.choose(level) }
                        if(menu.remove) Act(tx("Remove")){ g.botMenu=null;menu.choose(null) }
                        Quiet(tx("Cancel")){g.back()}
                    }
                    confirm!=null -> CenterCard {
                        Heading(confirm.title)
                        Copy(confirm.detail)
                        Act(tx("Cancel"),color=Gold) { g.back() }
                        Act(confirm.label) { g.confirmed=null;confirm.cancel();confirm.yes() }
                    }
                    g.held -> CenterCard {
                        Heading(tx("Paused"))
                        Act(tx("Go on"),color=Gold) { s.goOn() }
                    }
                    g.gift!=null -> Box(Modifier.fillMaxSize(),Alignment.Center) {
                        CardBackdrop(g)
                        GiftPaper(g,g.gift!!,Modifier.padding(16.dp))
                    }
                    g.basePage in shellPages -> Home(g)
                    g.basePage==Page.MAKE -> {
                        val card=g.page in accountPages
                        Box(if(card)Modifier.fillMaxSize().clearAndSetSemantics {} else Modifier.fillMaxSize()) {
                            CompositionLocalProvider(LocalInert provides card) {MakePitch(g)}
                        }
                        AccountCard(g)
                    }
                    g.basePage==Page.PITCH -> WithOver(g) {
                        PitchPage(g,pitchDesk(g))
                        AccountCard(g)
                    }
                    g.page==Page.LOBBY -> Lobby(g)
                    g.onScreen==Page.BOARD || g.onScreen==Page.END -> {
                        val tray=g.page==Page.PICK
                        val under=tray || g.page in accountPages
                        Box(if(under)Modifier.fillMaxSize().clearAndSetSemantics {} else Modifier.fillMaxSize()) {
                            CompositionLocalProvider(LocalInert provides under) { if(g.onScreen==Page.BOARD)DesktopBoard(g) else End(g) }
                        }
                        if(tray)EmoteTray(g,Modifier)
                        AccountCard(g)
                    }
                    g.page in accountPages -> {CardBackdrop(g);AccountCard(g)}
                    else -> key(g.page) { PaperScreen(g) }
                }
                if(g.onScreen==Page.BOARD || g.onScreen==Page.END)g.bubble?.let { b->
                    key(b) { ShowBubble(g,b) }
                }
                if(g.toast.isNotEmpty()) {
                    Plate(tx(g.toast),Modifier.align(Alignment.BottomCenter).padding(14.dp))
                    LaunchedEffect(g.toast) { kotlinx.coroutines.delay(2400);g.toast="" }
                }
                if(menu && g.check==null) {
                    val keys=c.glyphs
                    val position=Modifier.align(Alignment.BottomStart).padding(14.dp)
                    // A penalty kubb waiting for this player: the stick or the arrows place it.
                    val placing=g.page==Page.BOARD && s.placing && g.confirmed==null &&
                        g.botMenu==null && g.error.isEmpty()
                    when {
                        keys!=null && placing -> Hints(position,"L" to tx("Place"),"D-pad" to tx("Move"),keys.south to tx("Select"),keys.menu to tx("Menu"))
                        keys!=null -> Hints(position,"D-pad" to tx("Move"),keys.south to tx("Select"),keys.east to tx("Back"))
                        c.source==Source.KEYBOARD && placing -> Hints(position,tx("Arrows") to tx("Place"),"Tab" to tx("Move"),tx("Enter") to tx("Select"),"Esc" to tx("Back"))
                        c.source==Source.KEYBOARD -> Hints(position,tx("Tab / Arrows") to tx("Move"),tx("Enter") to tx("Select"),"Esc" to tx("Back"))
                    }
                }
            }
        }
    }
}

/** Steam's drawings of a control, or null to write its label: none given, or a file that will not open. */
@Composable private fun pictures(key:String):List<ImageBitmap>? {
    val files=LocalGame.current.controls.glyphs?.pictures?.get(key) ?: return null
    return remember(files) {
        runCatching { files.map { Image.makeFromEncoded(java.io.File(it).readBytes()).toComposeImageBitmap() } }.getOrNull()
    }
}

@Composable internal fun Hints(modifier:Modifier,vararg keys:Pair<String,String>) {
    // a second line where a small window and long words leave no room for one
    FlowRow(modifier.background(DarkPlate,Corners).padding(10.dp,7.dp),
        horizontalArrangement=Arrangement.spacedBy(12.dp),verticalArrangement=Arrangement.spacedBy(5.dp)) {
        for((key,action) in keys) {
            Row(horizontalArrangement=Arrangement.spacedBy(5.dp),verticalAlignment=Alignment.CenterVertically) {
                val pictures=pictures(key)
                if(pictures!=null) for(picture in pictures) androidx.compose.foundation.Image(picture,key,Modifier.size(26.dp))
                else Strong(key,Modifier.background(Paper,androidx.compose.foundation.shape.RoundedCornerShape(4.dp))
                    .padding(6.dp,2.dp),13,Ink)
                Strong(action,size=13,color=LocalSkin.current.plateText)
            }
        }
    }
}

@Composable internal fun Plate(text:String,modifier:Modifier=Modifier) {
    Box(modifier.background(DarkPlate,Corners).padding(13.dp,7.dp)) {
        Strong(text,size=14,color=LocalSkin.current.plateText)
    }
}

@Composable private fun Home(g:Game)=WithOver(g) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val screen=DpSize(maxWidth,maxHeight)
        val over=g.page!=g.basePage
        val soft=if(g.page==Page.MODES)Modifier.blur(6.dp) else Modifier
        if(g.basePage==Page.PLAY)HomeScenery(g.homeMode,Modifier.matchParentSize().then(soft))
        CompositionLocalProvider(LocalInert provides (over || LocalInert.current)) {
            Box(if(over)Modifier.fillMaxSize().then(soft).clearAndSetSemantics {} else Modifier.fillMaxSize()) {Shell(g,screen)}
        }
        if(g.page in homeOver)HomeOver(g,screen)
        AccountCard(g,footBar(screen))
    }
}
/** Signing in or the profile, over the page it was opened from. */
@Composable private fun AccountCard(g:Game,bars:Boolean=false) {
    val login=g.login
    if(g.page==Page.EDIT && g.signed)AccountOver(g,bars) {EditCard(g)}
    else if(g.page==Page.ACCOUNT && login!=null)AccountOver(g,bars) {DesktopAccount(g,login)}
}
internal fun Game.avatars()=avatarChoices(JSONObject(checkNotNull(Game::class.java.getResourceAsStream("/Art/manifest.json"))
    .bufferedReader().use {it.readText()}).items("avatars"))

@Composable internal fun CenterCard(content:@Composable ColumnScope.()->Unit) {
    Box(Modifier.fillMaxSize(),Alignment.Center) {
        CardBackdrop(LocalGame.current)
        CardBox(Modifier.width(440.dp),content)
    }
}

@Composable fun Confirm(question:String,detail:String,label:String,no:()->Unit,yes:()->Unit) {
    val g=LocalGame.current
    LaunchedEffect(Unit) { g.confirmed=Confirmation(question,detail,label,no,yes) }
}

@Composable internal fun VersionLine(g:Game)=Copy("Throwing Wood $desktopVersion (${g.engine.version})",color=Muted,size=14)
@Composable fun Version(g:Game) {
    val tx=LocalPhrases.current
    Copy(tx("Throwing Wood {0}  ·  Engine ",desktopVersion)+g.engine.version,color=Muted,size=14)
}
/** Only [Page.FEEDBACK] would ask for it, and the desktop has no such page. */
@Composable fun Account(g:Game) {}
@Composable internal fun DeviceRows(g:Game) {
    val tx=LocalPhrases.current
    if(g.friends)SettingRow(tx("Emote sounds"),tx(if(g.sound)"On" else "Off"),"sound") {g.onOff(tx("Emote sounds"),g.sound){g.sound=it;g.persist()}}
    SettingRow(tx("Latency check"),"${(g.correction*1000).roundToInt()} ms","latency-check") {g.calibrate()}
    SettingRow(tx("Fullscreen"),tx(if(g.fullscreen)"On" else "Off"),"fullscreen") {g.onOff(tx("Fullscreen"),g.fullscreen){g.fullscreen=it}}
}
@Composable internal fun MethodsRow(g:Game,methods:String) {
    val tx=LocalPhrases.current
    SettingRow(tx("Sign-in methods"),methods,"sign-in-methods") {g.show(tx("Sign-in methods")) {
        SignInMethods(g) {
            // Steam is linked on the account page, where the sign-ins are
            if(g.steam!=null && "steam" !in g.me.strings("linked"))Act(tx("Link Steam"),"link-steam") {g.push(Page.ACCOUNT)}
        }
    }}
}
@Composable internal fun MoreRows(g:Game) {
    val tx=LocalPhrases.current
    MotionRow(g,g.reduced) {g.reduced=it;g.persist()}
    SettingRow(tx("How to throw"),"","how-to-throw") {g.push(Page.GUIDE)}
    SettingRow(tx(NOTICES),"","licenses") {g.push(Page.NOTICES)}
    SettingRow(tx("About"),"","about") {g.push(Page.ABOUT)}
}
/** The desktop is told of no turn. */
@Composable internal fun TurnNotices(g:Game) {}
@Composable internal fun accountDesk(g:Game):AccountDesk {
    val tx=LocalPhrases.current
    val clipboard=androidx.compose.ui.platform.LocalClipboardManager.current
    fun leave(work:suspend ()->Unit)=g.runTask {work();g.linkCandidate=null;g.setAccount(null);g.home()}
    return AccountDesk({
        clipboard.setText(androidx.compose.ui.text.AnnotatedString(g.tagLink(g.me.str("tag"))));g.toast="Your profile's link is copied."
    },{
        val dialog=java.awt.FileDialog(null as java.awt.Frame?,tx("Download my data"),java.awt.FileDialog.SAVE).apply {file="throwing-wood.json";isVisible=true}
        val to=dialog.files.firstOrNull()
        if(to!=null)g.runTask {
            val content=g.api.send("account/export").toString(2)
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {to.writeText(content)}
            g.toast="Export saved"
        }
    },{all->leave {g.api.send("account/signout","POST",obj("everywhere" to all))}},{leave {g.api.send("account","DELETE")}})
}
@Composable fun GamePages(g:Game) {
    val tx=LocalPhrases.current
    val s=g.session
    if(g.page==Page.GUIDE) {
        if(s.variant.has("id"))ModeGuide(s.gameMode) else {
            Heading(tx("Knock down the king last"),23)
            Copy(tx("Clear the field kubbs first, then the other team’s base kubbs. Hit the king too soon and you lose."))
        }
        Title(tx("Make a throw"))
        Copy(tx("Press THROW, set POWER at the white stripes and RELEASE at the gold mark. Use the same button for all three."))
        val keys=g.controls.playing
        Copy(if(keys==null) tx("Click the pitch, press Space or press Enter to throw. Use arrows to aim, WASD to stand, R/F for arc, Q/E for tilt or spin and V for view. Space skips playback.")
            else if(keys.trigger.isBlank()) tx("Throw with {0}. Aim with the left stick, step targets with {1} and stand with the right stick. D-pad up and down pick a row, left and right change it. {2} switches view.",keys.south,keys.shoulders,keys.north)
            else tx("Throw with {0} or {1}. Aim with the left stick, step targets with {2} and stand with the right stick. D-pad up and down pick a row, left and right change it. {3} switches view.",keys.south,keys.trigger,keys.shoulders,keys.north))
        if(!s.baseball && !s.gameMode.race) {
            Title(tx("Throw for first"))
            Copy(tx("Land closest to the king without knocking it down. The winner starts with two batons, then four for the other team, then six each."))
            Title(tx("Field kubbs"))
            Copy(tx("Throw any kubbs you lost into the far half. Your opponent stands them up. Miss twice and your opponent places the kubb."))
        }
    } else {
        Heading(tx("Menu"))
        if(s.power && s.ready && s.stroke.phase==TimedThrow.Phase.THROW)Act(tx("Power moves")) {g.back();g.push(Page.MOVES)}
        Act(tx("Back to the pitch"),color=Gold){g.back()}
        if(g.showEmotes)MenuRow(tx("Emotes")){g.back();g.push(Page.PICK)}
        MenuRow(tx("Settings")){g.push(Page.SETTINGS)}
        if(s.mode==Session.Mode.BACKYARD || s.mode==Session.Mode.WATCH)MenuRow(tx("Score sheet")){g.push(Page.SHEET)}
        MenuRow(tx("How to throw")){g.push(Page.GUIDE)}
        if(s.mode==Session.Mode.PRACTICE && !s.lesson) {
            if(s.ready)ThrowRow(s.stroke.level) {
                s.aim("setLevel",obj("level" to it))
                s.stroke.level=it
            }
            ScenePlate(g,s.scene){g.chooseScene {g.practice(it)}}
            Act(if(s.need.optBoolean("drill"))tx("Throw batons") else tx("Throw kubbs")) {
                s.aim("setDrill",obj("on" to !s.need.optBoolean("drill")));g.back()
            }
        }
    }
}
@Composable fun MenuFoot(g:Game) {
    val tx=LocalPhrases.current
    val s=g.session
    Line {
        if(s.mode==Session.Mode.PRACTICE && !s.lesson) Quiet(tx("Reset")){g.practice(s.scene)}
        else if((g.pitch==null || g.pitch?.canWrite==true && g.pitch?.playingSide!=null) && !s.lesson && s.mode!=Session.Mode.REPLAY && s.mode!=Session.Mode.WATCH && s.kind!="over") Quiet(tx("Resign"),enabled=!s.busy) {
            g.confirmed=Confirmation(tx("Resign this game?"),tx("This cannot be undone."),tx("Resign"),{}) {
                g.back()
                g.resign()
            }
        }
        Spacer(Modifier.weight(1f))
        Quiet(tx("Home")){g.home()}
    }
}

@Composable fun ScoreSheet(g:Game) {
    val tx=LocalPhrases.current
    val text=remember { g.session.engine.call("sheet").str("text") }
    Heading(tx("Score sheet"))
    Text(text,fontFamily=androidx.compose.ui.text.font.FontFamily.Monospace,fontSize=14.sp)
}
@Composable fun SheetActions(g:Game) {
    val tx=LocalPhrases.current
 Act(tx("Back"),color=Gold){g.back()} }

@Composable private fun End(g:Game) {
    if(g.session.mode==Session.Mode.WATCH)return BotsEnd(g,Modifier)
    g.revision
    val tx=LocalPhrases.current
    val n=g.session.need
    val winner=g.session.winner
    val won=winner==(if(g.pitch==null)"A" else g.pitch?.playingSide)
    val pitch=g.pitch
    CenterCard {
        // a first game can earn many badges: they scroll, and the way on stays on the card
        Column(Modifier.weight(1f,false).verticalScroll(rememberScrollState()),gap) {
            Heading(when {
                won -> tx("You won!")
                g.session.gameMode.race && winner.isNotEmpty() -> tx("{0} wins",g.racerName(winner,tx))
                (g.session.baseball || g.session.power) && winner.isNotEmpty() -> tx("{0} wins",g.baseballName(winner,tx))
                else -> tx("Game over")
            })
            if(g.session.variant.has("id") && !g.session.baseball)Copy(g.title(g.session.gameMode))
            if(g.session.gameMode.race)RaceFinal(g) else if(g.session.baseball)BaseballFinal(g) else Copy(endSentence(n,tx,me=if(pitch==null)"A" else null) { side ->
                if(pitch!=null) shownSide(n.child("teams").str(side,tx("Team {0}",side)),pitch.computerLevel,tx)
                else if(side=="A") tx("You") else tx.bot(g.backyard.b.first())
            })
            if(g.session.variant.has("id"))ModePayment(g)
            else if(g.prize.optInt("amount")>0 &&
                com.throwingwood.pitch.MatchEnd.showPrize(g.enabled("chips"),g.prize.optBoolean("preview",g.chips.optBoolean("preview"))))Title(tx.chips(g.prize.optInt("amount")),21)
            if(!g.session.variant.has("id") && g.newBadges.isNotEmpty()) {
                Copy(tx("New badge levels · {0}",g.newBadges.size))
                Row(Modifier.horizontalScroll(rememberScrollState()),Arrangement.spacedBy(10.dp)) {
                    for(badge in g.newBadges)Column(Modifier.width(84.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                        BadgeImage(g,badge.id,badge.level,Modifier.size(46.dp))
                        Text(tx(badge.name),fontFamily=Body,fontSize=14.sp,textAlign=androidx.compose.ui.text.style.TextAlign.Center)
                        Copy(tx.level(badge.level),size=13)
                    }
                }
            }
            GuestStrip(g)
        }
        if(pitch==null) Act(tx("Play again"),color=Gold){g.again()}
        else if(pitch.modePitch)BaseballRematch(g)
        else KubbRematch(g,pitch)
        if(g.signed && g.enabled("emotes"))Act(tx("Emotes")){g.push(Page.PICK)}
        if(pitch==null)Act(tx("Replay")){g.runTask {g.replayLocal(g.session.track)}}
        OtherGames(g)
        Act(tx("Score sheet")){g.push(Page.SHEET)}
        Act(tx("Home")){g.home()}
    }
}

data class BotOptions(val remove:Boolean,val choose:(String?)->Unit)
@Composable internal fun BotMenu(open:Boolean,dismiss:()->Unit,remove:Boolean,choose:(String?)->Unit) {
    val g=LocalGame.current
    if(open) LaunchedEffect(Unit) {
        dismiss()
        g.botMenu=BotOptions(remove,choose)
    }
}

/** The score sheet of the match on the board: the page asks the engine itself. */
internal fun Game.openSheet()=push(Page.SHEET)
