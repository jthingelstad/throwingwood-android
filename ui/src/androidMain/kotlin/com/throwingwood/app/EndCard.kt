package com.throwingwood.app

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext

@Composable
fun EndCard(g:Game) {
    val ctx=LocalContext.current
    val pitch=g.pitch
    GameEnd(g,if(pitch!=null) ({ctx.share("https://play.throwingwood.com/p/${pitch.code}#${pitch.n}")}) else if(g.feature("share")) ({g.shareGame(ctx)}) else null) {FollowButton(g,it,end=true)}
    Box(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal=14.dp,vertical=10.dp)) {g.bubble?.let {ShowBubble(g,it)}}
}
