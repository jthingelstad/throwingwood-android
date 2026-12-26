package com.throwingwood.app

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.*
import com.throwingwood.engine.*
import com.throwingwood.renderer.*

/** Pages of reading a controller scrolls (controls.scrollPage): nothing on them takes focus. */
internal val scrolledPages=setOf(Page.GUIDE,Page.SHEET,Page.NOTICES)
internal val cardPages=setOf(Page.MENU,Page.RESIGN,Page.RULES,Page.SCENES,Page.SETUP,Page.BASEBALL,Page.GUIDE,Page.SHEET,Page.FEEDBACK,Page.TRANSLATION,Page.NOTICES,Page.ABOUT)

@Composable internal fun Modifier.appear():Modifier {
    if(LocalStill.current)return this
    val amount=remember {Animatable(0f)}
    LaunchedEffect(Unit){amount.animateTo(1f,tween(180,easing=FastOutSlowInEasing))}
    return graphicsLayer {
        alpha=amount.value
        scaleX=.96f+.04f*amount.value
        scaleY=scaleX
        translationY=(1-amount.value)*10.dp.toPx()
    }
}

/** The whole pitch keeps clear of the system's bars, as its controls do. */
@Composable internal fun ClearOfBars(g:Game) {
    val bars=WindowInsets.systemBars.union(WindowInsets.displayCutout).asPaddingValues()
    val view=g.session.view
    view.head=bars.calculateTopPadding().value.toDouble()
    view.foot=bars.calculateBottomPadding().value.toDouble().let {if(it>0)it+10 else it}
}

/** Preview the destination while choosing or joining a game. A result and
 * its menus keep the final camera and pieces without ticking the session. */
@Composable internal fun CardBackdrop(g:Game,picked:String?=null) {
    val s=g.session
    ClearOfBars(g)
    when {
        // the scene picker opened from the lobby stands where the lobby does
        g.onScreen==Page.LOBBY || g.page==Page.SCENES && g.pitch!=null -> {
            // Settings change in place, including after the card first appears.
            g.revision
            return Ground(g,picked ?: g.pitch?.sceneOf(g.lobbyFallback) ?: "day")
        }
        g.page==Page.BASEBALL -> {
            HomeScenery(g.localGames?.selection?.let(HomeMode::of) ?: g.homeMode,Modifier.fillMaxSize())
            return
        }
        g.onScreen==Page.END || g.overBoard -> {
            Canvas(Modifier.fillMaxSize()) {
                drawIntoCanvas { g.drawing.draw(drawingCanvas(it,size),s.picture,s.scene,s.state.str("set"),
                    s.showsAim,density,false,s.cursor,s.sceneryTime,parkAway=s.parkAway,free=s.free,view=s.view,marks=s.marks,fx=s.fx) }
            }
            return
        }
        // the ground the match will be played on, or the one being picked
        else -> Ground(g,picked ?: if(g.page==Page.SETUP)g.backyard.scene else "day")
    }
}
/** A scene's pitch set up and nobody on it, seen from the near line as a match is. */
@Composable internal fun Ground(g:Game,scene:String) {
    val view=g.session.view
    Canvas(Modifier.fillMaxSize()) {
        drawIntoCanvas {g.drawing.opening(drawingCanvas(it,size),size.width,size.height,scene,density,view.on,head=view.head,foot=view.foot)}
    }
}

@Composable fun PaperScreen(g:Game) {
    val tx=LocalPhrases.current
    val s=g.session
    val page=g.page
    val skin=LocalSkin.current
    var replace by remember { mutableStateOf(false) }
    var selection by remember {mutableStateOf(g.initialScene)}
    CardBackdrop(g,picked=selection.takeIf {page==Page.SCENES})
    if(page==Page.RULES) {
        BoxWithConstraints(Modifier.fillMaxSize()) {HowItPlays(g,DpSize(maxWidth,maxHeight),s.variant)}
        return
    }
    // the card before a game stands on the mode's scenery, dimmed as Home's is
    if(page!=Page.BASEBALL)Box(Modifier.fillMaxSize().background(if(skin.dark) Color.Black.copy(.53f) else if(page==Page.SETUP)Color(0x3316130f) else Color(0x8016130f)))
    BoxWithConstraints(Modifier.fillMaxSize()
        // the web's picker closes on a tap beside it, with no change
        .then(if(page==Page.SCENES)Modifier.pointerInput(Unit) {detectTapGestures {g.back()}} else Modifier).safeDrawingPadding().imePadding().padding(horizontal=16.dp)) {
        // (the menu, the scenes and the card before a game stand in the middle, as the web's)
        val portrait=maxHeight>maxWidth && maxHeight>540.dp && page !in setOf(Page.BASEBALL,Page.MENU,Page.RESIGN,Page.SETUP,Page.SCENES)
        val scenePicker=page==Page.SCENES
        val width=when(page){Page.SCENES->640.dp;Page.BASEBALL->if(maxHeight<500.dp && maxWidth>680.dp && g.localGames?.let {HomeMode.of(it.selection).games.size>1}==true)660.dp else 420.dp;Page.SETUP->if(setupIsWide())1040.dp else 420.dp;Page.MENU,Page.RESIGN->420.dp;else->420.dp}
        val compact=maxHeight<565.dp || androidx.compose.ui.platform.LocalDensity.current.fontScale>1.35f
        val top=if(portrait)64.dp else 10.dp
        val scroll=rememberScrollState()
        // The guide and the score sheet can extend beyond their only button.
        if(page in scrolledPages) DisposableEffect(scroll) {
            g.controls.scrollPage={ forward ->
                val step=scroll.viewportSize*.8f
                scroll.dispatchRawDelta(if(forward) step else -step)!=0f
            }
            onDispose { g.controls.scrollPage=null }
        }
        Column(Modifier.align(if(portrait)Alignment.TopCenter else Alignment.Center)
            .padding(top=top,bottom=16.dp).widthIn(max=width).fillMaxWidth()
            .then(if(scenePicker)Modifier.pointerInput(Unit) {detectTapGestures {}} else Modifier)
            .appear().plateShadow(8,5).outline(Paper).padding(20.dp),Arrangement.spacedBy(12.dp)) {
            if(g.busy)LinearProgressIndicator(Modifier.fillMaxWidth())
            Box(Modifier.weight(1f,fill=false)) {
                Column(Modifier.fillMaxWidth().verticalScroll(scroll),
                    Arrangement.spacedBy(if(scenePicker)8.dp else 12.dp)) {
                    when(page) {
                        Page.MENU -> MatchMenu(g)
                        Page.RESIGN -> ResignCard(g)
                        Page.SHEET -> if(g.session.gameMode.race) {RaceSheet(g);Quiet(tx("Back")){g.back()}} else if(g.session.baseball) {Scores(g,g.session.variant);Quiet(tx("Back")){g.back()}} else ScoreSheet(g)
                        Page.SETUP -> Setup(g)
                        Page.BASEBALL -> BeforeGame(g)
                        Page.SCENES -> Scenes(g,selection){selection=it}
                        else -> {
                            Line {
                                Heading(when(page){Page.FEEDBACK->tx("Send feedback");Page.TRANSLATION->tx("Feedback");Page.NOTICES->tx(NOTICES);Page.ABOUT->tx("About");else->tx("How to throw")},30,Modifier.weight(1f))
                                Quiet(tx("Back"),id="back"){g.back()}
                            }
                            when(page) {
                                Page.FEEDBACK -> Feedback(g)
                                Page.TRANSLATION -> TranslationReport(g)
                                Page.NOTICES -> NoticeList(notices())
                                Page.ABOUT -> About(g)
                                else -> GamePages(g)
                            }
                        }
                    }
                }
                if(scroll.canScrollForward) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(30.dp)
                    .background(Brush.verticalGradient(listOf(Paper.copy(alpha=0f),Paper))))
            }
            when(page) {
                Page.SETUP -> Act(tx("Play"),id="play",mod=if(setupIsWide())Modifier.align(Alignment.End).widthIn(min=260.dp) else Modifier.fillMaxWidth(),color=Gold){if(g.localGames?.saved(com.throwingwood.pitch.KubbMode.KUBB) ?: g.saveExists)replace=true else g.play(false)}
                Page.SCENES -> Act(tx("Done"),id="done",color=Gold){g.back();g.sceneSelected(selection)}
                Page.GUIDE -> if(g.localGames!=null && g.pitch==null)
                    Act(messages()("timedHand.guided"),"teach-hand",color=Gold) {
                        g.startLocal(LocalGames.Target.PRACTICE,scene="day",teach=true)
                    }
                Page.SHEET -> if(!g.session.baseball && !g.session.gameMode.race) SheetActions(g)
                else->Unit
            }
        }
    }
    if(replace) Confirm(tx("Start a new game?"),tx("This replaces your saved Backyard game."),tx("Start"),{replace=false}){g.play(false)}
}

private val descriptions=mapOf(
    "day" to ("forgiving" to "Forgiving and relaxed: a weekend pitch in the corner of the park."),
    "beach" to ("casual" to "Casual. Kubbs are easy to place, and a kubb that has settled into the sand is hard to topple."),
    "night" to ("magical" to "Magical, and the trickiest of the everyday three."),
    "tournament" to ("fair" to "Fair. The pitch gives the least help and the least trouble."),
    "court" to ("hard but readable" to "The hardest real ground in the game, and the easiest to read."),
    "snow" to ("changes as you play" to "A pitch that is different at the end of the match from the start."),
    "bw" to ("the gentlest" to "Simple, even, friendly. The gentlest scene."),
    "neon" to ("wild" to "Wild and unfamiliar: nothing learned on grass carries over."),
    "mars" to ("the hardest" to "The strangest place to throw, and the last one to master.")
)
@Composable fun ScenePlate(g:Game,id:String,onChange:()->Unit) {
    val tx=LocalPhrases.current
    val group=g.scenes.firstOrNull{it.str("id")==id}?.str("group")?.title()
    Line {
        SceneArt(id,Modifier.size(94.dp,56.dp))
        Column(Modifier.weight(1f)) {
            Strong(g.sceneName(id),size=18)
            Copy(listOfNotNull(group,descriptions[id]?.first).joinToString(" · "){tx(it)},color=Muted,size=14)
        }
        Quiet(tx("Change"),id="change",action=onChange)
    }
}
internal fun sceneFeel(id:String)=descriptions[id]?.second.orEmpty()
@Composable fun Scenes(g:Game,picked:String,select:(String)->Unit) {
    Heading(LocalPhrases.current("Pick a scene"),34,Modifier.semantics {heading()})
    SceneTiles(g,picked,select)
}

@Composable private fun RowScope.SmallAction(t:String,id:String?=null,action:()->Unit) {
    Box(Modifier.heightIn(min=48.dp).press(id=id,onClick=action),Alignment.Center) {
        Text(t,fontSize=15.sp,lineHeight=17.sp,fontFamily=Body,fontWeight=FontWeight.Bold,color=Ink,textDecoration=TextDecoration.Underline)
    }
}
@Composable internal fun TeamCard(g:Game,ours:Boolean,mod:Modifier,save:(Backyard)->Unit,add:(()->Unit)?) {
    val tx=LocalPhrases.current
    val yard=g.backyard
    val bots=if(ours)yard.a else yard.b
    val skin=LocalSkin.current
    val team=if(ours)tx("Team A") else tx("Team B")
    val seam=Color(0xffecd09a)
    Column(mod.outline(skin.field,6)) {
        Box(Modifier.fillMaxWidth().background(if(ours)Gold else Lilac).padding(10.dp,6.dp)) {
            Heading(team,20,color=if(ours)skin.onGold else Color.White)
        }
        HorizontalDivider(thickness=3.dp,color=Ink)
        Column(Modifier.padding(horizontal=10.dp,vertical=2.dp)) {
            if(ours)Line {
                WhoFace(if(g.signed)Who("Art/avatars/${g.face}-256.png") else Who.GUEST,32.dp)
                Strong(g.name,Modifier.weight(1f))
                Copy(tx("You"),color=Muted,size=14)
                SmallAction(tx(g.yard.level.title()),"throw-level") {g.pickThrow(g.yard.level) {g.gameThrow=it}}
            }
            for((i,rank) in bots.withIndex()) {
                if(ours || i>0)HorizontalDivider(thickness=2.dp,color=seam)
                // a second one of a level has its number
                val nth=bots.take(i+1).count {it==rank}
                val name=tx.bot(rank)+if(nth>1)" $nth" else ""
                Line {
                    Art("Art/bots/bot-$rank-256.png",Modifier.size(32.dp))
                    Strong(name,Modifier.weight(1f))
                    SmallAction(tx("Level"),id="level") {g.pickBot(team,name,rank) {save(g.backyard.withLevel(ours,i,it))}}
                }
            }
            if(add!=null) {
                HorizontalDivider(thickness=2.dp,color=seam)
                val ink=Ink
                Row(Modifier.fillMaxWidth().heightIn(min=48.dp).press(id="add-bot",onClick=add),gap,Alignment.CenterVertically) {
                    Box(Modifier.size(32.dp).drawBehind {
                        val line=2.dp.toPx()
                        drawCircle(ink,(size.minDimension-line)/2,style=androidx.compose.ui.graphics.drawscope.Stroke(line,
                            pathEffect=androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(2.4f*line,1.6f*line))))
                    },Alignment.Center){Strong("+",size=18)}
                    Text(tx("Add a bot"),fontFamily=Body,fontWeight=FontWeight.Bold,textDecoration=TextDecoration.Underline,fontSize=15.sp,color=Ink)
                }
            }
        }
    }
}
