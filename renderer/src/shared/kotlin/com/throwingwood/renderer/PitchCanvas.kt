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
// a field kubb on the baseline, which must fall first (the web's modes/baseball/paint.js)
private val FIRST_WOOD = obj("top" to 0xff8a78,"light" to 0xe2483d,"shade" to 0xa92d26,"end" to 0xff8a78,"endShade" to 0xc93a30,
    "grain" to 0xc93a30,"grainShade" to 0x8c241e,"ring" to 0xc93a30,"bevel" to 0xffb3a6)
// dp: the ring round a kubb in hand, and the room kept between its line and the panel under it
private const val HAND_RING=21f
private const val HAND_CLEAR=26f
// the two sides' colours, as on the web (render/palette.js TEAM)
private fun sideColor(side:String)=if(side=="B")0xff8e44ad.toInt() else 0xfff2b705.toInt()

class PitchCanvas(engine: Engine) {
    var left=false
    /** How much of the drawing's foot the panel of a kubb in hand covers, px. */
    var panel=0f
    var displayFont:Typeface=defaultBold
    private var from = engine
    private var geometry = shapes(engine)
    private var palette = palettes(engine)
    /** What the modes' own places show of the game (their pages feed it). */
    val stage=Stage()
    // A mode's own place is in no scene list: the day's paint on its own ground, as on the web.
    private fun palettes(engine:Engine):JSONObject {
        val scenes=engine.call("wood.palette").child("scenes")
        val day=scenes.child("day").toString()
        fun place(top:Int,low:Int,rough:Int,field:Int,line:Int=0xffffff)=JSONObject(day)
            .put("sky",obj("top" to top,"low" to low))
            .put("ground",obj("rough" to rough,"pitch" to field,"noSpeck" to true,"line" to line))
        val park=place(0x86c3e6,0xd8eef6,0x5a9d3a,0x66ad45)
        park.child("ground").put("stripe",0x70b84e)
        val forge=place(0x17152a,0x8c3426,0x554c55,0x6a6068,0xfff1d6)
            .put("ink",0x140f12).put("kingMark",0x3a1d10)
            .put("wood",obj("top" to 0xc3c6d2,"light" to 0x9296a6,"shade" to 0x565968,"end" to 0xa7abb9,"endShade" to 0x565968,
                "grain" to 0xff7a1a,"grainShade" to 0xd9480f,"ring" to 0xff7a1a,"bevel" to 0xe9ebf2))
            .put("kingWood",obj("top" to 0xffe08a,"light" to 0xe2a52b,"shade" to 0x8d5a12,"end" to 0xffd05a,"endShade" to 0x8d5a12,
                "grain" to 0xfff0b8,"grainShade" to 0xc47f1c,"ring" to 0x8d5a12,"bevel" to 0xfff3c8))
            .put("stake",obj("top" to 0x8d8998,"light" to 0x6d6a78,"shade" to 0x45424e,"end" to 0x8d8998,"endShade" to 0x45424e))
        return scenes.put("ballpark",park).put("forge",forge)
            .put("speedway",place(0x2f5a70,0x4a7c8f,0xb9854f,Speedway.TURF))
    }
    private var sets = engine.call("wood.sets").child("sets")
    private var field = engine.call("wood.field")
    /** Draw with [engine]'s pieces, palette and field from now on: the board's engine (Session.use). */
    fun use(engine: Engine) {
        if (engine===from) return
        from=engine
        geometry=shapes(engine)
        palette=palettes(engine)
        sets=engine.call("wood.sets").child("sets")
        field=engine.call("wood.field")
    }
    private fun shapes(engine: Engine): Map<String,Profile> {
        val all = engine.call("wood.geometry")
        return listOf("king","kubb","baton","stake").associateWith { Profile(all.child(it)) }
    }
    private val path = Path()
    private val boundary = Path()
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
        // In portrait the dots can be as wide as the far kubb. Leave a
        // gap around each visible target so players can see the actual wood.
        val margin=4.0*density
        val clear=standing.filter { (it.kind=="kubb" || it.kind=="king") && seen(it) }
            .map {it.bounds(cam)}.filter {it[2]-it[0]<cam.w}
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
                if ((spot == null || !inside(spot, x, y)) &&
                    clear.none {b->x>=b[0]-margin && x<=b[2]+margin && y>=b[1]-margin && y<=b[3]+margin}) {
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
    private fun flightShadow(arc: List<V>, at: V, radius: Double, color: Int, density: Float, dash: Double = 7.0, gap: Double = 6.0) {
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
        val on = dash*density
        val off = gap*density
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
    private var tuft=0.0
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
                if (h<tuft) continue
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
    private var terrain:Terrain?=null
    private fun landscape(time:Double) {
        val ground=colors.child("ground")
        val paint=ground.rgb("pitch")
        scenery.background(c,cam,id,colors,time,density)
        if (!ground.optBoolean("noSpeck") && !neon)
            rough(id!="beach" && id!="snow" && id!="mars",ground.rgb("speck"))
        quad(-2.5,0.0,5.0,8.0,if(neon) Color.argb(87,10,60,80) else paint)
        when(id) {
            "ballpark","tournament"->for (i in 0..2)quad(-2.5+i*2,0.0,1.0,8.0,ground.rgb("stripe",paint))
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
        // (a still has no match, and so none of its ground)
        if(!neon)terrain?.draw(c,cam,paint and 0xffffff,ground.rgb("stripe",paint) and 0xffffff,
            if(id in Stage.PLACES)null else ground.rgb("rough") and 0xffffff,scenery.turned,id=="bw",density)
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
        scenery.stage=stage.also {it.font=displayFont}
        landscape(time)
    }
    private var standing=emptyList<Solid>() // the last frame's
    private fun wood(pieces:List<JSONObject>,first:Set<String> = emptySet()) {
        val light=Light.of(id,scenery.turned)
        val before=standing
        val solids=pieces.mapIndexed { i,body ->
            val shape=geometry[body.str("kind")] ?: geometry.getValue("kubb")
            val red=body.str("id") in first
            before.getOrNull(i)?.takeIf { it.still(body,shape,red) } ?: Solid(body,shape,red)
        }
        standing=solids
        shadows(solids,light)
        for(solid in paintOrder(solids.filter(::seen),cam)) {
            if(night || neon) {
                val king=solid.kind=="king"
                val rgb=if(neon) {
                    if(king)0xff5c9d else colors.child("team").child(solid.team).optInt("lit",0x2be4ff)
                } else if(king)0xffcb5c else 0x70fcfc
                scenery.halo(solid.center,if(king).32 else .17,rgb,.5)
            }
            piece(solid,light)
        }
    }
    private fun seen(s: Solid): Boolean {
        val at = cam.screen(s.center)
        if (at.z < .05) return false
        val bound = s.shape.h*cam.focal/at.z
        return at.x >= -bound && at.x <= cam.w+bound && at.y >= -bound && at.y <= cam.h+bound
    }
    private fun trace(path: Path, screen: List<V>) {
        screen.forEachIndexed { i,s ->
            if (i==0) path.moveTo(s.x.toFloat(),s.y.toFloat()) else path.lineTo(s.x.toFloat(),s.y.toFloat())
        }
        path.finishContour()
    }
    // Every shadow in one fill, so two that overlap are no darker. Stakes cast none (the web's).
    private fun shadows(solids: List<Solid>, light: Light) {
        path.rewind()
        for (s in solids) if (s.kind!="stake") {
            val ground = cam.clip(s.shadow(light))
            if (ground.size > 2) trace(path,ground.map(cam::screen))
        }
        p.style = Style.FILL
        p.color = light.shadow ?: ink
        c.drawPath(path,p)
    }
    // Paint in the shade: the web's `shaded`, 42% of the way to ink.
    private fun shaded(rgb: Int): Int {
        fun mix(shift: Int) = ((rgb shr shift and 255)*.58+(0x16130f shr shift and 255)*.42).roundToInt() shl shift
        return Color.BLACK or mix(16) or mix(8) or mix(0)
    }
    // The faces are a box's (or a round stick's), cut to the outline of the rounded wood.
    private fun piece(s: Solid, light: Light) {
        val full = (density*.86f).coerceAtLeast(1f)
        // on the far baseline of an upright phone a kubb is all ink: the red of one to hit first must show
        val stroke = if (s.red) min(full,(.35*s.shape.r*cam.focal/cam.depth(s.center)).toFloat()) else full
        val edge = if (neon) {
            if (s.kind=="king") 0xffff5c9d.toInt() else colors.child("team").child(s.team).rgb("lit")
        } else ink
        val outline = s.outline.map(cam::screen)
        val whole = outline.all { it.z >= .05 }
        // a rounded corner has more points than the screen can show: keep those a third of a dp apart
        var last: V? = null
        val rim = if (whole) hull(outline).filter { i ->
            val v = outline[i]; val l = last
            (l == null || hypot(v.x-l.x,v.y-l.y) > density*.33).also { if (it) last = v }
        } else emptyList()
        if (whole) {
            boundary.rewind()
            trace(boundary,rim.map(outline::get))
            c.save()
            c.clipPath(boundary)
        }
        faces(s,light,stroke,edge)
        if (whole) {
            // The clip keeps the inner half of the ink. None from tip to tip of the king's
            // crown: that is open air, and the faces ink the cuts themselves.
            if (s.kind!="king") {
                p.style = Style.STROKE
                // a far stake is thinner than its ink would be: leave it most of its wood
                val thin = .35*s.shape.r*cam.focal/cam.depth(s.center)
                p.strokeWidth = 2*if (s.shape.round) min(stroke,thin.toFloat()) else stroke
                p.color = edge
                c.drawPath(boundary,p)
            } else {
                val floor = s.shape.h*(s.shape.notch-.5)
                fun tip(i: Int) = s.shape.outline[3*i+2] > floor
                for (k in rim.indices) {
                    val a = rim[k]; val b = rim[(k+1)%rim.size]
                    if (!tip(a) || !tip(b)) line(outline[a],outline[b],edge,2*stroke)
                }
            }
            c.restore()
        }
    }
    private fun faces(s: Solid, light: Light, stroke: Float, edge: Int) {
        val shape = s.shape
        val h = shape.h
        val round = shape.round
        val king = s.kind=="king"
        val kubb = s.kind=="kubb"
        val count = if (round) 16 else 4
        // round the outside of the circle or the square, so the faces reach the outline
        val radius = shape.r/cos(PI/count)
        fun ring(z: Double) = List(count) { i ->
            val angle = PI*2*i/count + PI/4
            s.at(cos(angle)*radius,sin(angle)*radius,z)
        }
        val bot = ring(-h/2)
        val top = ring(h/2)
        val wood = if (s.red) FIRST_WOOD else colors.child(when {
            s.kind=="stake"->"stake"
            (night || id=="forge") && king->"kingWood"
            else->"wood"
        })
        val mark = colors.rgb("kingMark")
        val notch = shape.notch
        if (king) face(ring(h*(notch-.5)),wood.rgb("endShade"))
        val bound = h*cam.focal/cam.depth(s.center)
        for (idx in 0 until count+2) {
            val end = idx >= count
            val j = (idx+1)%count
            val v = if (!end) listOf(bot[idx],bot[j],top[j],top[idx]) else if (idx==count) top else bot.reversed()
            val n = (v[1]-v[0]).cross(v[2]-v[0]).unit()
            if (n.dot(cam.eye-v[0]) <= 0 || king && idx==count) continue
            val dark = light.shaded(n)
            val fill = wood.rgb(light.tone(n,end))
            fun paint(rgb: Int) = if (dark) shaded(rgb) else rgb
            if (end) {
                face(v,if (kubb && idx==count && set.has("head")) paint(set.rgb("head")) else fill,stroke,edge)
                continue
            }
            if (!king) face(v,fill,if (round) .45f else stroke,if (round) fill else edge)
            fun point(t: Double, h: Double) = v[0]+(v[1]-v[0])*t+(v[3]-v[0])*h
            fun band(start: Double,end: Double,color: Int) = face(listOf(point(0.0,start),point(1.0,start),point(1.0,end),point(0.0,end)),color)
            if (king) {
                val profile = shape.crown
                val tips = if (profile != null) List(profile.length()) { i ->
                    val cut = profile.getJSONArray(i)
                    point(cut.getDouble(0), 1-(1-notch)*cut.getDouble(1))
                } else List(5) { point(it*.25, if (it%2==0) 1.0 else notch) }
                val side = tips + listOf(point(1.0,0.0),point(0.0,0.0))
                face(side,fill)
                if (set.has("head")) face(tips + listOf(point(1.0,.66),point(0.0,.66)),paint(set.rgb("head")))
                band(.66,.73,mark)
                if (bound >= 40*density && !dark) {
                    line(cam.screen(point(.0,.6)),cam.screen(point(1.0,.6)),mark,stroke*.7f)
                    face(listOf(point(.5,.54),point(.72,.47),point(.5,.4),point(.28,.47)),mark)
                }
                for (x in listOf(.16,.81)) face(listOf(point(x,.06),point(x+.026,.06),
                    point(x+.032,.48),point(x,.48)),wood.rgb(if (dark) "grainShade" else "grain"))
                face(side,Color.TRANSPARENT,stroke,edge)
            } else if (kubb) {
                val bands = set.optJSONArray("bands")
                if (bands!=null) for (k in 0 until bands.length()) {
                    val b=bands.getJSONArray(k)
                    band(b.getDouble(0),b.getDouble(1),paint(b.getInt(2) or Color.BLACK))
                }
            } else if (s.kind=="baton") {
                band(.07,.12,ink); band(.88,.93,ink)
            }
        }
    }
    internal fun hit(x: Float,y: Float) = if (::cam.isInitialized) cam.ground(x,y) else null
    /** The spot of the pitch under a point of the drawing, as { x, y }. */
    fun spot(x: Float,y: Float) = hit(x,y)?.let {obj("x" to it.x,"y" to it.y)}
    fun draw(canvas: Canvas, frame: JSONObject, scene: String, setId: String, aiming: Boolean,
             density: Float, lens: Boolean, cursor: JSONObject? = null, time:Double=0.0, bursts:List<JSONObject> = emptyList(),
             playback:PlaybackArt?=null,reduced:Boolean=false,parkAway:String?=null,free:FreeCam?=null,view:PitchView?=null,
             marks:Marks=Marks()) {
        val base = frame.optJSONObject("camera") ?: return
        val hand=marks.hand
        // the wide view fills the window itself, and a watcher may carry it round
        val wide=free?.lens!=null
        // the rail is kept clear in a window wider than it is tall
        val rail=if(canvas.height>1.05*canvas.width)0f else min(canvas.width*.32f,(if(canvas.height>=520*density)280 else 236)*density)
        val whole=hand==null && !wide && view?.standsIn(base)==true
        val camera=if(hand!=null)placeCamera else if(whole)view!!.shown(base,(canvas.width-rail)/density.toDouble(),canvas.height/density.toDouble())
            else free?.camera(base) ?: base
        val width=canvas.width.toFloat()
        val height=canvas.height.toFloat()
        val cameraView=if(hand!=null) {
            // the line, and the ring under it, stay clear of the panel
            val foot=Camera(camera,width,height,rail,left,place=0.0).screen(V(0.0,hand.free.first().num("y0"))).y
            Camera(camera,width,height,rail,left,place=max(0.0,foot+HAND_CLEAR*density-(height-panel)))
        } else Camera(camera,width,height,rail,left,aiming,wide=wide,whole=whole)
        tuft=if(whole)PitchView.TUFT*density else 0.0
        val turned=if(scene=="ballpark")frame.str("view","A")==parkAway else frame.str("view")=="B"
        terrain=stage.terrain
        prepare(canvas,cameraView,scene,setId,density,if(reduced)0.0 else time,turned)
        terrain=null
        var pieces=frame.items("items")
        if(hand!=null && cursor!=null)pieces=pieces.map {
            if(it.str("id")==hand.kubb)obj("id" to hand.kubb,"kind" to "kubb","team" to it.str("team"),
                "x" to cursor.num("x"),"y" to cursor.num("y"),"z" to .075) else it
        }
        if(frame.has("t"))playback?.draw(c,cam,scene,density,reduced)
        wood(pieces,marks.first)
        scenery.weather()
        if(frame.has("t") && !reduced) {
            if(night || neon)impacts(frame.num("t"),bursts)
            playback?.hits?.draw(c,cam,scene,density,displayFont)
        }
        if(hand!=null) {
            if(cursor!=null)handle(hand,cursor,density)
            return
        }
        val aim = frame.child("aim")
        if (aiming) {
            val rim=if(night || neon)0xff02050a.toInt() else ink
            val trajectory=aim.items("arc")
            val m0 = cursor ?: aim.child("marker")
            val drill = aim.optBoolean("landing") && m0.has("x") && m0.optBoolean("shown", true)
            if (drill) flightShadow(trajectory.map { V(it) }, V(m0), m0.num("r",.20),
                if (neon) NEON_SHADOW else SHADOW, density)
            else if(trajectory.size>1)flightShadow(trajectory.map { V(it) },V(trajectory.last()),0.0,0x4716130f,density,3.0,5.0)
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
        if(aiming && aim.has("thrower"))thrower(aim.child("thrower"),density)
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

    /** The ring round the kubb in hand, with an arrow each way it can still go: from this high it
     *  is a few dp wide and looks like the ones that stand already (the web's drawHandle). */
    private fun handle(hand:Placement,cursor:JSONObject,density:Float) {
        val at=cam.screen(V(cursor.num("x"),cursor.num("y")))
        if(at.z<.05)return
        val x=at.x.toFloat()
        val y=at.y.toFloat()-4*density
        val fill=sideColor(hand.side)
        val rim=0xff17140f.toInt()
        val arrow=7*density
        p.style=Style.STROKE
        for((width,color) in listOf(6f to rim,3f to fill)) {
            p.strokeWidth=width*density
            p.color=color
            c.drawCircle(x,y,HAND_RING*density,p)
        }
        for(way in listOf(-1,1)) {
            if(!hand.goes(way,cursor.num("x")))continue
            val tip=x+way*((HAND_RING+6)*density+arrow)
            path.rewind()
            path.moveTo(tip,y)
            path.lineTo(tip-way*arrow,y-arrow)
            path.lineTo(tip-way*arrow,y+arrow)
            path.finishContour()
            p.style=Style.STROKE
            p.strokeWidth=4*density
            p.color=rim
            c.drawPath(path,p)
            p.style=Style.FILL
            p.color=fill
            c.drawPath(path,p)
        }
    }

    /** A ring where the thrower stands and an arrow down the pitch (the web's drawThrower). */
    private fun thrower(t:JSONObject,density:Float) {
        val at=V(t.num("x"),t.num("y"))
        val ring=(0..40).map {i->cam.screen(at+V(cos(i*PI/20),sin(i*PI/20))*.2)}
        for((a,b) in ring.zipWithNext())line(a,b,ink,5.5f*density)
        for((a,b) in ring.zipWithNext())line(a,b,Color.WHITE,2.5f*density)
        val way=if(t.num("facing",1.0)<0)-1 else 1
        face(listOf(at+V(0.0,.42*way),at+V(-.12,.24*way),at+V(.12,.24*way)),Color.WHITE,2*density)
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
