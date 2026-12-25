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
// Power Kubb's kubbs: iron with the seam where the fire shows (the web's modes/power/forge.js IRON)
private val IRON = JSONObject("""{"head":16742938,"bands":[[0.4,0.5,16742938]]}""")
// the teams' colours, and each in the shade (render/palette.js TEAM)
private val TEAM_A = 0xfff2b705.toInt()
private val TEAM_A_DEEP = 0xffb98500.toInt()
private val TEAM_B = 0xff8e44ad.toInt()
private val TEAM_B_DEEP = 0xff5e2777.toInt()
// the painted ring round the foot of a team's kubb, of its height
private const val TEAM_FROM = .05
private const val TEAM_TO = .13
// what is drawn on a piece by its length on the screen, dp (render/world.js tune)
private const val GRAIN_FROM = 26
private const val RINGS_FROM = 34
private const val SET_FROM = 34
private const val BEVEL_FROM = 46
// the thinnest a field line is drawn, of the web's 400 by 240 frame
// the web's box faces: four corners, the axis they look along and which way; and the boulder's paint by axis
private val ROCK_FACES=listOf(listOf(0,2,6,4,0,-1),listOf(1,3,7,5,0,1),listOf(0,1,5,4,1,-1),listOf(2,3,7,6,1,1),listOf(0,1,3,2,2,-1),listOf(4,5,7,6,2,1))
private val ROCK=intArrayOf(0x765044,0x9b6e53,0xce9f80)
private const val LINE_MIN = .6
private val HOLES = listOf(Triple(.2,.3,.09),Triple(.55,.62,.12),Triple(.8,.25,.07),Triple(.35,.8,.07),Triple(.72,.86,.06))
// dp: the ring round a kubb in hand, and the room kept between its line and the panel under it
private const val HAND_RING=21f
private const val HAND_CLEAR=26f
// the two sides' colours, as on the web (render/palette.js TEAM)
private fun sideColor(side:String)=if(side=="B")TEAM_B else TEAM_A

class PitchCanvas(engine: Engine) {
    var left=false
    /** How much of the drawing's foot the panel of a kubb in hand covers, px. */
    var panel=0f
    /** How far down the window Baseball's scoreboard and its lines reach, px; 0 without it. */
    var board=0f
    private var farAt:Double?=null
    var displayFont:Typeface=defaultBold
    private var from = engine
    private var geometry = shapes(engine)
    private var palette = palettes(engine)
    /** What the modes' own places show of the game (their pages feed it). */
    val stage=Stage()
    /** No game on it: behind a lobby or on a picture, nothing of the last game played there. */
    private val bare=Stage()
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
            // the forged set is iron; a baton is plain wood in every set
            .put("baton",JSONObject(day).child("wood"))
            .put("wood",obj("top" to 0xc3c6d2,"light" to 0x9296a6,"shade" to 0x565968,"end" to 0xa7abb9,"endShade" to 0x565968,
                "grain" to 0xff7a1a,"grainShade" to 0xd9480f,"ring" to 0xff7a1a,"bevel" to 0xe9ebf2))
            .put("kingWood",obj("top" to 0xffe08a,"light" to 0xe2a52b,"shade" to 0x8d5a12,"end" to 0xffd05a,"endShade" to 0x8d5a12,
                "grain" to 0xfff0b8,"grainShade" to 0xc47f1c,"ring" to 0x8d5a12,"bevel" to 0xfff3c8))
            .put("stake",obj("top" to 0x8d8998,"light" to 0x6d6a78,"shade" to 0x45424e,"end" to 0x8d8998,"endShade" to 0x45424e))
        val hall=place(0x2f5a70,0x4a7c8f,0xb9854f,Speedway.TURF)
        hall.child("ground").put("stripe",Speedway.STRIPE)
        return scenes.put("ballpark",park).put("forge",forge).put("speedway",hall)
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
    private var advantage:Double?=null
    private fun landscape(time:Double) {
        val ground=colors.child("ground")
        val paint=ground.rgb("pitch")
        scenery.background(c,cam,id,colors,time,density)
        if (!ground.optBoolean("noSpeck") && !neon)
            rough(id!="beach" && id!="snow" && id!="mars",ground.rgb("speck"))
        quad(-2.5,0.0,5.0,8.0,if(neon) Color.argb(87,10,60,80) else paint)
        // mown stripes, on any ground that has them
        if(ground.has("stripe"))for(i in 0..2)quad(-2.5+i*2,0.0,1.0,8.0,ground.rgb("stripe",paint))
        when(id) {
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
        val segments=(0 until lines.length()).mapTo(ArrayList()) {i->
            lines.getJSONArray(i).let {V(it.getDouble(0),it.getDouble(1)) to V(it.getDouble(2),it.getDouble(3))}
        }
        // a kubb left standing in the field: how far up the pitch the other side may throw from
        advantage?.let {y-> for(i in 0..24)segments+=V(-2.5+i*.2,y) to V(min(2.5,-2.4+i*.2),y)}
        // true width on the ground, and never so thin that a far one is lost (the web's paintLines)
        val least=(LINE_MIN*if(cam.display)density.toDouble() else cam.scale).toFloat()
        fun markings(width:Double,color:Int,min:Float=0f) {
            for((a,b) in segments) {
                quad(a.x-width/2,a.y-width/2,b.x-a.x+width,b.y-a.y+width,color)
                if(min<=0f)continue
                val n=max(1,ceil(hypot(b.x-a.x,b.y-a.y)).toInt())
                for(i in 0 until n) {
                    val from=cam.screen(a+(b-a)*(i.toDouble()/n));val to=cam.screen(a+(b-a)*((i+1.0)/n))
                    if(from.z<.05 || to.z<.05)continue
                    p.style=Style.STROKE;p.strokeCap=Cap.BUTT;p.strokeWidth=min;p.color=color
                    c.drawLine(from.x.toFloat(),from.y.toFloat(),to.x.toFloat(),to.y.toFloat(),p)
                    p.strokeCap=Cap.ROUND
                }
            }
        }
        if(night || neon) {
            val glow=ground.optInt("glow")
            markings(.18,glow or 0x12000000);markings(.09,glow or 0x24000000)
            markings(.045,glow or (if(night)0x21000000 else 0x47000000))
        }
        markings(when(id){"bw"->.026;"night","neon"->.017;else->field.num("lineWidth")},ground.rgb("line"),least)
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
    /** The pitch before a match, as its first throw will see it: what a lobby stands over. [density]: px a dp. */
    fun opening(canvas:Canvas,w:Float,h:Float,scene:String,density:Float,whole:Boolean,seconds:Double=0.0,
                head:Double=0.0,foot:Double=0.0) {
        if(w<=0 || h<=0)return
        val rail=if(h>1.05*w)0f else min(w*.32f,(if(h>=520*density)280 else 236)*density)
        val camera=if(whole)PitchView.fitted((w-rail)/density.toDouble(),h/density.toDouble(),head,foot) else PitchView.opening(h>1.05*w)
        canvas.save();canvas.clipRect(0f,0f,w,h)
        tuft=if(whole)PitchView.TUFT*density else 0.0
        prepare(canvas,Camera(camera,w,h,rail,left,anchor=true,whole=whole),scene,setOf(scene),density,seconds)
        wood(displayPieces)
        scenery.weather()
        canvas.restore()
    }
    private fun setOf(scene:String)=when(scene) {"mars"->"nasa";"tournament"->"usa";"snow"->"minnesota";else->"classic"}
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
        tuft=0.0
        prepare(canvas,Camera(camera,w,h,display=true),scene,setOf(scene),if(tile)max(.5f,w/265f) else min(w/400f,h/240f),seconds+2.65)
        wood(displayPieces)
        scenery.weather()
        canvas.restore()
    }
    private fun prepare(canvas:Canvas,camera:Camera,scene:String,setId:String,scale:Float,time:Double,turned:Boolean=false,on:Stage=bare) {
        c=canvas;cam=camera;id=scene;density=scale
        colors=palette.child(scene);set=if(scene=="forge")IRON else sets.child(setId);ink=colors.rgb("ink")
        scenery.turned=turned
        scenery.stage=on.also {it.font=displayFont}
        landscape(time)
    }
    private var standing=emptyList<Solid>() // the last frame's
    private var rock:Profile?=null
    private fun wood(pieces:List<JSONObject>,first:Set<String> = emptySet()) {standing=wood(pieces,first,standing,0.0)}
    private val others=mutableMapOf<Int,List<Solid>>()
    private fun wood(pieces:List<JSONObject>,first:Set<String>,before:List<Solid>,off:Double):List<Solid> {
        val light=Light.of(id,scenery.turned)
        val solids=pieces.mapIndexed { i,body ->
            val shape=if(body.str("kind")=="rock")rock ?: geometry.getValue("kubb")
                else (geometry[body.str("kind")] ?: geometry.getValue("kubb")).times(body.num("long"))
            val red=body.str("id") in first
            before.getOrNull(i)?.takeIf { it.still(body,shape,red) } ?: Solid(body,shape,red,off)
        }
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
        return solids
    }
    /** The Speedway's other pitches, farthest first: the rivals' pieces as they stand, and one nobody plays on set up. */
    private fun neighbours(race:RaceBoard?) {
        fun off(n:Int)=(if(scenery.turned)-n else n)*Speedway.SPACING
        for(n in listOf(-2,-1,1,2).sortedByDescending {cam.depth(V(off(it),4.0))}) {
            if(cam.depth(V(off(n),8.0))<.3)continue
            val on=race?.beside(n) ?: if(race?.many==true)emptyList() else RaceBoard.STILL
            others[n]=wood(on.filter {it.str("kind")!="stake"}+RaceBoard.STAKES,emptySet(),others[n].orEmpty(),off(n))
        }
    }
    /** Kubb 99's field under its pieces: how full it is, the cracks in it, a ring where a kubb came down. */
    private fun field(race:RaceBoard) {
        val left=race.left
        val alpha=if(race.flash>0).55*race.flash else if(left<=0).42 else if(left==1).2 else 0.0
        val red=0xd8321f
        if(alpha>0)quad(-2.5,4.0,5.0,4.0,((alpha*255).roundToInt() shl 24) or if(race.flash>0 || left<=0)red else 0xf2a51a)
        fun marks(of:List<Pair<V,V>>,color:Int,width:Float) {for((a,b) in of)line(cam.screen(a),cam.screen(b),color,width*density)}
        // full: ruled off in red too, so it is not told by a tint alone
        if(left<=0)marks(listOf(V(-2.5,4.0),V(2.5,4.0),V(2.5,8.0),V(-2.5,8.0),V(-2.5,4.0)).zipWithNext(),Color.BLACK or red,5f)
        for(crack in RaceBoard.MARKS.take(race.cracks)) {
            marks(crack,0xff2c3a22.toInt(),4f);marks(crack,0xff120f0b.toInt(),2f)
        }
        for(r in race.rings()) {
            val wide=.12+.5*r.age
            marks((0..20).map {i->V(r.x+wide*cos(i*PI/10),r.y+wide*sin(i*PI/10))}.zipWithNext(),(((1-r.age)*255).roundToInt() shl 24) or r.colour,4f)
        }
    }
    /** The sender's number on a small plate over each sent kubb, clear of the kubbs and of each other: one with
     *  no room over its own goes higher, on a stem down to it. */
    private fun numbers(race:RaceBoard,pieces:List<JSONObject>) {
        class Body(val of:JSONObject,val x:Double,val y:Double,val foot:Double,val s:Double)
        class Box(val x0:Double,val x1:Double,val y0:Double,val y1:Double)
        val bodies=pieces.mapNotNull {
            if(it.str("kind")!="kubb" || it.optBoolean("toppled"))return@mapNotNull null
            val z=it.num("z",.075)
            val top=cam.screen(V(it.num("x"),it.num("y"),z+.08));val foot=cam.screen(V(it.num("x"),it.num("y"),z-.075))
            if(top.z<.05 || foot.z<.05)null else Body(it,top.x,top.y,foot.y,cam.focal/top.z)
        }
        val dp=density.toDouble()
        val gap=2*dp
        displayFont?.let {p.typeface=it}
        p.textAlign=Align.CENTER
        class Tag(val sent:RaceBoard.Sent,val x:Double,val top:Double,val y:Double,val w:Double,val h:Double,val size:Double)
        val laid=mutableListOf<Tag>()
        for(k in race.sent.sortedByDescending {it.at.num("y")}) {
            val b=bodies.find {it.of===k.at} ?: continue
            val size=(.12*b.s).coerceIn(12*dp,22*dp)
            p.textSize=size.toFloat()
            val w=max(size*1.15,p.measureText(k.tag)+6*dp)+4*dp
            val h=size*1.12+4*dp
            val boxes=(bodies.filter {it!==b}.map {Box(it.x-.035*it.s,it.x+.035*it.s,it.y,it.foot)}+laid.map {Box(it.x-it.w/2,it.x+it.w/2,it.y-it.h/2,it.y+it.h/2)})
                .filter {it.x0<b.x+w/2+gap && it.x1>b.x-w/2-gap}
            var bottom=b.y-gap
            do {
                val up=boxes.firstOrNull {it.y0<bottom+gap && it.y1>bottom-h-gap}
                if(up!=null)bottom=up.y0-gap-1e-6
            } while(up!=null)
            laid+=Tag(k,b.x,b.y,bottom-h/2,w,h,size)
        }
        for(t in laid)if(t.top-t.y>=6*dp+t.h/2)for((color,width) in listOf(ink to 4f,(Color.BLACK or t.sent.colour) to 2f))
            line(V(t.x,t.top,1.0),V(t.x,t.y,1.0),color,width*density)
        for(t in laid) {
            fun box(color:Int,by:Double) {
                p.style=Style.FILL;p.color=color
                c.drawRect((t.x-t.w/2+by).toFloat(),(t.y-t.h/2+by).toFloat(),(t.x+t.w/2-by).toFloat(),(t.y+t.h/2-by).toFloat(),p)
            }
            box(ink,0.0);box(Color.BLACK or t.sent.colour,2*dp)
            p.textSize=t.size.toFloat()
            val y=(t.y+t.size*.36).toFloat()
            p.style=Style.STROKE;p.strokeWidth=3*density;p.color=ink
            c.drawText(t.sent.tag,t.x.toFloat(),y,p)
            p.style=Style.FILL;p.color=Color.WHITE
            c.drawText(t.sent.tag,t.x.toFloat(),y,p)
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
    /** What a scene gives one piece: its ink, the light line inside its edges and its team's band
     *  (the web's litOf). A piece that lies in the neon is dimmed. */
    private class Trim(val ink: Int, val bevel: Int?, val band: Int?, val deep: Int?)
    private fun trim(s: Solid): Trim {
        val team = colors.child("team").child(s.team)
        return when {
            neon -> {
                val down = abs(s.axes[2].z) < .5 && s.center.z < .2
                if (s.kind=="king") Trim(if (down) 0xff7a2c4b.toInt() else 0xffff5c9d.toInt(),0xff7a2c4b.toInt(),null,null)
                else if (team.length()==0) Trim(0xff2be4ff.toInt(),null,null,null)
                else (team.rgb(if (down) "dim" else "lit")).let { Trim(it,team.rgb(if (down) "dimDeep" else "deep"),it,team.rgb(if (down) "dimDeep" else "deep")) }
            }
            id=="bw" -> Trim(ink,Color.WHITE,if (s.team=="A") Color.WHITE else ink.takeIf { s.team=="B" },if (s.team=="A") Color.WHITE else ink)
            id=="forge" -> if (s.kind=="stake" || s.kind=="baton") Trim(ink,null,null,null) else Trim(0xffffe6bd.toInt(),0xfffff6e2.toInt(),
                when(s.team) { "A"->TEAM_A; "B"->0xffb45fd6.toInt(); else->null },if (s.team=="A") TEAM_A_DEEP else 0xff7c3a9b.toInt())
            else -> Trim(ink,null,when(s.team) { "A"->TEAM_A; "B"->TEAM_B; else->null },if (s.team=="A") TEAM_A_DEEP else TEAM_B_DEEP)
        }
    }
    // The faces are a box's (or a round stick's), cut to the outline of the rounded wood.
    private fun piece(s: Solid, light: Light) {
        if (s.kind=="rock") return boulder(s)
        // a twentieth of the piece's length on the screen, 1 to 3.4 dp (the web's `sizes`)
        val tall = s.shape.h*cam.focal/cam.depth(s.center).coerceAtLeast(.05)
        val full = (tall/20).coerceIn(density.toDouble(),3.4*density).toFloat()
        // on the far baseline of an upright phone a kubb is all ink: the red of one to hit first must show,
        // and a far stake keeps most of its wood
        val thin = (.35*s.shape.r*cam.focal/cam.depth(s.center)).toFloat()
        val stroke = if (s.red || s.shape.round) min(full,2*thin) else full
        val trim = trim(s)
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
        faces(s,light,stroke,trim,tall/density)
        if (whole) {
            c.restore()
            // The silhouette. None from tip to tip of the king's crown: that is open air,
            // and the faces ink the cuts themselves.
            if (s.kind!="king") {
                p.style = Style.STROKE
                p.strokeWidth = stroke
                p.color = trim.ink
                c.drawPath(boundary,p)
            } else {
                val floor = s.shape.h*(s.shape.notch-.5)
                fun tip(i: Int) = s.shape.outline[3*i+2] > floor
                for (k in rim.indices) {
                    val a = rim[k]; val b = rim[(k+1)%rim.size]
                    if (!tip(a) || !tip(b)) line(outline[a],outline[b],trim.ink,stroke)
                }
            }
        }
    }
    /** Power Kubb's boulder: a broken cap, a bedding seam and a shadowed fracture on each face, in the
     *  face's own plane, so what stops a baton stays legible (the web's drawObstacle). */
    private fun boulder(s: Solid) {
        val cut = .24+.22*woodHash(woodHash(s.seed).toInt())
        fun corner(i: Int) = s.at(if (i and 1>0) s.shape.r else -s.shape.r,if (i and 2>0) s.shape.r else -s.shape.r,if (i and 4>0) s.shape.h/2 else -s.shape.h/2)
        for (f in ROCK_FACES) {
            val n = s.axes[f[4]]*f[5].toDouble()
            val reach = if (f[4]==2) s.shape.h/2 else s.shape.r
            if ((cam.eye-(s.center+n*reach)).dot(n) <= 0) continue
            val a = corner(f[0]); val across = corner(f[1])-a; val up = corner(f[3])-a
            fun patch(color: Int, vararg uv: Double) =
                face(List(uv.size/2) { a+across*uv[2*it]+up*uv[2*it+1] },color or Color.BLACK)
            val whole = f.take(4).map(::corner)
            face(whole,ROCK[f[4]] or Color.BLACK)
            if (f[4]==2) {
                patch(0xe6bc93,0.0,0.0,1.0,0.0,1.0,.22,.54,.6,cut,.43,0.0,.77)
                patch(0xa5755a,1.0,.22,1.0,1.0,.68,1.0,.54,.6)
            } else {
                patch(0x714f41,0.0,0.0,cut,.34,cut+.15,.76,0.0,1.0)
                patch(0x805d50,.5,0.0,1.0,0.0,1.0,.72,.82,.54)
                patch(0xcda582,0.0,.76,cut,.48,.62,.5,.88,.24,1.0,.26,1.0,.36,.88,.35,.66,.62,cut,.6,0.0,.89)
            }
            face(whole,Color.TRANSPARENT,.9f*density,0xff573e34.toInt())
        }
    }
    /** A face on the screen: [at] is across it and up it, both 0 to 1 (the web's faceAt). */
    private class Side(val v: List<V>) {
        fun at(s: Double, u: Double): V {
            val l = v[0]+(v[3]-v[0])*u; val r = v[1]+(v[2]-v[1])*u
            return l+(r-l)*s
        }
        fun height(from: Double, to: Double) = (at(.5,to)-at(.5,from)).let { hypot(it.x,it.y) }
    }
    private fun ring(points: List<V>, width: Double, color: Int, closed: Boolean = false) {
        path.rewind()
        points.forEachIndexed { i,s -> if (i==0) path.moveTo(s.x.toFloat(),s.y.toFloat()) else path.lineTo(s.x.toFloat(),s.y.toFloat()) }
        if (closed) path.finishContour()
        p.style = Style.STROKE; p.strokeWidth = width.toFloat(); p.color = color
        c.drawPath(path,p)
    }
    private fun blot(points: List<V>, color: Int) {
        path.rewind(); trace(path,points)
        p.style = Style.FILL; p.color = color
        c.drawPath(path,p)
    }
    private fun star(at: V, r: Double, points: Int, inner: Double, color: Int) = blot(List(points*2) { i ->
        val a = -PI/2+i*PI/points; val d = if (i%2==1) r*inner else r
        V(at.x+d*cos(a),at.y+d*sin(a))
    },color)
    /** The wood's grain: strokes along a side, placed by the piece's id so each keeps its own. */
    private fun grain(f: Side, seed: Int, n: Int, color: Int, width: Double) {
        path.rewind()
        for (i in 0 until n) {
            val s = .16+.68*(i+woodHash(seed+i*17))/n
            val u0 = .06+woodHash(seed+i*29)*.18
            val u1 = .62+woodHash(seed+i*41)*.32
            val a = f.at(s,u0); val m = f.at(s+(woodHash(seed+i*53)-.5)*.12,(u0+u1)/2); val b = f.at(s,u1)
            path.moveTo(a.x.toFloat(),a.y.toFloat())
            path.quadTo(m.x.toFloat(),m.y.toFloat(),b.x.toFloat(),b.y.toFloat())
        }
        p.style = Style.STROKE; p.strokeWidth = width.toFloat(); p.color = color
        c.drawPath(path,p)
    }
    /** End grain: rings round an off-centre pith. */
    private fun rings(f: Side, seed: Int, color: Int, width: Double) {
        val pc = .42+woodHash(seed)*.16; val pv = .42+woodHash(seed+3)*.16
        for (r in listOf(.14,.27,.4)) ring(List(21) { i ->
            val a = i/20.0*PI*2
            f.at((pc+r*cos(a)).coerceIn(.06,.94),(pv+r*sin(a)*(1+.08*sin(3*a+seed))).coerceIn(.06,.94))
        },width,color)
        val o = f.at(pc,pv)
        p.style = Style.FILL; p.color = color
        c.drawCircle(o.x.toFloat(),o.y.toFloat(),(width*.9).toFloat(),p)
    }
    /** What a painted set has on a kubb's head: stars, a cross, a wave or a cheese's holes. */
    private fun detail(f: Side, from: Double, to: Double, foot: Double, color: Int, ow: Double) {
        val mid = (from+to)/2
        val tall = f.height(from,to)
        when (set.str("detail")) {
            "stars" -> for (i in 1..3) star(f.at(i/4.0,mid),tall*.32,5,.45,color)
            "cross" -> blot(listOf(f.at(.3,foot),f.at(.4,foot),f.at(.4,1.0),f.at(.3,1.0)),color)
            "wave" -> ring(List(13) { i -> f.at(.08+i/12.0*.84,mid+sin(i*1.3)*(to-from)*.18) },max(ow*.7,tall*.12),color)
            "cheese" -> for ((s,v,r) in HOLES) oval(f.at(s,from+(to-from)*v),tall*r*1.4,tall*r*1.1,color)
        }
    }
    private fun oval(at: V, rx: Double, ry: Double, color: Int) = blot(List(16) { i -> V(at.x+rx*cos(i*PI/8),at.y+ry*sin(i*PI/8)) },color)
    /** The set's mark on the king's painted head. */
    private fun emblem(f: Side, from: Double, to: Double) {
        val mid = (from+to)/2
        val tall = f.height(from,to)
        val color = set.rgb("emblemRgb")
        val o = f.at(.5,mid)
        when (set.str("emblem")) {
            "star" -> star(o,tall*.38,5,.45,color)
            "northstar" -> star(o,tall*.42,4,.28,color)
            "cross" -> {
                blot(listOf(f.at(.06,mid+.02),f.at(.94,mid+.02),f.at(.94,mid-.02),f.at(.06,mid-.02)),color)
                blot(listOf(f.at(.32,to-.01),f.at(.42,to-.01),f.at(.42,from+.01),f.at(.32,from+.01)),color)
            }
            "cheese" -> for ((s,du,r) in listOf(Triple(.3,.02,.16),Triple(.66,-.01,.22))) oval(f.at(s,mid+du),tall*r,tall*r*.8,color)
        }
    }
    private fun faces(s: Solid, light: Light, stroke: Float, trim: Trim, tall: Double) {
        val shape = s.shape
        val h = shape.h
        val round = shape.round
        val king = s.kind=="king"
        val kubb = s.kind=="kubb"
        val edge = trim.ink
        val thin = stroke*.55f
        val count = if (round) 16 else 4
        // round the outside of the circle or the square, so the faces reach the outline
        val radius = shape.r/cos(PI/count)
        fun ring(z: Double) = List(count) { i ->
            val angle = PI*2*i/count + PI/4
            s.at(cos(angle)*radius,sin(angle)*radius,z)
        }
        val bot = ring(-h/2)
        val top = ring(h/2)
        val wood = if (s.red) FIRST_WOOD else s.wood ?: colors.child(when {
            s.kind=="stake"->"stake"
            s.kind=="baton" && id=="forge"->"baton"
            (night || id=="forge") && king->"kingWood"
            else->"wood"
        })
        val mark = if (neon) 0xffff5c9d.toInt() else colors.rgb("kingMark")
        val notch = shape.notch
        // a mode's iron has no painted crown
        val crown = king && set.has("emblem")
        if (king) face(ring(h*(notch-.5)),if (crown) shaded(set.rgb("head")) else wood.rgb("endShade"))
        val edges = mutableListOf<List<V>>()
        for (idx in 0 until count+2) {
            val end = idx >= count
            val j = (idx+1)%count
            val v = if (!end) listOf(bot[idx],bot[j],top[j],top[idx]) else if (idx==count) top else bot.reversed()
            val n = (v[1]-v[0]).cross(v[2]-v[0]).unit()
            if (n.dot(cam.eye-v[0]) <= 0 || king && idx==count) continue
            val dark = light.shaded(n)
            val fill = wood.rgb(light.tone(n,end))
            fun paint(rgb: Int) = if (dark) shaded(rgb) else rgb
            val near = v.all { cam.depth(it) >= .05 }
            val side = Side(v.map(cam::screen))
            fun bevel() {
                if (tall < BEVEL_FROM || dark || !near || round) return
                val o = side.at(.5,.5)
                ring(side.v.map { it+(o-it)*.07 },thin.toDouble(),trim.bevel ?: wood.rgb("bevel"),true)
            }
            if (end) {
                val painted = kubb && idx==count && set.has("head") && !s.red
                face(v,if (painted) paint(set.rgb("head")) else fill,if (round) stroke else 0f,edge)
                if (!painted && tall >= RINGS_FROM && near && kubb) rings(side,s.seed+idx,wood.rgb(if (dark) "grainShade" else "ring"),stroke*.45)
                bevel()
                if (!round) edges += v
                continue
            }
            if (!king) face(v,fill,if (round) .45f else 0f,if (round) fill else edge)
            fun point(t: Double, h: Double) = v[0]+(v[1]-v[0])*t+(v[3]-v[0])*h
            fun band(start: Double,end: Double,color: Int) = face(listOf(point(0.0,start),point(1.0,start),point(1.0,end),point(0.0,end)),color)
            val lines = wood.rgb(if (dark) "grainShade" else "grain")
            if (king) {
                val profile = shape.crown
                val tips = if (profile != null) List(profile.length()) { i ->
                    val cut = profile.getJSONArray(i)
                    point(cut.getDouble(0), 1-(1-notch)*cut.getDouble(1))
                } else List(5) { point(it*.25, if (it%2==0) 1.0 else notch) }
                val whole = tips + listOf(point(1.0,0.0),point(0.0,0.0))
                face(whole,fill)
                if (tall >= GRAIN_FROM && near) grain(Side(listOf(point(0.0,0.0),point(1.0,0.0),point(1.0,.6),point(0.0,.6)).map(cam::screen)),
                    s.seed+idx*7,3,lines,stroke*.5)
                if (crown) face(tips + listOf(point(1.0,.66),point(0.0,.66)),paint(set.rgb("head")))
                band(.66,.73,mark)
                if (tall >= 40 && !dark) {
                    line(cam.screen(point(.0,.6)),cam.screen(point(1.0,.6)),mark,stroke*.7f)
                    face(listOf(point(.5,.54),point(.72,.47),point(.5,.4),point(.28,.47)),mark)
                    if (crown && near) emblem(side,.73,notch)
                }
                face(whole,Color.TRANSPARENT,stroke,edge)
            } else if (kubb) {
                if (tall >= GRAIN_FROM && near) grain(side,s.seed+idx*101,if (tall >= GRAIN_FROM*2) 4 else 2,lines,stroke*.5)
                val team = trim.band
                if (team!=null) {
                    band(TEAM_FROM,TEAM_TO,if (dark) trim.deep ?: team else team)
                    // Black & White tells side A by a checker
                    if (id=="bw" && s.team=="A") {
                        val half = (TEAM_FROM+TEAM_TO)/2
                        for (k in 0 until 8) (if (k%2==0) TEAM_FROM else half).let { from ->
                            face(listOf(point(k/8.0,from),point((k+1)/8.0,from),point((k+1)/8.0,from+half-TEAM_FROM),point(k/8.0,from+half-TEAM_FROM)),ink)
                        }
                    }
                }
                val bands = set.optJSONArray("bands")
                if (bands!=null && !s.red) {
                    for (k in 0 until bands.length()) {
                        val b=bands.getJSONArray(k)
                        band(b.getDouble(0),b.getDouble(1),paint(b.getInt(2) or Color.BLACK))
                    }
                    if (tall >= SET_FROM && near && set.has("detailRgb")) bands.getJSONArray(0).let { b ->
                        detail(side,b.getDouble(0),b.getDouble(1),bands.optJSONArray(1)?.getDouble(0) ?: b.getDouble(0),paint(set.rgb("detailRgb")),stroke.toDouble())
                    }
                }
                bevel()
                edges += v
            }
        }
        // the box's own edges, thinner than its silhouette
        for (v in edges) face(v,Color.TRANSPARENT,thin,edge)
    }
    internal val seen get()=if(::cam.isInitialized)cam else null
    internal fun hit(x: Float,y: Float) = if (::cam.isInitialized) cam.ground(x,y) else null
    /** Where a place on the pitch is in the drawing, px, or null behind the eye. */
    fun point(x:Double,y:Double,z:Double=0.0):Pair<Float,Float>? = if(!::cam.isInitialized)null
        else cam.screen(V(x,y,z)).let {if(it.z<.05)null else it.x.toFloat() to it.y.toFloat()}
    /** The standing kubb or king whose wood is under a point of the drawing, the nearest to the eye: where it stands. */
    internal fun woodAt(x:Float,y:Float):V? {
        val eye=seen ?: return null
        return paintOrder(standing.filter {(it.kind=="kubb" || it.kind=="king") && it.axes[2].z>.7 && it.covers(eye,x.toDouble(),y.toDouble())},eye)
            .lastOrNull()?.center
    }
    /** The spot of the pitch under a point of the drawing, as { x, y }. */
    fun spot(x: Float,y: Float) = hit(x,y)?.let {obj("x" to it.x,"y" to it.y)}
    fun draw(canvas: Canvas, frame: JSONObject, scene: String, setId: String, aiming: Boolean,
             density: Float, lens: Boolean, cursor: JSONObject? = null, time:Double=0.0, bursts:List<JSONObject> = emptyList(),
             playback:PlaybackArt?=null,reduced:Boolean=false,parkAway:String?=null,free:FreeCam?=null,view:PitchView?=null,
             marks:Marks=Marks(),fx:PowerFx?=null) {
        val base = frame.optJSONObject("camera") ?: return
        val hand=marks.hand
        // somebody watching sees a raise as close as the players do, until they move the camera themself
        val raise=marks.raise
        val near=raise!=null && !(free?.lens!=null && free.moved)
        // the wide view fills the window itself, and a watcher may carry it round
        val wide=free?.lens!=null
        // the rail is kept clear in a window wider than it is tall
        val rail=if(canvas.height>1.05*canvas.width)0f else min(canvas.width*.32f,(if(canvas.height>=520*density)280 else 236)*density)
        val whole=hand==null && raise==null && !wide && view?.standsIn(base)==true
        val camera=if(hand!=null)placeCamera else if(whole)view!!.shown(base,(canvas.width-rail)/density.toDouble(),canvas.height/density.toDouble())
            else free?.camera(base) ?: base
        val width=canvas.width.toFloat()
        val height=canvas.height.toFloat()
        val cameraView=if(hand!=null) {
            // the line, and the ring under it, stay clear of the panel
            val foot=Camera(camera,width,height,rail,left,place=0.0).screen(V(0.0,hand.free.first().num("y0"))).y
            Camera(camera,width,height,rail,left,place=max(0.0,foot+HAND_CLEAR*density-(height-panel)))
        } else if(raise!=null && near) {
            if(raise.camera===placeCamera || raise.camera===placeFarCamera) {
                val foot=Camera(raise.camera,width,height,rail,left,place=0.0).screen(V(0.0,if(raise.camera===placeCamera).035 else 4.0)).y
                Camera(raise.camera,width,height,rail,left,place=max(0.0,foot+HAND_CLEAR*density-(height-panel)))
            } else {
                fun at(fit:Fit)=Camera(raise.camera,width,height,fit=fit)
                at(Raise.fit(raise,width,height,::at))
            }
        } else {
            // the last aim's far line holds through the flight, so the picture keeps its size
            if(aiming && !wide)farAt=farLine(camera)
            Camera(camera,width,height,rail,left,aiming,wide=wide,whole=whole,
                fit=if(wide || whole)null else boardFit(width,height,if(left)rail else 0f,width-rail,density,board,farAt))
        }
        tuft=if(whole)PitchView.TUFT*density else 0.0
        val end=raise?.frame ?: frame.str("view","A")
        val turned=if(scene=="ballpark")end==parkAway else end=="B"
        terrain=stage.terrain
        // (not while a kubb is raised or placed: the line is the next throw's)
        advantage=if(raise!=null || hand!=null)null else listOf(frame.child("aim"),frame.child("minimap"),frame).firstOrNull {it.has("advY") && !it.isNull("advY")}?.num("advY")
        prepare(canvas,cameraView,scene,setId,density,if(reduced)0.0 else time,turned,stage)
        terrain=null;advantage=null
        var pieces=raise?.items ?: frame.items("items")
        if(raise!=null) {
            for(o in raise.out)forbidden(V(o.num("x"),o.num("y")),o.num("r"),density)
            for(f in raise.prints)footprint(f,density)
        }
        if(hand!=null && cursor!=null)pieces=pieces.map {
            if(it.str("id")==hand.kubb)obj("id" to hand.kubb,"kind" to "kubb","team" to it.str("team"),
                "x" to cursor.num("x"),"y" to cursor.num("y"),"z" to .075) else it
        }
        val live=raise==null && frame.has("t")
        if(live)playback?.draw(c,cam,scene,density,reduced)
        if(fx!=null) {
            fx.reduced=reduced
            rock=fx.shape(rock)
            pieces=fx.pieces(if(raise==null)frame else obj("view" to raise.frame),pieces)
            fx.art.under(scenery)
        }
        val race=stage.board?.takeIf {scene=="speedway"}
        if(scene=="speedway")neighbours(race)
        if(race?.many==true) {
            field(race)
            pieces=race.pieces(pieces)
        }
        // On the grass and under the wood, as the web draws it (render/world.ts): the flight's shadow
        // and the target. The dots in the air come after the wood.
        val aim = frame.child("aim")
        val rim=if(night || neon)0xff02050a.toInt() else ink
        val m = cursor ?: aim.child("marker")
        val world = aim.items("arc").map { V(it) }
        // (kubb-engine 3.3.0, aim.landing) a drill's marker is where the kubb first touches the
        // ground: a landing spot, the dots never over it. A 3.2 drill keeps its target ring.
        val spot = aim.optBoolean("landing") && m.has("x") && m.optBoolean("shown", true)
        val ring = if (m.has("x")) V(m).let { at ->
            val radius = m.num("r",.20)
            (0..40).map { i -> cam.screen(at+V(cos(i*PI/20),sin(i*PI/20))*radius) }
        } else emptyList()
        val spotRing = if (spot) ring else null
        val climb = if (spot) world.indices.maxByOrNull { world[it].z } ?: 0 else 0
        if (aiming && !wide && raise==null && hand==null) {
            if (spot) flightShadow(world, V(m), m.num("r",.20), if (neon) NEON_SHADOW else SHADOW, density)
            else if(world.size>1)flightShadow(world,world.last(),0.0,0x4716130f,density,3.0,5.0)
            if (m.has("x")) {
                val at = V(m)
                val radius = m.num("r",.20)
                if (spot) landingSpot(at, radius, rim, density) else {
                    val sight=if(id=="bw")Color.WHITE else 0xfffff6c8.toInt()
                    if(id!="bw")face((0 until 40).map {i->at+V(cos(i*PI/20),sin(i*PI/20))*radius},0x2efff6c8)
                    // the cross in the middle, which the aim is put on
                    val arm=radius*.45
                    val cross=listOf(V(-arm,0.0) to V(arm,0.0),V(0.0,-arm) to V(0.0,arm)).map {(a,b)->cam.screen(at+a) to cam.screen(at+b)}
                    for ((a,b) in ring.zipWithNext()) line(a,b,rim,5.2f*density)
                    for ((a,b) in ring.zipWithNext()) line(a,b,sight,3*density)
                    for ((a,b) in cross)line(a,b,rim,4.7f*density)
                    for ((a,b) in cross)line(a,b,sight,2.5f*density)
                }
            }
        }
        wood(pieces,marks.first)
        if(race?.many==true)numbers(race,pieces)
        fx?.art?.over(scenery,if(raise==null)frame else obj())
        scenery.weather()
        if(live && !reduced) {
            if(night || neon)impacts(frame.num("t"),bursts)
            playback?.hits?.draw(c,cam,scene,density,displayFont)
        }
        if(hand!=null) {
            if(cursor!=null)handle(hand,cursor,density)
            return
        }
        if(raise!=null) {
            if(raise.need!=null && near)numbers(raise,density)
            return
        }
        if (aiming && !wide) {
            throwDots(world.map { cam.screen(it) }, spotRing, rim, density, climb)
            if (m.has("x")) {
                val at = V(m)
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
        if((aiming || marks.stands) && aim.has("thrower"))thrower(aim.child("thrower"),density)
    }

    /** A circle a penalty kubb must stay out of (the web's drawKeepOut). */
    private fun forbidden(at:V,r:Double,density:Float) {
        val ring=(0 until 48).map {i->at+V(cos(i*PI/24),sin(i*PI/24))*r}
        face(ring,if(id=="bw")Color.TRANSPARENT else 0x52e5484d)
        val on=ring.map(cam::screen)
        for(i in on.indices step 2)line(on[i],on[(i+1)%on.size],if(id=="bw")ink else 0xffc42b31.toInt(),2*density)
    }
    /** Where an end's face would stand (the web's drawFootprints). */
    private fun footprint(f:Footprint,density:Float) {
        val u=V(cos(f.angle),sin(f.angle))*.035
        val v=V(-u.y,u.x)
        val square=listOf(f.at-u-v,f.at+u-v,f.at+u+v,f.at-u+v)
        val q=square.map(cam::screen)
        fun twice(color:Int,width:Float,vararg lines:Pair<Int,Int>) {
            for((a,b) in lines)line(q[a],q[b],ink,(width+2.5f)*density)
            for((a,b) in lines)line(q[a],q[b],color,width*density)
        }
        val sides=arrayOf(0 to 1,1 to 2,2 to 3,3 to 0)
        val bw=id=="bw"
        if(!f.allowed) {
            val red=if(bw)Color.BLACK else 0xffe5484d.toInt()
            twice(red,2.5f,*sides);twice(red,2f,0 to 2,1 to 3)
        } else if(f.chosen) {
            face(square,0x73fff6c8)
            twice(if(bw)Color.WHITE else 0xfffff6c8.toInt(),3f,*sides)
        } else twice(Color.WHITE,2.5f,*sides)
    }
    /** The two ends' numbers beside their footprints (the web's drawEndLabels). */
    private fun numbers(raise:RaiseScene,density:Float) {
        val ends=raise.need!!.items("ends")
        Raise.labels(cam,raise.need,density).forEachIndexed {i,at->
            if(at==null)return@forEachIndexed
            val x=at.x.toFloat();val y=at.y.toFloat();val r=Raise.LABEL*density
            p.style=Style.FILL
            p.color=0xff16130f.toInt()
            c.drawCircle(x+3*density,y+3*density,r,p)
            p.color=if(!ends[i].optBoolean("ok",true))0xffc9c2b0.toInt() else if(i==raise.lit)0xfff2b705.toInt() else 0xfffbf6ea.toInt()
            c.drawCircle(x,y,r,p)
            p.style=Style.STROKE;p.strokeWidth=3*density
            p.color=0xff16130f.toInt()
            c.drawCircle(x,y,r,p)
            p.style=Style.FILL
            p.textSize=22*density;p.textAlign=Align.CENTER;p.typeface=displayFont
            c.drawText("${i+1}",x,y+7.5f*density,p)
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
