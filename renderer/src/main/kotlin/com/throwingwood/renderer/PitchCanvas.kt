package com.throwingwood.renderer

import android.graphics.*
import com.throwingwood.engine.*
import org.json.JSONObject
import kotlin.math.*

/** Pure drawing. Camera and poses come from one engine frame, even during slow motion. */
class PitchCanvas(engine: Engine) {
    var left=false
    private val geometry = engine.call("wood.geometry")
    private val palette = engine.call("wood.palette").child("scenes")
    private val sets = engine.call("wood.sets").child("sets")
    private val field = engine.call("wood.field")
    private val path = Path()
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND }
    private lateinit var c: Canvas
    private lateinit var cam: Camera
    private lateinit var colors: JSONObject
    private lateinit var set: JSONObject
    private var density = 1f
    private var ink = 0xff16130f.toInt()
    private fun JSONObject.rgb(key: String, fallback: Int = ink) = optInt(key,fallback) or Color.BLACK
    private fun line(a: V, b: V, color: Int, weight: Float) {
        if (a.z < .05 || b.z < .05) return
        p.style = Paint.Style.STROKE
        p.strokeWidth = weight
        p.color = color
        c.drawLine(a.x.toFloat(),a.y.toFloat(),b.x.toFloat(),b.y.toFloat(),p)
    }
    private fun face(v: List<V>, fill: Int, outline: Float = 0f, border: Int = ink) {
        val polygon = cam.clip(v)
        if (polygon.size < 3) return
        path.rewind()
        polygon.forEachIndexed { i, pt ->
            val s = cam.screen(pt)
            if (i == 0) path.moveTo(s.x.toFloat(),s.y.toFloat()) else path.lineTo(s.x.toFloat(),s.y.toFloat())
        }
        path.close()
        p.style = Paint.Style.FILL
        p.color = fill
        c.drawPath(path,p)
        if (outline > 0) {
            p.style = Paint.Style.STROKE
            p.strokeWidth = outline
            p.color = border
            c.drawPath(path,p)
        }
    }
    private fun quad(x: Double,y: Double,w: Double,h: Double,color: Int) =
        face(listOf(V(x,y),V(x+w,y),V(x+w,y+h),V(x,y+h)),color)
    private fun disk(v: V, radius: Double, color: Int) {
        val s = cam.screen(v)
        if (s.z < .05) return
        p.color = color
        p.style = Paint.Style.FILL
        c.drawCircle(s.x.toFloat(),s.y.toFloat(),(radius*cam.focal/s.z).toFloat(),p)
    }
    // Same world-space sampling as PitchRenderer.swift. The lawn inside the lines
    // stays clear and the tufts outside it don't move when the camera turns.
    private fun marks(step: Double): List<V> {
        fun hash(x: Int): Double {
            var n = (x xor 61 xor (x ushr 16)) * 9
            n = (n xor (n ushr 4)) * 0x27d4eb2d
            return (n xor (n ushr 15)).toUInt().toDouble() / 4294967296.0
        }
        val marks = mutableListOf<V>()
        var n = 0
        var x = -12.0
        while (x <= 12.0) {
            var y = -6.0
            while (y <= 22.0) {
                n++
                val u = x + (hash(n * 7 + 1) - .5) * step
                val v = y + (hash(n * 13 + 5) - .5) * step
                if (abs(u) >= 2.62 || v <= -.12 || v >= 8.12)
                    marks.add(V(u, v, hash(n * 31 + 11)))
                y += step
            }
            x += step
        }
        return marks
    }
    private val grass by lazy { marks(.42) }
    private val grains by lazy { marks(.36) }

    private fun rough(turf: Boolean, color: Int) {
        p.style = Paint.Style.FILL
        p.color = color
        path.rewind()
        var count = 0
        for (m in if (turf) grass else grains) {
            val pt = cam.screen(V(m.x,m.y))
            if (pt.z !in .3..30.0 || pt.x !in -10.0..cam.w+10.0 || pt.y !in -10.0..cam.h+10.0) continue
            val x = pt.x.toFloat()
            val y = pt.y.toFloat()
            val unit = (cam.focal / pt.z).toFloat()
            if (turf) {
                val h = (.035f + m.z.toFloat() * .03f) * unit
                val w = h * .45f
                path.moveTo(x-w-.45f*density,y-.8f*h)
                path.lineTo(x-.45f*density,y+.4f*density)
                path.lineTo(x+.45f*density,y+.4f*density)
                path.lineTo(x+.6f*w+.45f*density,y-h)
                path.lineTo(x+.25f*density,y-.36f*h)
                path.lineTo(x-.1f*w,y-1.1f*h)
                path.lineTo(x-.35f*density,y-.3f*h)
                path.close()
            } else {
                val r = (.015f + m.z.toFloat() * .015f) * unit
                path.addRect(x-r,y-.55f*density,x+r,y+.55f*density,Path.Direction.CW)
            }
            if (++count % 32 == 0) { c.drawPath(path,p); path.rewind() }
        }
        c.drawPath(path,p)
    }

    private fun landscape(scene: String,turn:Double) {
        val ground = colors.child("ground")
        val sky = colors.child("sky")
        p.shader = LinearGradient(0f,0f,0f,cam.h*.62f,sky.rgb("top",ground.rgb("sky")),sky.rgb("low",ground.rgb("haze")),Shader.TileMode.CLAMP)
        c.drawPaint(p)
        p.shader = null
        quad(-180.0,-160.0,360.0,340.0,ground.rgb("rough"))
        val paint = ground.rgb("pitch")
        val white = ground.rgb("line")
        if (!ground.optBoolean("noSpeck") && scene !in listOf("neon","court"))
            rough(scene !in listOf("beach","snow","mars"), ground.rgb("speck"))
        quad(-2.5,0.0,5.0,8.0,paint)
        when (scene) {
            "neon" -> {
                for (i in -20..20) {
                    val at = i*.5
                    quad(at,-4.0,.014,20.0,ground.rgb("grid"))
                    quad(-10.0,at,20.0,.014,ground.rgb("grid"))
                }
            }
            "tournament","court" -> {
                if (scene == "tournament") for (i in 0..2) quad(-2.5+i*2,0.0,1.0,8.0,ground.rgb("stripe",paint))
                for (x in listOf(-9.0,4.0)) quad(x,0.0,5.0,8.0,paint)
            }
            "beach" -> {
                quad(-120.0,12.0,240.0,140.0,0xff388fab.toInt())
                for (i in 1..48) quad(sin(7.0*i)*14,12.0+i*.26,1.6,.038,0xff92d8e6.toInt())
            }
        }
        if(scene=="day" && turn>.01) {
            // The park path is behind the far baseline, running left to right.
            val trail=(0..24).map { i-> V((i-12)*.62,12.0+sin(i*.26)*1.3) }
            for((a,b) in trail.zipWithNext())face(listOf(a,b,b+V(0.0,.7),a+V(0.0,.7)),0xffd1b97c.toInt())
            for(i in -10..10){
                val x=i*2.3
                val y=20.0+(i*i%7)
                val h=1.5+(i*i%6)*.36
                face(listOf(V(x-.13,y),V(x+.13,y),V(x+.08,y,h),V(x-.08,y,h)),0xff66472b.toInt(),density)
                for(j in -1..1) {
                    val center=V(x+j*.65,y,h+if(j==0).65 else .12)
                    disk(center,.91,ink)
                    disk(center,.855,if(i%2==0)0xff3b7133.toInt() else 0xff3e863e.toInt())
                }
            }
        }
        val lines = field.getJSONArray("lines")
        for (i in 0 until lines.length()) {
            val l = lines.getJSONArray(i)
            val x = l.getDouble(0)
            val y = l.getDouble(1)
            val width = field.num("lineWidth")
            quad(x-width/2,y-width/2,l.getDouble(2)-x+width,l.getDouble(3)-y+width,white)
        }
        if (scene in listOf("snow","night","mars","court","tournament")) for (i in 0..22) {
            val x = ((i*17)%23-11)*1.68
            val y = 11.1 + (i*7)%5
            val size = .6 + (i%5)*.12
            when (scene) {
                "snow","night" -> {
                    val tree = if (scene == "night") 0xff182535 else if (scene=="snow") 0xff376257 else 0xff205f39
                    face(listOf(V(x-.11,y),V(x+.11,y),V(x+.11,y,2.0),V(x-.11,y,2.0)),0xff684228.toInt())
                    disk(V(x,y,1+size),size,tree.toInt())
                    disk(V(x-.18,y-.06,1.25+size),size*.82,when(scene) {
                        "snow" -> Color.WHITE
                        "night" -> 0xff273a42.toInt()
                        else -> 0xff428d47.toInt()
                    })
                }
                "mars" -> disk(V(x,y,.1),size*.38,0xff713832.toInt())
                "tournament","court" -> {
                    val cloth = if (i%2==0) white else 0xff1e4784.toInt()
                    face(listOf(V(x-.9,y,1.5),V(x+.9,y,1.5),V(x,y,2.3)),cloth)
                    for (dx in listOf(-.82,.82)) line(cam.screen(V(x+dx,y)),cam.screen(V(x+dx,y,1.5)),ink,2f)
                }
            }
        }
        if (scene == "night") {
            disk(V(-2.0,12.0,.22),.39,0xfff66b2d.toInt())
            disk(V(-2.0,11.85,.21),.21,0xffffcf57.toInt())
        }
    }
    private fun piece(body: JSONObject, shadow: Boolean) {
        val origin = V(body)
        val kind = body.str("kind")
        val dims = geometry.child(kind)
        val h = dims.num("h",dims.num("length",.15))
        val r = dims.num("r",dims.num("w",.07)*.5)
        val depth = cam.depth(origin)
        if (depth < .05) return
        val screen = cam.screen(origin)
        val bound = h*cam.focal/depth
        if (screen.x < -bound || screen.x > cam.w+bound || screen.y < -bound || screen.y > cam.h+bound) return
        val q = V(body,"q")
        val qw = body.num("qw",1.0)
        fun pose(x: Double, y: Double,z: Double): V {
            val v = V(x,y,z)
            val t = q.cross(v)*2.0
            val world = origin + v + t*qw + q.cross(t)
            return if (shadow) V(world.x+.55*world.z,world.y-.30*world.z) else world
        }
        val round = kind=="baton" || kind=="stake"
        val count = if (round) 10 else 4
        fun ring(z: Double) = List(count) { i ->
            val angle = PI*2*i/count + PI/4
            val radius = if (round) r else r*sqrt(2.0)
            pose(cos(angle)*radius,sin(angle)*radius,z)
        }
        val bot = ring(-h/2)
        val top = ring(h/2)
        val wood = colors.child(if (kind=="stake") "stake" else "wood")
        val stroke = (density*.86f).coerceAtLeast(1f)
        val dark = if (shadow) ink else wood.rgb("shade")
        val light = if (shadow) ink else wood.rgb("light")
        val cap = if (shadow) ink else if (kind=="king") colors.rgb("kingMark") else set.rgb("head",wood.rgb("top"))
        fun side(index: Int): List<V> {
            val j = (index+1)%count
            return listOf(bot[index],bot[j],top[j],top[index])
        }
        val king = kind == "king"
        val notch = 1 - dims.num("crownDepth",.073*h)/h
        if (king && !shadow) {
            val floor = ring(h * (notch - .5))
            face(floor,wood.rgb("endShade",dark))
        }
        val faces = (0 until count).map { side(it) } + listOf(top,bot.reversed())
        for ((idx,v) in faces.withIndex()) {
            val n = (v[1]-v[0]).cross(v[2]-v[0])
            if (!shadow && n.dot(cam.eye-v[0]) <= 0) continue
            if (shadow) { face(v,ink); continue }
            if (king && idx == count) continue
            if (idx>=count) { face(v,if (idx==count) cap else dark,stroke); continue }
            val fill = if (n.dot(V(-.55,-.85,1.0))>0) light else dark
            if (!king) face(v,fill,if (round) .45f else stroke,if (round) fill else ink)
            fun point(t: Double, h: Double) = v[0]+(v[1]-v[0])*t+(v[3]-v[0])*h
            fun band(start: Double,end: Double,color: Int) = face(listOf(point(0.0,start),point(1.0,start),point(1.0,end),point(0.0,end)),color)
            if (king) {
                val profile = dims.optJSONArray("crownProfile")
                val tips = if (profile != null) List(profile.length()) { i ->
                    val cut = profile.getJSONArray(i)
                    point(cut.getDouble(0), 1-(1-notch)*cut.getDouble(1))
                } else List(5) { point(it*.25, if (it%2==0) 1.0 else notch) }
                val shape = tips + listOf(point(1.0,0.0),point(0.0,0.0))
                face(shape,fill)
                if (set.has("head")) face(tips + listOf(point(1.0,.66),point(0.0,.66)),set.rgb("head"))
                band(.66,.73,cap)
                if (bound >= 40*density && fill == light) {
                    line(cam.screen(point(.0,.6)),cam.screen(point(1.0,.6)),cap,stroke*.7f)
                    face(listOf(point(.5,.54),point(.72,.47),point(.5,.4),point(.28,.47)),cap)
                }
                for (x in listOf(.16,.81)) face(listOf(point(x,.06),point(x+.026,.06),
                    point(x+.032,.48),point(x,.48)),wood.rgb("grain"))
                face(shape,Color.TRANSPARENT,stroke)
            } else if (!round) {
                val bands = set.optJSONArray("bands")
                if (bands!=null) for (j in 0 until bands.length()) {
                    val b=bands.getJSONArray(j)
                    band(b.getDouble(0),b.getDouble(1),b.getInt(2) or Color.BLACK)
                }
            } else if (kind=="baton") {
                band(.07,.12,ink); band(.88,.93,ink)
            }
        }
    }
    internal fun hit(x: Float,y: Float) = if (::cam.isInitialized) cam.ground(x,y) else null
    fun draw(canvas: Canvas, frame: JSONObject, scene: String, setId: String, aiming: Boolean,
             density: Float, lens: Boolean, cursor: JSONObject? = null) {
        val camera = frame.optJSONObject("camera") ?: return
        c = canvas
        this.density = density
        cam = Camera(camera, c.width.toFloat(), c.height.toFloat(),min(c.width*.32f,236*density),left,aiming)
        colors = palette.child(scene)
        set = sets.child(setId)
        ink = colors.rgb("ink")
        landscape(scene,frame.child("aim").num("mix"))
        val pieces = frame.items("items").sortedByDescending { cam.depth(V(it)) }
        pieces.forEach { piece(it,true) }
        pieces.forEach { piece(it,false) }
        val aim = frame.child("aim")
        if (aiming) {
            val arc = aim.items("arc").map { cam.screen(V(it)) }
            p.pathEffect = DashPathEffect(floatArrayOf(6*density,5*density),0f)
            for ((a,b) in arc.zipWithNext()) {
                line(a,b,ink,4.2f*density)
                line(a,b,Color.WHITE,2.2f*density)
            }
            p.pathEffect = null
            val m = cursor ?: aim.child("marker")
            if (m.has("x")) {
                val at = V(m)
                val radius = m.num("r",.20)
                val ring = (0..40).map { i -> cam.screen(at+V(cos(i*PI/20),sin(i*PI/20))*radius) }
                for ((a,b) in ring.zipWithNext()) line(a,b,ink,4*density)
                for ((a,b) in ring.zipWithNext()) line(a,b,0xfffff6dd.toInt(),1.8f*density)
                if (lens) {
                    val x=cam.w*.50f
                    val y=cam.h*.26f
                    val r=64*density
                    p.style=Paint.Style.FILL
                    p.color=ink
                    c.drawCircle(x,y,r+3*density,p)
                    p.color=colors.child("ground").rgb("pitch")
                    c.drawCircle(x,y,r,p)
                    c.save()
                    path.rewind(); path.addCircle(x,y,r,Path.Direction.CW); c.clipPath(path)
                    for (b in pieces) {
                        val px=x+((b.num("x")-at.x)*r/.225).toFloat()
                        val py=y-((b.num("y")-at.y)*r/.225).toFloat()
                        p.color=if (b.optBoolean("toppled")) ink else colors.child("wood").rgb("top")
                        c.drawRect(px-r*.155f,py-r*.155f,px+r*.155f,py+r*.155f,p)
                    }
                    p.color=if (m.has("blocker")) 0xffffb000.toInt() else Color.WHITE
                    p.strokeWidth=2*density
                    c.drawLine(x-r,y,x+r,y,p); c.drawLine(x,y-r,x,y+r,p)
                    c.restore()
                }
            }
        }
        for(entry in frame.child("need").items("lying")) {
            for(end in entry.items("ends")) {
                val at=cam.screen(V(end.child("pose")))
                if(at.z<=.05)continue
                val x=at.x.toFloat()
                val y=at.y.toFloat()
                p.style=Paint.Style.FILL
                p.color=ink
                c.drawCircle(x,y,12*density,p)
                p.color=if(end.optBoolean("ok")) Color.WHITE else 0xffe9725e.toInt()
                p.textSize=16*density
                p.textAlign=Paint.Align.CENTER
                c.drawText(end.str("which"),x,y+5*density,p)
            }
        }
    }
}
