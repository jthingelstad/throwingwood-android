package com.throwingwood.pitch

import com.throwingwood.engine.*
import org.json.JSONObject
import kotlin.math.abs

// The thrower's aim on the wire, as the web's src/net/aim.js: sent as casts at up to 15 a second, and
// drawn by everybody else about 100 ms behind, between the samples. Times are milliseconds.

object AimTune {
    const val HZ=15
    const val DELAY_MS=100.0
    const val OFFSET_SAMPLES=40
    const val KEEP=48
    /** The longest an action waits for the aim before it to be drawn. */
    const val HOLD_MAX_MS=250.0
    const val STALE_MS=1500.0
}

/** This player's own aim, sampled when it changed and never faster than the pitch lets casts through. */
class AimSender {
    private var last=Double.NEGATIVE_INFINITY
    private var said:String?=null
    private var k=0
    /** The sample to send now, or null. [force]: the release's frame, sent whatever the last one said. */
    fun sample(state:JSONObject?,now:Double,force:Boolean=false):JSONObject? {
        if(state==null || state.length()==0)return null
        val key=state.toString()
        if(!force && (now-last<1000.0/AimTune.HZ-1 || key==said))return null
        said=key
        last=now
        return obj("t" to "aim","s" to state,"k" to ++k,"c" to Math.round(now))
    }
    /** A new throw: the next sample goes whatever the last one said. */
    fun reset() {said=null}
}

private val LINEAR=listOf("x","y","tx","ty","release","tilt","spin","back","mix")
private fun JSONObject.number(key:String)=(opt(key) as? Number)?.toDouble()?.takeIf {it.isFinite()}

/** [a] and [b]'s continuous fields at [u] between them, the arm by the shorter way round; the rest [a]'s. */
fun lerpAim(a:JSONObject,b:JSONObject,u:Double):JSONObject {
    if(u<=0)return a
    if(u>=1)return b
    val out=JSONObject(a.toString())
    for(f in LINEAR) {
        val from=a.number(f) ?: continue
        val to=b.number(f) ?: continue
        out.put(f,from+(to-from)*u)
    }
    val from=a.number("arm")
    val to=b.number("arm")
    if(from!=null && to!=null) {
        var d=to-from
        if(d>180)d-=360 else if(d< -180)d+=360
        // a jump of half a turn or more is not a swing, and is not drawn between
        if(abs(d)<180)out.put("arm",(from+d*u).let {if(it<0)it+360 else if(it>=360)it-360 else it})
    }
    return out
}

private val NUMBERS=listOf("tx","ty","release","tilt","spin","mix","arm","back","seq")
private fun JSONObject.drawable(key:String)=(opt(key) as? Number)?.toDouble()?.let {it.isFinite() && abs(it)<1e6}==true
/** The newest engine's own rule (session.lua, aimDrawable). The engines before it store an aim they cannot
 * draw, and every later frame of that throw fails; so such an aim is not taken in at all. */
fun aimDrawable(s:JSONObject)=s.drawable("x") && s.drawable("y") &&
    NUMBERS.all {s.isNull(it) || s.drawable(it)} && listOf("phase","on").all {s.isNull(it) || s.opt(it) is String}

/** What another player's aim is drawn from. A time of arrival is this device's own clock; `ts` is the server's. */
class AimBuffer(private val delay:Double=AimTune.DELAY_MS) {
    private class Sample(val from:String,val ts:Double,val s:JSONObject,val k:Double?)
    private val samples=ArrayList<Sample>()
    private val gaps=ArrayDeque<Double>()
    var offset:Double?=null
        private set
    fun push(from:String,d:JSONObject,sent:Double?,arrival:Double):Boolean {
        val s=d.optJSONObject("s")
        if(d.str("t")!="aim" || s==null || !aimDrawable(s))return false
        val ts=sent?.takeIf {it.isFinite()} ?: arrival
        gaps.addLast(arrival-ts)
        if(gaps.size>AimTune.OFFSET_SAMPLES)gaps.removeFirst()
        offset=gaps.min()
        val last=samples.lastOrNull()
        val k=d.number("k")
        // the same sender's older sample, late. A lower count stamped later is a sender that opened again.
        if(last!=null && last.from==from && k!=null && last.k!=null && k<=last.k && ts<=last.ts)return false
        var i=samples.size
        while(i>0 && samples[i-1].ts>ts)i--
        samples.add(i,Sample(from,ts,s,k))
        if(samples.size>AimTune.KEEP)samples.removeAt(0)
        return true
    }
    /** The aim to draw at [now], or null: never between two throws or two senders. */
    fun at(now:Double):JSONObject? {
        if(samples.isEmpty())return null
        val t=now-(offset ?: 0.0)-delay
        var i=samples.size-1
        while(i>0 && samples[i].ts>t)i--
        val a=samples[i]
        val b=samples.getOrNull(i+1)
        return if(a.ts<=t && b!=null && b.from==a.from && b.ts>a.ts && b.s.number("seq")==a.s.number("seq"))
            lerpAim(a.s,b.s,(t-a.ts)/(b.ts-a.ts)) else a.s
    }
    /** Whether anything is still to be drawn at [now]: the newest sample's time has not come. */
    fun moving(now:Double)=samples.lastOrNull()?.let {it.ts+(offset ?: 0.0)+delay>now-50} ?: false
    /** How long an action the server passed on at [ts] waits, so the swing before it is seen to let go. */
    fun holdFor(ts:Double?,now:Double):Double {
        val last=samples.lastOrNull() ?: return 0.0
        val gap=offset ?: return 0.0
        if(ts==null || ts-last.ts>AimTune.STALE_MS)return 0.0
        return (ts+gap+delay-now).coerceIn(0.0,AimTune.HOLD_MAX_MS)
    }
    fun clear() {samples.clear()}
}
