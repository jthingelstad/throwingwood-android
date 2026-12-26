package com.throwingwood.input

import kotlin.math.max
import kotlin.math.min

/** The engine provides the targets and the rates. Only the guided lesson holds at a target. */
data class HandTiming(
    val back:Double, val stop:Double, val descent:Double, val sweep:Double,
    val powerLo:Double, val powerHi:Double, val releaseLo:Double, val releaseHi:Double,
    val deadDeg:Double
)

/** The host measures the two presses. The engine alone applies timing allowances. */
data class Hand(val back:Double, val stop:Double)

/** All times in monotonic seconds. A frame only samples the arm, never advances it. */
class HandStroke {
    enum class Step { THROW, POWER, RELEASE }
    var step=Step.THROW
        private set
    var timing:HandTiming?=null
        private set
    var guided=false
        private set
    var back=0.0
        private set
    var miss:String?=null
        private set
    private var start=0.0
    private var next=Double.NEGATIVE_INFINITY

    fun cancel() {
        step=Step.THROW
        timing=null
        guided=false
        back=0.0
        miss=null
        next=Double.NEGATIVE_INFINITY
    }

    fun arm(seconds:Double):Double {
        val dial=timing ?: return 0.0
        val elapsed=max(0.0,seconds-start)
        return when(step) {
            Step.THROW -> 0.0
            Step.POWER -> -min(if(guided)dial.back else 175.0,elapsed*dial.descent)
            Step.RELEASE -> min(if(guided)dial.stop else Double.POSITIVE_INFINITY,elapsed*dial.sweep-back)
        }
    }

    private fun letDown(t:Double,reason:String) {
        cancel()
        next=t+.5
        miss=reason
    }

    /** [t] has already been corrected for display latency by the caller. */
    fun expire(t:Double,now:Double=t):Boolean {
        val dial=timing ?: return false
        if(guided)return false
        when {
            step==Step.POWER && t>=start+175.0/dial.descent -> letDown(now,"missedPower")
            step==Step.RELEASE && t>start+(back+180)/dial.sweep -> letDown(now,"missedRelease")
            else -> return false
        }
        return true
    }

    /** [event] is the press timestamp, independent of the frame that delivered it. */
    fun press(event:Double, target:HandTiming, lag:Double=0.0, guide:Boolean=false):Hand? {
        if(step==Step.THROW) {
            if(event<next)return null
            miss=null
            timing=target
            guided=guide
            start=event
            step=Step.POWER
            return null
        }
        val dial=checkNotNull(timing)
        val t=event-lag
        if(expire(t,event))return null
        if(step==Step.POWER) {
            if(guided && t<start+dial.back/dial.descent)return null
            if(t<start+dial.deadDeg/dial.descent) {
                letDown(event,"start")
                return null
            }
            back=if(guided)dial.back else max(dial.deadDeg,-arm(t))
            start=t
            step=Step.RELEASE
            return null
        }
        if(guided && t<start+(back+dial.stop)/dial.sweep)return null
        if(t<start+(back+1)/dial.sweep) {
            letDown(event,"soon")
            return null
        }
        val result=Hand(back,if(guided)dial.stop else arm(t).coerceIn(1.0,180.0))
        cancel()
        return result
    }
}
