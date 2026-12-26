package com.throwingwood.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.unit.*
import com.throwingwood.engine.*
import com.throwingwood.pitch.*
import kotlinx.coroutines.CancellationException
import org.json.*

private fun encoded(words:String)=java.net.URLEncoder.encode(words,"UTF-8")
/** A list's address. By scene is every pitch with that scene, as the web's listQuery. The house pitch at the
 *  Backyard bot's level comes first: Beginner's for someone new. */
private fun Game.listed(filter:String,q:String,more:String)=
    "pitches/list?filter=${if(filter=="scene")"all" else filter}&q=${encoded(q)}&level=${backyard.b.first().takeIf {it in ranks} ?: "club"}$more"
/** [more] is what the filter adds: a place, or a scene. */
fun Game.listPitches(filter:String="all",q:String="",cursor:String="",more:String="",quiet:Boolean=false) {
    val n=++pitchSearch.asks
    runTask(!quiet) {
        val result=try {api.send(listed(filter,q,more)+if(cursor.isBlank()) "" else "&cursor=${encoded(cursor)}")}
            catch(e:CancellationException) {throw e} catch(e:Exception) {
                Network.look()
                if(!Network.online)return@runTask
                // with no list to leave standing, the page itself says so and tries again
                if(pitches.has("pitches"))throw e
                if(n==pitchSearch.asks)pitchSearch.failed=true
                return@runTask
            }
        pitchSearch.failed=false
        Network.online=true
        settingsIfMissing();findAccount()
        // a slower answer to an older question says nothing
        if(n!=pitchSearch.asks)return@runTask
        if(cursor.isNotBlank()) result.put("pitches",JSONArray(PitchList.append(pitches.items("pitches"),result.items("pitches"))))
        pitches=result.put("asked",q)
    }
}
fun Game.watch(r:JSONObject) {
    if(!r.has("start") && !r.has("setup")){error="Replay unavailable.";return}
    replayLocal(r.put("names","check"))
}
fun Game.findPitch(input:String,filter:String="all",more:String="") {
    val raw=input.trim()
    val id=raw.substringAfterLast("/").substringBefore("?")
    if(id.startsWith("#") || "/t/" in raw) {byTag(id);return}
    if("/p/" in raw) {
        // one game's link (#3) plays that match back; a friend's goes in, to watch when it says so
        val code=id.substringBefore("#").lowercase()
        val n=raw.substringAfter("#","").toIntOrNull()
        if(!Transport.validCode(code))pitchCard(code)
        else if(n==null)runTask {if(!openCode(code,"observe=1" in raw))pitchCard(code)} // from before 3.0: no record
        else runTask {
            try {watch(api.replay(code,n,"any").child("replay"))} catch(_:com.throwingwood.engine.EngineException) {error=NO_REPLAY_HERE} catch(_:com.throwingwood.engine.NotCarried) {error=EngineWords.OLD_REPLAY}
        }
        return
    }
    // Ordinary names can also be syntactically valid codes. Search the directory
    // and only try the code when no name matches.
    val n=++pitchSearch.asks
    pitchSearch.sent=raw
    runTask {
        val data=try {api.send(listed(filter,raw,more))} finally {if(n==pitchSearch.asks)pitchSearch.sent=null}
        if(n!=pitchSearch.asks)return@runTask
        pitches=data.put("asked",raw)
        if(data.items("pitches").isEmpty() && Transport.validCode(id.lowercase()) && !openCode(id.lowercase()))pitchSearch.missing=raw
    }
}
private const val NO_CODE="No pitch with that code. Check the letters, or paste the whole link."
/** What the Pitches tab looks for. It stands while a pitch's card is open over the list. */
internal class Finding {
    var query by mutableStateOf("")
    var filter by mutableStateOf("all")
    var coords by mutableStateOf("")
    /** How many times the list was asked for: only the last question's answer is shown. */
    var asks=0
    /** What was sent with the key and has no answer yet: the search as it is typed leaves that one alone. */
    var sent:String?=null
    /** The code typed that no pitch has: the list says so while it stands in the field. */
    var missing by mutableStateOf("")
    /** The list could not be read and none came before it. */
    var failed by mutableStateOf(false)
    /** The tile picked under By scene. */
    var scene by mutableStateOf("")
    /** What the filter adds to the list's address. */
    val more get()=when {filter=="near" -> coords;filter=="scene" && scene!="" -> "&scene=$scene";else -> ""}
    /** By scene before a tile is picked: there is nothing to ask yet. */
    val open get()=filter=="scene" && scene==""
    fun clear() {query="";filter="all";coords="";scene=""}
}
/** Pitches as the web has them: a field, three filters and MORE's card with the rest, and a card for each pitch. */
@Composable internal fun PitchesTab(g:Game,wide:Boolean) {
    val tx=LocalPhrases.current
    var query by g.pitchSearch::query
    var filter by g.pitchSearch::filter
    var coords by g.pitchSearch::coords
    val search=g.pitchSearch
    fun load(cursor:String=""){if(!search.open)g.listPitches(filter,query.trim(),cursor,search.more)}
    fun choose(key:String) {
        filter=key
        if(!g.signed && key in signedFilters)return
        if(key!="near" || coords.isNotBlank() || g.card.has("city") && !g.card.isNull("city"))load()
    }
    // the list asks again by itself while it is open, as the web's; one read further with SHOW 20 MORE stays
    var further by remember {mutableStateOf(false)}
    LaunchedEffect(Unit) {if(g.pitchCards.stale) {g.pitchCards.stale=false;load()}}
    // the network came back: the list is asked for again at once
    var away by remember {mutableStateOf(!Network.online)}
    LaunchedEffect(Network.online) {if(Network.online && away)load();away=!Network.online}
    val offline=!Network.online
    // the list follows the words as they are typed; a tag or a link waits for the key
    LaunchedEffect(query) {
        kotlinx.coroutines.delay(300)
        val words=query.trim().let {if(it.startsWith("#") || "/p/" in it || "/t/" in it)"" else it}
        if(g.pitches.has("asked") && words!=g.pitches.str("asked") && words!=g.pitchSearch.sent && !search.open && (g.signed || filter !in signedFilters))g.listPitches(filter,words,more=search.more,quiet=true)
    }
    LaunchedEffect(filter,query,coords,search.scene) {
        further=false
        while(true) {
            kotlinx.coroutines.delay(30_000)
            if(g.page==Page.PITCHES && !g.busy && !further && query.isBlank() && (g.signed || filter !in signedFilters))load()
        }
    }
    TabPage(g,tx("Pitches"),wide,action={Act(tx("New pitch"),"new-pitch",Modifier,if(wide)Gold else LocalSkin.current.field) {g.newPitch()}}) {
        val find:@Composable (Modifier)->Unit={modifier->
            InkField(query,tx("Name, code or #tag"),modifier,tx("Name, code or #tag"),find=true,done={if(!search.open)g.findPitch(query,filter,search.more)}) {query=it.take(40)}
        }
        val sort:@Composable (Modifier)->Unit={modifier->
            Row(modifier,Arrangement.spacedBy(10.dp),Alignment.CenterVertically) {
                Segments(listOf("all","playing","yours"),filter,Modifier.weight(1f),head=true) {choose(it)}
                val more=tx("More filters")
                // MORE reads the filter picked from its card, as the web's
                val chosen=moreFilters.firstOrNull {it.first==filter}
                val on=chosen!=null
                Box(Modifier.heightIn(min=48.dp).press(id="more-filters") {
                    g.show(more,more) {
                        FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                            for((key,name) in moreFilters)Box(Modifier.heightIn(min=48.dp).press(id="filter-$key") {g.over=null;choose(key)}
                                .outline(if(key==filter)Ink else LocalSkin.current.field,24).padding(14.dp,8.dp),Alignment.Center) {
                                Strong(tx(name),color=if(key==filter)Paper else Ink)
                            }
                        }
                    }
                }.outline(if(on)Ink else LocalSkin.current.field,6).padding(12.dp,8.dp),Alignment.Center) {
                    Text(tx(chosen?.second ?: "More").uppercase(),fontFamily=Head,fontSize=17.sp,color=if(on)Paper else Ink)
                }
            }
        }
        val faint=if(offline)Modifier.alpha(.45f) else Modifier
        if(wide)Row(faint.fillMaxWidth(),Arrangement.spacedBy(16.dp),Alignment.CenterVertically) {find(Modifier.weight(1f));sort(Modifier.width(392.dp))}
        else {find(faint);sort(faint.fillMaxWidth())}
        val ask=!g.signed && filter in signedFilters
        if(filter=="near") Nearby(g){coords="&lat=${it.num("lat")}&lon=${it.num("lon")}";load()}
        if(filter=="scene")ScenesToFind(g,search.scene,wide) {search.scene=it;load()}
        val rows=if(ask || offline || search.open)emptyList() else g.pitches.items("pitches").filter {Transport.validCode(it.str("code"))}
        val cards=buildList<@Composable (Modifier)->Unit> {
            if(filter=="all" && query.isEmpty())add {modifier->
                PitchRow(g.backyard.scene,tx("Backyard"),g.sceneName(g.backyard.scene)+tx(" · you vs ")+tx.bot(g.backyard.b.first()),tx("PLAY"),wide,modifier) {g.play()}
            }
            val house=if(rows.isEmpty() && !ask && !offline && !search.open)PitchRowWords.house(g.pitches) else emptyList()
            for(p in rows+house)add {modifier->
                val scene=p.str("scene","day")
                val line=PitchRowWords.line(p,g.sceneName(scene),tx,filter)
                val action=directoryAction(p)
                fun enter(watch:Boolean) {
                    g.detail=p
                    if(!p.isNull("variant")) {
                        val mode=KubbMode.of(p.str("variant"),p.str("game"))
                        if(mode==null)g.error=ModePitch.UPDATE else g.enterBaseball(p,watch,mode=mode)
                    } else g.join(p.str("code"),watch)
                }
                val open={ if(p.optBoolean("house")) enter(false) else g.pitchCard(p.str("code")) }
                PitchRow(scene,p.label(tx),line.joinToString(" · "),if(action==PitchList.OPEN)null else tx(action),wide,modifier,open,
                    PitchRowWords.facts(p,line,tx).joinToString(" · "),PitchRowWords.badge(p,tx),tag=p.str("name")=="" && p.str("tag")!="") {
                    if(action==PitchList.OPEN) open() else enter(action=="WATCH")
                }
            }
        }
        if(ask && !offline) {
            Copy(tx(when(filter){"yours"->"Sign in to keep pitches.";"following"->"Sign in to follow pitches.";else->"Sign in to see where you played."}),size=17)
            Act(tx("Sign in"),"sign-in",Modifier.widthIn(min=180.dp),Gold) {g.push(Page.ACCOUNT)}
        } else if(rows.isEmpty() && !offline && !search.open && g.pitches.has("pitches")) {
            // why first, then the house's pitches the api sends to fill it
            val asked=g.pitches.str("asked")
            val code=madeCode(asked)
            val gone=asked!="" && asked==search.missing
            val (why,then)=if(gone)tx(NO_CODE) to ""
                else if(code!=null)tx("Pitch {0}",code.uppercase()) to ""
                else if(asked!="")tx("No pitch called \"{0}\".",asked) to "A pitch with a PIN opens from its link. Ask its maker."
                else if(filter=="scene")tx("No {0} pitches right now.",g.sceneName(search.scene)) to ""
                else (emptyLines[filter] ?: ("No pitches right now." to "")).let {(a,b)->tx(a) to b}
            Column(Modifier.padding(vertical=10.dp),Arrangement.spacedBy(4.dp)) {
                Heading(why,22)
                if(then!="")Copy(tx(then),color=Muted,size=15)
                if(code!=null && !gone)Act(tx("JOIN"),"code-join",Modifier.padding(top=6.dp),Gold,!g.busy) {g.findPitch(code,filter,search.more)}
                if(filter=="yours" && asked=="")Act(tx("New pitch"),"empty-new",Modifier.padding(top=6.dp)) {g.newPitch()}
            }
        }
        Cells(cards,if(wide)4 else 1,14.dp,10.dp,even=wide) {card,modifier->card(modifier)}
        // under the Backyard, which still plays
        if(offline)NoList(tx("No signal."),tx("The other pitches come back when you are online."),!g.busy) {load()}
        else if(!ask && search.failed && !g.pitches.has("pitches") && !search.open)NoList(tx("Can't reach the pitches right now."),tx("Your Backyard still works."),!g.busy) {load()}
        if(!ask && !offline && g.pitches.str("next")!="") Act(tx("Show 20 more"),id="more"){further=true;load(g.pitches.str("next"))}
        else if(!ask && rows.isNotEmpty())countLine(tx,filter,g.pitches.str("asked"),if(g.pitches.isNull("total"))rows.size else g.pitches.optInt("total"))?.let {Copy(it,color=Muted,size=14)}
        Row(Modifier.fillMaxWidth().padding(top=16.dp),Arrangement.spacedBy(16.dp),Alignment.CenterVertically) {
            if(g.signed || g.guestHere)Quiet(tx("Your games"),"your-games") {g.openGames()}
            // a controller has no keyboard for the search: it spells the code
            if(g.controls.glyphs!=null)Quiet(tx("Join by code"),"join-by-code") {g.show(tx("Join by code"),tx("Join by code")) {SpelledCode(g)}}
            Spacer(Modifier.weight(1f))
            VersionLine(g)
        }
    }
}
@Composable private fun NoList(why:String,then:String,enabled:Boolean,again:()->Unit)=Column(Modifier.padding(vertical=10.dp),Arrangement.spacedBy(4.dp)) {
    Heading(why,22)
    Copy(then,color=Muted,size=15)
    Act(LocalPhrases.current("Try again"),"pitches-retry",Modifier.padding(top=6.dp),enabled=enabled,onTap=again)
}
/** A pitch's code, spelled letter by letter. */
@Composable private fun SpelledCode(g:Game) {
    val tx=LocalPhrases.current
    var code by remember {mutableStateOf("")}
    fun go(watch:Boolean) {g.over=null;g.runTask {g.openInvitation(code,watch)}}
    Strong(code.uppercase().ifEmpty {tx("Enter a pitch code")})
    for(row in "23456789abcdefghjkmnpqrstuvwxyz".chunked(8))Line {
        for(key in row)Act("$key","letter-$key",Modifier.weight(1f),enabled=!g.busy) {if(code.length<24)code+=key}
    }
    Line {
        Quiet(tx("Delete"),"letter-delete") {code=code.dropLast(1)}
        Act(tx("Watch"),"watch",Modifier.weight(1f),enabled=!g.busy && Transport.validCode(code)) {go(true)}
        Act(tx("Join"),"join",Modifier.weight(1f),Gold,!g.busy && Transport.validCode(code)) {go(false)}
    }
}
/** A friend's code typed in whole, twelve letters and digits as the api makes them: the pitch the list
 * offers to open (the web's madeCode). "Sunny Bay" could be a code and is likelier a name. */
fun madeCode(text:String)=text.replace(Regex("[\\s-]+"),"").lowercase()
    .takeIf {it.length==12 && it.any(Char::isDigit) && Transport.validCode(it)}
private val signedFilters=setOf("yours","following","played")
private val moreFilters=listOf("need" to "Need players","following" to "Following","played" to "Played on","house" to "House","near" to "Near me","new" to "New","scene" to "By scene")
/** What a filter with nothing in it says, and the line under that (the web's emptyWords). */
private val emptyLines=mapOf(
    "playing" to ("Nobody is playing right now." to "A house pitch always has a seat."),
    "need" to ("No open seats right now." to "A house pitch always has one."),
    "yours" to ("No pitches yet." to "Pitches you make show here."),
    "following" to ("No pitches you follow yet." to "Follow a pitch from its card and it shows here."),
    "played" to ("No pitches played on yet." to "Play a game signed in and its pitch shows here."),
    "near" to ("No pitches near you yet." to "Make one with New pitch and pick Nearby."),
    "new" to ("No new pitches right now." to ""),"house" to ("No house pitches right now." to ""))
/** Under a whole filtered list: "3 pitches you follow." (the web's countWords). */
private fun countLine(tx:Phrases,filter:String,asked:String,n:Int):String? {
    fun say(one:String,many:String)=if(n==1)tx(one) else tx(many,n)
    return when {
        n<1 -> null
        asked!="" -> say("1 pitch.","{0} pitches.")
        filter=="all" -> null
        filter=="following" -> say("1 pitch you follow.","{0} pitches you follow.")
        filter=="yours" -> say("1 pitch you made.","{0} pitches you made.")
        filter=="played" -> say("1 pitch you played on.","{0} pitches you played on.")
        else -> say("1 pitch.","{0} pitches.")
    }
}
/** By scene: the nine as tiles, one press picks. */
@Composable private fun ScenesToFind(g:Game,picked:String,wide:Boolean,select:(String)->Unit) {
    val across=if(wide)9 else 3
    val gold=Gold
    Column(Modifier.fillMaxWidth(),Arrangement.spacedBy(8.dp)) {
        for(row in g.scenes.chunked(across))Row(Modifier.fillMaxWidth(),Arrangement.spacedBy(8.dp)) {
            for(scene in row) {
                val id=scene.str("id")
                val on=id==picked
                Column(Modifier.weight(1f).semantics {selected=on}.press(id="find-scene-$id") {select(id)},Arrangement.spacedBy(4.dp)) {
                    SceneArt(id,Modifier.fillMaxWidth().aspectRatio(88f/56).drawBehind {
                        if(on) {
                            val out=3.5.dp.toPx()
                            drawRoundRect(gold,Offset(-out,-out),Size(size.width+2*out,size.height+2*out),CornerRadius(9.dp.toPx()),Stroke(3.dp.toPx()))
                        }
                    }.outline(Mint,6,2))
                    Strong(LocalPhrases.current(scene.str("name")),size=14)
                }
            }
            repeat(across-row.size) {Spacer(Modifier.weight(1f))}
        }
    }
}
// The iPhone directory separates the row (pitch card) from its live action.
// A House is a socket lobby without a corresponding pitch card.
fun directoryAction(p:JSONObject)=PitchList.action(p)
/** One pitch: its scene, its name and what is there, and the way in; [action] null opens its card, as the whole row does.
 * A wide screen's card says more: [facts], and a [badge] over its picture while someone is on (true during a game). */
@Composable fun PitchRow(scene:String,title:String,line:String,action:String?,wide:Boolean=false,modifier:Modifier=Modifier,open:(()->Unit)?=null,
    facts:String="",badge:Pair<String,Boolean>?=null,tag:Boolean=false,tap:()->Unit) {
    val go:@Composable ()->Unit={
        if(action==null)Drawing(listOf("M9 18l6-6-6-6"),26.dp)
        else Box(Modifier.heightIn(min=48.dp).woodClick(onClick=tap),Alignment.Center) {
            Box(Modifier.outline(LocalSkin.current.header,6,2).padding(10.dp,7.dp)) {Text(action.uppercase(),fontFamily=Head,fontSize=17.sp,color=Ink)}
        }
    }
    // a pitch with no name goes by its tag, in the tag's box
    val name:@Composable ()->Unit={
        if(tag)Text(title,Modifier.outline(LocalSkin.current.field,6,2).padding(7.dp,4.dp),fontFamily=FontFamily.Monospace,fontWeight=FontWeight.Bold,fontSize=16.sp,lineHeight=18.sp,color=Ink)
        else Heading(title,20)
    }
    val card=modifier.fillMaxWidth().woodClick(onClick=open ?: tap)
    if(wide)Column(card.plateShadow(8,3).outline(LocalSkin.current.field,8,2).padding(10.dp),Arrangement.spacedBy(6.dp)) {
        Box {
            SceneArt(scene,Modifier.fillMaxWidth().aspectRatio(2f).outline(Mint,6,2))
            if(badge!=null)Row(Modifier.padding(8.dp).outline(if(badge.second)Gold else Paper,16,2).padding(9.dp,3.dp),Arrangement.spacedBy(6.dp),Alignment.CenterVertically) {
                if(badge.second)Box(Modifier.size(8.dp).background(Color(0xffc8321e),CircleShape))
                Text(badge.first.uppercase(),fontFamily=Head,fontSize=15.sp,color=Ink)
            }
        }
        name()
        Column(Modifier.weight(1f),Arrangement.spacedBy(2.dp)) {Copy(line,size=14);if(facts.isNotEmpty())Copy(facts,color=Muted,size=14)}
        Box(Modifier.align(Alignment.End)) {go()}
    } else Row(card.outline(LocalSkin.current.field,8,2).padding(10.dp,8.dp),Arrangement.spacedBy(12.dp),Alignment.CenterVertically) {
        SceneArt(scene,Modifier.size(50.dp).outline(Mint,6,2))
        Column(Modifier.weight(1f),Arrangement.spacedBy(if(tag)3.dp else 0.dp)){name();Copy(line,color=Muted,size=14)}
        go()
    }
}
