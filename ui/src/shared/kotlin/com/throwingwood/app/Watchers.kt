package com.throwingwood.app

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.material3.Text
import com.throwingwood.engine.*
import com.throwingwood.pitch.*
import com.throwingwood.renderer.*
import org.json.JSONObject

/**
 * Who is watching, over a match (the web's ui/watchers-row.js, PROTOCOL.md section 12 item 20a): the
 * connected observers' faces, at most four and then how many more, each opening that member's player
 * card (a guest, who has none, says who it is). Shown while nothing covers the pitch.
 */
@Composable internal fun WatchersRow(g:Game,r:Pitch,mod:Modifier) {
    if(g.onScreen!=Page.BOARD || g.session.mode!=Session.Mode.ONLINE)return
    val tx=LocalPhrases.current
    val list=PitchSocial.watchers(r.members,r.you)
    if(list.isEmpty()) return
    val ink=Ink
    fun open(w:JSONObject) {
        val tag=w.child("card").str("tag")
        if(tag.isNotBlank()) g.openPlayer(tag) else g.toast=tx("{0}, watching",w.str("name"))
    }
    fun Modifier.dashed(radius:Dp,width:Dp)=drawWithContent {
        drawContent()
        val w=width.toPx()
        drawRoundRect(ink,androidx.compose.ui.geometry.Offset(w/2,w/2),androidx.compose.ui.geometry.Size(size.width-w,size.height-w),
            CornerRadius(radius.toPx()),Stroke(w,pathEffect=PathEffect.dashPathEffect(floatArrayOf(2.4f*w,1.6f*w))))
    }
    Column(mod,Arrangement.spacedBy(3.dp)) {
        Text(tx(PitchSocial.WATCHING).uppercase(),Modifier.clearAndSetSemantics {}.background(Color(0xffdde8f4),RoundedCornerShape(3.dp))
            .dashed(3.dp,1.dp).padding(6.dp,1.dp),fontFamily=Body,fontWeight=FontWeight.ExtraBold,fontSize=9.sp,lineHeight=11.sp,
            letterSpacing=.54.sp,color=Color(0xff17140f),maxLines=1)
        Row(horizontalArrangement=Arrangement.spacedBy(4.dp)) {
            for(w in list.take(PitchSocial.FACES))key(w.str("id")) {
                val name=tx("{0}, watching",tx.watcher(w))
                Box(Modifier.size(36.dp).clip(CircleShape).background(Paper).then(if(w.optBoolean("you"))Modifier.dashed(18.dp,2.dp)
                    else Modifier.border(2.dp,ink,CircleShape)).woodClick {open(w)}.semantics {contentDescription=name},Alignment.Center) {
                    WhoFace(g.memberWho(r,w.str("id")),30.dp)
                }
            }
            val rest=list.drop(PitchSocial.FACES)
            if(rest.isNotEmpty()) {
                val more=tx("{0} more watching",rest.size)
                Box(Modifier.size(36.dp).clip(CircleShape).background(Paper).border(2.dp,ink,CircleShape).woodClick {open(rest.first())}
                    .clearAndSetSemantics {contentDescription=more},Alignment.Center) {Strong("+${rest.size}",size=12)}
            }
        }
    }
}
private fun Phrases.watcher(w:JSONObject)=if(w.optBoolean("you"))this(PitchSocial.WATCH_YOU) else w.str("name")

/** Under the header's words, beside the map where there is one: from where the header begins. */
@Composable internal fun Modifier.underHeader(g:Game,gap:Dp=8.dp)=with(LocalDensity.current) {
    padding(start=g.headerWords.x.toDp(),top=(g.wordsFoot ?: g.headerWords.y).toDp()+gap)
}
/** Kubb 99's tiles and plate stand where the faces would: they go under the map's place (the web's
 *  watchersUnder), and on an upright screen under the callouts' line below it too. From the safe area's edge. */
@Suppress("ModifierFactoryExtensionFunction") // it aligns in the box, so the box is what it extends
@Composable internal fun BoxScope.hallWatchers():Modifier {
    val window=LocalWindowInfo.current.containerSize
    val map=mapWidth()
    val foot=map*1.95f+8.dp
    return if(window.height>window.width*1.05f)Modifier.align(Alignment.TopEnd).padding(top=75.dp+foot+(if(with(LocalDensity.current) {window.width.toDp()}<600.dp)28.dp else 0.dp)).widthIn(min=map)
        else Modifier.align(Alignment.TopStart).padding(top=10.dp+foot)
}
