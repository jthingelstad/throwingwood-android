package com.throwingwood.app

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import com.throwingwood.engine.*
import com.throwingwood.pitch.*
import kotlinx.coroutines.CancellationException
import org.json.JSONObject
import java.time.*
import java.time.format.DateTimeFormatter
import kotlin.math.*

// The Badges tab, as the web's (src/ui/look/badges.jsx, src/ui/badges-board.js).

/** One badge and how far this player is. [level] counts the [steps] had; [count] is null for a
 *  [best] badge with no best yet. [source] is a game mode's own row, or null for one of Kubb's. */
data class BadgeRow(val id:String,val name:String,val words:String,val steps:List<String>,val levels:JSONObject,
                    val count:Int?,val level:Int,val earned:JSONObject,val best:Boolean=false,val source:JSONObject?=null) {
    val next get()=steps.getOrNull(level)
    private fun limit(step:String?)=step?.let {if(levels.has(it))levels.optInt(it) else null}
    val at get()=limit(next)
    val from get()=limit(steps.getOrNull(level-1)) ?: 0
    /** How far along the way to the next level, 0 to 100. */
    val pct:Int get() {
        val to=at
        if(next==null)return 100
        if(steps.size==1 || to==null || count==null || best && level==0)return 0
        return (100.0*(if(best)from-count else count-from)/max(1,if(best)from-to else to-from)).roundToInt().coerceIn(0,100)
    }
}
data class BadgeGroup(val id:String,val name:String,val variant:String,val badges:List<BadgeRow>)

/** Kubb's badges from the catalog and the account's answer. A level once shown never goes. */
fun badgeRows(list:JSONObject,mine:JSONObject):List<BadgeRow> {
    val have=mine.items("badges").associateBy {it.str("id")}
    return list.items("badges").map {d->
        val levels=d.child("levels")
        val steps=(listOf("one")+ranks).filter(levels::has).ifEmpty {ranks}
        val row=have[d.str("id")] ?: obj()
        val count=row.optInt("count")
        BadgeRow(d.str("id"),d.str("name"),d.str("words"),steps,levels,count,
            max(steps.indexOf(row.str("level"))+1,steps.count {levels.has(it) && count>=levels.optInt(it)}),row.child("earned"))
    }
}
/** The modes' badges by group, for the modes this player has. */
internal fun modeBadgeGroups(list:JSONObject,access:Set<String>):List<BadgeGroup> {
    val rows=list.items("badges").groupBy {it.str("group")}
    return ModeLedger.groups(list,access).map {group->
        BadgeGroup(group.str("id"),group.str("name"),group.str("variant"),rows[group.str("id")].orEmpty().map {b->
            val levels=b.child("levels")
            val steps=(listOf("one")+ranks).filter {levels.optInt(it)>0}.ifEmpty {ranks}
            BadgeRow(b.str("id"),b.str("name"),b.str("words"),steps,levels,
                if(b.optBoolean("best") && (b.isNull("count") || !b.has("count")))null else b.optInt("count"),
                steps.indexOf(b.str("level"))+1,b.child("earned"),b.optBoolean("best"),b)
        })
    }.filter {it.badges.isNotEmpty()}
}
/** The newest level first. */
fun newestBadges(rows:List<BadgeRow>)=rows.filter {it.level>0}
    .sortedWith(compareByDescending<BadgeRow> {b->b.earned.keys().asSequence().maxOfOrNull {seconds(b.earned.optLong(it))} ?: 0}.thenByDescending {it.level})
/** The nearest its next level first, those with one level last. */
fun nextBadges(rows:List<BadgeRow>)=rows.filter {it.next!=null}.sortedWith(compareByDescending<BadgeRow> {it.steps.size>1}.thenByDescending {it.pct})
/** The page's order: what was won last, what is nearest, the rest. */
fun badgeOrder(rows:List<BadgeRow>)=(newestBadges(rows)+nextBadges(rows)+rows).distinctBy {it.id}
/** The api kept some times in milliseconds once. */
private fun seconds(at:Long)=if(at>100_000_000_000)at/1000 else at

private fun levelWord(b:BadgeRow,tx:Phrases)=if(b.level>0)tx.level(b.steps[b.level-1]) else tx("Not yet")
/** The line under a badge on the page. */
fun badgeLine(b:BadgeRow,tx:Phrases):String {
    if(b.best) {
        val best=tx("Best {0}",tx.count(b.count ?: return tx("Not yet")))
        return if(b.level>0)levelWord(b,tx)+" · "+best else best
    }
    val at=b.at
    val way=if(b.steps.size>1 && at!=null && (b.count ?: 0)>0)tx("{0} of {1}",tx.count(b.count ?: 0),tx.count(at)) else null
    return if(b.level>0)listOfNotNull(levelWord(b,tx),way).joinToString(" · ") else way ?: tx("Not yet")
}
/** The line on the Next card: the way to its next level, or what it is for. */
fun badgeWay(b:BadgeRow,tx:Phrases):String {
    val next=b.next ?: return tx(b.words)
    val at=b.at
    if(b.steps.size==1 || at==null)return tx(b.words)
    if(!b.best)return tx("{0} of {1} to {2}",tx.count(b.count ?: 0),tx.count(at),tx.level(next))
    val way=tx("{0} or fewer to {1}",tx.count(at),tx.level(next))
    return if(b.count==null)way else tx("Best {0}",tx.count(b.count))+" · "+way
}

/** A badge's coin; one not had yet is grey. */
@Composable internal fun Coin(g:Game,b:BadgeRow,size:Dp,level:String=b.steps[max(0,b.level-1)],had:Boolean=b.level>0,grey:Float=.35f) {
    val look=Modifier.size(size).then(if(had)Modifier else Modifier.toned(0f,grey))
    if(b.source!=null)Box(look) {ModeCoin(g,b.source,level,size)} else BadgeImage(g,b.id,level,look,null)
}

@Composable internal fun BadgesPage(g:Game,wide:Boolean,modifier:Modifier=Modifier) {
    val tx=LocalPhrases.current
    val rows=badgeRows(g.definitions,g.badges)
    val access=g.badgeAccess()
    val owner=g.accountId
    val modes by produceState<JSONObject?>(null,owner,access) {
        value=null
        if(access.isNotEmpty())try {
            val fresh=g.api.send("account/badges?variant=any")
            if(owner==g.accountId)value=fresh
        } catch(e:CancellationException) {throw e} catch(_:Exception) { /* Kubb's stand without them */ }
    }
    val groups=modes?.let {modeBadgeGroups(it,access)}.orEmpty()
    val first=g.homeMode.id
    val (picked,rest)=groups.partition {g.homeMode!=HomeMode.KUBB && it.variant==first}
    val count=tx("{0} of {1}",rows.count {it.level>0},rows.size)
    TabPage(g,tx("Badges"),wide,modifier,action={
        if(picked.isEmpty() && rows.isNotEmpty())PopTitle(count,26,Modifier.width(IntrinsicSize.Max))
    }) {
        for((i,group) in picked.withIndex()) {if(i>0)PartRule();BadgePart(g,group,wide)}
        if(picked.isNotEmpty()) {PartRule();PartHead("Kubb",count)}
        if(rows.isEmpty())Copy(tx("Connect to load badges.")) else {
            nextBadges(rows).firstOrNull()?.let {NextBadge(g,it)}
            if(g.badges.has("badges") && rows.none {it.level>0})Copy(tx("No badges yet. Win a game to earn your first one."),color=Muted)
            BadgeGrid(g,badgeOrder(rows),wide)
        }
        for(group in rest) {PartRule();BadgePart(g,group,wide)}
    }
}
/** The rule over each group after the first (the web's lk-badge-group). */
@Composable private fun PartRule()=HorizontalDivider(thickness=2.dp,color=Ink.copy(alpha=.2f))
@Composable private fun BadgePart(g:Game,group:BadgeGroup,wide:Boolean) {
    val tx=LocalPhrases.current
    PartHead(tx(group.name),tx("{0} of {1}",group.badges.count {it.level>0},group.badges.size))
    BadgeGrid(g,group.badges,wide)
}
@Composable private fun NextBadge(g:Game,b:BadgeRow) {
    val tx=LocalPhrases.current
    val next=b.next ?: return
    Row(Modifier.widthIn(max=420.dp).fillMaxWidth().plateShadow(12,3).outline(LocalSkin.current.field,12).padding(14.dp,12.dp),
        Arrangement.spacedBy(12.dp),Alignment.CenterVertically) {
        val had=b.level>0
        val ink=Ink.copy(alpha=.6f) // as faint as the coin it rings
        Box(Modifier.drawBehind {
            if(!had)drawCircle(ink,size.minDimension/2+2.5.dp.toPx(),style=Stroke(3.dp.toPx(),pathEffect=PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(),4.dp.toPx()))))
        }) {Coin(g,b,64.dp,grey=.6f)}
        Column(Modifier.weight(1f),Arrangement.spacedBy(6.dp)) {
            Heading(if(b.steps.size>1)tx("Next: {0} · {1}",tx(b.name),tx.level(next)) else tx("Next: {0}",tx(b.name)),20)
            if(b.steps.size>1) {
                val round=RoundedCornerShape(7.dp)
                Box(Modifier.fillMaxWidth().height(14.dp).clip(round).background(Paper).border(2.dp,Ink,round).padding(2.dp)) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(b.pct/100f).background(Grass,round))
                }
            }
            Copy(badgeWay(b,tx),color=Muted,size=14)
        }
    }
}
@Composable private fun BadgeGrid(g:Game,rows:List<BadgeRow>,wide:Boolean) {
    val tx=LocalPhrases.current
    Cells(rows,if(wide)6 else 3,if(wide)12.dp else 10.dp,if(wide)12.dp else 16.dp,even=true) {b,cell->
        val name=tx(b.name)
        val said="$name, ${levelWord(b,tx)}"
        Column(cell.press(id="badge") {g.badgeCard(b)}.clearAndSetSemantics {
            contentDescription=said;role=Role.Button;onClick {g.badgeCard(b);true}
        }.then(if(wide)(if(b.level>0)Modifier.outline(LocalSkin.current.field,10,2)
                else Modifier.border(2.dp,Ink.copy(.35f),RoundedCornerShape(10.dp))).padding(6.dp,12.dp) else Modifier.padding(vertical=2.dp)),
            Arrangement.spacedBy(4.dp),Alignment.CenterHorizontally) {
            Coin(g,b,84.dp)
            Heading(name,17,align=TextAlign.Center)
            Text13(badgeLine(b,tx))
        }
    }
}
@Composable private fun Text13(words:String)=
    androidx.compose.material3.Text(words,fontFamily=Body,fontSize=13.sp,lineHeight=17.sp,color=Muted,textAlign=TextAlign.Center)

/** One of another player's badges, and all of them, over that player's page. */
internal fun Game.badgeCard(b:BadgeRow) {val name=phrases(b.name);show(name,from=over) {BadgeDetail(b)}}
internal fun Game.badgesCard(rows:List<BadgeRow>)=show(phrases("Badges"),phrases("Badges"),from=over) {BadgeGrid(LocalGame.current,rows,false)}

/** A badge's card: what it is for and each of its levels. */
@Composable private fun BadgeDetail(b:BadgeRow) {
    val g=LocalGame.current
    val tx=LocalPhrases.current
    Row(Modifier.padding(end=30.dp),Arrangement.spacedBy(14.dp),Alignment.CenterVertically) {
        Coin(g,b,88.dp)
        Column(Modifier.weight(1f),Arrangement.spacedBy(4.dp)) {
            Heading(tx(b.name),28,Modifier.semantics {heading()})
            Copy(tx(b.words),color=Muted)
        }
    }
    Column {
        for((i,step) in b.steps.withIndex()) {
            if(i>0)Box(Modifier.fillMaxWidth().height(2.dp).background(Ink.copy(.2f)))
            val at=b.levels.optInt(step)
            Row(Modifier.fillMaxWidth().heightIn(min=44.dp).semantics(mergeDescendants=true) {},Arrangement.spacedBy(12.dp),Alignment.CenterVertically) {
                Strong(if(b.steps.size==1)tx(b.name) else tx.level(step),Modifier.weight(1f))
                Copy(when {
                    b.level>i -> listOf(tx.level("one"),day(b.earned.optLong(if(b.earned.has(step))step else "at"),tx)).filter {it.isNotEmpty()}.joinToString(" ")
                    i>b.level || b.steps.size==1 -> tx("Not yet")
                    b.best -> tx("{0} batons or fewer",tx.count(at))
                    else -> tx("{0} of {1}",tx.count((b.count ?: 0).coerceIn(min(b.from,at),at)),tx.count(at))
                },color=Muted)
            }
        }
    }
}
private fun day(at:Long,tx:Phrases)=if(at<=0)"" else DateTimeFormatter.ofPattern(if(tx.language=="de" || tx.language=="da")"d. MMM" else "d MMM",tx.locale)
    .format(Instant.ofEpochSecond(seconds(at)).atZone(ZoneId.systemDefault()))
