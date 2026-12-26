package com.throwingwood.renderer

import com.throwingwood.engine.*
import com.throwingwood.input.HandStroke
import com.throwingwood.input.HandTiming
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.*

/** All times are monotonic seconds from the contact, including when a frame was late. */
class TimedThrow {
    enum class Phase { THROW, POWER, RELEASE }
    val hand=HandStroke()
    private var legacy=Phase.THROW
    val phase get()=when(hand.step) {
        HandStroke.Step.THROW -> legacy
        HandStroke.Step.POWER -> Phase.POWER
        HandStroke.Step.RELEASE -> Phase.RELEASE
    }
    var level = "standard"
    private val descent get() = if (level == "easy") 54.0 else 90.0
    private val sweep get() = if (level == "easy") 240.0 else 400.0
    private var start = 0.0
    var armed = 0.0
        private set
    var stopAngle=0.0
        private set
    private var next = 0.0
    private var let:String?=null
    private var drawn:HandTiming?=null
    /** What the hand is drawn with while it swings, on any engine: a 3.x match keeps its own rates and marks. */
    val timing get()=hand.timing ?: drawn.takeIf {legacy!=Phase.THROW}
    val back get()=if(hand.timing!=null)hand.back else armed
    /** Why the last swing was let down, in the hand's own words (`timedHand.*`). */
    val miss get()=hand.miss ?: let
    fun arm(t: Double) = if(hand.timing!=null)hand.arm(t) else when (legacy) {
        Phase.THROW -> 0.0
        Phase.POWER -> -min(175.0, descent * max(0.0, t - start))
        Phase.RELEASE -> -armed + sweep * max(0.0, t - start)
    }
    fun cancel() { hand.cancel(); legacy = Phase.THROW; let = null; next = 0.0 }
    private fun miss(t: Double, reason: String) {
        cancel()
        next = t + 0.5
        let = reason
    }
    fun expire(t: Double, now:Double=t): Boolean {
        if(hand.timing!=null)return hand.expire(t,now)
        if (phase == Phase.POWER && arm(t) <= -175 || phase == Phase.RELEASE && arm(t) > 180) {
            miss(t, if (phase == Phase.POWER) "missedPower" else "missedRelease")
            return true
        }
        return false
    }
    /** Select the engine’s input format before starting a stroke. Keep 3.x saves on touch. */
    fun frame(event:Double,dial:JSONObject,lag:Double=0.0,guided:Boolean=false):JSONObject? {
        val t=dial.optJSONObject("timing")
        if(t==null) {
            if(hand.timing!=null) { cancel(); return null }
            return tap(event,dial,lag)?.let { obj("dt" to 0,"touch" to it) }
        }
        val target=hand.timing ?: HandTiming(
            t.getDouble("back"),t.getDouble("stop"),t.getDouble("descent"),t.getDouble("sweep"),
            t.getDouble("powerLo"),t.getDouble("powerHi"),t.getDouble("releaseLo"),t.getDouble("releaseHi"),
            dial.getDouble("deadDeg")
        )
        val result=hand.press(event,target,lag,guided) ?: return null
        return obj("dt" to 0,"hand" to obj("back" to result.back,"stop" to result.stop))
    }

    fun tap(event: Double, dial: JSONObject, lag: Double = 0.0): JSONArray? {
        // The arm starts moving when input arrives. Correct each measured stop independently.
        val t = if (phase == Phase.THROW) event else event - lag
        if (t < next || expire(t)) return null
        let = null
        when (phase) {
            Phase.THROW -> {
                legacy = Phase.POWER
                start = t
                val power = dial.num("powerLo") to dial.num("powerHi")
                val release = dial.num("releaseLo") to dial.num("releaseHi")
                drawn = HandTiming((power.first + power.second) / 2, (release.first + release.second) / 2, descent, sweep,
                    power.first, power.second, release.first, release.second, dial.num("deadDeg", 20.0))
            }
            Phase.POWER -> {
                val dead = dial.num("deadDeg", 20.0)
                if (t < start + dead / descent) miss(t, "start") else {
                    armed = max(dead, -arm(t))
                    legacy = Phase.RELEASE
                    start = event
                }
            }
            Phase.RELEASE -> {
                val stop = arm(t)
                if (stop < 1.0) miss(t, "soon") else {
                    cancel()
                    stopAngle=stop
                    return samples(armed, min(stop, dial.num("timedStopMax", stop)))
                }
            }
        }
        return null
    }
    private fun samples(back: Double, stop: Double): JSONArray {
        val points = JSONArray()
        fun add(y: Double, t: Double, phase: String? = null) {
            points.put(obj("phase" to (phase ?: "move"), "timed" to true.takeIf { phase == "down" },
                "x" to 0, "y" to y, "t" to t))
        }
        add(0.0, 0.0, "down")
        add(back / 600, .3)
        add(back / 600, .4)
        val travel = back + stop
        val steps = max(2, ceil(travel / 1300 * 120).toInt())
        for (i in 1..steps) {
            val d = travel * i / steps
            add((back - d) / 600, .4 + d / 1300, "up".takeIf { i == steps })
        }
        return points
    }
}
