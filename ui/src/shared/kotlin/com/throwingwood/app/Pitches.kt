package com.throwingwood.app

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.unit.*
import com.throwingwood.engine.*
import com.throwingwood.pitch.*
import org.json.*

private fun encoded(words:String)=java.net.URLEncoder.encode(words,"UTF-8")
fun Game.listPitches(filter:String="all",q:String="",cursor:String="",location:String="") {
    runTask {
        val result=api.send("pitches/list?filter=$filter&q=${encoded(q)}$location"+if(cursor.isBlank()) "" else "&cursor=${encoded(cursor)}")
        if(cursor.isNotBlank()) result.put("pitches",JSONArray(PitchList.append(pitches.items("pitches"),result.items("pitches"))))
        pitches=result
    }
}
fun Game.findPitch(input:String,filter:String="all",location:String="") {
    val raw=input.trim()
    val id=raw.substringAfterLast("/").substringBefore("?")
    if(id.startsWith("#") || "/t/" in raw) {byTag(id);return}
    if("/p/" in raw) {pitchCard(id.substringBefore("#"));return}
    // Ordinary names can also be syntactically valid codes. Search the directory
    // and only try the code when no name matches.
    runTask {
        val data=api.send("pitches/list?filter=$filter&q=${encoded(raw)}$location")
        pitches=data
        if(data.items("pitches").isEmpty() && Transport.validCode(id.lowercase())) {
            openCode(id.lowercase(),false)
        }
    }
}
/** What the Pitches tab looks for. It stands while a pitch's card is open over the list. */
internal class Finding {
    var query by mutableStateOf("")
    var filter by mutableStateOf("all")
    var coords by mutableStateOf("")
    fun clear() {query="";filter="all";coords=""}
}
/** Pitches as the web has them: a field, three filters and MORE's card with the rest, and a card for each pitch. */
@Composable internal fun PitchesTab(g:Game,wide:Boolean) {
    val tx=LocalPhrases.current
    var query by g.pitchSearch::query
    var filter by g.pitchSearch::filter
    var coords by g.pitchSearch::coords
    fun load(cursor:String=""){g.listPitches(filter,query.trim(),cursor,if(filter=="near")coords else "")}
    fun choose(key:String) {
        filter=key
        if(!g.signed && key in signedFilters)return
        if(key!="near" || coords.isNotBlank() || g.card.has("city") && !g.card.isNull("city"))load()
    }
    // the list asks again by itself while it is open, as the web's; one read further with SHOW 20 MORE stays
    var further by remember {mutableStateOf(false)}
    LaunchedEffect(Unit) {if(g.pitchCards.stale) {g.pitchCards.stale=false;load()}}
    LaunchedEffect(filter,query,coords) {
        further=false
        while(true) {
            kotlinx.coroutines.delay(30_000)
            if(g.page==Page.PITCHES && !g.busy && !further && query.isBlank() && (g.signed || filter !in signedFilters))load()
        }
    }
    TabPage(g,tx("Pitches"),wide,action={Act(tx("New pitch"),"new-pitch",Modifier,if(wide)Gold else LocalSkin.current.field) {g.newPitch()}}) {
        val find:@Composable (Modifier)->Unit={modifier->
            InkField(query,tx("Name, code or #tag"),modifier,tx("Name, code or #tag"),find=true,done={g.findPitch(query,filter,if(filter=="near")coords else "")}) {query=it.take(40)}
        }
        val sort:@Composable (Modifier)->Unit={modifier->
            Row(modifier,Arrangement.spacedBy(10.dp),Alignment.CenterVertically) {
                Segments(listOf("all","playing","yours"),filter,Modifier.weight(1f),head=true) {choose(it)}
                val more=tx("More filters")
                val on=moreFilters.any {it.first==filter}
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
                    Text(tx("More").uppercase(),fontFamily=Head,fontSize=17.sp,color=if(on)Paper else Ink)
                }
            }
        }
        if(wide)Row(Modifier.fillMaxWidth(),Arrangement.spacedBy(16.dp),Alignment.CenterVertically) {find(Modifier.weight(1f));sort(Modifier.weight(1f))}
        else {find(Modifier);sort(Modifier.fillMaxWidth())}
        val ask=!g.signed && filter in signedFilters
        if(filter=="near") Nearby(g){coords="&lat=${it.num("lat")}&lon=${it.num("lon")}";load()}
        val rows=if(ask)emptyList() else g.pitches.items("pitches").filter {Transport.validCode(it.str("code"))}
        val cards=buildList<@Composable (Modifier)->Unit> {
            if(filter=="all" && query.isEmpty())add {modifier->
                PitchRow(g.backyard.scene,tx("Backyard"),g.sceneName(g.backyard.scene)+tx(" · you vs ")+tx.bot(g.backyard.b.first()),tx("PLAY"),wide,modifier) {g.play()}
            }
            for(p in rows)add {modifier->
                val scene=p.str("scene","day")
                val line=listOfNotNull(g.sceneName(scene),"PIN".takeIf{p.optBoolean("pin")},tx("House").takeIf{p.optBoolean("house")},
                    tx(p.str("level").title()).ifEmpty{null},if(p.optInt("players")>0)tx("{0} playing",p.optInt("players")) else null).joinToString(" · ")
                val action=directoryAction(p)
                fun enter(watch:Boolean) {
                    g.detail=p
                    if(!p.isNull("variant")) {
                        val mode=KubbMode.of(p.str("variant"),p.str("game"))
                        if(mode==null)g.error=ModePitch.UPDATE else g.enterBaseball(p,watch,mode=mode)
                    } else g.join(p.str("code"),watch)
                }
                val open={ if(p.optBoolean("house")) enter(false) else g.pitchCard(p.str("code")) }
                PitchRow(scene,p.label(tx),line,if(action==PitchList.OPEN)null else tx(action),wide,modifier,open,
                    if(p.optInt("games")==0)tx("no games yet") else tx.games(p.optInt("games"))) {
                    if(action==PitchList.OPEN) open() else enter(action=="WATCH")
                }
            }
        }
        if(ask) {
            Copy(tx(when(filter){"yours"->"Sign in to keep pitches.";"following"->"Sign in to follow pitches.";else->"Sign in to see where you played."}),size=17)
            Act(tx("Sign in"),"sign-in",Modifier.widthIn(min=180.dp),Gold) {g.push(Page.ACCOUNT)}
        } else if(rows.isEmpty() && !g.busy) Copy(tx("No pitches found."),color=Muted)
        Cells(cards,if(wide)4 else 1,14.dp,10.dp,even=wide) {card,modifier->card(modifier)}
        if(!ask && g.pitches.str("next")!="") Act(tx("Show 20 more"),id="more"){further=true;load(g.pitches.str("next"))}
        Row(Modifier.fillMaxWidth().padding(top=16.dp),Arrangement.spacedBy(16.dp),Alignment.CenterVertically) {
            if(g.signed)Quiet(tx("Your games"),"your-games") {g.openGames()}
            // a controller has no keyboard for the search: it spells the code
            if(g.controls.glyphs!=null)Quiet(tx("Join by code"),"join-by-code") {g.show(tx("Join by code"),tx("Join by code")) {SpelledCode(g)}}
            Spacer(Modifier.weight(1f))
            VersionLine(g)
        }
    }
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
private val signedFilters=setOf("yours","following","played")
private val moreFilters=listOf("need" to "Need players","following" to "Following","played" to "Played on","house" to "House","near" to "Near me","new" to "New")
// The iPhone directory separates the row (pitch card) from its live action.
// A House is a socket lobby without a corresponding pitch card.
fun directoryAction(p:JSONObject)=PitchList.action(p)
/** One pitch: its scene, its name and what is there, and the way in; [action] null opens its card, as the whole row does. */
@Composable fun PitchRow(scene:String,title:String,line:String,action:String?,wide:Boolean=false,modifier:Modifier=Modifier,open:(()->Unit)?=null,played:String="",tap:()->Unit) {
    val go:@Composable ()->Unit={
        if(action==null)Drawing(listOf("M9 18l6-6-6-6"),26.dp)
        else Box(Modifier.heightIn(min=48.dp).woodClick(onClick=tap),Alignment.Center) {
            Box(Modifier.outline(LocalSkin.current.header,6,2).padding(10.dp,7.dp)) {Text(action.uppercase(),fontFamily=Head,fontSize=17.sp,color=Ink)}
        }
    }
    val card=modifier.fillMaxWidth().woodClick(onClick=open ?: tap)
    if(wide)Column(card.plateShadow(8,3).outline(LocalSkin.current.field,8,2).padding(10.dp),Arrangement.spacedBy(6.dp)) {
        SceneArt(scene,Modifier.fillMaxWidth().aspectRatio(2f).outline(Mint,6,2))
        Heading(title,20)
        Column(Modifier.weight(1f),Arrangement.spacedBy(2.dp)) {Copy(line,size=14);if(played.isNotEmpty())Copy(played,color=Muted,size=14)}
        Box(Modifier.align(Alignment.End)) {go()}
    } else Row(card.outline(LocalSkin.current.field,8,2).padding(10.dp,8.dp),Arrangement.spacedBy(12.dp),Alignment.CenterVertically) {
        SceneArt(scene,Modifier.size(50.dp).outline(Mint,6,2))
        Column(Modifier.weight(1f)){Heading(title,20);Copy(line,color=Muted,size=14)}
        go()
    }
}
