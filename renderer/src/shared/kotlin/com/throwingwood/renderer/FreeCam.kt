package com.throwingwood.renderer

import com.throwingwood.engine.*
import org.json.JSONObject
import kotlin.math.*

/**
 * A watcher's free camera, as the web's (render/freecam.js and game/free-camera.js): the wide
 * view's lens, carried round a point on the pitch. Until the first move the engine's own wide
 * camera is drawn untouched. Nothing is stored, and nothing in the match changes.
 */
class FreeCam {
    /** yaw: where the eye stands round the point, from +x. pitch: how high it looks down. dist: m. */
    internal data class Orbit(val yaw:Double,val pitch:Double,val dist:Double,val x:Double,val y:Double,val z:Double)
    /** The wide camera, or null while the thrower's view shows. */
    var lens:JSONObject?=null
        internal set(value) {
            field=value;shown=null
            if(value==null) { ease=null;orbit=null } else orbit=orbit?.let(::clamp)
        }
    internal var orbit:Orbit?=null
        private set(value) { if(field!=value) { field=value;shown=null;stirred=true;onMove() } }
    /** Moved since the last frame, which a still or paused pitch draws for it. */
    private var stirred=false
    internal var onMove:()->Unit={}
    private var ease:Pair<Orbit,Double>?=null
    private var shown:JSONObject?=null
    val moved get()=orbit!=null
    val easing get()=ease!=null || stirred

    internal fun camera(base:JSONObject):JSONObject {
        val o=orbit ?: return base
        val l=lens ?: return base
        return shown ?: cameraOf(o,l).also { shown=it }
    }
    private fun begin():Orbit? { ease=null;return orbit ?: lens?.let { clamp(orbitOf(it)) } }
    /** Round the point (radians) and over it. */
    fun turn(yaw:Double,pitch:Double) { begin()?.let { orbit=clamp(it.copy(yaw=it.yaw+yaw,pitch=it.pitch+pitch)) } }
    /** Closer (under 1) or farther. */
    fun zoom(factor:Double) { if(factor>0)begin()?.let { orbit=clamp(it.copy(dist=it.dist*factor)) } }
    /** One finger, or the mouse: turn, and raise or lower the eye. In the web's px (dp). */
    fun look(dx:Double,dy:Double)=turn(-dx*.006,dy*.004)
    fun wheel(px:Double)=zoom(exp(px.coerceIn(-200.0,200.0)*.0015))
    /** The ground under the finger goes with it: frame px. */
    fun drag(dx:Double,dy:Double) {
        val o=begin() ?: return
        val per=o.dist/max(1.0,lens!!.num("f"))
        val right=-dx*per
        val ahead=dy*per/max(.3,sin(o.pitch))
        orbit=clamp(o.copy(x=o.x-sin(o.yaw)*right-cos(o.yaw)*ahead,y=o.y+cos(o.yaw)*right-sin(o.yaw)*ahead))
    }
    /** RESET VIEW: eased back, at once with reduced motion. */
    fun reset(still:Boolean) { val o=orbit ?: return;if(still || lens==null)home() else {ease=o to 0.0;onMove()} }
    fun home() { ease=null;orbit=null }
    internal fun tick(seconds:Double) {
        stirred=false
        val (from,was)=ease ?: return
        val t=min(1.0,was+seconds/.45)
        if(t>=1)return home()
        ease=from to t
        val goal=clamp(orbitOf(lens ?: return home()))
        val e=t*t*(3-2*t)
        fun mix(a:Double,b:Double)=a+(b-a)*e
        orbit=Orbit(wrap(from.yaw+wrap(goal.yaw-from.yaw)*e),mix(from.pitch,goal.pitch),mix(from.dist,goal.dist),
            mix(from.x,goal.x),mix(from.y,goal.y),mix(from.z,goal.z))
    }

    companion object {
        /** How far two fingers turned, radians, clockwise on the screen. */
        fun turned(ax:Float,ay:Float,bx:Float,by:Float)=wrap(atan2(by.toDouble(),bx.toDouble())-atan2(ay.toDouble(),ax.toDouble()))
        internal fun wrap(a:Double):Double {
            val r=a%(2*PI)
            return if(r<=-PI)r+2*PI else if(r>PI)r-2*PI else r
        }
        internal fun orbitOf(c:JSONObject):Orbit {
            val x=c.num("lx",c.num("px")+c.num("fx"))
            val y=c.num("ly",c.num("py")+c.num("fy"))
            val z=c.num("lz",c.num("pz")+c.num("fz"))
            val dx=c.num("px")-x
            val dy=c.num("py")-y
            val dz=c.num("pz")-z
            val flat=hypot(dx,dy)
            return Orbit(atan2(dy,dx),atan2(dz,flat),hypot(flat,dz),x,y,z)
        }
        /** Held over the pitch and its margin, never under the grass, never straight down. */
        internal fun clamp(o:Orbit):Orbit {
            val dist=o.dist.coerceIn(2.5,24.0)
            val top=Math.toRadians(86.0)
            var pitch=o.pitch.coerceIn(Math.toRadians(4.0),top)
            if(o.z+dist*sin(pitch)<.35)pitch=min(top,asin(((.35-o.z)/dist).coerceIn(-1.0,1.0)))
            return Orbit(wrap(o.yaw),pitch,dist,o.x.coerceIn(-4.0,4.0),o.y.coerceIn(-2.5,10.5),o.z)
        }
        internal fun cameraOf(o:Orbit,lens:JSONObject):JSONObject {
            val at=V(o.x,o.y,o.z)
            val eye=at+V(cos(o.pitch)*cos(o.yaw),cos(o.pitch)*sin(o.yaw),sin(o.pitch))*o.dist
            val f=(at-eye).unit()
            val r=V(f.y,-f.x).unit()
            val u=r.cross(f)
            return obj("px" to eye.x,"py" to eye.y,"pz" to eye.z,"lx" to o.x,"ly" to o.y,"lz" to o.z,
                "fx" to f.x,"fy" to f.y,"fz" to f.z,"rx" to r.x,"ry" to r.y,"rz" to 0.0,"ux" to u.x,"uy" to u.y,"uz" to u.z,
                "f" to lens.num("f"),"cx" to lens.num("cx"),"cy" to lens.num("cy"))
        }
    }
}
