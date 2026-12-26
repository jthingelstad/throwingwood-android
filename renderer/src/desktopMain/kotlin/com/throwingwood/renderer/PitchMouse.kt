package com.throwingwood.renderer

import com.throwingwood.engine.*
import kotlin.math.*

/** The mouse on the pitch before a swing, as the web's: a click aims at what it is on, a drag on the target
 *  moves it and a drag on the thrower's mark moves where they stand. It never starts a throw. */
class PitchMouse(private val s:Session) {
    private enum class Grab { TARGET, STANCE, PITCH }
    private var grab:Grab?=null
    private var eye:Camera?=null
    private var from=V(0.0,0.0)
    private var last=V(0.0,0.0)
    private var moved=false
    private var millis=0L

    fun down(pitch:PitchCanvas,x:Float,y:Float,density:Float,time:Long) {
        grab=null
        val cam=pitch.seen ?: return
        if(!s.ready || s.lesson || s.stroke.phase!=TimedThrow.Phase.THROW)return
        val aim=s.state.child("aim")
        fun near(o:org.json.JSONObject,reach:Int)=o.has("x") && cam.screen(V(o)).let {it.z>.05 && hypot(it.x-x,it.y-y)<=reach*density}
        val mark=aim.child("marker")
        val inRing=mark.has("x") && cam.ground(x,y)?.let {hypot(it.x-mark.num("x"),it.y-mark.num("y"))<=mark.num("r",.20)}==true
        grab=if(inRing || near(mark,30))Grab.TARGET else if(near(aim.child("thrower"),26))Grab.STANCE else Grab.PITCH
        eye=cam;from=V(x.toDouble(),y.toDouble());last=from;moved=false;millis=time
    }
    fun move(x:Float,y:Float,density:Float,time:Long) {
        val held=grab ?: return
        val to=V(x.toDouble(),y.toDouble())
        val step=to-last
        val gone=max(1L,time-millis)
        val travel=(to-from).let {hypot(it.x,it.y)}/density
        val starting=!moved
        last=to;millis=time
        if(travel>SLOP)moved=true
        if(!moved || held==Grab.PITCH)return
        val cam=eye ?: return
        val aim=s.state.child("aim")
        if(held==Grab.STANCE) {
            cam.ground(x,y)?.let {s.aim("setStance",obj("x" to it.x,"y" to it.y))}
            return
        }
        if(aim.str("projectile")!="baton" || s.wide) {
            cam.ground(x,y)?.let {s.aim("setTarget",obj("x" to it.x,"y" to it.y,"snap" to false))}
            return
        }
        // a baton's target goes along the ground, slowly beside a piece, on the camera of the press
        val mark=aim.child("marker")
        if(!mark.has("x"))return
        val dx=step.x/density
        val dy=step.y/density
        val far=hypot(dx,dy)
        if(far==0.0)return
        val scale=pace(mark.num("x"),mark.num("y"),far*1000/gone)*if(starting)min(1.0,(travel-SLOP)/far) else 1.0
        val across=hypot(cam.right.x,cam.right.y).let {if(it>.2)V(cam.right.x/it,cam.right.y/it) else V(1.0,0.0)}
        s.aim("setTarget",obj("x" to mark.num("x")+(dx*across.x+dy*across.y)*scale,
            "y" to mark.num("y")+(dx*across.y-dy*across.x)*scale,"snap" to false))
    }
    fun up(pitch:PitchCanvas,x:Float,y:Float) {
        val held=grab ?: return
        grab=null;eye=null
        if(!moved && held!=Grab.STANCE)s.aimAt(pitch,x,y,held==Grab.TARGET)
    }
    /** Metres of pitch to a px of the mouse, the web's aimScale: [speed] is in px a second. */
    private fun pace(x:Double,y:Double,speed:Double):Double {
        val nearest=s.state.items("items").filter {(it.str("kind")=="kubb" || it.str("kind")=="king") && !it.optBoolean("toppled")}
            .minOfOrNull {hypot(x-it.num("x"),y-it.num("y"))} ?: Double.MAX_VALUE
        val t=max((speed-80)/260,(nearest-.1)/.15).coerceIn(0.0,1.0)
        return .002+.008*t*t*(3-2*t)
    }
    private companion object { const val SLOP=10 }
}
