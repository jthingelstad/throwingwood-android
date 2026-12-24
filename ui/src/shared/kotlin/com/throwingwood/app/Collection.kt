package com.throwingwood.app

import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.unit.*
import com.throwingwood.engine.*
import com.throwingwood.renderer.*
import org.json.JSONArray
import org.json.JSONObject

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import com.throwingwood.pitch.Catalogs
import com.throwingwood.pitch.Gifts
import com.throwingwood.pitch.PitchSocial

/** The web's grass, under the emotes. */
private val Grass=Color(0xff4f9a3b)
internal val collectionPages=setOf(Page.LOCKER,Page.BADGES,Page.PICK,Page.EMOTE,Page.SHOP)
data class Bubble(val id:String,val role:String,val member:String="",val name:String="")
val GameCore.catalog get()=lists.catalog
val GameCore.soundIndex get()=lists.sounds
val GameCore.definitions get()=lists.badges
val GameCore.known get() = catalog.items("emotes")
val GameCore.owned get() = emotes.strings("owned").toSet()
val GameCore.favorites get()=emotes.strings("fav").ifEmpty { known.filter { it.optBoolean("defaultAvailable") }.map { it.str("id") } }

fun GameCore.price(item:JSONObject)=emotes.child("prices").optInt(item.str("tier","flags"))

suspend fun Game.saveFavorites(ids:List<String>) {
    emotes=api.send("account/emotes/fav","PUT",obj("fav" to JSONArray(ids)))
}

suspend fun Game.buy(id:String) {
    try { emotes=api.send("account/emotes/buy","POST",obj("id" to id)) }
    catch(e:com.throwingwood.pitch.Refusal) {
        // one device in use: the Shop says so, never a sign-out
        if(e.status==409 && e.payload.str("error")=="active-elsewhere") { toast=com.throwingwood.pitch.ACTIVE_SHOP; shopElsewhere=true; return }
        // the chips went on another device: say so, and show what is left
        if(e.status!=409 || e.payload.str("error")!="chips")throw e
        toast="Need more chips"
        loadRewards()
        return
    }
    shopElsewhere=false
    pitch?.refreshCard()
    // The buy answer already carries the new balance, even if the ledger refresh fails.
    if(emotes.has("balance"))chips=JSONObject(chips.toString()).put("balance",emotes.optInt("balance"))
    toast="Added to your Locker"
    runTask(false) { chips=readChips() }
}
/** USE HERE in the Shop: this device is the one in use from now. It never buys. */
suspend fun Game.useHere() {
    try { api.send("account/use-here","POST") }
    catch(e:kotlinx.coroutines.CancellationException) { throw e }
    catch(_:Exception) { toast=com.throwingwood.pitch.ACTIVE_FAILED; return }
    toast="";shopElsewhere=false
}

@Composable fun Collection(g:Game) {
    val tx=LocalPhrases.current
    when(g.page) {
        Page.BADGES -> Badges(g)
        Page.LOCKER -> {
            CardBox {
                Line {
                    ChipIcon()
                    if(!chipsKnown(g.chips))Title(tx("Chips"),32) else Column {
                        Title(tx.balance(g.chips.optInt("balance")),32)
                        val t=g.chips.child("today")
                        val days=modeDays(g.chips)
                        if(days.isNotEmpty())Label("Kubb")
                        Copy(tx("{0} of {1} games paid today",t.optInt("paid"),t.optInt("of")))
                        Copy(tx("Win streak · {0}",g.chips.optInt("streak")))
                        for(day in days) {
                            Label(day.name)
                            Copy(tx("{0} of {1} games paid today",day.paid,day.of))
                        }
                    }
                }
                if(g.enabled("emotes"))Act(tx("Emote shop"),id="emote-shop",color=Gold){g.push(Page.SHOP)}
            }
            CardBox {
                Title(tx("Quick eight"))
                Copy(tx("Choose an emote to preview it or change your favorites."))
                Grid(g,g.favorites.mapNotNull { id->g.known.find{it.str("id")==id} })
                Title(tx("My emotes · {0}",g.owned.size))
                Grid(g,g.known.filter { it.str("id") in g.owned })
            }
            CardBox {
                Title(tx("Recent chips"))
                if(chipsKnown(g.chips) && chipPayments(g.chips).isEmpty() && g.chips.optInt("balance")==0)Copy(tx("Play a game or earn a badge to collect chips."))
                chipPayments(g.chips).forEach {entry->
                    Line {
                        val (words,parts)=chipRow(entry,tx,
                            {id->g.definitions.items("badges").find {it.str("id")==id}?.str("name")},
                            {id->g.known.find {it.str("id")==id}?.str("name")})
                        Column(Modifier.weight(1f)) {
                            Copy(words)
                            if(parts.isNotEmpty())Copy(parts,size=13)
                        }
                        Gifts.amount(entry)?.let {Title(it,20)}
                    }
                }
            }
        }
        Page.EMOTE -> {
            val item=g.selected
            val id=item.str("id")
            val owned=id in g.owned
            var attempt by remember {mutableIntStateOf(0)}
            var buy by remember {mutableStateOf(false)}
            val fav=g.favorites
            val price=g.price(item)
            CardBox {
                Title(tx(item.str("name")))
                Copy(tx(item.str("motion")))
                key(attempt){Emote(g,item,"collection",true,Modifier.fillMaxWidth())}
                Act(tx("Preview again"),id="preview-again"){attempt++}
                if(owned) {
                    val selected=id in fav
                    if(!selected && fav.size>=com.throwingwood.pitch.Tunes.FAV_MAX) Copy(tx("Remove a favorite to make room in your quick eight."))
                    Act(if(selected)tx("Remove favorite") else tx("Add favorite"),color=Gold,enabled=!g.busy && if(selected)fav.size>1 else fav.size<com.throwingwood.pitch.Tunes.FAV_MAX) {
                        val next=if(selected) fav-id else fav+id
                        g.runTask{g.saveFavorites(next)}
                    }
                    if(selected && fav.first()!=id) Act(tx("Move to front"),id="move-to-front"){
                        g.runTask {g.saveFavorites(listOf(id)+(fav-id))}
                    }
                    Copy(tx("Used {0} times",g.emotes.child("used").optInt(id)))
                } else {
                    if(chipsKnown(g.chips))Copy(tx("Your balance · {0}",tx.balance(g.chips.optInt("balance"))))
                    Act(tx("Buy · {0}",tx.balance(price)),color=Gold,enabled=g.signed && !g.busy && price>0 && price<=g.chips.optInt("balance")){buy=true}
                    if(g.shopElsewhere)Act(tx(com.throwingwood.pitch.ACTIVE_USE_HERE),id="shop-use-here",enabled=!g.busy){g.runTask { g.useHere() }}
                }
            }
            if(buy)Confirm(tx("Buy {0}?",tx(item.str("name"))),tx("Spend {0} from your Locker.",tx.balance(price)),tx("Buy"),{buy=false}){
                g.runTask { g.buy(id) }
            }
        }
        else -> {
            var tier by remember {mutableStateOf("all")}
            CardBox {
                Title(tx("Emote shop"))
                Choice("",tier,listOf("all","beginner","club","pro","flags")){tier=it}
                Grid(g,g.known.filter { tier=="all" || it.str("tier","flags")==tier })
            }
        }
    }
}
/**
 * A badge's picture: the site's kept copy, else the carried one, at once. Once it is on the
 * screen the site is asked for a newer one (BadgeArt), which takes its place in the same box.
 */
@Composable fun BadgeImage(g:GameCore,id:String,level:String,mod:Modifier=Modifier.size(62.dp),desc:String?=id) {
    val description=if(desc==id) {
        val name=g.definitions.items("badges").find {it.str("id")==id}?.str("name") ?: id.title()
        LocalPhrases.current(name)
    } else desc
    val art=g.badgeArt
    val path=Catalogs.badge(id,level)
    if(art==null || path==null) { CarriedBadge(id,level,mod,description);return }
    key(art,path) {
        val turn by art.changes(path).collectAsState()
        val kept=remember(turn) { art.kept(path)?.let(::picture) }
        var seen by remember { mutableStateOf(false) }
        // the served list may come after the view: until it does there is nothing to ask
        val served=Catalogs.icon(g.definitions,id,level)
        if(seen && served!=null)LaunchedEffect(served) { art.ask(served) }
        val box=mod.onGloballyPositioned { if(!seen && !it.boundsInWindow().isEmpty)seen=true }
        if(kept!=null)Image(kept,description,box) else CarriedBadge(id,level,box,description)
    }
}
@Composable fun Badges(g:Game){
    if(ModeBook(g))return
    val tx=LocalPhrases.current
    val all=g.definitions.items("badges")
    val earned=g.badges.items("badges").associateBy {it.str("id")}
    var filter by remember {mutableStateOf("all")}
    var picked by remember {mutableStateOf<JSONObject?>(null)}
    val levels=g.badges.optInt("levels")
    Title(tx(if(levels==1)"Badges · 1 level" else "Badges · {0} levels",levels),33)
    CardBox {
        Choice("",filter,listOf("all","earned","next")){filter=it}
        if(all.isEmpty())Copy(tx("Connect to load badges."))
        all.filter {b->
            val have=earned[b.str("id")]?.str("level").orEmpty()
            filter=="all" || (filter=="earned" && have!="") || (filter=="next" && have !in listOf("one","pro"))
        }.chunked(3).forEach {row->
            Line { repeat(3){i->
                val b=row.getOrNull(i)
                if(b==null)Spacer(Modifier.weight(1f)) else {
                    val id=b.str("id")
                    val level=earned[id]?.str("level").orEmpty()
                    Column(Modifier.weight(1f).woodClick{picked=b},horizontalAlignment=Alignment.CenterHorizontally) {
                        BadgeImage(g,id,level.ifBlank{if(b.child("levels").has("one"))"one" else "beginner"},Modifier.fillMaxWidth().aspectRatio(1f))
                        Text(tx(b.str("name")),fontFamily=Head,fontSize=17.sp,textAlign=TextAlign.Center)
                        Copy(if(level.isEmpty())tx("Locked") else tx.level(level),size=12)
                    }
                }
            }}
        }
    }
    picked?.let {b->
        val id=b.str("id")
        val row=earned[id] ?: obj()
        AlertDialog({picked=null},title={Title(tx(b.str("name")))},text={
            Column(verticalArrangement=gap) {
                Copy(tx(b.str("words")))
                for(level in listOf("one")+ranks) if(b.child("levels").has(level)) {
                    Line {
                        BadgeImage(g,id,level)
                        val had=row.child("earned").has(level)
                        if(level=="one")Copy(if(had)tx.level(level) else tx("Not yet"))
                        else Copy(tx.level(level)+" · "+if(had)tx("Earned") else "${row.optInt("count")} / ${b.child("levels").optInt(level)}")
                    }
                }
            }
        }, confirmButton={Act(tx("Done"),id="done",Modifier,Gold){picked=null}})
    }
}
@Composable private fun Grid(g:Game,list:List<JSONObject>){
    val tx=LocalPhrases.current
    list.chunked(3).forEach {row-> Line {
        repeat(3){i->
            val e=row.getOrNull(i)
            if(e==null)Spacer(Modifier.weight(1f)) else {
                val id=e.str("id")
                Column(Modifier.weight(1f).woodClick{
                    g.selected=e;g.push(Page.EMOTE)
                },horizontalAlignment=Alignment.CenterHorizontally) {
                    Emote(g,e,"collection",false,Modifier.fillMaxWidth())
                    Text(tx(e.str("name")),fontFamily=Head,fontSize=15.sp,textAlign=TextAlign.Center)
                    if(g.page==Page.SHOP)Copy(if(id in g.owned)tx("Owned") else tx.balance(g.price(e)),size=12)
                }
            }
        }
    }}
}
/** An emote as every list has it (the web's `.emote-art`): its bubble fills the tile, and what pops
 *  out of it stops short of the next one's. */
@Composable internal fun EmoteTile(g:Game,e:JSONObject,modifier:Modifier=Modifier)=
    Box(modifier.aspectRatio(164/124f)) {
        Emote(g,e,"collection",false,Modifier.fillMaxSize().graphicsLayer {
            scaleX=1.15f;scaleY=1.15f;translationX=size.width*(.5f-.34146f)*1.15f
        })
    }
/**
 * The emote tray (the web's EmoteBar): the quick eight, four by two on grass over the pitch, then
 * every other emote owned, eight to a page, in the catalog's order. A sideways swipe, the steps
 * under the grid, Page Up and Page Down, or a controller's LB and RB turn the page. One press sends
 * and closes it; a press beside it closes it and is no throw.
 */
@Composable fun EmoteTray(g:Game,modifier:Modifier) {
    val tx=LocalPhrases.current
    val pages=PitchSocial.pickerPages(g.known.map { it.str("id") },g.favorites,g.owned)
    var page by remember { mutableIntStateOf(0) }
    val at=page.coerceIn(0,pages.lastIndex)
    // read at each turn, never captured: the keys, the pad and the swipe keep their first callback
    val current by rememberUpdatedState(pages)
    fun turn(forward:Boolean):Boolean {
        val last=current.lastIndex
        val now=page.coerceIn(0,last)
        val next=(now+if(forward) 1 else -1).coerceIn(0,last)
        if(next==now) return last>0
        page=next; return true
    }
    DisposableEffect(Unit) { g.pickTurn=::turn; onDispose { g.pickTurn=null } }
    val swipe=with(LocalDensity.current) { 36.dp.toPx() }
    BoxWithConstraints(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures(onPress={ g.back() }) }.then(modifier)) {
        // clear of the throw's controls: over them on a phone, across from them on a wide screen
        val wide=maxWidth>maxHeight
        val end=g.onScreen==Page.END
        val place=when {
            end -> Modifier.align(Alignment.Center)
            wide -> Modifier.align(if(g.leftHanded)Alignment.CenterEnd else Alignment.CenterStart).padding(horizontal=14.dp)
            else -> Modifier.align(if(g.leftHanded)Alignment.BottomStart else Alignment.BottomEnd).padding(horizontal=12.dp).padding(bottom=80.dp)
        }
        Column(place.widthIn(max=352.dp).fillMaxWidth().pointerInput(Unit) { detectTapGestures { } }
            .pointerInput(pages.size) {
                var dx=0f
                detectHorizontalDragGestures(onDragStart={ dx=0f },onDragEnd={
                    if(kotlin.math.abs(dx)>=swipe) turn(dx<0)
                }) { change,drag-> dx+=drag;change.consume() }
            }.plateShadow(14,4).outline(Grass,14).padding(11.dp).semantics { paneTitle=tx("Emotes") },
            Arrangement.spacedBy(6.dp)) {
            // as tall as a full page, so a short last one moves nothing
            for(r in 0..1) Row(Modifier.fillMaxWidth(),Arrangement.spacedBy(4.dp)) { for(i in 0..3) {
                val e=pages[at].getOrNull(r*4+i)?.let { id-> g.known.find { it.str("id")==id } }
                if(e==null)Spacer(Modifier.weight(1f).aspectRatio(164/124f)) else {
                    val name=tx(e.str("name"))
                    key(e.str("id")) { EmoteTile(g,e,Modifier.weight(1f).press(id="emote-tile") {g.back();g.sendEmote(e.str("id"))}
                        .clearAndSetSemantics { contentDescription=name;role=Role.Button;onClick {g.back();g.sendEmote(e.str("id"));true} }) }
                }
            } }
            if(pages.size>1) Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                Step("‹",tx("Previous emotes"),"picker-back",at>0) { turn(false) }
                Row(Modifier.weight(1f).semantics(mergeDescendants=true) { contentDescription=tx("Page {0} of {1}",at+1,pages.size) },
                    Arrangement.spacedBy(5.dp,Alignment.CenterHorizontally),Alignment.CenterVertically) {
                    pages.indices.forEach { i-> Box(Modifier.size(7.dp).background(if(i==at) Ink else Color.Transparent,CircleShape).border(1.5.dp,Ink,CircleShape)) }
                }
                Step("›",tx("More emotes"),"picker-next",at<pages.lastIndex) { turn(true) }
            }
        }
    }
}
/** The web's small step under the tray, in a target a finger can hit. */
@Composable private fun Step(mark:String,name:String,id:String,enabled:Boolean,step:()->Unit)=
    Box(Modifier.size(48.dp,40.dp).press(enabled,id,step).clearAndSetSemantics {
        contentDescription=name;role=Role.Button;if(enabled)onClick {step();true} else disabled()
    },Alignment.Center) {
        Box(Modifier.size(36.dp,28.dp).graphicsLayer { alpha=if(enabled)1f else .35f }.outline(Paper,8,2),Alignment.Center) { Title(mark,22) }
    }
/**
 * An emote over the pitch. A watcher's (`spectator`) plays at the crowd's place: in from the
 * screen edge its member's id picks (PitchSocial.crowdSide), the shell mirrored on the left,
 * with a dashed `CROWD · NAME` tag; the others in the middle, as before.
 */
@Composable fun BoxScope.ShowBubble(g:Game,b:Bubble,width:Dp) {
    val tx=LocalPhrases.current
    val e=g.known.find { it.str("id")==b.id } ?: return
    if(b.role!="spectator") { Emote(g,e,b.role,true,Modifier.align(Alignment.Center).width(width)); return }
    val left=PitchSocial.crowdSide(b.member)=="left"
    val slide=remember(b) { androidx.compose.animation.core.Animatable(if(g.reduced) 0f else 1f) }
    LaunchedEffect(b) { if(!g.reduced) slide.animateTo(0f,androidx.compose.animation.core.tween(420)) }
    Column(Modifier.align(if(left) Alignment.CenterStart else Alignment.CenterEnd).width(width)
        .graphicsLayer { translationX=slide.value*size.width*(if(left) -1.1f else 1.1f) },
        horizontalAlignment=if(left) Alignment.Start else Alignment.End) {
        Emote(g,e,"spectator",true,Modifier.fillMaxWidth(),mirror=left)
        val ink=Ink
        val dash=with(LocalDensity.current) { androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(),4.dp.toPx())) }
        Text(tx("CROWD · ")+b.name.ifBlank { tx("Guest") }.uppercase(),Modifier.background(Paper,RoundedCornerShape(5.dp))
            .drawBehind { drawRoundRect(ink,cornerRadius=androidx.compose.ui.geometry.CornerRadius(5.dp.toPx()),
                style=androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx(),pathEffect=dash)) }
            .padding(8.dp,2.dp),fontFamily=Head,fontSize=14.sp,color=Ink,maxLines=1)
    }
}
