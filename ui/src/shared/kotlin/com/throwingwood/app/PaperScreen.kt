package com.throwingwood.app

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.*
import com.throwingwood.engine.*
import com.throwingwood.renderer.*

/** Pages of reading a controller scrolls (controls.scrollPage): nothing on them takes focus. */
internal val scrolledPages=setOf(Page.GUIDE,Page.SHEET,Page.NOTICES)
internal val cardPages=setOf(Page.MENU,Page.SETTINGS,Page.SCENES,Page.SETUP,Page.MOVES,Page.BASEBALL,Page.BASEBALL_PITCH,Page.GUIDE,Page.SHEET,Page.FEEDBACK,Page.TRANSLATION,Page.NOTICES,Page.ABOUT)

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

/** Preview the destination while choosing or joining a game. A result and
 * its menus keep the final camera and pieces without ticking the session. */
@Composable internal fun CardBackdrop(g:Game,lobbyFallback:String="day") {
    val s=g.session
    val scene=when {
        g.page==Page.LOBBY -> {
            // Settings change in place, including after the card first appears.
            g.revision
            g.pitch?.sceneOf(lobbyFallback)
        }
        g.page==Page.BASEBALL || g.page==Page.BASEBALL_PITCH || g.page==Page.MODE_GAMES -> {
            HomeScenery(g.localGames?.selection?.takeIf {g.page!=Page.MODE_GAMES}?.let(HomeMode::of) ?: g.homeMode,Modifier.fillMaxSize())
            return
        }
        g.page==Page.END || g.overBoard -> {
            Canvas(Modifier.fillMaxSize()) {
                drawIntoCanvas { g.drawing.draw(drawingCanvas(it,size),s.picture,s.scene,s.state.str("set"),
                    s.ready || s.kind=="punish",density,false,s.cursor,s.sceneryTime,parkAway=s.parkAway) }
            }
            return
        }
        else -> null
    }
    PitchPreview(Modifier.fillMaxSize(),scene ?: "day")
}

@Composable fun PaperScreen(g:Game) {
    val tx=LocalPhrases.current
    val s=g.session
    val page=g.page
    val skin=LocalSkin.current
    var replace by remember { mutableStateOf(false) }
    var selection by remember {mutableStateOf(g.initialScene)}
    CardBackdrop(g)
    // the card before a game stands on the mode's scenery, dimmed as Home's is
    if(page!=Page.BASEBALL)Box(Modifier.fillMaxSize().background(if(skin.dark) Color.Black.copy(.53f) else Color(0x8016130f)))
    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(horizontal=16.dp)) {
        // (the card before a game stands in the middle, as the web's)
        val portrait=maxHeight>maxWidth && maxHeight>540.dp && page!=Page.BASEBALL
        val scenePicker=page==Page.SCENES
        val width=when(page){Page.SCENES->640.dp;Page.BASEBALL->420.dp;Page.SETUP,Page.MOVES,Page.BASEBALL_PITCH->460.dp;Page.MENU->400.dp;else->420.dp}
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
            .appear().plateShadow(8,5).outline(Paper).padding(20.dp),Arrangement.spacedBy(12.dp)) {
            if(g.busy)LinearProgressIndicator(Modifier.fillMaxWidth())
            Box(Modifier.weight(1f,fill=false)) {
                Column(Modifier.fillMaxWidth().verticalScroll(scroll),
                    Arrangement.spacedBy(if(scenePicker)8.dp else 12.dp)) {
                    when(page) {
                        in collectionPages -> {
                            Quiet(tx("Back"),id="back"){g.back()}
                            Collection(g)
                        }
                        Page.MENU -> GamePages(g)
                        Page.SHEET -> if(g.session.gameMode.race) {RaceFinal(g);Quiet(tx("Back")){g.back()}} else if(g.session.baseball) {BaseballFinal(g);Quiet(tx("Back")){g.back()}} else ScoreSheet(g)
                        Page.SETTINGS -> {
                            Account(g)
                            MenuRow(tx("About"),id="about"){g.push(Page.ABOUT)}
                        }
                        Page.SETUP -> Setup(g)
                        Page.MOVES -> PowerMoves(g)
                        Page.BASEBALL -> BeforeGame(g)
                        Page.MODE_GAMES -> {
                            Line {
                                Heading(tx("Games"),30,Modifier.weight(1f))
                                Quiet(tx("Back"),id="back"){g.back()}
                            }
                            ModeGames(g)
                        }
                        Page.BASEBALL_PITCH -> BaseballInvitations(g)
                        Page.SCENES -> Scenes(g,selection){selection=it}
                        else -> {
                            Line {
                                Heading(when(page){Page.FEEDBACK,Page.TRANSLATION->tx("Feedback");Page.NOTICES->tx(NOTICES);Page.ABOUT->tx("About");else->tx("How to throw")},30,Modifier.weight(1f))
                                Quiet(tx("Back"),id="back"){g.back()}
                            }
                            when(page) {
                                Page.FEEDBACK -> Account(g)
                                Page.TRANSLATION -> TranslationReport(g)
                                Page.NOTICES -> NoticeList(notices())
                                Page.ABOUT -> About(g)
                                else -> GamePages(g)
                            }
                        }
                    }
                    if(compact && page==Page.MENU)Version(g)
                }
                if(scroll.canScrollForward) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(30.dp)
                    .background(Brush.verticalGradient(listOf(Paper.copy(alpha=0f),Paper))))
            }
            when(page) {
                Page.SETUP -> Act(tx("Play"),id="play",color=Gold){if(g.localGames?.saved(com.throwingwood.pitch.KubbMode.KUBB) ?: g.saveExists)replace=true else g.play(false)}
                Page.SCENES -> Act(tx("Done"),id="done",color=Gold){g.back();g.sceneSelected(selection)}
                Page.SETTINGS -> Act(tx("Done"),id="done",Modifier.align(Alignment.End).width(130.dp),Gold){g.back()}
                Page.GUIDE -> if(g.localGames!=null && g.pitch==null)
                    Act(messages()("timedHand.guided"),"teach-hand",color=Gold) {
                        g.startLocal(LocalGames.Target.PRACTICE,scene="day",teach=true)
                    }
                Page.SHEET -> if(!g.session.baseball && !g.session.gameMode.race) SheetActions(g)
                Page.MENU -> {
                    // A controller's confirm press is THROW on the field. Offer Skip
                    // from the menu, where focus and confirm select a button.
                    if(s.lesson && !s.busy) Act(messages()("timedHand.skip"),"skip-lesson") {
                        g.back()
                        g.runTask { g.localGames?.finishLesson(g,skip=true) }
                    }
                    MenuFoot(g)
                    if(!compact)Version(g)
                }
                else->Unit
            }
        }
    }
    if(replace) Confirm(tx("Start a new game?"),tx("This replaces your saved Backyard game."),tx("Start"),{replace=false}){g.play(false)}
}

private val descriptions=mapOf(
    "day" to ("forgiving" to "Forgiving and relaxed. A weekend pitch in the corner of the park."),
    "beach" to ("casual" to "Casual. Kubbs are easy to place, and a kubb that has settled into the sand is hard to topple."),
    "night" to ("magical" to "Magical, and the trickiest of the everyday three."),
    "tournament" to ("fair" to "Fair. The pitch gives the least help and the least trouble."),
    "court" to ("hard but readable" to "The hardest real ground in the game, and the easiest to read."),
    "snow" to ("changes as you play" to "A pitch that is different at the end of the match from the start."),
    "bw" to ("the gentlest" to "Simple, even, friendly. The gentlest scene."),
    "neon" to ("wild" to "Wild and unfamiliar. Nothing learned on grass carries over."),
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
@Composable fun Scenes(g:Game,picked:String,select:(String)->Unit) {
    val tx=LocalPhrases.current
    Line {Heading(tx("Pick a scene"),30,Modifier.weight(1f));Quiet(tx("Cancel"),id="cancel"){g.back()}}
    for((group,choices) in g.scenes.groupBy {it.str("group")}) {
        Label(tx(group))
        Line {
            for(scene in choices) {
                val id=scene.str("id")
                val active=id==picked
                Column(Modifier.weight(1f).semantics {selected=active}.press {select(id)}
                    .outline(if(active)Gold else Paper,6,if(active)3 else 2),horizontalAlignment=Alignment.CenterHorizontally) {
                    SceneArt(id,Modifier.fillMaxWidth().aspectRatio(1.72f))
                    Heading(tx(scene.str("name")),16,Modifier.padding(vertical=4.dp),if(active)LocalSkin.current.onGold else Ink)
                }
            }
        }
    }
    Copy(tx(descriptions[picked]?.second.orEmpty()),size=15)
}

@Composable private fun RowScope.SmallAction(t:String,id:String?=null,action:()->Unit) {
    Box(Modifier.heightIn(min=48.dp).press(id=id,onClick=action),Alignment.Center) {
        Text(t,fontSize=15.sp,lineHeight=17.sp,fontFamily=Body,fontWeight=FontWeight.Bold,color=Ink,textDecoration=TextDecoration.Underline)
    }
}
@Composable fun TeamCard(g:Game,ours:Boolean,throwOptions:()->Unit,save:(Backyard)->Unit) {
    val tx=LocalPhrases.current
    val yard=g.backyard
    val bots=if(ours)yard.a else yard.b
    val skin=LocalSkin.current
    val color=if(ours)Gold else Lilac
    fun put(next:List<String>)=save(if(ours)yard.copy(a=next) else yard.copy(b=next))
    Column(Modifier.fillMaxWidth().outline(skin.field,6)) {
        Box(Modifier.fillMaxWidth().background(color).padding(12.dp,8.dp)) {
            Heading(if(ours)tx("Team A") else tx("Team B"),20,color=if(ours)skin.onGold else Color.White)
        }
        HorizontalDivider(thickness=3.dp,color=Ink)
        Column(Modifier.padding(horizontal=12.dp)) {
            if(ours) {
                Line {
                    Art("Art/avatars/${g.face}-256.png",Modifier.size(32.dp))
                    Strong(g.name,Modifier.weight(1f))
                    Copy(tx("You"),color=Muted)
                    SmallAction(tx(yard.level.title()),"throw-level",throwOptions)
                }
            }
            for((i,rank) in bots.withIndex()) {
                if(ours || i>0)HorizontalDivider(thickness=2.dp,color=Ink.copy(.2f))
                var choosing by remember {mutableStateOf(false)}
                Line {
                    Art("Art/bots/bot-$rank-256.png",Modifier.size(32.dp))
                    Strong(tx.bot(rank),Modifier.weight(1f))
                    Box {
                        Row {SmallAction(tx("Level"),id="level"){choosing=true}}
                        BotMenu(choosing, {choosing=false}, ours || bots.size>1) { next ->
                            choosing=false
                            if(next==null)put(bots.filterIndexed{j,_->j!=i})
                            else put(bots.toMutableList().also{it[i]=next})
                        }
                    }
                }
            }
            if(bots.size<(if(ours)5 else 6)) {
                HorizontalDivider(thickness=2.dp,color=Ink.copy(.2f))
                Row(Modifier.fillMaxWidth().heightIn(min=48.dp).press{put(bots+"club")},gap,Alignment.CenterVertically) {
                    Box(Modifier.size(32.dp).border(2.dp,Ink,CircleShape),Alignment.Center){Heading("+",19)}
                    Text(tx("Add a bot"),fontFamily=Body,fontWeight=FontWeight.Bold,textDecoration=TextDecoration.Underline,fontSize=16.sp,color=Ink)
                }
            }
        }
    }
}
@Composable fun ThrowResult(result:Verdict,s:Session,wide:Boolean) {
    val tx=LocalPhrases.current
    val arrow=mapOf("SHORT" to "↓","LOW" to "↓","LONG" to "↑","HIGH" to "↑",
        "PULLED LEFT" to "←","PULLED RIGHT" to "→","SHAKY" to "≈","SLOW" to "◷","EARLY" to "◷","LATE" to "◷")
    Column(Modifier.padding(horizontal=5.dp).widthIn(max=if(wide)390.dp else 276.dp).appear()
        .plateShadow(6).outline(Paper,6).woodClick {s.dismissVerdict()}
        .semantics(mergeDescendants=true){liveRegion=LiveRegionMode.Polite}.padding(9.dp),Arrangement.spacedBy(6.dp)) {
        if(result.off.isNotEmpty()) FlowRow(horizontalArrangement=Arrangement.spacedBy(5.dp)) {
            for(v in result.off)Strong(listOfNotNull(arrow[v],tx(v)).joinToString(" "),Modifier.background(Ink,Corners).padding(6.dp,3.dp),17,Paper)
        }
        val call=result.mode?.takeIf {it.str("id")=="baseball"}?.let {baseballCall(it,tx,messages())}
        val flag=listOfNotNull(tx.verdict(result.flag).ifBlank {null},call).joinToString(" · ")
        if(flag.isNotBlank())Title(flag,if(wide)23 else 28)
        FlowRow(horizontalArrangement=Arrangement.spacedBy(5.dp),verticalArrangement=Arrangement.spacedBy(5.dp)) {
            for(v in result.on)Strong(tx(v),Modifier.outline(Paper,6,2).padding(7.dp,2.dp),14)
        }
    }
}
