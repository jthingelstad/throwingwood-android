package com.throwingwood.renderer

import com.throwingwood.engine.*
import org.json.JSONObject
import kotlin.math.*

/** One kind of piece from the engine's wood.geometry, read once per engine. */
internal class Profile(private val o: JSONObject, private val long: Double = 1.0) {
    private val own = o.num("h",o.num("length",.15))
    val h = own*long
    val r = o.num("r",o.num("w",.07)*.5)
    val round = o.has("r")
    val notch = 1 - o.num("crownDepth",.073*h)/h
    val crown = o.optJSONArray("crownProfile")
    /** The rounded mesh's vertices, x y z in turn; an engine without them gets the box's corners. */
    val outline: DoubleArray = o.optJSONArray("outline")?.let { points ->
        // a longer one's ends go out as they are, and it is no thicker
        DoubleArray(points.length()*3) { points.getJSONArray(it/3).getDouble(it%3).let { v ->
            if (it%3==2) v+sign(v)*(h-own)/2 else v
        } }
    } ?: DoubleArray(24) { val k=it/3
        when(it%3) { 0->if(k and 1>0) r else -r; 1->if(k and 2>0) r else -r; else->if(k and 4>0) h/2 else -h/2 }
    }
    private val longer = mutableMapOf<Double,Profile>()
    /** This piece [times] its length (Power Kubb's Giant Baton). */
    fun times(times: Double) = if (times<=0 || times==1.0) this else longer.getOrPut(times) { Profile(o,times) }
}

/** A piece where it stands: its box (paint and depth order) and its rounded outline (silhouette
 *  and shadow), both in the world. The web's render/world.js solid. [red]: a kubb to hit first. */
/** [off]: how far to the right of the pitch the one it stands on is. */
internal class Solid(body: JSONObject, val shape: Profile, val red: Boolean = false, private val off: Double = 0.0) {
    val kind = body.str("kind")
    val team = body.str("team")
    val center = V(body)+V(off,0.0)
    /** A mode's own paint for the whole piece. */
    val wood: JSONObject? = body.optJSONObject("wood")
    /** Where its own grain comes from (the web's hashStr). */
    val seed = body.str("id").ifEmpty { "x" }.fold(-2128831035) { h,c -> (h xor c.code)*16777619 }
    private val q = V(body,"q")
    private val qw = body.num("qw",1.0)
    private fun turn(v: V): V { val t = q.cross(v)*2.0; return v + t*qw + q.cross(t) }
    val axes = listOf(turn(V(1.0,0.0)),turn(V(0.0,1.0)),turn(V(0.0,0.0,1.0)))
    fun at(x: Double, y: Double, z: Double) = center + axes[0]*x + axes[1]*y + axes[2]*z
    val outline by lazy { shape.outline.let { o -> List(o.size/3) { at(o[3*it],o[3*it+1],o[3*it+2]) } } }
    private var lit: Light? = null
    private var fallen = emptyList<V>()
    /** Its shadow's edge on the ground, kept while it stands still. */
    fun shadow(light: Light): List<V> {
        if (lit !== light) { lit = light; fallen = outline.map(light::cast).let { v -> hull(v).map(v::get) } }
        return fallen
    }
    /** Whether [body] is this piece, not moved since. */
    fun still(body: JSONObject, shape: Profile, red: Boolean = false) = this.shape===shape && this.red==red && kind==body.str("kind") &&
        team==body.str("team") && wood===body.optJSONObject("wood") && center==V(body)+V(off,0.0) && q==V(body,"q") && qw==body.num("qw",1.0)
    /** Half the box's length along the unit direction [n]. */
    fun reach(n: V) = shape.r*(abs(axes[0].dot(n))+abs(axes[1].dot(n))) + shape.h/2*abs(axes[2].dot(n))

    /** The box on the screen: left, top, right, bottom. All of it when a corner is behind the eye. */
    fun bounds(cam: Camera): DoubleArray {
        val b = doubleArrayOf(Double.MAX_VALUE,Double.MAX_VALUE,-Double.MAX_VALUE,-Double.MAX_VALUE)
        for (x in SIDES) for (y in SIDES) for (z in SIDES) {
            val s = cam.screen(at(x*shape.r,y*shape.r,z*shape.h/2))
            if (s.z < .05) return doubleArrayOf(-Double.MAX_VALUE,-Double.MAX_VALUE,Double.MAX_VALUE,Double.MAX_VALUE)
            b[0]=min(b[0],s.x); b[1]=min(b[1],s.y); b[2]=max(b[2],s.x); b[3]=max(b[3],s.y)
        }
        return b
    }
    /** Whether its silhouette is over a point of the screen. */
    fun covers(cam: Camera, x: Double, y: Double): Boolean {
        val points = outline.map(cam::screen)
        if (points.any { it.z < .05 }) return false
        val ring = hull(points).map(points::get)
        if (ring.size < 3) return false
        val sides = ring.indices.map { i -> ring[i].let { a -> ring[(i+1)%ring.size].let { b -> (b.x-a.x)*(y-a.y)-(b.y-a.y)*(x-a.x) } } }
        return sides.all { it >= 0 } || sides.all { it <= 0 }
    }
    private companion object { val SIDES = doubleArrayOf(-1.0,1.0) }
}

/** Whether [b] is in front of [a]: the separating axis that parts the two boxes most, and the
 *  side of the plane between them the eye is on. The web's frontOf; centre depth alone puts a
 *  long piece beside a short one the wrong way round. */
internal fun inFront(b: Solid, a: Solid, eye: V): Boolean {
    var gap = Double.NEGATIVE_INFINITY
    var front = false
    fun along(n: V) {
        val ra = a.reach(n); val rb = b.reach(n)
        val ca = a.center.dot(n); val cb = b.center.dot(n)
        val g = abs(cb-ca)-ra-rb
        if (g <= gap) return
        gap = g
        front = if (cb >= ca) eye.dot(n) > (ca+ra+cb-rb)/2 else eye.dot(n) < (ca-ra+cb+rb)/2
    }
    a.axes.forEach(::along)
    b.axes.forEach(::along)
    for (u in a.axes) for (v in b.axes) {
        val n = u.cross(v)
        if (n.dot(n) > 1e-12) along(n.unit())
    }
    return front
}

/** The order to paint in, back to front: far to near by centre, put right by [inFront] for every
 *  pair that meets on the screen. The web's depthOrder. */
internal fun paintOrder(solids: List<Solid>, cam: Camera): List<Solid> {
    val far = solids.sortedByDescending { cam.depth(it.center) }
    val box = far.map { it.bounds(cam) }
    val behind = Array(far.size) { mutableListOf<Int>() } // the pieces painted before this one
    for (i in far.indices) for (j in 0 until i) {
        val a = box[i]; val b = box[j]
        // the ink reaches a little past the box
        if (a[2]+2 < b[0]-2 || b[2]+2 < a[0]-2 || a[3]+2 < b[1]-2 || b[3]+2 < a[1]-2) continue
        if (inFront(far[i],far[j],cam.eye)) behind[i] += j else behind[j] += i
    }
    val left = far.indices.toMutableList()
    val out = ArrayList<Solid>(far.size)
    while (left.isNotEmpty()) {
        // a ring of pieces has no first one: take the farthest
        val next = left.firstOrNull { i -> behind[i].none { it in left } } ?: left.first()
        left.remove(next)
        out += far[next]
    }
    return out
}

/** The convex hull of [points] by x and y: their indices, in order round it. */
internal fun hull(points: List<V>): IntArray {
    if (points.size < 3) return points.indices.toList().toIntArray()
    // The farthest points eight ways round. Most of a piece is well inside them and needs no sort.
    val far = IntArray(8)
    val most = DoubleArray(8) { Double.NEGATIVE_INFINITY }
    fun reach(k: Int, d: Double, i: Int) { if (d > most[k]) { most[k] = d; far[k] = i } }
    for (i in points.indices) {
        val x = points[i].x; val y = points[i].y
        reach(0,x,i); reach(1,x+y,i); reach(2,y,i); reach(3,y-x,i)
        reach(4,-x,i); reach(5,-x-y,i); reach(6,-y,i); reach(7,x-y,i)
    }
    val corners = far.distinct().map(points::get)
    val cx = DoubleArray(corners.size) { corners[it].x }
    val cy = DoubleArray(corners.size) { corners[it].y }
    fun inside(v: V): Boolean {
        for (k in cx.indices) {
            val n = if (k+1 < cx.size) k+1 else 0
            if ((cx[n]-cx[k])*(v.y-cy[k])-(cy[n]-cy[k])*(v.x-cx[k]) <= 0) return false
        }
        return true
    }
    val order = points.indices.filterNot { inside(points[it]) }.sortedWith { i,j ->
        val a = points[i]; val b = points[j]
        if (a.x != b.x) a.x.compareTo(b.x) else a.y.compareTo(b.y)
    }
    val out = IntArray(points.size*2)
    var n = 0
    fun half(q: List<Int>) {
        val start = n
        for (i in q) {
            val v = points[i]
            while (n-start > 1) {
                val a = points[out[n-2]]; val b = points[out[n-1]]
                if ((b.x-a.x)*(v.y-a.y)-(b.y-a.y)*(v.x-a.x) > 0) break
                n--
            }
            out[n++] = i
        }
        n-- // the other half starts with it
    }
    half(order)
    half(order.asReversed())
    return out.copyOf(n)
}

/** A scene's light on the wood, the web's (render/<scene>.js `light`): [toward] it, how far a
 *  shadow goes per metre up, and the turn from it at which a face is in the shade or lit full. */
internal class Light(toward: V, val shadowX: Double, val shadowY: Double, val shadow: Int? = null,
                     private val awayBelow: Double = -.35, private val topAbove: Double = .75) {
    val toward = toward.unit()
    fun shaded(n: V) = n.dot(toward) <= awayBelow
    /** The wood's paint (wood.palette) on a face that looks along the unit [n]. */
    fun tone(n: V, end: Boolean) = when {
        shaded(n) -> if (end) "endShade" else "shade"
        end -> "end"
        n.dot(toward) >= topAbove -> "top"
        else -> "light"
    }
    /** Where [v]'s shadow falls on the ground. */
    fun cast(v: V): V { val z = max(0.0,v.z); return V(v.x+shadowX*z,v.y+shadowY*z) }

    companion object {
        private val sun = V(-.55,.3,1.0)
        private val day = Light(sun,.55,-.3)
        private val forge = Light(sun,.55,-.3,0xff2b2329.toInt())
        private val court = Light(sun,.23,-.13,0x7a233733)
        private val snow = Light(V(.78,.52,1.0),-.78,-.52,0xff3d4c66.toInt())
        private val night = Light(V(-.1,.62,1.0),.09,-.558,0x8001030a.toInt(),-.8,.72)
        private val neon = V(.12,-.2,1.0).let { Light(it,-.5*it.unit().x,-.5*it.unit().y,0x99000000.toInt(),-.8,.72) }
        // low over Team B's end, so it turns with the pitch
        private fun mars(f: Double) = Light(V(-.3*f,.75*f,.16),f*.3/.16,-f*.75/.16,0xff81513e.toInt())
        private val mars = mars(1.0)
        private val marsTurned = mars(-1.0)
        fun of(scene: String, turned: Boolean = false) = when(scene) {
            "court"->court; "forge"->forge; "snow"->snow; "night"->night; "neon"->neon
            "mars"->if (turned) marsTurned else mars
            else->day
        }
    }
}
