package com.throwingwood.app

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import com.throwingwood.input.Glyphs
import com.throwingwood.pitch.*

// The game's bars, the page a tab opens on and the small card over it, as the web's
// (src/ui/look/bars.jsx, page.jsx, parts.jsx and styles/game/look.css).

/** The web's wood, under a chosen tab and the chips. */
internal val WoodFill=Color(0xffecd09d)
internal val Grass=Color(0xff4f9a3b)

/** A window with the bar along its top (the web's WIDE_QUERY); any other has the tabs at its foot. */
internal fun wideWindow(screen:DpSize)=screen.width>=1100.dp && screen.height>=600.dp
/** A phone on its side: the bar's tabs stand in the top bar. */
private fun shortWindow(screen:DpSize)=!wideWindow(screen) && screen.width>screen.height && screen.height<520.dp
/** The game bar stands at the foot. */
internal fun footBar(screen:DpSize)=!wideWindow(screen) && !shortWindow(screen)

/** The tabs, PLAY in the middle: a signed-out player's are Pitches and PLAY. */
internal fun Game.tabs():List<Page> = buildList {
    // in a mode its Games stand where Pitches do
    // (before the site was first heard from, Pitches stands there and says it cannot be reached, as the web's)
    if(modeWithGames!=null)add(Page.MODE_GAMES) else if(enabled("pitches") || friends && versions.length()==0)add(Page.PITCHES)
    if(signed && enabled("badges") && (enabled("chips") || chips.optBoolean("preview")))add(Page.LOCKER)
    add(Page.PLAY)
    if(signed && enabled("badges"))add(Page.BADGES)
    if(signed)add(Page.YOU)
}
/** The tab a page belongs to: the Shop is the Locker's, Settings the player's own. */
internal val Page.tab get()=when(this) {
    in homeOver -> Page.PLAY
    Page.SHOP -> Page.LOCKER
    else -> this
}
/** The tab that is lit: Settings and Your games keep the one they were opened from. */
internal val Game.tabNow get()=onScreen.let {if(it==Page.SETTINGS || it==Page.GAMES)lastTab else it.tab}
/** The previous or the next tab, round the end; false where there is none to turn. */
internal fun Game.turnTab(forward:Boolean):Boolean {
    val all=tabs()
    val at=all.indexOf(page)
    if(at<0 || all.size<2)return false
    tab(all[(at+if(forward)1 else -1).mod(all.size)])
    return true
}

@Composable private fun tabWord(g:Game,p:Page):String {
    val tx=LocalPhrases.current
    return when(p) {
        Page.MODE_GAMES -> tx("Games")
        Page.YOU -> g.name.ifBlank {tx("You")}
        Page.PLAY -> tx("PLAY")
        else -> tx(p.name.lowercase().title())
    }
}
@Composable private fun TabArt(g:Game,p:Page,on:Boolean,wide:Boolean,art:Dp=36.dp) {
    val px=if(wide || !on)art else 44.dp
    when(p) {
        Page.PLAY -> Art("Art/avatars/day-king-256.png",Modifier.size(if(wide)44.dp else 76.dp).clip(CircleShape))
        Page.PITCHES -> PitchArt(px)
        Page.MODE_GAMES -> GamesArt(if(wide && art>28.dp)32.dp else px)
        Page.BADGES -> BadgeImage(g,"winner","club",Modifier.size(px),null)
        Page.LOCKER -> Chip(px)
        else -> Art("Art/avatars/${g.face}-256.png",Modifier.size(px).border(2.dp,LocalSkin.current.paper,CircleShape).padding(2.dp).clip(CircleShape))
    }
}
/** The Pitches tab: a pitch from above. */
@Composable private fun PitchArt(height:Dp) {
    val ink=Ink;val paper=Paper;val gold=Gold
    Canvas(Modifier.size(height*2/3,height)) {
        val u=size.width/24
        drawRoundRect(ink,Offset.Zero,size,CornerRadius(3*u))
        drawRoundRect(Grass,Offset(2*u,2*u),Size(size.width-4*u,size.height-4*u),CornerRadius(1.5f*u))
        drawLine(paper,Offset(2*u,size.height/2),Offset(size.width-2*u,size.height/2),1.5f*u)
        for(i in 1..5)for(y in listOf(.14f,.86f))drawCircle(Color(0xffecd09d),1.3f*u,Offset((2+i*20f/6)*u,size.height*y))
        drawCircle(gold,2*u,center)
    }
}
/** The Games tab, in Pitches' place while a game mode is picked: a score board. */
@Composable private fun GamesArt(height:Dp) {
    val ink=Ink;val paper=Color(0xfffbf6ea);val gold=Gold
    Canvas(Modifier.size(height*30/36,height)) {
        val u=size.width/30
        drawRoundRect(ink,Offset(2*u,4*u),Size(26*u,28*u),CornerRadius(3*u))
        drawRect(gold,Offset(20.5f*u,14.5f*u),Size(7*u,8*u))
        for(y in listOf(14,23))drawLine(paper,Offset(2*u,y*u),Offset(28*u,y*u),1.5f*u)
        for(x in listOf(12,20))drawLine(paper,Offset(x*u,4*u),Offset(x*u,32*u),1.5f*u)
        drawRoundRect(paper,Offset(2*u,4*u),Size(26*u,28*u),CornerRadius(3*u),style=Stroke(2*u))
    }
}
/** How many games wait, on the Games tab. */
@Composable private fun Waiting(n:Int,modifier:Modifier=Modifier) {
    if(n>0)Box(modifier.defaultMinSize(22.dp,22.dp).background(Gold,CircleShape).border(2.dp,Ink,CircleShape).padding(horizontal=5.dp),Alignment.Center) {
        FixedType { Strong(if(n>9)"9+" else "$n",size=13,color=LocalSkin.current.onGold) }
    }
}
@Composable private fun Modifier.tabbed(g:Game,p:Page,on:Boolean,words:String):Modifier {
    val tx=LocalPhrases.current
    val waiting=if(p==Page.MODE_GAMES)g.toFinish else 0
    val said=if(waiting>0)tx("Games: {0} to finish",waiting) else words
    return press(id="tab-"+p.name.lowercase()) {g.tab(p)}.clearAndSetSemantics {
        contentDescription=said;selected=on;role=Role.Tab;onClick {g.tab(p);true}
    }
}

/** The phone's bar: the tabs on ink at the foot, PLAY the King's medallion standing up in the middle. */
@Composable internal fun GameBar(g:Game,modifier:Modifier=Modifier) {
    val tabs=g.tabs()
    val at=g.tabNow
    val ink=Ink;val paper=Paper;val gold=Gold
    val measure=rememberTextMeasurer()
    // the paper of the page above under the rounded corners, and the sky or the scenery round the King
    val under=if(at==Page.PLAY)Color.Transparent else paper
    // while a phone's keyboard is up the bar is under it, as the web's
    if(WindowInsets.ime.getBottom(LocalDensity.current)>0)return
    val foot=WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    // the King stands up out of the bar, over the page
    FixedType(1.15f) { Box(modifier.fillMaxWidth().height(86.dp+foot)) {
        Row(Modifier.wrapContentHeight(Alignment.Bottom,unbounded=true).fillMaxWidth().drawBehind {
            val top=18.dp.toPx()
            drawRect(under,Offset(0f,top),Size(size.width,size.height-top))
            drawRoundRect(ink,Offset(0f,top),Size(size.width,size.height),CornerRadius(18.dp.toPx()))
        }.padding(top=18.dp,bottom=foot).padding(6.dp,0.dp,6.dp,10.dp).height(76.dp),verticalAlignment=Alignment.Bottom) {
            for(p in tabs) {
                val on=p==at
                val words=tabWord(g,p)
                Box(Modifier.weight(1f),Alignment.BottomCenter) {
                    if(p==Page.PLAY) Box(Modifier.requiredSize(76.dp).offset(y=(-8).dp).tabbed(g,p,on,words).drawBehind {
                        val r=size.minDimension/2
                        if(on) {
                            drawCircle(Color.Black,r+4.dp.toPx(),center+Offset(0f,5.dp.toPx()))
                            drawCircle(gold,r+4.dp.toPx())
                        } else drawCircle(Color.Black,r,center+Offset(0f,4.dp.toPx()))
                    }) { TabArt(g,p,on,false) }
                    else Box(Modifier.tabbed(g,p,on,words)) {
                        val plate=if(on)Modifier.padding(bottom=4.dp).size(70.dp,72.dp).drawBehind {
                            drawRoundRect(Color.Black,Offset(0f,4.dp.toPx()),size,CornerRadius(12.dp.toPx()))
                        }.background(WoodFill,RoundedCornerShape(12.dp)).border(3.dp,paper,RoundedCornerShape(12.dp)) else Modifier.size(60.dp)
                        Column(plate,Arrangement.spacedBy(2.dp,Alignment.CenterVertically),Alignment.CenterHorizontally) {
                            TabArt(g,p,on,false)
                            // a long word (Spielfelder) is set smaller, never cut
                            val room=with(LocalDensity.current) {(if(on)62 else 66).dp.toPx()}
                            val style=TextStyle(fontFamily=Head,fontSize=(if(on)17 else 14).sp)
                            val wide=measure.measure(words,style,maxLines=1,softWrap=false).size.width+1f
                            val type=style.fontSize*(room/wide).coerceIn(.7f,1f)
                            Text(words,fontFamily=Head,fontSize=type,lineHeight=type*1.06f,
                                maxLines=1,softWrap=false,overflow=TextOverflow.Ellipsis,color=if(on)ink else paper)
                        }
                        if(p==Page.MODE_GAMES)Waiting(g.toFinish,Modifier.align(Alignment.TopEnd))
                    }
                }
            }
        }
    } }
}

/** The chips, which open the Locker, or SIGN IN; then the gear. */
@Composable private fun RowScope.BarEnd(g:Game,wide:Boolean) {
    val tx=LocalPhrases.current
    if(g.signed) {
        if(chipsKnown(g.chips)) {
            val balance=g.chips.optInt("balance")
            val open=Page.LOCKER in g.tabs()
            Row((if(open)Modifier.press(id="chips") {g.tab(Page.LOCKER)} else Modifier).heightIn(min=if(wide)48.dp else 44.dp)
                .semantics(mergeDescendants=true) {contentDescription=tx.balance(balance)}
                .plateShadow(24,3).outline(WoodFill,24).padding(start=4.dp,end=12.dp),Arrangement.spacedBy(6.dp),Alignment.CenterVertically) {
                Chip(if(wide)38.dp else 34.dp)
                Heading(tx.count(balance),if(wide)24 else 22,Modifier.clearAndSetSemantics {})
            }
        }
    } else if(g.accounts && g.enabled("accounts"))Box(Modifier.heightIn(min=44.dp).press(id="sign-in") {g.push(Page.ACCOUNT)}.plateShadow(6,3)
        .outline(Paper,6).padding(horizontal=14.dp),Alignment.Center) { Heading(tx("SIGN IN"),18) }
    Box(Modifier.size(if(wide)48.dp else 44.dp).press(id="settings") {if(g.page!=Page.SETTINGS)g.push(Page.SETTINGS)}.plateShadow(26,3).outline(Paper,26)
        .semantics {contentDescription=tx("Settings")},Alignment.Center) {Gear()}
}
/** A phone on its side: the tabs in an ink pill in the top bar. With five of them only the open one has its word. */
@Composable private fun SidePill(g:Game) {
    val at=g.tabNow
    val ink=Ink;val paper=Paper;val gold=Gold
    val tabs=g.tabs()
    FixedType { Row(Modifier.height(52.dp).drawBehind {drawRoundRect(Color.Black,Offset(0f,4.dp.toPx()),size,CornerRadius(26.dp.toPx()))}
        .background(ink,RoundedCornerShape(26.dp)).padding(horizontal=6.dp),Arrangement.spacedBy(6.dp),Alignment.CenterVertically) {
        for(p in tabs) {
            val on=p==at
            val words=tabWord(g,p)
            if(p==Page.PLAY) {
                Box(Modifier.size(44.dp).tabbed(g,p,on,words).drawBehind {if(on)drawCircle(gold,size.minDimension/2+3.dp.toPx())}) {TabArt(g,p,on,true)}
                continue
            }
            val said=on || tabs.size<=2
            val shape=RoundedCornerShape(22.dp)
            Box {
                Row(Modifier.height(44.dp).widthIn(min=44.dp).tabbed(g,p,on,words)
                    .then(if(on)Modifier.background(WoodFill,shape).border(3.dp,paper,shape) else Modifier)
                    .padding(start=if(said)8.dp else 0.dp,end=if(said)12.dp else 0.dp),
                    Arrangement.spacedBy(6.dp,Alignment.CenterHorizontally),Alignment.CenterVertically) {
                    TabArt(g,p,on,true,28.dp)
                    if(said)Text(words,Modifier.widthIn(max=130.dp),fontFamily=Head,fontSize=16.sp,maxLines=1,overflow=TextOverflow.Ellipsis,color=if(on)ink else paper)
                }
                if(p==Page.MODE_GAMES)Waiting(g.toFinish,Modifier.align(Alignment.TopEnd).offset(2.dp,(-4).dp))
            }
        }
    } }
}
/** The phone's row over the page; on its side there is no room for the bar below, and [tabs] stand here. */
@Composable internal fun TopBar(g:Game,tabs:Boolean,modifier:Modifier=Modifier) {
    Row(modifier.fillMaxWidth().padding(14.dp,10.dp,16.dp,10.dp),Arrangement.spacedBy(10.dp),Alignment.CenterVertically) {
        Art("Opening.png",Modifier.height(if(tabs)40.dp else 50.dp).aspectRatio(2f),"Throwing Wood")
        if(tabs)Box(Modifier.weight(1f),Alignment.Center) {SidePill(g)} else Spacer(Modifier.weight(1f))
        BarEnd(g,false)
    }
}
/** The key that turns the tabs that way, beside them. */
@Composable private fun TabKey(key:String,pad:(Glyphs)->String) {
    LocalControls.current?.mark(key,pad)?.let {KeyFace(it) {
        Box(Modifier.drawBehind {drawRoundRect(Color(0xff16130f),Offset(0f,2.dp.toPx()),size,CornerRadius(8.dp.toPx()))}
            .background(Paper,RoundedCornerShape(8.dp)).border(2.dp,Ink,RoundedCornerShape(8.dp)).padding(8.dp,4.dp)) {Strong(it,size=14)}
    }}
}
/** The wide window's bar: the logo, the tabs in an ink pill in the middle, the chips and the gear. */
@Composable internal fun WideBar(g:Game,modifier:Modifier=Modifier) {
    val at=g.tabNow
    val ink=Ink;val paper=Paper
    Row(modifier.fillMaxWidth().padding(20.dp,10.dp),Arrangement.spacedBy(14.dp),Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { Art("Opening.png",Modifier.height(56.dp).aspectRatio(2f),"Throwing Wood") }
        FixedType(1.1f) {
            TabKey("PgUp") {it.shoulders.substringBefore(' ')}
            Row(Modifier.height(64.dp).drawBehind {drawRoundRect(Color.Black,Offset(0f,4.dp.toPx()),size,CornerRadius(32.dp.toPx()))}
                .background(ink,RoundedCornerShape(32.dp)).padding(horizontal=8.dp),Arrangement.spacedBy(6.dp),Alignment.CenterVertically) {
                for(p in g.tabs()) {
                    val on=p==at
                    val words=tabWord(g,p)
                    val shape=RoundedCornerShape(25.dp)
                    Row(Modifier.height(50.dp).tabbed(g,p,on,words)
                        .then(if(on)Modifier.background(WoodFill,shape).border(3.dp,paper,shape) else Modifier)
                        .padding(start=if(p==Page.PLAY)4.dp else 11.dp,end=18.dp),Arrangement.spacedBy(8.dp),Alignment.CenterVertically) {
                        TabArt(g,p,on,true)
                        Text(words,Modifier.widthIn(max=160.dp),fontFamily=Head,fontSize=19.sp,maxLines=1,overflow=TextOverflow.Ellipsis,color=if(on)ink else paper)
                        if(p==Page.MODE_GAMES)Waiting(g.toFinish)
                    }
                }
            }
            TabKey("PgDn") {it.shoulders.substringAfter(' ')}
        }
        Row(Modifier.weight(1f),Arrangement.spacedBy(14.dp,Alignment.End),Alignment.CenterVertically) { BarEnd(g,true) }
    }
}

/**
 * A tab's page. On a phone its title stands on the sky and the page is a sheet of paper from there
 * down; in a wide window it is one sheet with the title in it. [head] stands in the title's place.
 */
@Composable internal fun TabPage(g:Game,title:String,wide:Boolean,modifier:Modifier=Modifier,back:Boolean=false,
                                 action:(@Composable ()->Unit)?=null,head:(@Composable ()->Unit)?=null,content:@Composable ColumnScope.()->Unit) {
    val scroll=rememberScrollState()
    val ink=Ink;val paper=Paper
    val top:@Composable ()->Unit={
        if(head!=null)head() else Row(Modifier.fillMaxWidth(),Arrangement.spacedBy(12.dp),Alignment.CenterVertically) {
            if(back)RoundButton("M15 18l-6-6 6-6",LocalPhrases.current("Back"),"back") {g.back()}
            PopTitle(title,44,Modifier.weight(1f).semantics {heading()})
            action?.invoke()
        }
    }
    // the sheet: ink round paper, its foot below the window
    fun Modifier.sheet(side:Boolean)=drawBehind {
        val line=3.dp.toPx()
        val r=CornerRadius(18.dp.toPx())
        val out=if(side)0f else line
        drawRoundRect(ink,Offset(-out,0f),Size(size.width+out*2,size.height+60.dp.toPx()),r)
        drawRoundRect(paper,Offset(line-out,line),Size(size.width+out*2-line*2,size.height+60.dp.toPx()),CornerRadius(r.x-line))
    }.clip(RoundedCornerShape(topStart=18.dp,topEnd=18.dp))
    if(wide)Box(modifier.fillMaxSize().padding(start=20.dp,end=20.dp,top=2.dp).clipToBounds()) {
        Column(Modifier.fillMaxSize().sheet(true).padding(start=3.dp,end=3.dp).verticalScroll(scroll).padding(26.dp,22.dp),Arrangement.spacedBy(16.dp)) {
            top();content()
        }
    } else Column(modifier.fillMaxSize()) {
        Box(Modifier.padding(16.dp,4.dp,16.dp,14.dp)) { top() }
        // the paper runs to the screen's own sides, past the camera's; what is on it does not
        val sides=WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal).asPaddingValues()
        val left=sides.calculateLeftPadding(LayoutDirection.Ltr);val right=sides.calculateRightPadding(LayoutDirection.Ltr)
        Column(Modifier.weight(1f).fillMaxWidth().layout {part,limits->
            val l=left.roundToPx();val more=l+right.roundToPx()
            val p=part.measure(limits.copy(minWidth=limits.maxWidth+more,maxWidth=limits.maxWidth+more))
            layout(limits.maxWidth,p.height) {p.place(-l,0)}
        }.clipToBounds().sheet(false).padding(top=3.dp).verticalScroll(scroll)
            .padding(16.dp+left,16.dp,16.dp+right,34.dp),Arrangement.spacedBy(16.dp),content=content)
    }
}
/** [items] in rows of [per], each cell as wide as the next; a short last row leaves its places empty. */
@Composable internal fun <T> Cells(items:List<T>,per:Int,across:Dp,down:Dp,even:Boolean=false,cell:@Composable (T,Modifier)->Unit) {
    Column(verticalArrangement=Arrangement.spacedBy(down)) {
        for(row in items.chunked(per))Row(if(even)Modifier.height(IntrinsicSize.Max) else Modifier,Arrangement.spacedBy(across)) {
            for(item in row)cell(item,if(even)Modifier.weight(1f).fillMaxHeight() else Modifier.weight(1f))
            repeat(per-row.size) {Spacer(Modifier.weight(1f))}
        }
    }
}
/** A part's heading, with a note at the right. */
@Composable internal fun PartHead(title:String,note:String="",size:Int=26) {
    Row(Modifier.fillMaxWidth(),Arrangement.spacedBy(10.dp),Alignment.Bottom) {
        Heading(title,size,Modifier.weight(1f).semantics {heading()})
        if(note.isNotEmpty())Copy(note,color=Muted)
    }
}
/** One of the web's drawings (Lucide 1.91.0, ISC licence), in a box of 24. */
@Composable internal fun Drawing(paths:List<String>,size:Dp,color:Color=Ink,weight:Float=3f,filled:Boolean=false,edge:Color=color) {
    val made=remember(paths) { paths.map {PathParser().parsePathString(it).toPath()} }
    Canvas(Modifier.size(size)) { scale(this.size.width/24,this.size.width/24,Offset.Zero) {
        for(p in made) {
            if(filled)drawPath(p,color)
            drawPath(p,edge,style=Stroke(weight,cap=StrokeCap.Round,join=StrokeJoin.Round))
        }
    } }
}
@Composable internal fun RoundButton(path:String,words:String,id:String,modifier:Modifier=Modifier,size:Dp=44.dp,onClick:()->Unit)=
    Box(modifier.size(size).press(id=id,onClick=onClick).plateShadow(26,3).outline(Paper,26).semantics {contentDescription=words},Alignment.Center) {
        Drawing(listOf(path),24.dp)
    }
/** A row that opens something: its name, a line under it and a chevron. */
@Composable internal fun LinkRow(name:String,line:String,id:String,onClick:()->Unit)=
    Row(Modifier.fillMaxWidth().heightIn(min=66.dp).press(id=id,onClick=onClick).outline(LocalSkin.current.field,10,2).padding(14.dp,10.dp,12.dp,10.dp),
        Arrangement.spacedBy(12.dp),Alignment.CenterVertically) {
        Column(Modifier.weight(1f),Arrangement.spacedBy(2.dp)) {
            Heading(name,20)
            Text(line,fontFamily=Body,fontSize=14.sp,lineHeight=19.sp,color=Muted,maxLines=1,overflow=TextOverflow.Ellipsis)
        }
        Drawing(listOf("M9 18l6-6-6-6"),24.dp)
    }

/** A small card over the page: [label] is what a screen reader calls it, [title] is written on it. With [foot] it has no cross and stands at a phone's foot. A [sheet] stands on the window's foot and draws all of itself. [from] is the card it was opened from. */
class Over(internal val page:Page,internal val label:String,internal val title:String?,internal val foot:Boolean=false,internal val sheet:Boolean=false,
           internal val from:Over?=null,internal val content:@Composable ColumnScope.()->Unit)
/** The card open over this page now. One left open on a page that has gone is closed. */
internal val GameCore.overNow get()=over?.takeIf {it.page==page}
internal fun GameCore.show(label:String,title:String?=null,foot:Boolean=false,from:Over?=null,content:@Composable ColumnScope.()->Unit) { over=Over(page,label,title,foot,from=from,content=content) }
/** A sheet; closed, one opened from another goes back to it. */
internal fun GameCore.sheet(label:String,content:@Composable ColumnScope.()->Unit) { over=Over(page,label,null,sheet=true,from=overNow?.takeIf {it.sheet},content=content) }

/** The whole window: while a card is over it, it is seen and takes no press. */
@Composable internal fun WithOver(g:Game,content:@Composable ()->Unit) {
    val card=g.overNow
    Box(Modifier.fillMaxSize()) {
        Box(if(card!=null)Modifier.fillMaxSize().clearAndSetSemantics {} else Modifier.fillMaxSize()) {
            CompositionLocalProvider(LocalInert provides (card!=null || LocalInert.current)) {content()}
        }
        if(card!=null)key(card) { OverCard(g,card) }
    }
}
@Composable private fun OverCard(g:Game,card:Over) {
    val tx=LocalPhrases.current
    if(card.sheet)return Box(Modifier.fillMaxSize().background(Color(0x7316130f)).pointerInput(Unit) {detectTapGestures {g.back()}}
        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal+WindowInsetsSides.Top)).padding(start=14.dp,end=14.dp,top=14.dp),Alignment.BottomCenter) {
        val round=RoundedCornerShape(topStart=12.dp,topEnd=12.dp)
        // its lower edge is off the screen
        Column(Modifier.widthIn(max=480.dp).fillMaxWidth().pointerInput(Unit) {detectTapGestures {}}.semantics {paneTitle=card.label}.appear()
            .clip(round).background(Ink).padding(start=3.dp,end=3.dp,top=3.dp).clip(RoundedCornerShape(topStart=9.dp,topEnd=9.dp)).background(Paper)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))) {card.content(this)}
    }
    if(card.foot)return BoxWithConstraints(Modifier.fillMaxSize().background(Color(0x7316130f)).pointerInput(Unit) {detectTapGestures {g.back()}}) {
        val low=maxWidth<600.dp
        // on a phone its lower edge is off the screen
        val sunk=if(low)12.dp else 0.dp
        Column(Modifier.align(if(low)Alignment.BottomCenter else Alignment.Center).offset(y=sunk)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).padding(start=14.dp,end=18.dp).widthIn(max=480.dp).fillMaxWidth()
            .pointerInput(Unit) {detectTapGestures {}}.semantics {paneTitle=card.label}.appear().plateShadow(12,5).outline(Paper,12)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
            .verticalScroll(rememberScrollState()).padding(18.dp,16.dp,18.dp,20.dp+sunk)) {card.content(this)}
    }
    Box(Modifier.fillMaxSize().background(Color(0x7316130f)).pointerInput(Unit) { detectTapGestures {g.back()} }.safeDrawingPadding().imePadding(),Alignment.Center) {
        Box(Modifier.padding(16.dp).widthIn(max=420.dp).fillMaxWidth().pointerInput(Unit) { detectTapGestures {} }.semantics {paneTitle=card.label}.appear()) {
            Column(Modifier.padding(top=12.dp,end=10.dp).fillMaxWidth().plateShadow(12,5).outline(Paper,12)
                .verticalScroll(rememberScrollState()).padding(16.dp),Arrangement.spacedBy(14.dp)) {
                if(card.title!=null)Heading(card.title,28,Modifier.padding(end=30.dp).semantics {heading()})
                card.content(this)
            }
            RoundButton("M18 6 6 18M6 6l12 12",tx("Close"),"close",Modifier.align(Alignment.TopEnd)) {g.back()}
        }
    }
}
/** One of a few, in a card: the chosen one in ink; a pick sets it and closes. */
internal fun GameCore.choose(title:String,options:List<Pair<String,String>>,now:String,note:String?=null,pick:(String)->Unit)=show(title,title) {
    Column(Modifier.selectableGroup(),Arrangement.spacedBy(10.dp)) {
        for((value,words) in options) {
            val on=value==now
            Box(Modifier.fillMaxWidth().heightIn(min=52.dp).press(id="choice-$value") {over=null;pick(value)}
                .outline(if(on)Ink else LocalSkin.current.field,8).semantics {selected=on}.padding(12.dp,8.dp),Alignment.Center) {
                Text(words,fontFamily=Head,fontSize=20.sp,lineHeight=22.sp,textAlign=TextAlign.Center,color=if(on)Paper else Ink)
            }
        }
    }
    if(note!=null)Copy(note,color=Muted)
}

/** The page that is drawn, under a page over Home or an account card. */
internal val GameCore.basePage get()=onScreen.let {if(it in homeOver)Page.PLAY else it}
/** The pages the bars stand round. A match or a pitch's lobby under one leaves no way out but back. */
internal val shellPages=setOf(Page.PLAY,Page.PITCHES,Page.MODE_GAMES,Page.LOCKER,Page.SHOP,Page.BADGES,Page.YOU,Page.GAMES,Page.SETTINGS)+homeOver
@Composable internal fun Shell(g:Game,screen:DpSize,modifier:Modifier=Modifier) {
    val page=g.basePage
    SideEffect { if(g.page.tab in g.tabs())g.lastTab=g.page.tab }
    // the mode can go while its Games stand here (signed out): Home is the way on
    val lost=page==Page.MODE_GAMES && g.modeWithGames==null
    LaunchedEffect(lost) { if(lost)g.tab(Page.PLAY) }
    val wide=wideWindow(screen)
    val short=shortWindow(screen)
    val bars=!g.overBoard && g.pitch==null
    AskGames(g)
    // the page first and the bars after it: a controller's first focus is on the page itself
    androidx.compose.ui.layout.Layout({
        Box { key(page) {
            when(page) {
                Page.PLAY -> HomePage(g,screen,Modifier.fillMaxSize())
                Page.PITCHES -> PitchesTab(g,wide)
                Page.MODE_GAMES -> Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp,10.dp,16.dp,34.dp),Alignment.TopCenter) {ModeGames(g)}
                Page.GAMES -> YourGames(g,wide)
                Page.LOCKER -> LockerPage(g,wide)
                Page.SHOP -> ShopPage(g,wide)
                Page.BADGES -> BadgesPage(g,wide)
                Page.YOU -> YouPage(g,wide)
                else -> SettingsPage(g,wide)
            }
        } }
        Box { if(bars && !wide && !short)GameBar(g) }
        Box { if(!bars)Spacer(Modifier.height(10.dp)) else if(wide)WideBar(g) else TopBar(g,short) }
        Box { if(g.busy)androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth()) }
    },modifier.fillMaxSize()) {parts,limits->
        val any=limits.copy(minWidth=0,minHeight=0)
        val foot=parts[1].measure(any)
        val top=parts[2].measure(any)
        val busy=parts[3].measure(any)
        val room=(limits.maxHeight-foot.height-top.height).coerceAtLeast(0)
        val main=parts[0].measure(Constraints.fixed(limits.maxWidth,room))
        layout(limits.maxWidth,limits.maxHeight) {
            main.place(0,top.height)
            foot.place(0,limits.maxHeight-foot.height)
            top.place(0,0)
            busy.place(0,top.height)
        }
    }
}
