package com.throwingwood.renderer

import com.throwingwood.engine.*
import org.json.JSONObject
import kotlin.math.*

/**
 * A kubb a game mode asks a person to put down by hand, anywhere legal on a line: Baseball's
 * field kubb left standing (the engine's `need.variant.place`, 4.1.3). It is on the screen of
 * Kubb's punishment kubb; this file is what differs (the web's src/game/placement.js).
 */
data class Placement(val kubb:String,val side:String,val left:Int,val at:JSONObject,val free:List<JSONObject>) {
    /** Whether it can still go left (-1) or right (1) of [x]. */
    fun goes(way:Int,x:Double)=free.any {s->listOf(s.num("x0"),s.num("x1")).any {(it-x)*way>.005}}
    companion object {
        /** The one [need] waits for, or null. */
        fun of(need:JSONObject):Placement? {
            if(need.str("kind")!="variant")return null
            val p=need.child("variant").optJSONObject("place") ?: return null
            val free=p.items("free")
            val at=p.optJSONObject("at")
            if(free.isEmpty() || at==null)return null
            return Placement(p.str("kubb"),p.str("side"),p.optInt("left",1),at,free)
        }
    }
}

/** The ids of the field kubbs on the baseline that must fall first: they are painted red. */
fun mustFallFirst(need:JSONObject):Set<String> =
    need.child("variant").items("first").mapTo(mutableSetOf()) {it.str("id")}

/**
 * The nearest place on the line to [x] that is free, as { x, y }. [from] is where the kubb is
 * now, given for a step (the arrows, a stick): a step into a taken stretch goes on past it,
 * where the nearest free place would be the one it came from.
 */
fun onLine(free:List<JSONObject>,x:Double,from:Double?=null):JSONObject {
    class Span(val a:Double,val b:Double,val y:Double)
    val spans=free.map {Span(min(it.num("x0"),it.num("x1")),max(it.num("x0"),it.num("x1")),it.num("y0"))}.sortedBy {it.a}
    val near=spans.minBy {abs(x.coerceIn(it.a,it.b)-x)}
    val best=x.coerceIn(near.a,near.b)
    val way=if(from==null)0.0 else sign(x-from)
    if(from!=null && way!=0.0 && best!=x && (best-from)*way<=1e-9) {
        val next=if(way>0)spans.find {it.a>from+1e-9} else spans.findLast {it.b<from-1e-9}
        if(next!=null)return obj("x" to if(way>0)next.a else next.b,"y" to next.y)
    }
    return obj("x" to best,"y" to near.y)
}

/** What the pitch shows beside its pieces: a kubb in hand on a line, those to hit first, and a raise in its place. */
class Marks internal constructor(val hand:Placement?,val first:Set<String>,internal val raise:RaiseScene?,internal val stands:Boolean) {
    constructor(hand:Placement?=null,first:Set<String> = emptySet()):this(hand,first,null,false)
}

/** Where the web's punishment camera stands (scenes.js punishCamera): over the near half. */
internal val placeCamera by lazy {PitchView.look(V(0.0,-2.6,5.4),V(0.0,1.05),300.0,200.0,120.0)}
/** The same picture of the far half, for whoever waits while the other side places in it: theirs stands empty. */
internal val placeFarCamera by lazy {PitchView.look(V(0.0,1.9,5.4),V(0.0,5.55),300.0,200.0,120.0)}
/** Whether a punishment kubb goes in the half the viewer looks at from the other end. */
fun placesFar(need:org.json.JSONObject)=need.optString("frame").isNotEmpty() && need.optString("side").isNotEmpty() && need.optString("frame")!=need.optString("side")
