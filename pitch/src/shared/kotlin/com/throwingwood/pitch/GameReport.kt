package com.throwingwood.pitch

import com.throwingwood.engine.*
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.*

/** Where the player painted on the picture of the pitch: the web's src/net/paint.ts, the same shape,
 *  frame (the thrower's, metres) and limits, which the api holds a report to. */
object Paint {
    const val STROKES=32
    const val POINTS=800
    const val BRUSH_MIN=.05
    const val BRUSH_MAX=1.0
    private val X=-6.0..6.0
    private val Y=-4.0..12.0
    /** Half extents along a piece's own x, y and z. */
    private val sizes=mapOf("kubb" to doubleArrayOf(.035,.035,.075),"king" to doubleArrayOf(.045,.045,.15),
        "baton" to doubleArrayOf(.022,.022,.15),"stake" to doubleArrayOf(.0095,.0095,.075))
    fun size(kind:String)=sizes[kind] ?: sizes.getValue("kubb")
    data class At(val x:Double,val y:Double)
    data class Footprint(val outline:List<At>,val lying:Boolean)
    data class Box(val x0:Double,val x1:Double,val y0:Double,val y1:Double)

    private fun two(v:Double)=Math.round(v*100)/100.0
    /** As the message carries it, or null with nothing painted: what is past the limits is left off. */
    fun message(brush:Double,strokes:List<List<At>>):JSONObject? {
        var left=POINTS
        val out=JSONArray()
        for(stroke in strokes) {
            if(out.length()>=STROKES || left<=0)break
            val points=mutableListOf<At>()
            for(p in stroke) {
                if(points.size>=left)break
                if(!p.x.isFinite() || !p.y.isFinite())continue
                val q=At(two(p.x.coerceIn(X)),two(p.y.coerceIn(Y)))
                if(points.lastOrNull()!=q)points+=q
            }
            if(points.isEmpty())continue
            left-=points.size
            out.put(JSONArray(points.map {JSONArray(listOf(it.x,it.y))}))
        }
        return if(out.length()==0)null else obj("brush" to two(brush.coerceIn(BRUSH_MIN,BRUSH_MAX)),"strokes" to out)
    }
    /** A piece seen from above; [Footprint.lying] when its long side lies more along the ground than up. */
    fun footprint(p:JSONObject):Footprint {
        val (hx,hy,hz)=size(p.str("kind"))
        val x=p.num("x");val y=p.num("y")
        val qw=p.optDouble("qw",1.0);val qx=p.optDouble("qx",0.0);val qy=p.optDouble("qy",0.0);val qz=p.optDouble("qz",0.0)
        val points=buildList {
            for(sx in listOf(-hx,hx))for(sy in listOf(-hy,hy))for(sz in listOf(-hz,hz))add(At(
                x+(1-2*(qy*qy+qz*qz))*sx+2*(qx*qy-qw*qz)*sy+2*(qx*qz+qw*qy)*sz,
                y+2*(qx*qy+qw*qz)*sx+(1-2*(qx*qx+qz*qz))*sy+2*(qy*qz-qw*qx)*sz))
        }
        return Footprint(hull(points),p.optBoolean("toppled") || abs(1-2*(qx*qx+qy*qy))<.7)
    }
    private fun hull(points:List<At>):List<At> {
        val sorted=points.sortedWith(compareBy(At::x,At::y))
        fun half(from:List<At>):List<At> {
            val out=mutableListOf<At>()
            for(p in from) {
                while(out.size>=2 && out[out.size-2].let {o->val a=out.last();(a.x-o.x)*(p.y-o.y)-(a.y-o.y)*(p.x-o.x)}<=1e-12)out.removeAt(out.size-1)
                out+=p
            }
            return out.dropLast(1)
        }
        return half(sorted)+half(sorted.reversed())
    }
    /** What the picture shows: the pitch, 5 by 8, and every piece, with a margin. */
    fun bounds(pieces:List<JSONObject>):Box {
        val xs=pieces.map {it.num("x")};val ys=pieces.map {it.num("y")}
        return Box(max(X.start,min(-2.5,xs.minOrNull() ?: 0.0)-.5),min(X.endInclusive,max(2.5,xs.maxOrNull() ?: 0.0)+.5),
            max(Y.start,min(0.0,ys.minOrNull() ?: 0.0)-.6),min(Y.endInclusive,max(8.0,ys.maxOrNull() ?: 0.0)+.6))
    }
}

/**
 * SEND FEEDBACK as the web sends it (src/net/report.ts, backend/api/API.md "report"): what was typed, with the
 * game as it stood when the card opened, so a throw that looked wrong can be played again. Member ids are swapped
 * for "member1", ...; names are only what the match itself carries. Held to [BYTES]: what only helps goes first.
 */
class GameReport(private val game:JSONObject,val picture:List<JSONObject>) {
    /** There is a throw to say something about. */
    val threw get()=game.optJSONObject("lastThrow")!=null

    fun throwLooked(happened:String,should:String,paint:JSONObject?)=
        message(obj("kind" to "throw","happened" to clip(happened,CHARS),"should" to clip(should,CHARS)),paint)
    fun anything(text:String,paint:JSONObject?)=message(obj("kind" to "feedback","text" to clip(text.trim(),FEEDBACK_CHARS)),paint)

    private fun message(answers:JSONObject,paint:JSONObject?):JSONObject {
        val r=JSONObject(game.toString())
        for(k in answers.keys())r.put(k,answers[k])
        val practiceBefore=r.remove("practiceBefore")
        if(paint!=null)r.put("paint",paint).put("pieces",JSONArray(picture))
        val out=obj("r" to r)
        fun snap(k:String) {r.optJSONObject("snapshots")?.put(k,JSONObject.NULL)}
        val drops=buildList<Pair<String,()->Unit>> {
            add("history" to {
                snap("start")
                if(r.has("actions"))r.put("actions",JSONObject.NULL)
                r.optJSONObject("practice")?.let {p->
                    if(practiceBefore!=null && practiceBefore!=JSONObject.NULL)p.put("before",practiceBefore).put("ops",JSONObject.NULL)
                    else if(!threw)p.put("ops",JSONArray())
                }
            })
            if(paint==null)add("pieces" to {r.put("pieces",JSONObject.NULL)})
            add("after" to {snap("now")})
            if(r.has("variant"))add("before" to {snap("before")})
        }
        for((name,drop) in drops) {
            if(bytes(out)<=BYTES)break
            drop()
            r.put("dropped",(r.optJSONArray("dropped") ?: JSONArray()).put(name))
        }
        return out
    }
    companion object {
        const val BYTES=64*1024
        const val CHARS=1000
        const val FEEDBACK_CHARS=2000
        fun clip(s:String,most:Int)=if(s.codePointCount(0,s.length)<=most)s else s.substring(0,s.offsetByCodePoints(0,most))
        private fun bytes(o:JSONObject)=o.toString().sumOf {(if(it.code<128)1 else 6).toInt()}
        private val MEMBER=Regex("^[A-Za-z0-9_-]{8,40}$")

        /** The pieces as a report lists them: rounded, and only what places them. */
        fun pieces(items:List<JSONObject>)=items.map {it->
            obj("id" to it.opt("id"),"kind" to it.str("kind")).apply {
                if(it.str("team")!="")put("team",it.str("team"))
                for(k in listOf("x","y","z","qw","qx","qy","qz"))(it.opt(k) as? Number)?.let {v->put(k,Math.round(v.toDouble()*1e4)/1e4)}
                if(it.has("toppled"))put("toppled",it.optBoolean("toppled"))
            }
        }
        /**
         * [told]: the mode, client, engine, language and the rest that names the moment. [trail]: the session's own
         * (Session.trail), [before] the snapshot before its last action, [thrown] the engine's `reportThrow`, [items]
         * the pitch now, [members] the ids of whoever is on the pitch.
         */
        fun of(told:JSONObject,trail:JSONObject?,before:String?,thrown:JSONObject?,items:List<JSONObject>,members:List<String>):GameReport {
            val r=JSONObject(told.toString())
            val practice=trail?.str("kind")=="practice"
            val done=trail?.optJSONArray(if(practice)"ops" else "actions")?.objects().orEmpty()
            val rec=thrown?.takeIf {it.optJSONObject("result")!=null}
            r.put("last",done.lastOrNull() ?: JSONObject.NULL)
            val last=done.lastOrNull {it.str("type")=="throw"}
            r.put("lastThrow",last?.let {obj("action" to it,"result" to (rec?.opt("result") ?: JSONObject.NULL),"seq" to (rec?.opt("seq") ?: JSONObject.NULL))} ?: JSONObject.NULL)
            val same=rec!=null && last!=null && (rec.opt("seq") as? Number)?.toInt()==(last.opt("seq") as? Number)?.toInt()
            val ids=members.filter(MEMBER::matches).toMutableSet()
            if(practice) {
                r.put("practice",obj("opts" to trail!!.opt("opts"),"ops" to trail.opt("ops")))
                if(same)r.put("practiceBefore",rec!!.opt("practiceBefore"))
            } else if(trail!=null) {
                val now=trail.opt("now") as? String
                val opts=runCatching {JSONObject(now!!).optJSONObject("opts")}.getOrNull()
                r.put("options",opts ?: JSONObject.NULL)
                opts?.str("variant")?.takeIf {it!=""}?.let {v->
                    r.put("variant",v)
                    opts.str("game").takeIf {it!=""}?.let {r.put("game",it)}
                }
                r.put("snapshots",obj("start" to trail.opt("start"),"before" to (before ?: JSONObject.NULL),"now" to (now ?: JSONObject.NULL)))
                r.put("actions",JSONArray(done))
                for(text in listOf(trail.opt("start") as? String,before,now)) {
                    val teams=runCatching {JSONObject(text!!).optJSONObject("opts")?.optJSONObject("teams")}.getOrNull() ?: continue
                    for(t in teams.keys())for(p in teams.optJSONObject(t)?.items("players").orEmpty())p.str("key").takeIf(MEMBER::matches)?.let(ids::add)
                }
            }
            val now=pieces(items)
            r.put("pieces",JSONArray(now))
            var text=r.toString()
            for((i,id) in ids.sortedByDescending(String::length).withIndex())text=text.replace(id,"member${i+1}")
            // the next turn may already have collected the baton or turned the pitch
            return GameReport(JSONObject(text),if(same)pieces(rec!!.items("items")) else now)
        }
    }
}
