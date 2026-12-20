package com.throwingwood.renderer

import com.throwingwood.renderer.graphics.*
import com.throwingwood.engine.*
import org.json.JSONObject
import kotlin.math.*

/** Pure drawing. Camera and poses come from one engine frame, even during slow motion. */
// a drilled kubb's landing spot (PitchCanvas.landingSpot): the web's AIM.land, and its fill
private val LAND = 0xffffc93c.toInt()
private val LAND_FILL = 0x61ffc93c
// a drill's flight on the grass (PitchCanvas.flightShadow): the web's AIM.shadow, ink at 62%
private val SHADOW = 0x9e16130f.toInt()
private val NEON_SHADOW = 0x995ff0ff.toInt()

class PitchCanvas(engine: Engine) {
    var left=false
    var displayFont:Typeface=defaultBold
    private var from = engine
    private var geometry = engine.call("wood.geometry")
    private var palette = engine.call("wood.palette").child("scenes")
    private var sets = engine.call("wood.sets").child("sets")
    private var field = engine.call("wood.field")
    /** Draw with [engine]'s pieces, palette and field from now on: the board's engine (Session.use). */
    fun use(engine: Engine) {
        if (engine===from) return
        from=engine
        geometry=engine.call("wood.geometry")
        palette=engine.call("wood.palette").child("scenes")
        sets=engine.call("wood.sets").child("sets")
        field=engine.call("wood.field")
    }
    private val path = Path()
    private val p = newPaint().apply { strokeJoin = Join.ROUND; strokeCap = Cap.ROUND }
    private lateinit var c: Canvas
    private lateinit var cam: Camera
    private lateinit var colors: JSONObject
    private lateinit var set: JSONObject
    private var density = 1f
    private var ink = 0xff16130f.toInt()
    private fun JSONObject.rgb(key: String, fallback: Int = ink) = optInt(key,fallback) or Color.BLACK
    private fun line(a: V, b: V, color: Int, weight: Float) {
        if (a.z < .05 || b.z < .05) return
        p.style = Style.STROKE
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
        path.finishContour()
        p.style = Style.FILL
        p.color = fill
        c.drawPath(path,p)
        if (outline > 0) {
            p.style = Style.STROKE
            p.strokeWidth = outline
            p.color = border
            c.drawPath(path,p)
        }
    }
    // A drilled kubb's landing spot (the web's render/world.js drawLanding): a warm disc
    // with a ring and a solid dot in the middle, no cross, never white, so it is not
    // taken for the throw's dots or one of the pitch's lines.
    private fun landingSpot(at: V, radius: Double, rim: Int, density: Float) {
        fun around(r: Double) = (0 until 40).map { i -> at+V(cos(i*PI/20),sin(i*PI/20))*r }
        face(around(radius), LAND_FILL)
        val ring = (0..40).map { i -> cam.screen(at+V(cos(i*PI/20),sin(i*PI/20))*radius) }
        for ((a,b) in ring.zipWithNext()) line(a,b,rim,6.2f*density)
        for ((a,b) in ring.zipWithNext()) line(a,b,LAND,4f*density)
        face(around(radius*.28), LAND, 2*density, rim)
    }
    // The throw's path in the air: round white dots on ink every few px along the screen
    // path (the web's drawArc), never dashes like the pitch's lines. A dot inside the
    // landing spot's ring on the screen is left out, so a high arc climbing through it
    // from behind the throw never covers it.
    // A drill (the web's drawArc with a spot): the segments before `climb`, the rise to the
    // top of the flight, are drawn smaller and fainter, so the dots coming down into the
    // spot read as the end of the path.
    private fun throwDots(arc: List<V>, spot: List<V>?, rim: Int, density: Float, climb: Int = 0) {
        val gap = 9.0*density
        var left = 0.0
        for ((i, seg) in arc.zipWithNext().withIndex()) {
            val (a,b) = seg
            if (a.z < .05 || b.z < .05) continue
            val faint = i < climb
            val size = if (faint) .6f else 1f
            val edge = if (faint) (rim and 0xffffff) or 0x66000000 else rim
            val white = if (faint) 0x66ffffff else Color.WHITE
            val len = hypot(b.x-a.x,b.y-a.y)
            var t = left
            while (t <= len) {
                val f = if (len > 0) t/len else 0.0
                val x = a.x+(b.x-a.x)*f
                val y = a.y+(b.y-a.y)*f
                if (spot == null || !inside(spot, x, y)) {
                    p.style = Style.FILL
                    p.color = edge
                    c.drawCircle(x.toFloat(),y.toFloat(),3.5f*density*size,p)
                    p.color = white
                    c.drawCircle(x.toFloat(),y.toFloat(),2.25f*density*size,p)
                }
                t += gap
            }
            left = t-len
        }
    }
    // A drill's flight on the grass (the web's drawArcTrack with a spot): dashes under the
    // throw from the thrower to the landing spot's rim, the clear line to where it lands.
    private fun flightShadow(arc: List<V>, at: V, radius: Double, color: Int, density: Float) {
        val ground = arc.map { V(it.x, it.y) }
        val run = mutableListOf<V>()
        for ((a,b) in ground.zipWithNext()) {
            if (run.isEmpty()) run += a
            val da = hypot(a.x-at.x,a.y-at.y)
            val db = hypot(b.x-at.x,b.y-at.y)
            if (db <= radius) {
                if (da > radius) {
                    val f = (da-radius)/(da-db)
                    run += V(a.x+(b.x-a.x)*f, a.y+(b.y-a.y)*f)
                }
                break
            }
            run += b
        }
        val screen = run.map { cam.screen(it) }
        val on = 7.0*density
        val off = 6.0*density
        var phase = 0.0
        for ((a,b) in screen.zipWithNext()) {
            if (a.z < .05 || b.z < .05) continue
            val len = hypot(b.x-a.x,b.y-a.y)
            var t = 0.0
            while (t < len) {
                val inDash = phase < on
                val step = min(len-t, if (inDash) on-phase else on+off-phase)
                if (inDash && step > 0) {
                    val f0 = t/len; val f1 = (t+step)/len
                    p.style = Style.STROKE
                    p.strokeWidth = 3.5f*density
                    p.color = color
                    c.drawLine((a.x+(b.x-a.x)*f0).toFloat(),(a.y+(b.y-a.y)*f0).toFloat(),
                        (a.x+(b.x-a.x)*f1).toFloat(),(a.y+(b.y-a.y)*f1).toFloat(),p)
                }
                t += step
                phase = (phase+step) % (on+off)
            }
        }
    }
    private fun inside(poly: List<V>, x: Double, y: Double): Boolean {
        var odd = false
        var j = poly.size-1
        for (i in poly.indices) {
            val a = poly[i]; val b = poly[j]
            if ((a.y > y) != (b.y > y) && x < (b.x-a.x)*(y-a.y)/(b.y-a.y)+a.x) odd = !odd
            j = i
        }
        return odd
    }
    private fun quad(x: Double,y: Double,w: Double,h: Double,color: Int) =
        face(listOf(V(x,y),V(x+w,y),V(x+w,y+h),V(x,y+h)),color)
    private fun disk(v: V, radius: Double, color: Int) {
        val s = cam.screen(v)
        if (s.z < .05) return
        p.color = color
        p.style = Style.FILL
        c.drawCircle(s.x.toFloat(),s.y.toFloat(),(radius*cam.focal/s.z).toFloat(),p)
    }
    // Same world-space sampling as PitchRenderer.swift. The lawn inside the lines
    // stays clear and the tufts outside it don't move when the camera turns.
    private fun marks(step: Double): List<V> {
        val marks = mutableListOf<V>()
        var n = 0
        var x = -12.0
        while (x <= 12.0) {
            var y = -6.0
            while (y <= 22.0) {
                n++
                val u = x + (woodHash(n * 7 + 1) - .5) * step
                val v = y + (woodHash(n * 13 + 5) - .5) * step
                if (abs(u) >= 2.62 || v <= -.12 || v >= 8.12)
                    marks.add(V(u, v, woodHash(n * 31 + 11)))
                y += step
            }
            x += step
        }
        return marks
    }
    private val grass by lazy { marks(.42) }
    private val grains by lazy { marks(.36) }

    private fun rough(turf: Boolean, color: Int) {
        p.style = Style.FILL
        p.color = color
        path.rewind()
        var count = 0
        for (m in if (turf) grass else grains) {
            if (night && (abs(m.x)>6.5 || m.y !in -7.0..10.6)) continue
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
                path.finishContour()
            } else {
                val r = (.015f + m.z.toFloat() * .015f) * unit
                path.addRect(x-r,y-.55f*density,x+r,y+.55f*density,Direction.CW)
            }
            if (++count % 32 == 0) { c.drawPath(path,p); path.rewind() }
        }
        c.drawPath(path,p)
    }

    private val scenery=Scenery()
    private var id="day"
    private val night get()=id=="night"
    private val neon get()=id=="neon"
    private fun landscape(time:Double) {
        val ground=colors.child("ground")
        val paint=ground.rgb("pitch")
        scenery.background(c,cam,id,colors,time,density)
        if (!ground.optBoolean("noSpeck") && !neon)
            rough(id!="beach" && id!="snow" && id!="mars",ground.rgb("speck"))
        quad(-2.5,0.0,5.0,8.0,if(neon) Color.argb(87,10,60,80) else paint)
        when(id) {
            "tournament"->for (i in 0..2)quad(-2.5+i*2,0.0,1.0,8.0,ground.rgb("stripe",paint))
            "court"->{
                quad(-2.5,4.0,5.0,4.0,0xff2d6383.toInt())
                for(i in 1..4)quad(i-2.504,0.0,.008,8.0,0x470c2a33)
                for(i in 1..7)if(i!=4)quad(-2.5,i-.004,5.0,.008,0x470c2a33)
                for(y in listOf(-1.1,8.0))quad(-2.5,y,5.0,1.1,0xff548b83.toInt())
                for(i in 0..47) {
                    fun at(k:Int,r:Double)=V(cos(k*PI/24)*r,4+sin(k*PI/24)*r)
                    face(listOf(at(i,.3),at(i,.333),at(i+1,.333),at(i+1,.3)),ground.rgb("line"))
                }
            }
        }
        if(!neon)scenery.surroundings()
        val lines=field.getJSONArray("lines")
        fun markings(width:Double,color:Int) {
            for(i in 0 until lines.length()) {
                val l=lines.getJSONArray(i)
                val x=l.getDouble(0);val y=l.getDouble(1)
                quad(x-width/2,y-width/2,l.getDouble(2)-x+width,l.getDouble(3)-y+width,color)
            }
        }
        if(night || neon) {
            val glow=ground.optInt("glow")
            markings(.18,glow or 0x12000000);markings(.09,glow or 0x24000000)
            markings(.045,glow or (if(night)0x21000000 else 0x47000000))
        }
        markings(when(id){"bw"->.026;"night","neon"->.017;else->field.num("lineWidth")},ground.rgb("line"))
    }
    private val displayPieces=buildList {
        fun addPiece(kind:String,x:Double,y:Double,team:String="") {
            add(obj("kind" to kind,"x" to x,"y" to y,"z" to if(kind=="king").15 else .075,"team" to team))
        }
        addPiece("king",0.0,4.0)
        for(x in -2..2) {
            addPiece("kubb",x.toDouble(),0.0,"A");addPiece("kubb",x.toDouble(),8.0,"B")
        }
        for(y in listOf(0.0,4.0,8.0))for(x in listOf(-2.5,2.5))addPiece("stake",x,y)
    }

    /** OpeningPark.camera and the stills. Never open or move a live engine session. */
    fun preview(canvas:Canvas,w:Float,h:Float,scene:String="day",seconds:Double=2.94,tile:Boolean=false) {
        if(w<=0 || h<=0)return
        fun smooth(x:Double)=x*x*(3-2*x)
        val phase=(seconds/2.94).coerceIn(0.0,1.0)
        val arc=.66*phase+.34*smooth(phase)
        val wide=smooth(((w/h-.55)/.254).coerceIn(0.0,1.0))
        fun fit(a:Double,b:Double)=a+(b-a)*wide
        val angle=if(tile)0.0 else fit(-.268,.02)+fit(.27,.091)*arc
        val radius=1.082-.158*arc
        val d=if(tile)10.1 else fit(.717,1.655)*radius
        val x=if(tile)0.0 else -sin(angle)*d+fit(.032,.052)*(arc-.5)
        val z=if(tile)1.7 else fit(.45,.437)*radius
        val f=if(tile)w*.85 else fit(.301,.862)*h
        val camera=obj("px" to x,"py" to 4-cos(angle)*d,"pz" to z,"cx" to 200,"cy" to (if(tile).42 else .707)*h,
            "f" to f,"fx" to sin(angle),"fy" to cos(angle),"rx" to cos(angle),"ry" to -sin(angle),"uz" to 1)
        canvas.save();canvas.clipRect(0f,0f,w,h)
        prepare(canvas,Camera(camera,w,h,display=true),scene,when(scene) {
            "mars"->"nasa";"tournament"->"usa";"snow"->"minnesota";else->"classic"
        },if(tile)max(.5f,w/265f) else min(w/400f,h/240f),seconds+2.65)
        wood(displayPieces)
        scenery.weather()
        canvas.restore()
    }
    private fun prepare(canvas:Canvas,camera:Camera,scene:String,setId:String,scale:Float,time:Double,turned:Boolean=false) {
        c=canvas;cam=camera;id=scene;density=scale
        colors=palette.child(scene);set=sets.child(setId);ink=colors.rgb("ink")
        scenery.turned=turned
        landscape(time)
    }
    private fun wood(pieces:List<JSONObject>) {
        val sorted=pieces.sortedByDescending {cam.depth(V(it))}
        if(!neon)sorted.forEach {piece(it,true)}
        for(body in sorted) {
            if(night || neon) {
                val king=body.str("kind")=="king"
                val rgb=if(neon) {
                    if(king)0xff5c9d else colors.child("team").child(body.str("team")).optInt("lit",0x2be4ff)
                } else if(king)0xffcb5c else 0x70fcfc
                scenery.halo(V(body),if(king).32 else .17,rgb,.5)
            }
            piece(body,false)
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
            if(!shadow)return world
            return when(id) {
                "court"->V(world.x+.23*world.z,world.y-.13*world.z)
                "mars"->V(world.x+1.72*world.z,world.y-2.34*world.z)
                else->V(world.x+.55*world.z,world.y-.30*world.z)
            }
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
        val wood = colors.child(when {
            kind=="stake"->"stake"
            night && kind=="king"->"kingWood"
            else->"wood"
        })
        val edge=if(neon) {
            if(kind=="king")0xffff5c9d.toInt() else colors.child("team").child(body.str("team")).rgb("lit")
        } else ink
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
            if (shadow) {
                face(v,when(id){"mars"->0xff81513e.toInt();"court"->0xff677c6c.toInt();else->ink})
                continue
            }
            if (king && idx == count) continue
            if (idx>=count) { face(v,if (idx==count) cap else dark,stroke); continue }
            val fill = if (n.dot(V(-.55,-.85,1.0))>0) light else dark
            if (!king) face(v,fill,if (round) .45f else stroke,if (round && !neon) fill else edge)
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
                face(shape,Color.TRANSPARENT,stroke,edge)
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
             density: Float, lens: Boolean, cursor: JSONObject? = null, time:Double=0.0, bursts:List<JSONObject> = emptyList(),
             playback:PlaybackArt?=null,reduced:Boolean=false) {
        val camera = frame.optJSONObject("camera") ?: return
        val cameraView=Camera(camera,canvas.width.toFloat(),canvas.height.toFloat(),min(canvas.width*.32f,236*density),left,aiming)
        prepare(canvas,cameraView,scene,setId,density,if(reduced)0.0 else time,frame.str("view")=="B")
        val pieces=frame.items("items")
        if(frame.has("t"))playback?.draw(c,cam,scene,density,reduced)
        wood(pieces)
        scenery.weather()
        if(frame.has("t") && !reduced) {
            if(night || neon)impacts(frame.num("t"),bursts)
            playback?.hits?.draw(c,cam,scene,density,displayFont)
        }
        val aim = frame.child("aim")
        if (aiming) {
            val rim=if(night || neon)0xff02050a.toInt() else ink
            val trajectory=aim.items("arc")
            val m0 = cursor ?: aim.child("marker")
            val drill = aim.optBoolean("landing") && m0.has("x") && m0.optBoolean("shown", true)
            if (drill) flightShadow(trajectory.map { V(it) }, V(m0), m0.num("r",.20),
                if (neon) NEON_SHADOW else SHADOW, density)
            else if(aim.num("mix")>.01) {
                for(i in trajectory.indices step 2) {
                    val v=V(trajectory[i])
                    disk(v.copy(z=0.0),.019,0x5716130f)
                }
            }
            val m = cursor ?: aim.child("marker")
            // (kubb-engine 3.3.0, aim.landing) a drill's marker is where the kubb first touches the
            // ground: a landing spot, the dots never over it. A 3.2 drill keeps its target ring.
            val spot = aim.optBoolean("landing") && m.has("x") && m.optBoolean("shown", true)
            val spotRing = if (spot) {
                val at = V(m)
                val radius = m.num("r",.20)
                (0..40).map { i -> cam.screen(at+V(cos(i*PI/20),sin(i*PI/20))*radius) }
            } else null
            val world = trajectory.map { V(it) }
            val climb = if (spot) world.indices.maxByOrNull { world[it].z } ?: 0 else 0
            throwDots(world.map { cam.screen(it) }, spotRing, rim, density, climb)
            if (m.has("x")) {
                val at = V(m)
                val radius = m.num("r",.20)
                val ring = (0..40).map { i -> cam.screen(at+V(cos(i*PI/20),sin(i*PI/20))*radius) }
                if (spot) landingSpot(at, radius, rim, density) else {
                    for ((a,b) in ring.zipWithNext()) line(a,b,rim,4*density)
                    for ((a,b) in ring.zipWithNext()) line(a,b,0xfffff6dd.toInt(),1.8f*density)
                }
                if (lens) {
                    val x=cam.w*.50f
                    val y=cam.h*.26f
                    val r=64*density
                    p.style=Style.FILL
                    p.color=ink
                    c.drawCircle(x,y,r+3*density,p)
                    p.color=colors.child("ground").rgb("pitch")
                    c.drawCircle(x,y,r,p)
                    c.save()
                    path.rewind(); path.addCircle(x,y,r,Direction.CW); c.clipPath(path)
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
                p.style=Style.FILL
                p.color=ink
                c.drawCircle(x,y,12*density,p)
                p.color=if(end.optBoolean("ok")) Color.WHITE else 0xffe9725e.toInt()
                p.textSize=16*density
                p.textAlign=Align.CENTER
                c.drawText(end.str("which"),x,y+5*density,p)
            }
        }
    }

    private fun impacts(time:Double,bursts:List<JSONObject>) {
        for(burst in bursts) {
            val king=burst.str("kind")=="king"
            val age=(time-burst.num("start"))/if(king).84 else .42
            if(age !in 0.0..1.0 || burst.optBoolean("takenBack")) continue
            val at=V(burst.child("anchor"))
            val radius=if(king).56 else .23
            val rgb=when(id){"neon"->0x5ff0ff;"bw","snow"->0xffffff;else->0xffd23f}
            scenery.halo(at,radius*(1+age),rgb,.84*(1-age))
            for(i in 0 until if(king)28 else 14) {
                val a=i*2.4
                val d=radius*age*(1.3+woodHash(i))
                val v=at+V(d*cos(a),d*sin(a),radius*(age*(1.5+woodHash(i+4)*2)-age*age*3.1))
                if(v.z<0)continue
                val r=.016*(1-age)
                disk(v,r*1.35,ink);disk(v,r,if(i%2==0)Color.WHITE else rgb or Color.BLACK)
            }
        }
    }
}
