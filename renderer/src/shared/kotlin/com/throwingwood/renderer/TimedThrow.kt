package com.throwingwood.renderer

import com.throwingwood.engine.*
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.*

/** All times are monotonic seconds from the contact, including when a frame was late. */
class TimedThrow {
    enum class Phase { THROW, POWER, RELEASE }
    var phase = Phase.THROW
        private set
    var level = "standard"
    private val descent get() = if (level == "easy") 54.0 else 90.0
    private val sweep get() = if (level == "easy") 240.0 else 400.0
    private var start = 0.0
    var armed = 0.0
        private set
    var stopAngle=0.0
        private set
    private var next = 0.0
    var message = ""
        private set
    fun arm(t: Double) = when (phase) {
        Phase.THROW -> 0.0
        Phase.POWER -> -min(175.0, descent * max(0.0, t - start))
        Phase.RELEASE -> -armed + sweep * max(0.0, t - start)
    }
    fun cancel() { phase = Phase.THROW; message = ""; next = 0.0 }
    private fun miss(t: Double, reason: String) {
        cancel()
        next = t + 0.5
        message = reason
    }
    fun expire(t: Double): Boolean {
        if (phase == Phase.POWER && arm(t) <= -175 || phase == Phase.RELEASE && arm(t) > 180) {
            miss(t, "TOO LATE")
            return true
        }
        return false
    }
    fun tap(event: Double, dial: JSONObject, lag: Double = 0.0): JSONArray? {
        // The arm starts moving when input arrives. Correct each measured stop independently.
        val t = if (phase == Phase.THROW) event else event - lag
        if (t < next || expire(t)) return null
        message = ""
        when (phase) {
            Phase.THROW -> { phase = Phase.POWER; start = t }
            Phase.POWER -> {
                val dead = dial.num("deadDeg", 20.0)
                if (t < start + dead / descent) miss(t, "TOO EARLY") else {
                    armed = max(dead, -arm(t))
                    phase = Phase.RELEASE
                    start = event
                }
            }
            Phase.RELEASE -> {
                val stop = arm(t)
                if (stop < 1.0) miss(t, "TOO EARLY") else {
                    cancel()
                    stopAngle=stop
                    val diff = (stop - (dial.num("releaseLo") + dial.num("releaseHi")) / 2) / sweep * 1000
                    message = when {
                        abs(diff).roundToInt() < 5 -> "RIGHT ON TIME"
                        diff < 0 -> "${abs(diff).roundToInt()} MS EARLY"
                        else -> "${diff.roundToInt()} MS LATE"
                    }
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
