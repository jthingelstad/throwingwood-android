package com.throwingwood.renderer

import com.throwingwood.renderer.graphics.*
import com.throwingwood.engine.*
import org.json.JSONObject
import kotlin.math.*

/** Speed Kubb's own place, the web's modes/speed/speedway.js and hall.js: a race hall with walls of
 *  glass in steel arches and a row of pitches like lanes, yours in the middle. Each has its colour
 *  down its sides and out to the far wall, a dark bay behind its far baseline, a timing board and
 *  three start lights. */
internal class Speedway:Painter() {
    companion object {
        const val SPACING=6.2
        private const val WALL_Y=13.0
        private const val BACK_Y=-9.0
        private const val SIDE_X=24.0
        private const val HEIGHT=7.5
        private const val LIGHTS_FOR=3000L
        private const val CREAM=0xf3e5be
        private const val BAY=0x3f7893
        const val TURF=0x78c25a
        const val STRIPE=0x6db650
        private val LANES=intArrayOf(0xffd23f,0x3b82f6,0xf25c54,0x2bb673,0xb07cf0)
        // a rival's colour, by the order the lanes come after your own (the web's many-view.js)
        fun laneColour(n:Int)=LANES[when(n){0->0;1->1;-1->2;2->3;else->4}]
    }
    private class Layer(val rgb:Int) {
        val polygons=mutableListOf<DoubleArray>()
        fun box(u0:Double,z0:Double,u1:Double,z1:Double) {polygons+=doubleArrayOf(u0,z0,u1,z0,u1,z1,u0,z1)}
        fun add(vararg uz:Double) {polygons+=uz}
    }
    /** A wall [length] m along, its bays [bay] m wide from its middle, back to front: u from the
     *  wall's middle, z up. */
    private fun setOut(length:Double,bay:Double):List<Layer> {
        val top=HEIGHT
        val glass=Layer(0x7dbbcb);val cloud=Layer(0xd5e9e4);val far=Layer(0x3f8ba5);val bars=Layer(0x2f6680)
        val wall=Layer(0x4a7c8f);val steel=Layer(0x1f4761);val dark=Layer(0x0f3044);val banner=Layer(0xf4af21)
        val foot=Layer(0x204664);val light=Layer(0xfff6de);val ink=Layer(0x1c2d3e);val rail=Layer(0xe74928)
        val half=length/2
        val n=floor((half-bay/2)/bay+1e-6).toInt()
        val base=1.34;val spring=2.0;val rise=1.75;val ring=.24;val column=.42;val beam=4.59;val steps=20
        val r=bay/2-column
        fun curve(c:Double,rx:Double,up:Double)=List(steps+1) {val a=PI*(1-it.toDouble()/steps);c+rx*cos(a) to spring+up*sin(a)}
        fun band(to:Layer,a:List<Pair<Double,Double>>,b:List<Pair<Double,Double>>) {
            for(i in 0 until steps)to.add(a[i].first,a[i].second,a[i+1].first,a[i+1].second,b[i+1].first,b[i+1].second,b[i].first,b[i].second)
        }
        for(k in 0..2*n) {
            val c=(k-n)*bay
            glass.box(c-r,base,c+r,spring)
            glass.polygons+=curve(c,r,rise).flatMap {listOf(it.first,it.second)}.toDoubleArray()
            far.box(c-r,base,c+r,base+.34+.12*(k%2))
            val at=c+(k*37%5)*.55-1.1
            val z=2.25+(k*23%3)*.28
            cloud.add(at-.95,z,at+.95,z,at+.6,z+.2,at+.3,z+.24,at+.08,z+.44,at-.3,z+.4,at-.45,z+.2)
            for(i in 1..3) {
                val u=-r+2*r*i/4
                bars.box(c+u-.035,base,c+u+.035,spring+rise*sqrt(1-(u/r).pow(2)))
            }
            bars.box(c-r,spring-.035,c+r,spring+.035)
            val arch=curve(c,r,rise)
            band(wall,arch,arch.map {it.first to top})
            band(steel,arch,curve(c,r-ring,rise-ring))
            band(dark,curve(c,r-ring,rise-ring),curve(c,r-ring-.07,rise-ring-.07))
        }
        for(k in -1..2*n) {
            val c=(k-n+.5)*bay
            wall.box(if(k<0)-half else c-column,base,if(k==2*n)half else c+column,top)
            if(abs(c)+.4>half)continue // in a corner: bare wall
            steel.box(c-.2,base,c+.2,spring+.1)
            dark.box(c-.3,spring+.1,c+.3,spring+.24)
            val z1=beam-.09;val z0=2.75
            banner.add(c-.4,z1,c+.4,z1,c+.4,z0,c,z0+.3)
            banner.add(c-.4,z1,c,z0+.3,c-.4,z0)
            light.box(c-.4,3.7,c+.4,4.1)
            for(i in 0..3)ink.box(c-.4+i*.2,if(i%2==1)3.7 else 3.9,c-.2+i*.2,if(i%2==1)3.9 else 4.1)
        }
        steel.box(-half,beam,half,beam+.2)
        dark.box(-half,beam-.09,half,beam)
        // the foot: navy, a chequered band between the lanes' boards, a red rail
        foot.box(-half,0.0,half,base)
        val q=.3;val z=.4;val clear=1.45
        for(k in 0..2*n+1) {
            val u0=if(k>0)(k-1-n)*bay+clear else -half
            val u1=if(k<=2*n)(k-n)*bay-clear else half
            light.box(u0,z,u1,z+2*q)
            val count=max(2,2*((u1-u0)/q/2).roundToInt())
            val w=(u1-u0)/count
            for(i in 0 until count)ink.box(u0+i*w,z+(if(i%2==1)q else 0.0),u0+(i+1)*w,z+(if(i%2==1)2 else 1)*q)
        }
        rail.box(-half,base,half,base+.13)
        return listOf(glass,cloud,far,bars,wall,steel,dark,banner,foot,light,ink,rail)
    }
    private val farWall by lazy {setOut(2*SIDE_X,SPACING)}
    private val sideWall by lazy {setOut(WALL_Y-BACK_Y,4.4)}
    private val points=ArrayList<V>(24)
    private fun drawWall(layers:List<Layer>,a:V,b:V) {
        val along=(b-a).unit()
        val mid=(a+b)*.5
        for(layer in layers) {
            path.rewind()
            var any=false
            for(q in layer.polygons) {
                if(cam.depth(mid+along*q[0]) < -1 && cam.depth(mid+along*q[2]) < -1)continue
                points.clear()
                for(i in q.indices step 2)points+=V(mid.x+along.x*q[i],mid.y+along.y*q[i],q[i+1])
                val clipped=cam.clip(points)
                if(clipped.size<3)continue
                val shown=clipped.map(cam::screen)
                if(shown.all {it.x<0} || shown.all {it.x>cam.w} || shown.all {it.y<0})continue
                shown.forEachIndexed {i,s->if(i==0)path.moveTo(s.x.toFloat(),s.y.toFloat()) else path.lineTo(s.x.toFloat(),s.y.toFloat())}
                path.finishContour();any=true
            }
            if(any) {fill(layer.rgb);c.drawPath(path,p)}
        }
    }

    /** The rival on the pitch beside yours, its lane (n: -1 to your left, 1 to your right). */
    private fun rival(stage:Stage,n:Int):String? {
        val lanes=stage.variant.child("lanes")
        if(stage.clock==null || abs(n)!=1)return null
        if(!stage.variant.has("many"))return if(n==1)lanes.keys().asSequence().firstOrNull {it!=stage.lane} else null
        val others=lanes.keys().asSequence().sorted().filter {it!=stage.lane}.toList()
        val inn=others.filter {lanes.child(it).isNull("out")}.ifEmpty {others}
        return inn.getOrNull(if(n==1)0 else 1)
    }
    /** The walls, the lanes down the floor, each lane's run-out and its timing board. */
    fun hall(stage:Stage,turned:Boolean) {
        fun f(y:Double)=if(turned)8-y else y
        fun fx(x:Double)=if(turned)-x else x
        drawWall(farWall,V(fx(-SIDE_X),f(BACK_Y)),V(fx(SIDE_X),f(BACK_Y)))
        drawWall(sideWall,V(fx(-SIDE_X),f(BACK_Y)),V(fx(-SIDE_X),f(WALL_Y)))
        drawWall(sideWall,V(fx(SIDE_X),f(BACK_Y)),V(fx(SIDE_X),f(WALL_Y)))
        drawWall(farWall,V(fx(-SIDE_X),f(WALL_Y)),V(fx(SIDE_X),f(WALL_Y)))
        lines(0xffffff,(-3..3).map {val x=fx((it+.5)*SPACING);V(x,f(-6.0)) to V(x,f(WALL_Y-.5))},2f)
        for(n in -2..2) {
            val x=fx(n*SPACING)
            val rgb=laneColour(n)
            fun strip(x0:Double,y0:Double,x1:Double,y1:Double,fill:Int)=flat(fill,x+x0,min(f(y0),f(y1)),x1-x0,abs(y1-y0))
            strip(-2.5,8.0,2.5,10.4,BAY)
            strip(-2.5,10.9,2.5,WALL_Y,rgb)
            strip(-2.5,10.4,2.5,10.9,0xfff6de)
            fills(0x1c2d3e,(0 until 20).map {i->
                val u=x-2.5+i*.25
                val v=min(f(10.4),f(10.9))+(if(i%2==1).25 else 0.0)
                listOf(V(u,v),V(u+.25,v),V(u+.25,v+.25),V(u,v+.25))
            })
            for(at in listOf(-2.98,2.76))strip(at,-6.0,at+.22,WALL_Y,rgb)
        }
        for(n in -2..2)board(n,stage,fx(n*SPACING),f(12.2),turned)
    }
    private fun board(n:Int,stage:Stage,x:Double,y:Double,turned:Boolean) {
        val v=stage.variant
        val clock=stage.clock
        val count=v.optLong("countdown",3000)
        val many=v.has("many")
        val lit=when {
            clock==null || clock>LIGHTS_FOR->0
            clock>=0->4
            else->min(3,floor((clock+count).toDouble()/count*3).toInt()+1).coerceAtLeast(0)
        }
        val half=1.15;val foot=.3;val top=.86;val lights=.5;val housing=.3;val e=.045
        fun plate(rgb:Int,w:Double,z0:Double,z1:Double)=face(rgb,wall(V(x-w,y),V(x+w,y),z0,z1))
        // each lane's time and lights stand low, below the race's words in every view
        plate(CREAM,half+e,foot-e,top+e);plate(CREAM,lights+e,top,top+housing+e)
        plate(0x192e40,half,foot,top);plate(0x192e40,lights,top,top+housing)
        val at=cam.screen(V(x,y,(foot+top)/2-.02))
        val k=cam.focal/at.z
        val lanes=v.child("lanes")
        val mine=lanes.child(stage.lane)
        val rival=rival(stage,n)
        if(at.z>.05 && k*(top-foot)>5*dp && clock!=null && (n==0 || rival!=null)) {
            val lane=if(n==0)mine else lanes.child(rival!!)
            val (words,rgb)=when {
                many && n==0->{
                    val all=lanes.keys().asSequence().map(lanes::child).toList()
                    stage.words.left(all.count {it.isNull("out")},all.size) to 0xffd23f
                }
                many->if(lane.isNull("out"))stage.words.name(rival!!) to 0xffffff else stage.words.out(rival!!) to 0xff5a4e
                !lane.isNull("time")->time(lane.optLong("time")) to laneColour(n)
                else->time(max(0,clock)) to 0xffd23f
            }
            text(words,at,k*(top-foot)*if(many).6 else .72,k*half*1.72,rgb,stage.font)
        }
        plate(laneColour(n),half,foot,foot+.06)
        val cracks=if(lit==0 && many && rival!=null)lanes.child(rival).optInt("cracks") else 0
        for(i in 0..2) {
            val b=cam.screen(V(x+(if(turned)1 else -1)*(i-1)*housing*.95,y,top+housing/2))
            val r=housing*.36*cam.focal/b.z
            if(b.z<.05 || r<dp)continue
            dot(if(lit==4)0x38d987 else if(i<lit || i<cracks)0xff5a4e else 0x3a3631,b.x,b.y,r)
        }
    }
    private fun time(ms:Long):String {
        val s=ms/1000
        return (if(s>=60)"${s/60}:${(s%60).toString().padStart(2,'0')}" else "$s")+"."+ms/100%10
    }
    private fun text(words:String,at:V,size:Double,wide:Double,rgb:Int,font:Typeface?) {
        if(font!=null)p.typeface=font
        fill(rgb);p.textAlign=Align.CENTER;p.textSize=size.toFloat()
        // a long name is drawn narrower, never out of its board
        val guess=words.length*size*.5
        c.save();c.translate(at.x.toFloat(),at.y.toFloat())
        if(guess>wide)c.scale((wide/guess).toFloat(),1f)
        c.drawText(words,0f,(size*.33).toFloat(),p)
        c.restore()
    }

    /** The other pitches, set out, farthest first, and your own lane's colour under your feet. */
    fun lanes(stage:Stage,turned:Boolean) {
        for(n in listOf(-2,-1,1,2).sortedByDescending {cam.depth(V((if(turned)-it else it)*SPACING,4.0))}) {
            val x=(if(turned)-n else n)*SPACING
            if(cam.depth(V(x,8.0))<near && cam.depth(V(x,0.0))<near)continue
            flat(TURF,x-2.5,0.0,5.0,8.0)
            for(i in 0..2)flat(STRIPE,x-2.5+2*i,0.0,1.0,8.0)
            lines(0xffffff,listOf(V(x-2.5,0.0) to V(x-2.5,8.0),V(x+2.5,0.0) to V(x+2.5,8.0),V(x-2.5,0.0) to V(x+2.5,0.0),V(x-2.5,8.0) to V(x+2.5,8.0)),1.2f)
            flat(laneColour(n),x-2.5,-1.3,5.0,.6)
        }
        flat(LANES[0],-2.5,if(turned)8.7 else -1.3,5.0,.6)
    }
}
