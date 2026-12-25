package com.throwingwood.app

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.*
import com.throwingwood.engine.*
import com.throwingwood.renderer.Session
import kotlin.math.*

/** The pitch from above, the far baseline at the top: the web's render/minimap.js. */
private class MapGround(rough:Long,pitch:Long,line:Long,half:Long?=null) {
    val rough=Color(rough);val pitch=Color(pitch);val line=Color(line);val half=half?.let(::Color)
}
private val GRASS=MapGround(0xff3f7a2a,0xff5fa43c,0xffffffff)
private fun mapGround(scene:String)=when(scene) {
    "beach"->MapGround(0xffd2b277,0xffe8cf98,0xffffffff)
    "snow"->MapGround(0xffd3dfec,0xffeef3f8,0xff4f86c6)
    "court"->MapGround(0xffa4bcb3,0xff25827f,0xfffff8dc,0xff2d6383)
    "mars"->MapGround(0xffaf6349,0xffbe7151,0xffffddaa)
    "night"->MapGround(0xff1a3329,0xff284a3b,0xffe6f8ff)
    "neon"->MapGround(0xff02070b,0xff0a2a33,0xffc8fdff)
    "bw"->MapGround(0xffffffff,0xffffffff,0xff000000)
    "forge"->MapGround(0xff554c55,0xff6a6068,0xfffff1d6)
    else->GRASS
}
// frame: the plate's ink line; drop: its shadow; pad: the rough round the pitch, of its width
private const val FRAME=3f
private const val DROP=3f
private const val PAD=.06f

/** The web's game/layout.js mapWidth: under a fifth of a tall screen's width, and 56 to 118 on a wide one. */
@Composable fun mapWidth():Dp {
    val window=LocalWindowInfo.current.containerSize
    val (w,h)=with(LocalDensity.current) {window.width.toDp().value to window.height.toDp().value}
    return (if(h>1.05f*w)min(78f,w*.19f) else max(56f,minOf(118f,w*.085f,h*.16f))).dp
}
/** [width] is the web's box for it (game/layout.js mapWidth); it is a little under twice as tall. */
@Composable fun PitchMap(s:Session,width:Dp,first:Set<String> = emptySet()) {
    val paper=Paper;val ink=Ink;val dark=LocalSkin.current.dark;val teamA=Gold;val teamB=Lilac
    var moved by remember {mutableLongStateOf(0L)}
    // the pieces fall and the baton flies on the map too
    if(s.busy)LaunchedEffect(s) {while(true)withFrameNanos {moved=it}}
    val map=s.state.child("minimap")
    val ground=mapGround(s.scene)
    // the plate is as wide as its box; the box's height only bounds a very narrow one
    val scale=(width.value-2*FRAME-DROP)/(5*(1+2*PAD))
    val tall=(8+10*PAD)*scale+2*FRAME+DROP
    Canvas(Modifier.size(width,tall.dp)) {
        moved
        val u=1.dp.toPx()
        val m=scale*u
        val x0=(FRAME*u)+5*m*PAD
        val y0=x0
        fun at(x:Double,y:Double)=Offset(x0+(x.toFloat()+2.5f)*m,y0+(8-y.toFloat())*m)
        val w=5*m;val h=8*m
        val lw=max(u,m*.12f)
        val plate=Size(w+2*x0,h+2*x0)
        val r=CornerRadius(6*u)
        val edge=if(dark)ink else INK
        drawRoundRect(edge,Offset(DROP*u,DROP*u),plate,r)
        drawRoundRect(edge,Offset.Zero,plate,r)
        drawRoundRect(ground.rough,Offset(FRAME*u,FRAME*u),Size(plate.width-2*FRAME*u,plate.height-2*FRAME*u),CornerRadius(3*u))
        drawRect(ground.pitch,Offset(x0,y0),Size(w,h))
        val turned=s.picture.str("view")=="B"
        ground.half?.let {drawRect(it,Offset(x0,if(turned)y0+h/2 else y0),Size(w,h/2))}
        drawRect(ground.line,Offset(x0,y0),Size(w,h),style=Stroke(lw,join=StrokeJoin.Round))
        fun across(y:Double,dash:PathEffect?)=drawLine(ground.line,at(-2.5,y),at(2.5,y),lw,StrokeCap.Butt,dash)
        across(4.0,if(ground.half!=null)null else PathEffect.dashPathEffect(floatArrayOf(m*.24f,m*.16f)))
        // how far up the pitch a kubb left standing lets the other side throw from
        val aim=s.state.child("aim")
        for(o in listOf(aim,map))if(o.has("advY") && !o.isNull("advY")) {
            across(o.num("advY"),PathEffect.dashPathEffect(floatArrayOf(m*.1f,m*.1f)));break
        }
        // (nobody of this device's is up in the throw to go: no aim to show)
        val aiming=!s.busy && (s.kind!="togo" || s.ready)
        val line=map.child("aim")
        val target=aim.child("marker")
        if(aiming && target.has("x") && target.optBoolean("shown",true)) {
            val o=at(target.num("x"),target.num("y"))
            val size=max(3*u,target.num("r",.2).toFloat()*m)
            drawCircle(if(aim.optBoolean("landing"))Color(0xffffc93c) else Color(0x59fff6c8),size,o)
            drawCircle(edge,size,o,style=Stroke(lw))
        }
        val items=s.picture.items("items").ifEmpty {map.items("pieces")}
        val flying=if(s.busy)items.lastOrNull {it.str("kind")=="baton" && it.num("z")>.06} else null
        // Power Kubb's boulder, dashed until it stands, and its shields
        for(mark in s.fx.marks()) {
            val o=at(mark.x,mark.y)
            if(mark.shield) {
                val high=max(6.5f*u,m*.42f);val wide=high*.9f
                val crest=Path().apply {
                    moveTo(o.x,o.y-high);lineTo(o.x+wide,o.y-high*.72f)
                    quadraticTo(o.x+wide,o.y+high*.55f,o.x,o.y+high)
                    quadraticTo(o.x-wide,o.y+high*.55f,o.x-wide,o.y-high*.72f)
                    close()
                }
                drawPath(crest,Color(0xff7fd0ee));drawPath(crest,INK,style=Stroke(1.4f*u,join=StrokeJoin.Round))
            } else {
                val a=max(3.5f*u,mark.half.toFloat()*m)
                val rock=Path().apply {
                    moveTo(o.x-a,o.y+a);lineTo(o.x-a,o.y-a*.4f);lineTo(o.x-a*.3f,o.y-a);lineTo(o.x+a,o.y-a*.6f);lineTo(o.x+a,o.y+a);close()
                }
                if(mark.up)drawPath(rock,Color(0xffb98a68))
                drawPath(rock,if(mark.up)INK else Color(0xfffbf6ea),style=Stroke(1.2f*u,join=StrokeJoin.Round,
                    pathEffect=if(mark.up)null else PathEffect.dashPathEffect(floatArrayOf(2*u,1.5f*u))))
            }
        }
        for(p in items) {
            val kind=p.str("kind")
            if(kind=="stake" || p===flying)continue
            val o=at(p.num("x").coerceIn(-2.6,2.6),p.num("y").coerceIn(.15,7.85))
            if(kind=="baton") {
                drawRect(edge,o-Offset(m*.15f,m*.04f),Size(m*.3f,max(u,m*.08f)))
                continue
            }
            if(kind!="king" && kind!="kubb")continue
            val king=kind=="king"
            val size=max((if(king)3f else 2.2f)*u,m*if(king).17f else .12f)
            val fill=when {king->paper;p.str("id") in first->Color(0xffe2483d);!king && s.sentColour(p.opt("id").toString())!=null->Color(0xff000000 or s.sentColour(p.opt("id").toString())!!.toLong());p.str("team")=="A"->teamA;p.str("team")=="B"->teamB;else->paper}
            val pen=Stroke(max(u,min(lw,size*.4f)),join=StrokeJoin.Round)
            // a kubb on its side is a hollow bar, side A's a circle and side B's a square
            if(p.optBoolean("toppled")) {
                val a=o-Offset(size*1.4f,size*.7f);val b=Size(size*2.8f,size*1.4f)
                drawRect(edge.copy(.25f),a,b);drawRect(edge,a,b,style=pen)
            } else if(!king && p.str("team")=="A") {
                drawCircle(fill,size*1.12f,o);drawCircle(edge,size*1.12f,o,style=pen)
            } else {
                val a=o-Offset(size,size);val b=Size(2*size,2*size)
                drawRect(fill,a,b);drawRect(edge,a,b,style=pen)
                if(king)drawPath(Path().apply {
                    moveTo(o.x-size,o.y-size)
                    for((x,y) in listOf(-1f to -1.9f,-.5f to -1.35f,0f to -1.9f,.5f to -1.35f,1f to -1.9f,1f to -1f))lineTo(o.x+x*size,o.y+y*size)
                    close()
                },edge)
            }
        }
        if(aiming && line.has("x0")) {
            val from=at(line.num("x0"),line.num("y0"))
            if(target.has("x"))clipRect(FRAME*u,FRAME*u,plate.width-FRAME*u,plate.height-FRAME*u) {
                val to=at(target.num("x"),target.num("y"))
                drawLine(edge,from,to,lw*2.4f,StrokeCap.Round);drawLine(Color(0xfffff6c8),from,to,lw,StrokeCap.Round)
            }
            val a=m*.22f
            val y=min(from.y,plate.height-FRAME*u-a*1.6f)
            val foot=Path().apply {moveTo(from.x,y-a);lineTo(from.x+a,y+a*.9f);lineTo(from.x-a,y+a*.9f);close()}
            drawPath(foot,Color.White);drawPath(foot,edge,style=Stroke(lw,join=StrokeJoin.Round))
        }
        flying?.let {drawCircle(edge,m*.13f,at(it.num("x").coerceIn(-2.6,2.6),it.num("y").coerceIn(-.1,8.1)))}
        val wind=(if(aim.has("wind"))aim else map).child("wind")
        val speed=hypot(wind.num("x"),wind.num("y")).toFloat()
        if(speed>.01f) {
            val o=Offset(x0+w/2,y0+h/2)
            val length=min(w*.9f,w*(.3f+.1f*speed))
            // the aim's wind is in the thrower's frame: turned round while the far side throws
            val way=if(aim.has("wind") && aim.child("thrower").num("facing")<0)-1f else 1f
            val d=Offset(wind.num("x").toFloat()/speed,-wind.num("y").toFloat()/speed)*way
            val head=o+d*(length/2);val tail=o-d*(length/2)
            val hw=m*.22f;val hl=m*.38f
            drawLine(edge,tail,head-d*(hl*.6f),lw*2.6f,StrokeCap.Round)
            drawLine(Color.White,tail,head-d*(hl*.6f),lw*1.2f,StrokeCap.Round)
            val side=Offset(-d.y,d.x)
            val tip=Path().apply {
                for((i,q) in listOf(head+d*(hl*.3f),head-d*hl+side*hw,head-d*hl-side*hw).withIndex())if(i==0)moveTo(q.x,q.y) else lineTo(q.x,q.y)
                close()
            }
            drawPath(tip,Color.White);drawPath(tip,edge,style=Stroke(lw,join=StrokeJoin.Round))
        }
    }
}
private val INK=Color(0xff16130f)
