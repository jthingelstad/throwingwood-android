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

class MainActivity:ComponentActivity() {
    private val game by viewModels<Game>()
    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(colorScheme=lightColorScheme(primary=Ink,onPrimary=Paper,surface=Paper,onSurface=Ink)) {
                if(game.loaded) Wood(game) else Box(Modifier.fillMaxSize().background(Sky))
            }
        }
        if(savedInstanceState==null) game.link(intent.data)
    }
    override fun onStop(){game.counts.flush();super.onStop()}
    override fun onNewIntent(intent:Intent) {
        super.onNewIntent(intent)
        game.link(intent.data)
    }
}
val Sky=Color(0xff9ecdec)
val Mint=Color(0xffa9d587)
val Red=Color(0xffa63126)
val Head=FontFamily(Font(R.font.londrina))
val Body=FontFamily(Font(R.font.inter))
val Corners=RoundedCornerShape(10.dp)
val gap=Arrangement.spacedBy(10.dp)
@Composable fun Modifier.boxed(color:Color)=outline(color)

@Composable fun Art(path:String,mod:Modifier=Modifier.size(62.dp),desc:String?=null,scale:ContentScale=ContentScale.Fit) {
    val ctx=LocalContext.current
    val bmp=remember(path){ runCatching { ctx.assets.open(path).use { BitmapFactory.decodeStream(it).asImageBitmap() } }.getOrNull() }
    if(bmp!=null) Image(bmp,desc,mod,contentScale=scale)
    else Image(painterResource(R.drawable.king),desc,mod)
}
@Composable fun Title(t:String,size:Int=26,color:Color=Ink,mod:Modifier=Modifier) {
    Text(t.uppercase(),mod,fontFamily=Head,fontSize=size.sp,lineHeight=(size+1).sp,color=color)
}
@Composable fun Copy(t:String,mod:Modifier=Modifier,color:Color=Ink,size:Int=15) {
    Text(t,mod,fontFamily=Body,fontSize=size.sp,lineHeight=(size+5).sp,color=color)
}
@Composable fun Act(t:String,id:String?=null,mod:Modifier=Modifier.fillMaxWidth(),color:Color=Paper,enabled:Boolean=true,onTap:()->Unit) {
    Box(mod.heightIn(min=48.dp).press(enabled,id,onTap).plateShadow(6,3)
        .outline(if(enabled)color else LocalSkin.current.header,6).padding(11.dp,8.dp),Alignment.Center) {
        Text(t.uppercase(),fontFamily=Head,fontSize=21.sp,lineHeight=22.sp,textAlign=TextAlign.Center,
            color=if(!enabled) Ink.copy(alpha=.55f) else if(color==Gold) LocalSkin.current.onGold else if(color==Ink || color==Red) Paper else Ink)
    }
}
@Composable fun CardBox(mod:Modifier=Modifier.fillMaxWidth(),content:@Composable ColumnScope.()->Unit) {
    Column(mod.plateShadow(8,5).boxed(Paper).padding(16.dp),gap,content=content)
}
@Composable fun Line(content:@Composable RowScope.()->Unit) {
    Row(Modifier.fillMaxWidth(),gap,Alignment.CenterVertically,content)
}
@Composable fun Field(label:String,value:String,lines:Int=1,onChange:(String)->Unit) {
    OutlinedTextField(value,onChange,Modifier.fillMaxWidth(),label={Text(label)},singleLine=lines==1,minLines=lines,shape=Corners)
}
@Composable fun Choice(name:String,active:String,values:List<String>,change:(String)->Unit) {
    if(name.isNotEmpty()) Title(name,20)
    FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
        values.forEach { v-> Act(v,mod=Modifier,color=if(active==v) Gold else Paper){change(v)} }
    }
}
@Composable fun Toggle(t:String,value:Boolean,onTap:(Boolean)->Unit) {
    Line { Copy(t,Modifier.weight(1f)); Switch(value,onTap) }
}
@Composable fun Confirm(question:String,detail:String,label:String,no:()->Unit,yes:()->Unit) {
    AlertDialog(no,title={Title(question)},text={Copy(detail)},confirmButton={Act(label,"confirm",Modifier,Gold){no();yes()}},
        dismissButton={Act("Cancel",id="cancel",Modifier,onTap=no)})
}
fun android.content.Context.share(t:String) {
    startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {type="text/plain";putExtra(Intent.EXTRA_TEXT,t)}, "Share"))
}
@Composable fun Wood(g:Game) {
    val scene=if(g.page==Page.BOARD || g.page==Page.END || g.overBoard) g.session.scene else "day"
    val skin=Skin.of(scene)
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
            .isAppearanceLightStatusBars=!skin.dark
    }
    CompositionLocalProvider(LocalSkin provides skin,LocalGame provides g,LocalStill provides still,
        LocalContentColor provides skin.ink) {
        if(opening) Opening {opening=false} else Screens(g)
    }
}
@Composable private fun Screens(g:Game) {
    LaunchedEffect(g.page){
        when(g.page){
            Page.PLAY->Event.HOME
            Page.SETTINGS->Event.SETTINGS
            Page.LOBBY->Event.LOBBY
            Page.BOARD->when(g.session.mode){
                Session.Mode.BACKYARD->Event.SOLO
                Session.Mode.ONLINE->Event.ONLINE
                Session.Mode.PRACTICE->Event.PRACTICE
                Session.Mode.REPLAY->Event.REPLAY
            }
            else->null
        }?.let(g.counts::add)
    }
    val tabs=buildList {
        if(g.enabled("pitches"))add(Page.PITCHES)
        if(g.signed && g.enabled("badges") && (g.enabled("chips") || g.chips.optBoolean("preview")))add(Page.LOCKER)
        add(Page.PLAY)
        if(g.signed && g.enabled("badges"))add(Page.BADGES)
        if(g.signed)add(Page.YOU)
    }
    val root=g.page in tabs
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
    BackHandler(g.page!=Page.PLAY) {if(root) g.tab(Page.PLAY) else g.back()}
    Box(Modifier.fillMaxSize().background(Sky)) {
        if(g.page==Page.PLAY) {
            Box(Modifier.fillMaxSize().background(Color(0xff5fa43c))) {
                Park(Modifier.fillMaxSize().offset { IntOffset(0,if(landscape)0 else -(size.height*.36f).toInt()) })
            }
        }
        if(g.page==Page.LOBBY) {
            val scene=g.pitch?.doc?.child("settings")?.str("scene",g.detail.str("scene","day"))?:"day"
            Canvas(Modifier.fillMaxSize()) {
                g.drawing.preview(drawContext.canvas.nativeCanvas,this.size.width,this.size.height,scene)
            }
        }
        if(g.page==Page.BOARD || g.page==Page.END) {
            Board(g)
            if(g.page==Page.END) EndCard(g)
        } else if(g.page in cardPages) {
            key(g.page){PaperScreen(g)}
        } else Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding(),horizontalAlignment=Alignment.CenterHorizontally) {
            Row(Modifier.widthIn(max=740.dp).fillMaxWidth().padding(14.dp,10.dp),Arrangement.spacedBy(10.dp),Alignment.CenterVertically) {
                if(!root) {
                    Quiet("‹ Back",id="back",Modifier){g.back()}
                    if(g.page!=Page.LOBBY)Heading(when(g.page){Page.EDIT->"Player card";Page.MAKE->"New pitch";Page.ACCOUNT->"Sign in";else->g.page.name.lowercase().title()},27,Modifier.weight(1f))
                } else {
                    Art("Opening.png",Modifier.size(if(compactBar)80.dp else 104.dp,48.dp),"Throwing Wood")
                    if(compactBar) {
                        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()),gap) {
                            for(p in tabs)Act(p.name,"tab-"+p.name.lowercase(),Modifier,if(g.page==p)Gold else Paper){g.tab(p)}
                        }
                    }
                    if(!compactBar)Spacer(Modifier.weight(1f))
                    if(!g.signed || Page.LOCKER !in tabs) {if(!g.signed && g.enabled("accounts"))Act("Sign in",id="sign-in",Modifier){g.push(Page.ACCOUNT)}}
                    else Row(Modifier.outline(Paper,24).clickable{g.tab(Page.LOCKER)}.padding(9.dp,5.dp),gap,Alignment.CenterVertically){
                        Art("chip.png",Modifier.size(32.dp));Title(g.chips.optInt("balance").toString(),19)
                    }
                    Box(Modifier.size(48.dp).plateShadow(24).outline(Paper,24).clickable {g.push(Page.SETTINGS)}.semantics{contentDescription="Settings"},Alignment.Center){Title("⚙",25)}
                }
            }
            if(root && g.page in listOf(Page.LOCKER,Page.BADGES,Page.YOU))PopTitle(g.page.name.lowercase().title(),42,Modifier.widthIn(max=740.dp).padding(horizontal=16.dp))
            if(g.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            key(g.page) {
                Column(Modifier.widthIn(max=if(g.page==Page.PLAY)960.dp else 740.dp).weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(14.dp,8.dp),gap) {
                    when(g.page) {
                        Page.PLAY -> Play(g)
                        Page.PITCHES,Page.PITCH,Page.MAKE,Page.LOBBY,Page.LOOKUP,Page.GAMES,Page.DISPLAY -> Online(g)
                        Page.LOCKER,Page.BADGES,Page.SHOP,Page.EMOTE,Page.PICK -> Collection(g)
                        else -> Account(g)
                    }
                    Spacer(Modifier.height(12.dp))
                }
            }
            if(root && !compactBar) HomeBar(g,tabs)
        }
        // the gift card: over the home only, never a match, once nothing else is over it
        if(g.page==Page.PLAY && g.error.isBlank() && g.pendingPitch.isEmpty() && g.signed)
            g.giftView()?.let { GiftCard(g,it) }
        if(g.error.isNotBlank()) AlertDialog({g.error=""},text={Copy(g.error)},confirmButton={Act("OK",id="ok",Modifier,Gold){g.error=""}})
        if(g.pendingPitch.isNotEmpty()) {
            val pending=g.pendingPitch
            Confirm("Open link?","Leave the current pitch and open this Throwing Wood link?","Leave",{g.pendingPitch=""}) {
                g.home();g.link(Uri.parse(pending))
            }
        }
        if(g.toast.isNotBlank()) {
            LaunchedEffect(g.toast) { delay(2600);g.toast="" }
            Box(Modifier.align(Alignment.BottomCenter).safeDrawingPadding().padding(bottom=82.dp).boxed(Ink).padding(14.dp)) {Copy(g.toast,color=Paper)}
        }
    }
}

@Composable private fun HomeBar(g:Game,tabs:List<Page>) {
    val Ink=Ink;val Paper=Paper;val Gold=Gold
    Row(Modifier.widthIn(max=960.dp).fillMaxWidth().background(Ink,RoundedCornerShape(topStart=19.dp,topEnd=19.dp))
                .padding(vertical=6.dp),Arrangement.SpaceAround,Alignment.CenterVertically) {
                tabs.forEach { p->
                    val selected=g.page==p
                    Column(Modifier.widthIn(min=62.dp).heightIn(min=67.dp).background(if(selected && p!=Page.PLAY)Color(0xffecd09d) else Ink,Corners)
                        .clickable {g.tab(p)}.padding(5.dp),Arrangement.Center,Alignment.CenterHorizontally) {
                        val dim=if(p==Page.PLAY)70.dp else 35.dp
                        val path=when(p){
                            Page.PLAY->"Art/avatars/day-king-256.png"
                            Page.LOCKER->"chip.png"
                            Page.BADGES->"Art/badges/winner-club-256.png"
                            else->"Art/avatars/${g.face}-256.png"
                        }
                        if(p==Page.PITCHES) Canvas(Modifier.size(24.dp,35.dp).outline(Mint,3)){
                            drawLine(Paper,androidx.compose.ui.geometry.Offset(0f,size.height/2),androidx.compose.ui.geometry.Offset(size.width,size.height/2),2.dp.toPx())
                            for(i in 1..5) for(y in listOf(.16f,.84f)) drawCircle(Ink,1.5.dp.toPx(),androidx.compose.ui.geometry.Offset(i*size.width/6,size.height*y))
                            drawCircle(Gold,2.dp.toPx(),center)
                        } else Art(path,Modifier.size(dim),p.name)
                        if(p!=Page.PLAY) Text(p.name.lowercase().title(),fontFamily=Head,fontSize=15.sp,color=if(selected)Ink else Paper)
                    }
                }
            }
}
/** Words in a fixed-size board control: the system's font scale up to [max], so a large
 *  font never pushes a value out of its tile (the iPhone caps its step chips the same way). */
@Composable fun FixedType(max:Float=1f,content:@Composable ()->Unit) {
    val d=androidx.compose.ui.platform.LocalDensity.current
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides
        androidx.compose.ui.unit.Density(d.density,minOf(d.fontScale,max)),content=content)
}
