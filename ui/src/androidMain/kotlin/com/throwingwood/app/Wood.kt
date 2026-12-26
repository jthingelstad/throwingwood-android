package com.throwingwood.app

import com.throwingwood.pitch.Counts.Event
import com.throwingwood.input.glyphs
import com.throwingwood.input.Context as InputContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.focus.FocusDirection

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*
import com.throwingwood.engine.*
import com.throwingwood.renderer.*
import org.json.JSONArray
import org.json.JSONObject

import android.graphics.BitmapFactory
import androidx.compose.ui.semantics.*
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.TextAlign
import kotlinx.coroutines.delay

import com.throwingwood.ui.R

val Head=FontFamily(Font(R.font.londrina))
@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
val Body=FontFamily(Font(R.font.inter),Font(R.font.inter,androidx.compose.ui.text.font.FontWeight.Bold,
    variationSettings=androidx.compose.ui.text.font.FontVariation.Settings(androidx.compose.ui.text.font.FontVariation.weight(700))))
@Composable fun Art(path:String,mod:Modifier=Modifier.size(62.dp),desc:String?=null,scale:ContentScale=ContentScale.Fit) {
    val ctx=LocalContext.current
    val bmp=remember(path){ runCatching { ctx.assets.open(path).use { BitmapFactory.decodeStream(it).asImageBitmap() } }.getOrNull() }
    if(bmp!=null) Image(bmp,desc,mod,contentScale=scale)
    else Image(painterResource(R.drawable.king),desc,mod)
}
@Composable fun Confirm(question:String,detail:String,label:String,no:()->Unit,yes:()->Unit) {
    val tx=LocalPhrases.current
    AskCard(no) {
        CardTitle(question)
        Copy(detail,Modifier.padding(top=6.dp),size=16)
        CardFoot(tx("Cancel"),"cancel",no) {FootButton(label,"confirm") {no();yes()}}
    }
}
/** The game's own card in a window of its own, over whatever is there: a question, or what went wrong. */
@Composable private fun AskCard(leave:()->Unit,content:@Composable ColumnScope.()->Unit)=
    androidx.compose.ui.window.Dialog(leave,androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth=false)) {
        Column(Modifier.padding(start=16.dp,end=22.dp).widthIn(max=420.dp).fillMaxWidth().appear().plateShadow(12,5).outline(Paper,12)
            .verticalScroll(rememberScrollState()).padding(18.dp),content=content)
    }
fun android.content.Context.share(t:String) {
    startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {type="text/plain";putExtra(Intent.EXTRA_TEXT,t)}, null))
}
@Composable fun Wood(g:Game) {
    val languages=androidx.compose.ui.platform.LocalConfiguration.current.locales.toLanguageTags()
    LaunchedEffect(g,languages) { g.language.deviceChanged(languages.split(',')) }
    val scene=if(g.page==Page.BOARD || g.page==Page.END || g.overBoard) g.session.scene else "day"
    val skin=Skin.of(scene)
    val darkSky=when(g.page) {
        Page.LOBBY -> {
            g.revision
            val lobby=g.pitch?.sceneOf(g.lobbyFallback) ?: "day"
            lobby=="forge" || Skin.of(lobby).dark
        }
        Page.PLAY -> g.homeMode==HomeMode.POWER // the Forge, behind Home
        in cardPages -> true // PaperScreen shades the entire field, including the status bar.
        else -> scene=="forge" || skin.dark
    }
    val ctx=LocalContext.current
    val activity=androidx.activity.compose.LocalActivity.current
    val reader=ctx.getSystemService(android.view.accessibility.AccessibilityManager::class.java)
    val still=g.reduced || !android.animation.ValueAnimator.areAnimatorsEnabled()
    var opening by remember {mutableStateOf(!g.offeredOpening && g.page==Page.PLAY &&
        !still && !reader.isTouchExplorationEnabled && g.pendingPitch.isEmpty())}
    SideEffect {
        g.offeredOpening=true
        g.session.reduced=still
        if(still || g.page!=Page.PLAY || g.pendingPitch.isNotBlank()) opening=false
        if(activity!=null) androidx.core.view.WindowCompat.getInsetsController(activity.window,activity.window.decorView)
            .isAppearanceLightStatusBars=!darkSky
    }
    CompositionLocalProvider(LocalPhrases provides g.phrases,LocalControls provides g.controls,LocalSkin provides skin,LocalGame provides g,LocalStill provides still,
        LocalContentColor provides skin.ink) { WoodTheme(skin) {
        if(opening) Opening {opening=false} else Screens(g)
    } }
}
@Composable private fun Screens(g:Game) {
    val tx=LocalPhrases.current
    LaunchedEffect(g.page){ g.screen()?.let(g.counts::add) }
    val tabs=g.tabs()
    val focus=LocalFocusManager.current
    val inputMode=LocalInputModeManager.current
    val c=g.controls
    if(c.source.glyphs!=null) {
        g.revision
        val menu=c.context(g)==InputContext.MENU
        LaunchedEffect(g.page,menu,g.overNow) {
            if(menu) {
                inputMode.requestInputMode(InputMode.Keyboard)
                withFrameNanos { }
                if(c.select==null)c.move(com.throwingwood.input.Direction.FORWARD)
            } else focus.clearFocus(true)
        }
    }
    // a page over Home has Home behind it
    val page=g.basePage
    val card=g.page in accountPages
    val root=!card && page in tabs
    SideEffect {
        g.controls.changePage={ forward ->
            val turn=g.pickTurn
            if(g.page==Page.PICK && turn!=null) turn(forward)
            else g.overNow==null && root && g.turnTab(forward)
        }
    }
    val size=androidx.compose.ui.platform.LocalWindowInfo.current.containerSize
    val landscape=size.width>size.height
    val match=g.page==Page.BOARD || g.page==Page.END || g.overBoard
    val activity=androidx.activity.compose.LocalActivity.current
    DisposableEffect(match,landscape,activity) {
        val controller=activity?.let {androidx.core.view.WindowCompat.getInsetsController(it.window,it.window.decorView)}
        val hide=match && landscape
        if(hide)controller?.hide(androidx.core.view.WindowInsetsCompat.Type.statusBars())
        onDispose {if(hide)controller?.show(androidx.core.view.WindowInsetsCompat.Type.statusBars())}
    }
    LaunchedEffect(g.signed) {
        if(!g.signed && g.page in listOf(Page.YOU,Page.LOCKER,Page.BADGES,Page.GAMES,Page.SHOP,Page.ALERTS,Page.EDIT)) g.home()
    }
    BackHandler(g.page!=Page.PLAY || g.overNow!=null) {if(g.overNow==null && root && page==g.page) g.tab(Page.PLAY) else g.back()}
    WithOver(g) { Box(Modifier.fillMaxSize().background(Sky)) {
        val screen=with(androidx.compose.ui.platform.LocalDensity.current) {DpSize(size.width.toDp(),size.height.toDp())}
        // (Android 12 and later blur; before that the veil alone)
        val soft=if(g.page==Page.MODES)Modifier.blur(6.dp) else Modifier
        if(page==Page.PLAY)HomeScenery(g.homeMode,Modifier.fillMaxSize().then(soft))
        if(g.page==Page.LOBBY) CardBackdrop(g)
        if(g.onScreen==Page.BOARD || g.onScreen==Page.END) {
            Behind(g.page==Page.PICK || card,Modifier) {
                Box(Modifier.fillMaxSize()) {
                    Board(g)
                    if(g.onScreen==Page.END) EndCard(g)
                }
            }
            if(g.page==Page.PICK)EmoteTray(g,Modifier.safeDrawingPadding())
        } else if(g.page in cardPages) {
            key(g.page){PaperScreen(g)}
        } else if(page in shellPages) Behind(page!=g.page,soft) {
            Shell(g,screen,Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top+WindowInsetsSides.Horizontal)).imePadding())
        } else if(page==Page.MAKE) Behind(card,Modifier) {MakePitch(g)}
        else if(page==Page.PITCH) Behind(card,Modifier) {PitchPage(g,pitchDesk(g))}
        else if(g.page==Page.LOBBY && g.pitch!=null) Box(Modifier.fillMaxSize()) {Lobby(g)}
        else if(card) CardBackdrop(g)
        else Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding(),horizontalAlignment=Alignment.CenterHorizontally) {
            Row(Modifier.widthIn(max=740.dp).fillMaxWidth().padding(14.dp,10.dp),Arrangement.spacedBy(10.dp),Alignment.CenterVertically) {
                val back=if(g.page==Page.LOBBY)Modifier.outline(Paper,12,2).widthIn(min=76.dp) else Modifier
                Quiet(tx("‹ Back"),id="back",back){g.back()}
                if(g.page!=Page.LOBBY)Heading(tx(g.page.name.lowercase().title()),27,Modifier.weight(1f))
            }
            if(g.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            key(g.page) {
                Column(Modifier.widthIn(max=740.dp).weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(14.dp,8.dp),gap) {
                    when(g.page) {
                        Page.LOBBY,Page.DISPLAY -> Online(g)
                        else -> Alerts(g)
                    }
                    Spacer(Modifier.height(12.dp))
                }
            }
        }
        if(g.page in homeOver)HomeOver(g,screen)
        if(card)key(g.page) {AccountOver(g,page in shellPages && footBar(screen)) {if(g.page==Page.EDIT)EditCard(g) else SignInCard(g)}}
    } }
    Box(Modifier.fillMaxSize()) {
        g.controls.source.glyphs?.let { keys ->
            val pitch=g.page==Page.BOARD && g.session.ready
            val plan=if(g.controls.row==0)tx("ARC") else if(g.session.need.optBoolean("drill"))tx("SPIN") else tx("TILT")
            val meter=g.meter?.takeIf {g.page==Page.BOARD}
            val hint=when {
                meter?.busy==true -> tx("{0}  Select    {1}  Back",keys.south,keys.east)
                pitch -> tx("{0} / {1}  {2}   ·   {3}  View   ·   ↔  {4}",keys.south,keys.trigger,g.session.stepLabel(),keys.north,plan)+
                    if(meter?.canBuy==true && meter.ready)"   ·   ${keys.west}  ${tx("Spend")}" else ""
                g.page==Page.BOARD && g.session.busy -> tx("{0}  Skip",keys.south)
                else -> tx("{0}  Select    {1}  Back",keys.south,keys.east)
            }
            Box(Modifier.align(Alignment.TopCenter).safeDrawingPadding().padding(top=3.dp)
                .background(Ink, Corners).padding(8.dp,2.dp)) { Copy(hint,color=Paper,size=12) }
        }
        // the gift card: over the home only, never a match, once nothing else is over it
        if(g.page==Page.PLAY && g.error.isBlank() && g.pendingPitch.isEmpty() && g.signed)
            g.giftView()?.let { GiftCard(g,it) }
        if(g.error.isNotBlank()) AskCard({g.error=""}) {
            Copy(tx(g.error),size=17)
            Box(Modifier.align(Alignment.End).padding(top=16.dp)) {FootButton(tx("OK"),"ok") {g.error=""}}
        }
        if(g.pendingPitch.isNotEmpty()) {
            val pending=g.pendingPitch
            Confirm(tx("Open link?"),tx("Leave the current pitch and open this Throwing Wood link?"),tx("Leave"),{g.pendingPitch=""}) {
                g.home();g.link(Uri.parse(pending))
            }
        }
        if(g.toast.isNotBlank()) {
            LaunchedEffect(g.toast) { delay(2600);g.toast="" }
            Box(Modifier.align(Alignment.BottomCenter).safeDrawingPadding().padding(bottom=82.dp).boxed(Ink).padding(14.dp)) {Copy(tx(g.toast),color=Paper)}
        }
    }
}

/** [content] behind a page over Home: seen, never pressed, focused or read out. */
@Composable private fun Behind(over:Boolean,look:Modifier,content:@Composable ()->Unit)=
    Box(if(over)look.clearAndSetSemantics {} else Modifier) {
        CompositionLocalProvider(LocalInert provides (over || LocalInert.current),content=content)
    }

internal fun drawingCanvas(canvas:androidx.compose.ui.graphics.Canvas,size:androidx.compose.ui.geometry.Size) = canvas.nativeCanvas

/** Only Steam gives drawings of a controller's buttons. */
@androidx.compose.runtime.Composable internal fun keyPictures(key:String):List<androidx.compose.ui.graphics.ImageBitmap>? = null
