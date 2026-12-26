package com.throwingwood.renderer

import com.throwingwood.renderer.graphics.*
import kotlin.math.*

/** Power Kubb's own place, the web's modes/power/forge.js: a round floor of packed ash in a crater,
 *  broken basalt round its rim, a moat of lava, a storm sky and a furnace behind each baseline that
 *  fills with its side's power. Made once; a frame projects it and fills a few long paths. */
internal class Forge:Painter() {
    private companion object {
        const val POINTS=44
        const val FLOOR=9.2
        const val RIM=9.9
        const val WALL=14.5
        const val FURNACE=11.9
        const val LINE=0x140f12
        const val ROUGH=0x554c55
        const val SPECK=0x40383f
        val LAVA=intArrayOf(0xd9380f,0xff7a1a,0xffd23f)
        val BASALT=intArrayOf(0x3a333d,0x29232c,0x5b505c)
        val GLOW=intArrayOf(0x7a2f20,0xc44a1a)
        val CRATER=intArrayOf(0x33283a,0x271f2f)
        val IRON=intArrayOf(0x4a4753,0x35323d,0x6d6a78)
        // a side's fire: its edge, its body, its heart
        val FIRE=mapOf("A" to intArrayOf(0xf2830b,0xffc62e,0xfff3c4),"B" to intArrayOf(0x8e44ad,0xc77df0,0xf6e2ff))
        val TEAM=mapOf("A" to intArrayOf(0xf2b705,0xb98500),"B" to intArrayOf(0x8e44ad,0x5e2777))
        val CLOUDS=listOf(doubleArrayOf(-24.0,21.0,2.2),doubleArrayOf(2.0,25.0,2.8),doubleArrayOf(25.0,19.0,2.0),
            doubleArrayOf(-11.0,15.0,1.5),doubleArrayOf(14.0,13.5,1.7),doubleArrayOf(168.0,20.0,2.4),doubleArrayOf(192.0,17.0,2.0))
        fun at(th:Double,r:Double)=V(cos(th)*r,4+sin(th)*r)
    }
    private class Block(val a:V,val b:V,val c:V,val d:V,val top:Double,val dark:Boolean)
    private val floor=List(POINTS) {at(it*2*PI/POINTS,FLOOR*(.97+.06*woodHash(it*7)))}
    // the rim's blocks: some fallen, so the lava shows between them
    private val rim=List(POINTS) {n->
        val w=2*PI/POINTS
        val a=n*w+w*.08*woodHash(n*3)
        val b=a+w*(.7+.28*woodHash(n*5))
        val side=abs(cos(a)) // low before the furnaces, higher at the sides
        Block(at(a,FLOOR),at(b,FLOOR),at(b,RIM),at(a,RIM),
            if(woodHash(n*11)<.12).08 else .18+side*(.25+.75*woodHash(n*13)),woodHash(n*17)>.5)
    }
    // the crater's wall: tall broken columns
    private val wall=List(POINTS) {n->
        val th=n*2*PI/POINTS
        at(th,WALL*(.97+.08*woodHash(n*19))) to 2.6+.9*sin(th*3+1)+.5*sin(th*7)+.9*woodHash(n*23)
    }
    private val cracks=List(18) {i->
        val th=i*2*PI/18+woodHash(i)*.3
        List(4) {k->at(th+(woodHash(i*11+k)-.5)*.24,4.9+k*1.4)}.zipWithNext()
    }.flatten()
    private val specks=List(130) {i->at(woodHash(i*3+1)*2*PI,9*sqrt(woodHash(i*5+2))) to .025+.06*woodHash(i*7+3).pow(2)}
        .filter {(p,_)->abs(p.x)>2.7 || p.y < -.4 || p.y>8.4}
        .map {(p,r)->listOf(p+V(-r,0.0),p+V(0.0,-r),p+V(r,0.0),p+V(0.0,r))}

    fun sky() {
        CLOUDS.forEachIndexed {i,(az,el,r)->
            val at=sky(az+sin(t*.03+i)*2,el)
            if(at.z<.05)return@forEachIndexed
            val s=(r*cam.focal/26).toFloat()
            c.save();c.translate(at.x.toFloat(),at.y.toFloat());c.scale(s,s*.24f)
            val rgb=if(i>2 && i!=5)0x43243a else 0x231d36
            dot(rgb,0.0,0.0,1.9);dot(rgb,-1.1,.1/.24,1.1);dot(rgb,.9,-.22/.24,1.2)
            c.restore()
        }
    }
    private fun ahead(v:V)=cam.depth(v)>near

    /** The wall, the lava at its foot, then the floor. */
    fun crater() {
        fill(CRATER[1])
        c.drawRect(0f,min(cam.h,horizon)-2,cam.w,cam.h,p)
        fills(LAVA[1],listOf(wall.map {it.first}))
        val lit=mutableListOf<List<V>>()
        val dark=mutableListOf<List<V>>()
        val mid=mutableListOf<List<V>>()
        val hot=mutableListOf<List<V>>()
        val crest=mutableListOf<Pair<V,V>>()
        for(n in 0 until POINTS) {
            val (a,top)=wall[n]
            val (b,next)=wall[(n+1)%POINTS]
            if(!ahead(a) || !ahead(b))continue
            (if(n%2==1)dark else lit)+=wall(a,b,0.0,top)
            mid+=wall(a,b,0.0,top*.34,top*.26)
            hot+=wall(a,b,0.0,.3,.42)
            crest+=a.copy(z=top) to b.copy(z=top)
            crest+=b.copy(z=top) to b.copy(z=next)
        }
        fills(CRATER[0],lit,.7f);fills(CRATER[1],dark,.7f);fills(GLOW[0],mid,.7f);fills(GLOW[1],hot,.7f)
        lines(LINE,crest,1.6f,true)
        // the lava's skin: dark plates that drift, and its bright seams
        val plates=mutableListOf<List<V>>()
        val seams=mutableListOf<List<V>>()
        for(i in 0 until 40) {
            val v=at(i*2*PI/40+.05*sin(t*.12+i),RIM+.7+2.9*woodHash(i*31))
            if(!ahead(v))continue
            val w=.5+.8*woodHash(i*37)
            (if(i%3!=0)plates else seams)+=listOf(v+V(-w,0.0),v+V(-w*.2,-w*.4),v+V(w,-w*.05),v+V(w*.3,w*.35))
        }
        fills(LAVA[0],plates);fills(LAVA[2],seams)
        fills(ROUGH,listOf(floor))
        lines(SPECK,cracks,1.6f,true)
        fills(SPECK,specks)
    }

    /** The broken basalt round the floor, over the lava and the furnaces' feet. */
    private fun rocks() {
        val faces=listOf(mutableListOf<List<V>>(),mutableListOf())
        val tops=mutableListOf<List<V>>()
        val glow=mutableListOf<Pair<V,V>>()
        val edges=mutableListOf<Pair<V,V>>()
        for(b in rim) {
            if(!ahead(b.a) || !ahead(b.b))continue
            if(cam.eye.z>b.top)tops+=listOf(b.a.copy(z=b.top),b.b.copy(z=b.top),b.c.copy(z=b.top*.8),b.d.copy(z=b.top*.8))
            faces[if(b.dark)1 else 0]+=wall(b.a,b.b,0.0,b.top)
            glow+=b.b.copy(z=.02) to b.b.copy(z=b.top)
            edges+=b.a.copy(z=b.top) to b.b.copy(z=b.top)
        }
        fills(BASALT[2],tops);fills(BASALT[0],faces[0]);fills(BASALT[1],faces[1])
        lines(LINE,edges,1.5f,true);lines(LAVA[1],glow,2.2f,true)
    }
    private fun shape(rgb:Int?,width:Double,vararg xy:Double) {
        path.rewind()
        for(i in xy.indices step 2)if(i==0)path.moveTo(xy[0].toFloat(),xy[1].toFloat()) else path.lineTo(xy[i].toFloat(),xy[i+1].toFloat())
        path.finishContour()
        if(rgb!=null) {fill(rgb);c.drawPath(path,p)}
        if(width>0) {edge(LINE,(pen*width).toFloat());c.drawPath(path,p)}
    }
    private fun flame(x:Double,y:Double,w:Double,h:Double,seed:Double,rgb:Int) {
        if(h<=.02)return
        val lick=sin(t*7+seed)*.13*w
        path.rewind()
        path.moveTo((x-w/2).toFloat(),y.toFloat())
        path.quadTo((x-w*.62).toFloat(),(y+h*.5).toFloat(),(x+lick).toFloat(),(y+h).toFloat())
        path.quadTo((x+w*.62).toFloat(),(y+h*.45).toFloat(),(x+w/2).toFloat(),y.toFloat())
        path.finishContour()
        fill(rgb);c.drawPath(path,p)
    }
    /** An iron body with a tall window that fills with fire, two stacks that breathe it, a crown. */
    private fun furnace(side:String,heat:Stage.Fire) {
        val (rim,body,heart)=FIRE.getValue(side)
        val level=heat.level;val flare=heat.flare;val roar=heat.roar
        pen=(inkFor(unit*2.6)/unit).toFloat()
        val up=.25+1.15*level+1.3*flare+2.3*roar
        for(x in listOf(-1.35,1.35)) {
            if(level>.01 || flare>.01 || roar>.01) {
                flame(x,3.35,.72,up,x*3,rim);flame(x,3.35,.48,up*.7,x*5+1,body);flame(x,3.35,.24,up*.4,x*7+2,heart)
            }
            shape(IRON[1],1.0,x-.4,1.6,x+.4,1.6,x+.3,3.3,x-.3,3.3)
            shape(IRON[2],1.0,x-.42,3.2,x+.42,3.2,x+.42,3.44,x-.42,3.44)
        }
        shape(IRON[0],1.0,-2.3,0.0,2.3,0.0,2.0,1.75,1.05,2.75,-1.05,2.75,-2.0,1.75)
        shape(IRON[1],0.0,1.1,0.0,2.3,0.0,2.0,1.75,1.05,2.75,.9,2.75)
        // the window: empty is black, full is white hot
        val x0=-.82;val x1=.82;val y0=.42;val y1=2.42
        val arch=Path().apply {
            moveTo(x0.toFloat(),y0.toFloat());lineTo(x0.toFloat(),(y1-.5).toFloat())
            quadTo(x0.toFloat(),y1.toFloat(),0f,y1.toFloat());quadTo(x1.toFloat(),y1.toFloat(),x1.toFloat(),(y1-.5).toFloat())
            lineTo(x1.toFloat(),y0.toFloat());finishContour()
        }
        fill(0x1a1216);c.drawPath(arch,p)
        c.save();c.clipPath(arch)
        val h=(y1-y0)*level
        if(level>.005)for((k,rgb,w) in listOf(Triple(1.0,rim,.62),Triple(.86,body,.5),Triple(.5,heart,.34))) {
            fill(rgb);c.drawRect(x0.toFloat(),(y0-.02).toFloat(),x1.toFloat(),(y0+h*k).toFloat(),p)
            for(x in listOf(-.55,0.0,.55))flame(x,y0+h*k-.02,w,.12+.3*level*k,x*9+k*4,rgb)
        }
        if(flare>.02) {fill(heart,min(1.0,flare));c.drawRect(x0.toFloat(),y0.toFloat(),x1.toFloat(),y1.toFloat(),p)}
        c.restore()
        edge(LINE,pen*1.3f);c.drawPath(arch,p)
        // bars across it, one for each fifth of the meter
        for(i in 1..4) {val y=y0+(y1-y0)*i/5;stroke(LINE,x0,y,x1,y,pen.toDouble())}
        shape(TEAM.getValue(side)[0],1.0,-.5,2.62,.5,2.62,.62,3.3,.27,3.0,0.0,3.42,-.27,3.0,-.62,3.3)
    }
    /** A torn banner on an iron pole. */
    private fun banner(side:String,seed:Int) {
        pen=(inkFor(unit*2.4)/unit).toFloat()
        val wave=sin(t*1.7+seed*2)*.07
        shape(IRON[2],.7,-.05,0.0,.05,0.0,.05,3.1,-.05,3.1)
        val (full,deep)=TEAM.getValue(side)
        shape(full,1.0,-.5,2.95,.5,2.95,.5+wave,1.35,.28+wave,1.75,.1+wave,1.2,-.14+wave,1.62,-.34+wave,1.28,-.5+wave,1.6)
        shape(deep,0.0,-.5,2.75,.5,2.75,.5,2.95,-.5,2.95)
    }
    /** The furnaces, the rim, the banners, the fire's light on the floor and what drifts up. */
    fun ends(stage:Stage,turned:Boolean) {
        fun side(y:Double)=if((y<4)==turned)"B" else "A"
        for(y in listOf(4+FURNACE,4-FURNACE))stand(0.0,y,4.0) {furnace(side(y),stage.fires.getValue(side(y)))}
        rocks()
        listOf(V(-4.1,13.6),V(-4.1,-5.6),V(4.1,13.6),V(4.1,-5.6)).forEachIndexed {i,at->
            stand(at.x,at.y,4.0) {banner(side(at.y),intArrayOf(1,3,2,4)[i])}
        }
        for(y in listOf(4+FLOOR,4-FLOOR)) {
            val fire=stage.fires.getValue(side(y))
            val a=min(.5,.26*fire.level+.4*fire.flare)
            if(a<.02 || !ahead(V(0.0,y)))continue
            val to=if(y>4)-1 else 1
            fills(FIRE.getValue(side(y))[1],listOf(listOf(V(-1.1,y),V(1.1,y),V(2.6,y+to*.55),V(1.4,y+to*.95),V(-1.4,y+to*.95),V(-2.6,y+to*.55))),a=a)
        }
        for(i in 0 until 34) {
            val u=(woodHash(i*7)+t*(.035+.05*woodHash(i*5)))%1
            val at=sky(i*360.0/34+sin(t*.5+woodHash(i*3)*2*PI)*3,-2+u*26)
            if(at.z>.05)dot(0xffb347,at.x,at.y,max(0.0,(.7+1.2*woodHash(i*9))*sin(PI*u))*dp)
        }
    }
}
