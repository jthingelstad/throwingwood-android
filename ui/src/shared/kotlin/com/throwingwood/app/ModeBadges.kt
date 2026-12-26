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
    if(accountId.isBlank() || !enabled("badges") || localGames==null)emptySet()
    else KubbMode.entries.drop(1).filter(::modeAccess).map {it.id}.toSet()

/** Only use the known asset path, after the API confirms its id, tier and template. */
@Composable internal fun ModeCoin(g:Game,badge:JSONObject,level:String,size:Dp=48.dp) {
    val path=ModeLedger.icon(badge,level) ?: return
    val art=g.badgeArt ?: return
    key(art,path) {
        val turn by art.changes(path).collectAsState()
        val image=remember(turn) {art.kept(path)?.let(::picture)}
        var seen by remember {mutableStateOf(false)}
        if(seen)LaunchedEffect(path) {art.ask(path)}
        Box(Modifier.size(size).onGloballyPositioned {if(!seen && !it.boundsInWindow().isEmpty)seen=true},
            Alignment.Center) {
            if(image!=null)Image(image,null,Modifier.fillMaxSize())
            else Box(Modifier.size(size*3/4).background(Gold,CircleShape).border(2.dp,Ink,CircleShape),Alignment.Center) {
                Title(when(level) {"club"->"II";"pro"->"III";"one"->"★";else->"I"},18)
            }
        }
    }
}
