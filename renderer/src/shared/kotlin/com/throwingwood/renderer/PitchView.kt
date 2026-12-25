package com.throwingwood.renderer

import com.throwingwood.engine.num
import com.throwingwood.engine.obj
import org.json.JSONObject
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * The whole pitch in the thrower's view, on a computer and a tablet: the web's pitch-view.js.
 * Drawing only. The engine is never told: the aim, the throw and every hash are the same, and a
 * tap goes through the camera the picture was drawn with. A phone keeps the engine's aim camera,
 * and so do the other side's throws, the raise and the wide view.
 */
class PitchView {
    /** On by default where the screen has the room; V turns it off and on. */
    var on=false
    /** Up for a moment on any screen: a move is being aimed, and may go anywhere. */
    var asked=false
    /** The system bars over and under the window, in dp: the pitch keeps clear of them with its controls. */
    var head=0.0
    var foot=0.0
    private var key=""
    private var camera=JSONObject()
    private var mix=0.0

    /** [dt] seconds on: ARC and TILT swing out to the engine's side view, and back. */
    internal fun tick(dt:Double,planning:Boolean) {
        val step=if(dt>0)dt/SWING else 1.0
        mix=if(on && planning)min(1.0,mix+step) else max(0.0,mix-step)
    }
    internal fun easing(planning:Boolean)=if(on && planning)mix<1 else mix>0
    internal fun standsIn(c:JSONObject)=(on || asked) && !c.has("kind")
    /** [w] x [h]: the room the pitch is drawn in, in dp. */
    internal fun shown(c:JSONObject,w:Double,h:Double):JSONObject {
        val k="$w:$h:$head:$foot"
        if(k!=key) { camera=fitted(w,h,head,foot);key=k }
        return if(mix>0)blend(camera,c,mix*mix*(3-2*mix)) else camera
    }

    private class Box(val left:Double,val right:Double,val top:Double,val sky:Double,val bottom:Double)
    private class Fitted(val f:Double,val cx:Double,val cy:Double,val eye:V=V(0.0,0.0),val size:Double=0.0)

    companion object {
        /** The engine's camera at a match's first throw, from the middle of the near baseline. [tall]: an
         *  upright phone, with the far baseline where the web has it. */
        internal fun opening(tall:Boolean)=look(V(0.0,-3.0,3.4),V(0.0,4.1),880.0,200.0,if(tall)170.2 else 94.318)
        /** Smaller grass than this (dp) is noise over so much land. */
        internal const val TUFT=3.0
        private const val SWING=.4
        private const val HIGH=10.0
        private const val BACK=2.0
        // the pitch's corners with a margin, and the far kubbs' tops
        private val KEEP=listOf(V(-2.8,-.3),V(2.8,-.3),V(-2.8,8.3),V(2.8,8.3),V(-2.8,8.3,.3),V(2.8,8.3,.3))

        private fun level(eye:V,box:Box):Fitted {
            val seen=KEEP.filter {it.y-eye.y>=.05}
            val us=seen.map {(it.x-eye.x)/(it.y-eye.y)}
            val vs=seen.map {(it.z-eye.z)/(it.y-eye.y)}
            val near=vs.min()
            val far=vs.max()
            val sky=-near*.12
            val f=minOf(2400.0,max(1.0,box.right-box.left)/max(1e-6,us.max()-us.min()),
                min(max(1.0,box.bottom-box.top)/max(1e-6,far-near),max(1.0,box.bottom-box.sky)/max(1e-6,sky-near)))
            val low=max(box.top+f*far,box.sky+f*sky)
            return Fitted(f,(box.left+box.right)/2-f*(us.min()+us.max())/2,(low+box.bottom+f*near)/2)
        }
        internal fun fitted(w:Double,h:Double,head:Double=0.0,foot:Double=0.0):JSONObject {
            val k=min(w/400,h/240)
            val left=200-w/k/2
            val top=120-h/k/2
            val box=Box(left+12/k,left+w/k-12/k,top+(min(96.0,h*.3)+head)/k,top,top+(h-24-foot)/k)
            val need=.6*(box.bottom-box.top)
            var best:Fitted?=null
            for(i in 0..32) {
                val back=BACK+i*.25
                for(j in 0..83) {
                    val eye=V(0.0,-back,1.7+j*.1)
                    val r=level(eye,box)
                    if(r.f*eye.z*(1/(back-.3)-1/(back+8.3))<need)continue
                    val size=r.f/(back+8.3)
                    if(best==null || size>best.size*1.0001)best=Fitted(r.f,r.cx,r.cy,eye,size)
                }
            }
            val b=best ?: V(0.0,-BACK,HIGH).let {eye->level(eye,box).let {Fitted(it.f,it.cx,it.cy,eye)}}
            return look(b.eye,b.eye+V(0.0,10.0),b.f,b.cx,b.cy)
        }
        internal fun blend(a:JSONObject,b:JSONObject,e:Double):JSONObject {
            fun m(k:String)=a.num(k)+(b.num(k)-a.num(k))*e
            return look(V(m("px"),m("py"),m("pz")),V(m("lx"),m("ly"),m("lz")),
                a.num("f")*(b.num("f")/a.num("f")).pow(e),m("cx"),m("cy"))
        }
        internal fun look(eye:V,at:V,f:Double,cx:Double,cy:Double):JSONObject {
            val d=(at-eye).unit()
            val r=V(d.y,-d.x).unit()
            val u=r.cross(d)
            return obj("px" to eye.x,"py" to eye.y,"pz" to eye.z,"lx" to at.x,"ly" to at.y,"lz" to at.z,
                "fx" to d.x,"fy" to d.y,"fz" to d.z,"rx" to r.x,"ry" to r.y,"rz" to 0.0,"ux" to u.x,"uy" to u.y,"uz" to u.z,
                "f" to f,"cx" to cx,"cy" to cy)
        }
    }
}
