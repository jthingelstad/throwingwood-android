package com.throwingwood.renderer

import com.throwingwood.renderer.graphics.*
import org.json.JSONObject
import kotlin.math.*

/** The pitch's own ground, the web's render/terrain.js: where it is harder or thicker its tone changes,
 *  in contours made once a match from the engine's `ground`. It is flat, and only looks. In a mode's own
 *  place, which has a floor of its own, only the pitch is toned. */
class Terrain private constructor(private val x:DoubleArray,private val y:DoubleArray,
    private val cells:List<Cell>,private val marks:DoubleArray) {
    private class Cell(val corners:IntArray,val inside:Boolean,val stripe:Boolean,val level:Int)
    private val sx=FloatArray(x.size)
    private val sy=FloatArray(x.size)
    private val seen=BooleanArray(x.size)
    private val paint=newPaint()
    private val groups by lazy {cells.groupBy {Triple(it.inside,it.stripe,it.level)}.toList()}
    private var drawn:List<Pair<Triple<Boolean,Boolean,Int>,Path>> =emptyList()
    private var pose=emptyList<Any>()
    private val dust=Path()

    internal fun draw(c:Canvas,cam:Camera,pitch:Int,stripe:Int,rough:Int?,turned:Boolean,mono:Boolean,dp:Float) {
        val now=listOf(cam.eye,cam.front,cam.focal,cam.w,cam.h,cam.screen(V(0.0,4.0)),turned)
        if(now!=pose) {pose=now;project(cam,turned)}
        if(!mono)for((key,path) in drawn) {
            val base=if(key.first)(if(key.second)stripe else pitch) else rough ?: continue
            paint.style=Style.FILL
            paint.color=tint(base,key.third) or Color.BLACK
            c.drawPath(path,paint)
        }
        if(marks.isNotEmpty() && rough!=null) {
            paint.style=Style.STROKE;paint.strokeWidth=.9f*dp;paint.strokeCap=Cap.ROUND
            paint.color=0x6b693e30
            c.drawPath(dust,paint)
        }
    }
    private fun at(px:Double,py:Double,turned:Boolean)=if(turned)V(-px,8-py) else V(px,py)
    private fun project(cam:Camera,turned:Boolean) {
        for(i in x.indices) {
            val s=cam.screen(at(x[i],y[i],turned))
            seen[i]=s.z>=.05;sx[i]=s.x.toFloat();sy[i]=s.y.toFloat()
        }
        drawn=groups.map {(key,list)->
            val path=Path()
            for(cell in list) {
                val q=cell.corners
                if(q.all {seen[it]}) {
                    if(q.all {sx[it]<0} || q.all {sx[it]>cam.w} || q.all {sy[it]<0} || q.all {sy[it]>cam.h})continue
                    for(k in q.indices)if(k==0)path.moveTo(sx[q[k]],sy[q[k]]) else path.lineTo(sx[q[k]],sy[q[k]])
                } else {
                    val clipped=cam.clip(q.map {at(x[it],y[it],turned)})
                    if(clipped.size<3)continue
                    clipped.map(cam::screen).forEachIndexed {k,s->
                        if(k==0)path.moveTo(s.x.toFloat(),s.y.toFloat()) else path.lineTo(s.x.toFloat(),s.y.toFloat())
                    }
                }
                path.finishContour()
            }
            key to path
        }
        dust.rewind()
        for(i in marks.indices step 4) {
            val a=cam.screen(at(marks[i],marks[i+1],turned));val b=cam.screen(at(marks[i+2],marks[i+3],turned))
            if(a.z<.05 || b.z<.05)continue
            dust.moveTo(a.x.toFloat(),a.y.toFloat());dust.lineTo(b.x.toFloat(),b.y.toFloat())
        }
    }
    companion object {
        private fun tint(rgb:Int,level:Int)=listOf(16,8,0).fold(0) {a,s->a or (((rgb shr s and 255)+level*3).coerceIn(0,255) shl s)}
        /** From the engine's `ground`, or null where the pitch is all one stuff. */
        fun of(ground:JSONObject):Terrain? {
            val g=ground.optJSONObject("pitch") ?: return null
            val hard=g.optJSONArray("hard") ?: return null
            val thick=g.optJSONArray("thick") ?: return null
            val nx=g.getInt("nx");val ny=g.getInt("ny");val step=g.getDouble("step")
            val x0=g.getDouble("x0");val y0=g.getDouble("y0")
            val tone=DoubleArray(nx*ny) {((.1*thick.getDouble(it)-.065*hard.getDouble(it))/4).coerceIn(-3.99,3.99)}
            if((0 until nx*ny).all {thick.getDouble(it)==0.0 && hard.getDouble(it)==0.0})return null
            val xs=ArrayList<Double>();val ys=ArrayList<Double>();val tones=ArrayList<Double>()
            for(j in 0 until ny)for(i in 0 until nx) {xs+=x0+i*step;ys+=y0+j*step;tones+=tone[j*nx+i]}
            val cells=mutableListOf<Cell>()
            val cuts=HashMap<Triple<Int,Int,Int>,Int>()
            // one triangle, split where its tone crosses a whole number
            fun bands(corners:IntArray,inside:Boolean,stripe:Boolean) {
                val low=floor(corners.minOf {tones[it]}).toInt()
                val high=floor(corners.maxOf {tones[it]}).toInt()
                var upper=corners.toList()
                for(level in low+1..high) {
                    val next=mutableListOf<Int>();val band=mutableListOf<Int>()
                    for(j in upper.indices) {
                        val a=upper[j];val b=upper[(j+1)%upper.size]
                        val below=tones[a]<level
                        (if(below)band else next)+=a
                        if(below==tones[b]<level)continue
                        val cut=cuts.getOrPut(Triple(min(a,b),max(a,b),level)) {
                            val t=(level-tones[a])/(tones[b]-tones[a])
                            xs+=xs[a]+(xs[b]-xs[a])*t;ys+=ys[a]+(ys[b]-ys[a])*t;tones+=level.toDouble()
                            xs.size-1
                        }
                        band+=cut;next+=cut
                    }
                    if(band.size>=3)cells+=Cell(band.toIntArray(),inside,stripe,level-1)
                    upper=next
                }
                if(upper.size>=3)cells+=Cell(upper.toIntArray(),inside,stripe,high)
            }
            val mars=g.optString("scene")=="mars"
            val tournament=g.optString("scene")=="tournament" && g.optString("surface")=="grass"
            val seed=g.optInt("seed")
            val marks=ArrayList<Double>()
            for(j in 0 until ny-1)for(i in 0 until nx-1) {
                val k=j*nx+i
                val x=x0+(i+.5)*step;val y=y0+(j+.5)*step
                val inside=abs(x)<2.5 && y>0 && y<8
                val stripe=inside && tournament && floor(x+2.5).toInt()%2==0
                bands(intArrayOf(k,k+1,k+nx+1),inside,stripe)
                bands(intArrayOf(k,k+nx+1,k+nx),inside,stripe)
                if(mars)for(n in 0..1) {
                    val s=seed+103*k+n*13
                    val u=x+(woodHash(s)-.5)*step;val v=y+(woodHash(s+1)-.5)*step
                    val w=.017+.027*woodHash(s+2)
                    marks+=u;marks+=v;marks+=u+w;marks+=v+w*.2
                }
            }
            return Terrain(xs.toDoubleArray(),ys.toDoubleArray(),cells.filter {it.level!=0 || it.inside},marks.toDoubleArray())
        }
    }
}
