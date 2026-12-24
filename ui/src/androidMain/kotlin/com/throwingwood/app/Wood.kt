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
    AlertDialog(no,title={Title(question)},text={Copy(detail)},confirmButton={Act(label,"confirm",Modifier,Gold){no();yes()}},
        dismissButton={Act(tx("Cancel"),id="cancel",Modifier,onTap=no)})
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
    val tabs=buildList {
        // in a mode its Games stand where Pitches do
        if(g.modeWithGames!=null)add(Page.MODE_GAMES) else if(g.enabled("pitches"))add(Page.PITCHES)
        if(g.signed && g.enabled("badges") && (g.enabled("chips") || g.chips.optBoolean("preview")))add(Page.LOCKER)
        add(Page.PLAY)
        if(g.signed && g.enabled("badges"))add(Page.BADGES)
        if(g.signed)add(Page.YOU)
    }
    val focus=LocalFocusManager.current
    val inputMode=LocalInputModeManager.current
    val c=g.controls
    if(c.source.glyphs!=null) {
        g.revision
        val menu=c.context(g)==InputContext.MENU
        LaunchedEffect(g.page,menu) {
            if(menu) {
                inputMode.requestInputMode(InputMode.Keyboard)
                withFrameNanos { }
                if(c.select==null)focus.moveFocus(FocusDirection.Next)
            } else focus.clearFocus(true)
        }
    }
    // a page over Home has Home behind it
    val page=if(g.page in homeOver)Page.PLAY else g.page
    val root=page in tabs
    SideEffect {
        g.controls.changePage={ forward ->
            val turn=g.pickTurn
            if(g.page==Page.PICK && turn!=null) turn(forward)
            else if(root && tabs.size>1) {
                val index=(tabs.indexOf(g.page)+(if(forward)1 else -1)+tabs.size)%tabs.size
                g.tab(tabs[index])
                true
            } else false
        }
    }
    val size=androidx.compose.ui.platform.LocalWindowInfo.current.containerSize
    val landscape=size.width>size.height
    val compactBar=landscape && with(androidx.compose.ui.platform.LocalDensity.current){size.height.toDp()<520.dp}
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
    BackHandler(g.page!=Page.PLAY) {if(root && page==g.page) g.tab(Page.PLAY) else g.back()}
    Box(Modifier.fillMaxSize().background(Sky)) {
        val screen=with(androidx.compose.ui.platform.LocalDensity.current) {DpSize(size.width.toDp(),size.height.toDp())}
        // (Android 12 and later blur; before that the veil alone)
        val soft=if(g.page==Page.MODES)Modifier.blur(6.dp) else Modifier
        if(page==Page.PLAY)HomeScenery(g.homeMode,Modifier.fillMaxSize().then(soft))
        if(g.page==Page.LOBBY) CardBackdrop(g,g.lobbyFallback)
        if(g.onScreen==Page.BOARD || g.onScreen==Page.END) {
            Behind(g.page==Page.PICK,Modifier) {
                Box(Modifier.fillMaxSize()) {
                    Board(g)
                    if(g.onScreen==Page.END) EndCard(g)
                }
            }
            if(g.page==Page.PICK)EmoteTray(g,Modifier.safeDrawingPadding())
        } else if(g.page in cardPages) {
            key(g.page){PaperScreen(g)}
        } else Behind(page!=g.page,soft) { Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding(),horizontalAlignment=Alignment.CenterHorizontally) {
            Row(Modifier.widthIn(max=if(page==Page.PLAY)screen.width else 740.dp).fillMaxWidth().padding(14.dp,10.dp),Arrangement.spacedBy(10.dp),Alignment.CenterVertically) {
                if(!root) {
                    val back=if(g.page==Page.LOBBY)Modifier.outline(Paper,12,2).widthIn(min=76.dp) else Modifier
                    Quiet(tx("‹ Back"),id="back",back){g.back()}
                    if(g.page!=Page.LOBBY)Heading(when(g.page){Page.EDIT->tx("Player card");Page.MAKE->tx("New pitch");Page.ACCOUNT->tx("Sign in");else->tx(g.page.name.lowercase().title())},27,Modifier.weight(1f))
                } else {
                    Art("Opening.png",Modifier.size(if(compactBar)80.dp else 104.dp,48.dp),"Throwing Wood")
                    if(compactBar) {
                        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()),gap) {
                            for(p in tabs)Act(tx(p.word),"tab-"+p.name.lowercase(),Modifier,if(page==p)Gold else Paper){g.tab(p)}
                        }
                    }
                    if(!compactBar)Spacer(Modifier.weight(1f))
                    if(!g.signed || Page.LOCKER !in tabs) {if(!g.signed && g.enabled("accounts"))Act(tx("Sign in"),id="sign-in",Modifier){g.push(Page.ACCOUNT)}}
                    else Row(Modifier.outline(Paper,24).woodClick{g.tab(Page.LOCKER)}.padding(9.dp,5.dp),gap,Alignment.CenterVertically){
                        Chip(32.dp);if(chipsKnown(g.chips))Title(tx.count(g.chips.optInt("balance")),19)
                    }
                    Box(Modifier.size(48.dp).plateShadow(24).outline(Paper,24).woodClick {g.push(Page.SETTINGS)}.semantics{contentDescription=tx("Settings")},Alignment.Center){Gear()}
                }
            }
            if(root && g.page in listOf(Page.LOCKER,Page.BADGES,Page.YOU,Page.MODE_GAMES))PopTitle(tx(if(g.page==Page.MODE_GAMES)"Games" else g.page.name.lowercase().title()),42,Modifier.widthIn(max=740.dp).padding(horizontal=16.dp))
            if(g.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if(page==Page.PLAY)HomePage(g,screen,Modifier.weight(1f).fillMaxWidth()) else key(g.page) {
                Column(Modifier.widthIn(max=740.dp).weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(14.dp,8.dp),gap) {
                    when(g.page) {
                        Page.MODE_GAMES -> ModeGames(g)
                        Page.PITCHES,Page.PITCH,Page.MAKE,Page.LOBBY,Page.LOOKUP,Page.GAMES,Page.DISPLAY -> Online(g)
                        Page.LOCKER,Page.BADGES,Page.SHOP,Page.EMOTE -> Collection(g)
                        else -> Account(g)
                    }
                    Spacer(Modifier.height(12.dp))
                }
            }
            if(root && !compactBar) HomeBar(g,tabs)
        } }
        if(g.page in homeOver)HomeOver(g,screen)
        g.controls.source.glyphs?.let { keys ->
            val pitch=g.page==Page.BOARD && g.session.ready
            val plan=if(g.controls.row==0)tx("ARC") else if(g.session.need.optBoolean("drill"))tx("SPIN") else tx("TILT")
            val hint=when {
                pitch -> tx("{0} / {1}  {2}   ·   {3}  View   ·   ↔  {4}",keys.south,keys.trigger,g.session.stepLabel(),keys.north,plan)
                g.page==Page.BOARD && g.session.busy -> tx("{0}  Skip",keys.south)
                else -> tx("{0}  Select    {1}  Back",keys.south,keys.east)
            }
            Box(Modifier.align(Alignment.TopCenter).safeDrawingPadding().padding(top=3.dp)
                .background(Ink, Corners).padding(8.dp,2.dp)) { Copy(hint,color=Paper,size=12) }
        }
        // the gift card: over the home only, never a match, once nothing else is over it
        if(g.page==Page.PLAY && g.error.isBlank() && g.pendingPitch.isEmpty() && g.signed)
            g.giftView()?.let { GiftCard(g,it) }
        if(g.error.isNotBlank()) AlertDialog({g.error=""},text={Copy(tx(g.error))},confirmButton={Act(tx("OK"),id="ok",Modifier,Gold){g.error=""}})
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

private val Page.word get()=if(this==Page.MODE_GAMES)"Games" else name
/** [content] behind a page over Home: seen, never pressed, focused or read out. */
@Composable private fun Behind(over:Boolean,look:Modifier,content:@Composable ()->Unit)=
    Box(if(over)look.clearAndSetSemantics {} else Modifier) {
        CompositionLocalProvider(LocalInert provides over,content=content)
    }

@Composable private fun HomeBar(g:Game,tabs:List<Page>) {
    val tx=LocalPhrases.current
    val Ink=Ink;val Paper=Paper;val Gold=Gold
    Row(Modifier.widthIn(max=960.dp).fillMaxWidth().background(Ink,RoundedCornerShape(topStart=19.dp,topEnd=19.dp))
                .padding(vertical=6.dp),Arrangement.SpaceAround,Alignment.CenterVertically) {
                tabs.forEach { p->
                    val selected=g.page==p || p==Page.PLAY && g.page in homeOver
                    Column(Modifier.widthIn(min=62.dp).heightIn(min=67.dp).background(if(selected && p!=Page.PLAY)Color(0xffecd09d) else Ink,Corners)
                        .woodClick {g.tab(p)}.padding(5.dp),Arrangement.Center,Alignment.CenterHorizontally) {
                        val dim=if(p==Page.PLAY)70.dp else 35.dp
                        val path=when(p){
                            Page.PLAY->"Art/avatars/day-king-256.png"
                            else->"Art/avatars/${g.face}-256.png"
                        }
                        if(p==Page.MODE_GAMES) Canvas(Modifier.size(35.dp).semantics {contentDescription=tx("Games")}) {
                            // nine places, one of them this one's: the web's Games
                            val u=this.size.width/12
                            for(row in 0..2)for(col in 0..2) {
                                val at=androidx.compose.ui.geometry.Offset((1+col*3.4f)*u,(1+row*3.4f)*u)
                                val cell=androidx.compose.ui.geometry.Size(3.4f*u,3.4f*u)
                                if(row==1 && col==2)drawRect(Gold,at,cell)
                                drawRect(Paper,at,cell,style=androidx.compose.ui.graphics.drawscope.Stroke(1.8.dp.toPx()))
                            }
                        } else if(p==Page.PITCHES) Canvas(Modifier.size(24.dp,35.dp).outline(Mint,3)){
                            drawLine(Paper,androidx.compose.ui.geometry.Offset(0f,size.height/2),androidx.compose.ui.geometry.Offset(size.width,size.height/2),2.dp.toPx())
                            for(i in 1..5) for(y in listOf(.16f,.84f)) drawCircle(Ink,1.5.dp.toPx(),androidx.compose.ui.geometry.Offset(i*size.width/6,size.height*y))
                            drawCircle(Gold,2.dp.toPx(),center)
                        } else if(p==Page.BADGES) BadgeImage(g,"winner","club",Modifier.size(dim),tx(p.name))
                        else if(p==Page.LOCKER) Chip(dim,tx(p.name))
                        else Art(path,Modifier.size(dim),tx(p.name))
                        if(p!=Page.PLAY) Text(tx(p.word.lowercase().title()),fontFamily=Head,fontSize=15.sp,color=if(selected)Ink else Paper)
                    }
                }
            }
}

internal fun drawingCanvas(canvas:androidx.compose.ui.graphics.Canvas,size:androidx.compose.ui.geometry.Size) = canvas.nativeCanvas
