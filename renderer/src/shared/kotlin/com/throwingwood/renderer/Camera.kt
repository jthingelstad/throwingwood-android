package com.throwingwood.renderer

import com.throwingwood.engine.*
import org.json.JSONObject
import kotlin.math.*

internal data class V(val x: Double, val y: Double, val z: Double = 0.0) {
    constructor(o: JSONObject, prefix: String = "") : this(o.num(prefix+"x"),o.num(prefix+"y"),o.num(prefix+"z"))
    operator fun plus(v: V) = V(x+v.x, y+v.y, z+v.z)
    operator fun minus(v: V) = V(x-v.x, y-v.y, z-v.z)
    operator fun times(f: Double) = V(x*f, y*f, z*f)
    fun dot(v: V) = x*v.x + y*v.y + z*v.z
    fun cross(v: V) = V(y*v.z-z*v.y,z*v.x-x*v.z,x*v.y-y*v.x)
    fun unit() = this * (1 / sqrt(dot(this)).coerceAtLeast(.000001))
}

/** The 400 by 240 frame on the screen: [k] px to its px, its corner at [ox], [oy]. */
internal class Fit(val k: Double, val ox: Double, val oy: Double)
/** The whole frame in a [w] by [h] window, its middle in the middle, as the web's viewFor. */
internal fun frameFit(w: Float, h: Float) = min(w/400.0,h/240.0).let { Fit(it,(w-400*it)/2,(h-240*it)/2) }
/** A phone on its side under a tall scoreboard, Baseball's, its foot [under] px down (the web's layout.ts
 *  boardFit): aimed at a near kubb, the camera has the far baseline as high as the board, which hid the kubbs on
 *  it. The frame keeps its foot and shrinks until that line, frame y [line], stands clear. Null where nothing is
 *  hidden or the window is not a short wide one. [left], [room]: the pitch's own part of the window, px. */
internal fun boardFit(w:Float,h:Float,left:Float,room:Float,density:Float,under:Float,line:Double?):Fit? {
    if(line==null || under<=0f || h>1.05*w || h>460*density)return null
    val whole=min(room/400.0,h/240.0)
    val foot=under+20.0*density
    if((h-240*whole)/2+line*whole>=foot)return null
    val k=max(whole*.7,(h-foot)/(240-line))
    return Fit(k,left+(room-400*k)/2,h-240*k)
}
/** The far baseline's y in the 400 by 240 frame of [c], as the web's farFrameOf: above the frame for a near aim. */
internal fun farLine(c:JSONObject):Double?=Camera(c,400f,240f).let {it.screen(V(0.0,8.0))}
    .let {if(it.z<=.05)null else it.y}

internal class Camera(c: JSONObject, val w: Float, val h: Float, rail: Float=0f, left:Boolean=false, anchor:Boolean=false, val display:Boolean=false, wide:Boolean=false, whole:Boolean=false, place:Double?=null, fit:Fit?=null) {
    val eye = V(c,"p")
    val front = V(c,"f")
    val right = V(c,"r")
    val up = V(c,"u")
    // [place]: a kubb in hand on the near baseline, the picture lifted that much to clear its panel.
    // Upright the web's stills are as wide as the drawing, their middle at 42% of its height (stillFit).
    private val tall = place!=null && h > 1.05*w
    private val upright = h > 1.05*w && !whole && place==null
    private val room=if(upright || wide || tall) w else w-rail
    val scale=if(fit!=null)fit.k else if(display)1.0 else if(wide)min(w/400.0,h/240.0) else if(upright) w/400.0*1.3 else min(room/400.0,h/240.0)
    private val cx=if(fit!=null)fit.ox+c.num("cx")*fit.k else room/2+(if(!upright && !wide && !tall && left) rail else 0f)+(c.num("cx")-200)*scale
    private val far=V(0.0,8.0)-eye
    private val anchorY=if(anchor && far.dot(front)>.05)
        (c.num("cy")-c.num("f")*far.dot(up)/far.dot(front)).coerceIn(40.0,180.0) else 96.0
    private val cy=if(fit!=null)fit.oy+c.num("cy")*fit.k else if(display)c.num("cy") else if(upright && !wide) h*.41+(c.num("cy")-anchorY)*scale else (if(tall)h*.42 else h*.5)+(c.num("cy")-120)*scale-(place ?: 0.0)
    val focal = c.num("f")*scale
    fun depth(p: V) = (p.x-eye.x)*front.x + (p.y-eye.y)*front.y + (p.z-eye.z)*front.z
    fun screen(p: V): V {
        val relative = p-eye
        val d = relative.dot(front)
        val k = focal/max(.05,d)
        return V(cx+k*relative.dot(right),cy-k*relative.dot(up),d)
    }
    fun ground(x: Float, y: Float): V? {
        val ray = front*focal + right*(x-cx) - up*(y-cy)
        if (ray.z >= -1e-6) return null
        return eye + ray * (-eye.z/ray.z)
    }
    fun clip(vertices: List<V>): List<V> {
        if (vertices.all { depth(it) >= .05 }) return vertices
        var a = vertices.last()
        val out = mutableListOf<V>()
        for (b in vertices) {
            val za = depth(a)
            val zb = depth(b)
            if ((za >= .05) != (zb >= .05)) out.add(a+(b-a)*((.05-za)/(zb-za)))
            if (zb >= .05) out.add(b)
            a = b
        }
        return out
    }
}
