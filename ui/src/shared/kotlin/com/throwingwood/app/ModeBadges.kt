package com.throwingwood.app

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.*
import com.throwingwood.engine.*
import com.throwingwood.pitch.*
import kotlinx.coroutines.CancellationException
import org.json.JSONObject

/** Mode gains never join the regular Kubb totals, levels or public player card. */
internal fun GameCore.badgeAccess():Set<String> =
    if(!signed || accountId.isBlank() || !enabled("badges") || localGames==null)emptySet()
    else KubbMode.entries.drop(1).filter(::modeAccess).map {it.id}.toSet()

@Composable internal fun ModeBook(g:Game,mode:KubbMode?=null):Boolean {
    val access=g.badgeAccess()
    if(access.isEmpty() || mode!=null && mode.id !in access)return false
    val owner=g.accountId
    val tx=LocalPhrases.current
    var open by remember(owner,access,mode) {mutableStateOf(false)}
    Quiet(if(open && mode==null)"Kubb" else tx("Mode badges"),"mode-badges"){open=!open}
    if(!open)return false
    key(owner,access,mode) {
        var list by remember {mutableStateOf<JSONObject?>(null)}
        var failed by remember {mutableStateOf(false)}
        var attempt by remember {mutableIntStateOf(0)}
        LaunchedEffect(attempt) {
            try {
                val fresh=g.api.send("account/badges?variant=any")
                if(owner==g.accountId && access==g.badgeAccess())list=fresh
            } catch(e:CancellationException) {throw e}
              catch(_:Exception) {failed=true}
        }
        when {
            failed -> {
                Copy(tx("Connect to load badges."))
                Quiet(tx("Try again")) {failed=false;attempt++}
            }
            list==null -> Copy(tx("Loading badges…"))
            else -> ModeBadgeList(g,checkNotNull(list),access,mode)
        }
    }
    return true
}

@Composable private fun ModeBadgeList(g:Game,list:JSONObject,access:Set<String>,mode:KubbMode?) {
    val tx=LocalPhrases.current
    var picked by remember {mutableStateOf<JSONObject?>(null)}
    val groups=ModeLedger.groups(list,access).filter {
        mode==null || it.str("id")=="across" || it.str("variant")==mode.id && it.str("game")==mode.game.orEmpty()
    }
    val badges=list.items("badges").groupBy {it.str("group")}
    for(group in groups) {
        Heading(tx(group.str("name")),24)
        for(badge in badges[group.str("id")].orEmpty()) {
            val level=badge.str("level")
            Row(Modifier.fillMaxWidth().woodClick {picked=badge}.padding(8.dp),gap,Alignment.CenterVertically) {
                ModeCoin(g,badge,level.ifEmpty {if(badge.child("levels").has("one"))"one" else "beginner"})
                Column(Modifier.weight(1f)) {
                    Title(tx(badge.str("name")),18)
                    Copy(tx(when(level) {"" -> "Locked"; "one" -> "Earned"; else -> level.title()}),size=14)
                }
            }
        }
    }
    picked?.let {badge->
        AlertDialog({picked=null},title={Title(tx(badge.str("name")))},text={
            Column(Modifier.verticalScroll(rememberScrollState()),gap) {
                Copy(tx(badge.str("words")))
                val best=badge.optBoolean("best")
                if(best && !badge.isNull("count"))Copy(tx("Best: {0}",tx.count(badge.optInt("count"))))
                for(level in listOf("one")+ranks) {
                    val limit=badge.child("levels").optInt(level)
                    if(limit<=0)continue
                    Line {
                        ModeCoin(g,badge,level)
                        Column(Modifier.weight(1f)) {
                            if(level!="one")Title(tx(level.title()),17)
                            if(best)Copy(tx("{0} batons or fewer",tx.count(limit)))
                            else Copy(tx.count(badge.optInt("count"))+" / "+tx.count(limit))
                            if(!badge.child("earned").isNull(level))Copy(tx("Earned"))
                        }
                    }
                }
            }
        },confirmButton={Act(tx("Done"),"done",color=Gold){picked=null}})
    }
}

/** Only use the known asset path, after the API confirms its id, tier and template. */
@Composable internal fun ModeCoin(g:Game,badge:JSONObject,level:String) {
    val path=ModeLedger.icon(badge,level) ?: return
    val art=g.badgeArt ?: return
    key(art,path) {
        val turn by art.changes(path).collectAsState()
        val image=remember(turn) {art.kept(path)?.let(::picture)}
        var seen by remember {mutableStateOf(false)}
        if(seen)LaunchedEffect(path) {art.ask(path)}
        Box(Modifier.size(48.dp).onGloballyPositioned {if(!seen && !it.boundsInWindow().isEmpty)seen=true},
            Alignment.Center) {
            if(image!=null)Image(image,null,Modifier.fillMaxSize())
            else Box(Modifier.size(36.dp).background(Gold,CircleShape).border(2.dp,Ink,CircleShape),Alignment.Center) {
                Title(when(level) {"club"->"II";"pro"->"III";"one"->"★";else->"I"},18)
            }
        }
    }
}
