package com.throwingwood.renderer

import com.throwingwood.renderer.graphics.*
import kotlin.math.*

/** What every drawn place is painted with, in metres on the ground: [Scenery] and the modes' own
 *  places ([Forge], [Speedway], [Ballpark]). Ground marks are projected and upright things turn to
 *  face the lens. A line `n` dp wide is the web's `n / kx`. */
internal open class Painter {
    lateinit var c:Canvas
    lateinit var cam:Camera
    val p=newPaint().apply { strokeJoin=Join.ROUND }
    val path=Path()
    var t=0.0
    var dp=1f
    var ink=0x16130f
    var pen=.02f
    /** px to the metre where [stand] draws. */
    var unit=1.0
    var horizon=0f
    var near=0.0
    /** Draws where [o] does now. */
    fun on(o:Painter) {
        c=o.c;cam=o.cam;t=o.t;dp=o.dp;horizon=o.horizon;near=cam.depth(V(0.0,4.0))
    }
    fun fill(rgb:Int,a:Double=1.0) {
        p.style=Style.FILL
        p.color=rgb or Color.BLACK
        p.alpha=(255*a).toInt().coerceIn(0,255)
    }
    fun edge(rgb:Int=ink,width:Float=pen) {
        fill(rgb);p.style=Style.STROKE;p.strokeWidth=width
    }
    fun poly(rgb:Int,vararg xy:Double,border:Boolean=true) {
        path.rewind()
        for(i in xy.indices step 2) {
            val x=xy[i].toFloat()
            val y=xy[i+1].toFloat()
            if(i==0)path.moveTo(x,y) else path.lineTo(x,y)
        }
        path.finishContour()
        fill(rgb);c.drawPath(path,p)
        if(border){edge();c.drawPath(path,p)}
    }
    fun box(rgb:Int,x:Double,y:Double,w:Double,h:Double,border:Boolean=true) {
        fill(rgb)
        c.drawRect(x.toFloat(),y.toFloat(),(x+w).toFloat(),(y+h).toFloat(),p)
        if(border) {
            edge()
            c.drawRect(x.toFloat(),y.toFloat(),(x+w).toFloat(),(y+h).toFloat(),p)
        }
    }
    fun dot(rgb:Int,x:Double,y:Double,r:Double,a:Double=1.0) {
        fill(rgb,a);c.drawCircle(x.toFloat(),y.toFloat(),r.toFloat(),p)
    }
    fun stroke(rgb:Int,x:Double,y:Double,X:Double,Y:Double,w:Double) {
        edge(rgb,w.toFloat());c.drawLine(x.toFloat(),y.toFloat(),X.toFloat(),Y.toFloat(),p)
    }
    open fun face(rgb:Int,points:List<V>,a:Double=1.0,pattern:Boolean=false) {
        val clipped=cam.clip(points)
        if(clipped.size<3)return
        path.rewind()
        trace(clipped)
        fill(rgb,a)
        c.drawPath(path,p)
    }
    /** [points], clipped before, added to [path]. */
    fun trace(points:List<V>,to:Path=path) {
        points.forEachIndexed {i,v->
            val s=cam.screen(v)
            if(i==0)to.moveTo(s.x.toFloat(),s.y.toFloat()) else to.lineTo(s.x.toFloat(),s.y.toFloat())
        }
        to.finishContour()
    }
    /** Polygons on the ground or standing, all in one fill; [seam] dp closes the hairline between
     *  neighbours. */
    fun fills(rgb:Int,polygons:List<List<V>>,seam:Float=0f,a:Double=1.0) {
        path.rewind()
        var any=false
        for(q in polygons) {
            val clipped=cam.clip(q)
            if(clipped.size<3)continue
            trace(clipped);any=true
        }
        if(!any)return
        fill(rgb,a);c.drawPath(path,p)
        if(seam>0) {edge(rgb,seam*dp);c.drawPath(path,p)}
    }
    /** Lines from one place to the next, [w] dp wide. */
    fun lines(rgb:Int,segments:List<Pair<V,V>>,w:Float,round:Boolean=false) {
        path.rewind()
        for((from,to) in segments) {
            val d0=cam.depth(from);val d1=cam.depth(to)
            if(max(d0,d1)<.06)continue
            val a=cam.screen(if(d0<.06)from+(to-from)*((.06-d0)/(d1-d0)) else from)
            val b=cam.screen(if(d1<.06)to+(from-to)*((.06-d1)/(d0-d1)) else to)
            path.moveTo(a.x.toFloat(),a.y.toFloat());path.lineTo(b.x.toFloat(),b.y.toFloat())
        }
        edge(rgb,w*dp);p.strokeCap=if(round)Cap.ROUND else Cap.BUTT
        c.drawPath(path,p)
        p.strokeCap=Cap.BUTT
    }
    /** A wall from [a] to [b], [z0] up to [z1] at a and [z2] at b. */
    fun wall(a:V,b:V,z0:Double,z1:Double,z2:Double=z1)=listOf(a.copy(z=z0),b.copy(z=z0),b.copy(z=z2),a.copy(z=z1))
    /** The ink line, px, of a thing [tall] px high (the web's inkFor). */
    fun inkFor(tall:Double)=(tall*.045).coerceIn(dp*1.0,dp*3.0).toFloat()
    fun flat(rgb:Int,x:Double,y:Double,w:Double,h:Double,a:Double=1.0)=
        face(rgb,listOf(V(x,y),V(x+w,y),V(x+w,y+h),V(x,y+h)),a)
    fun beam(rgb:Int,from:V,to:V,w:Float,alpha:Double=1.0) {
        val a=cam.screen(from)
        val b=cam.screen(to)
        if(a.z<=.05 || b.z<=.05)return
        edge(rgb,w*dp);p.alpha=(alpha*255).toInt()
        c.drawLine(a.x.toFloat(),a.y.toFloat(),b.x.toFloat(),b.y.toFloat(),p)
    }
    fun halo(v:V,r:Double,rgb:Int,alpha:Double) {
        val s=cam.screen(v)
        if(s.z<.15)return
        val x=s.x.toFloat();val y=s.y.toFloat();val radius=(r*cam.focal/s.z).toFloat()
        if(x+radius<0 || x-radius>cam.w || y+radius<0 || y-radius>cam.h || radius<=0)return
        fill(rgb,alpha)
        p.shader=RadialGradient(x,y,radius,rgb or Color.BLACK,rgb and 0xffffff,TileMode.CLAMP)
        c.drawCircle(x,y,radius,p)
        p.shader=null
    }
    inline fun stand(x:Double,y:Double,h:Double,draw:()->Unit) {
        val s=cam.screen(V(x,y))
        if(s.z<near)return
        val u=cam.focal/s.z
        val r=u*h
        unit=u
        if(s.x+r<0 || s.x-r>cam.w || s.y-1.5*r>cam.h || s.y+r<0)return
        val top=cam.screen(V(x,y,1.0))
        pen=((r*.045).coerceIn(dp*.65,dp*2.7)/u).toFloat()
        c.save()
        c.translate(s.x.toFloat(),s.y.toFloat())
        c.rotate(Math.toDegrees(atan2(top.x-s.x,s.y-top.y)).toFloat())
        c.scale(u.toFloat(),-u.toFloat())
        draw()
        c.restore()
    }
    fun sky(az:Double,el:Double):V {
        val a=Math.toRadians(az);val e=Math.toRadians(el)
        return cam.screen(cam.eye+V(-sin(a)*cos(e),cos(a)*cos(e),sin(e)))
    }
}
