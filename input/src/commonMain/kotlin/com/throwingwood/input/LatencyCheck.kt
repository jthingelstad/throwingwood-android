package com.throwingwood.input

import kotlin.math.abs

/** Same sweep, windows and robust estimate as the Apple TV LatencyCheck. */
class LatencyCheck(val start:Double) {
    private val offsets = arrayOfNulls<Double>(8)
    val count get() = offsets.count { it != null }
    fun mark(i:Int) = start + 1.0 + 1.5*i + .3
    fun arm(t:Double):Double? {
        val local = t-start-1
        if (local<0 || local>=12 || local%1.5>.6) return null
        return -60 + 400*(local%1.5)
    }
    fun done(t:Double) = t>mark(7)+.4
    fun tap(t:Double) {
        val i = offsets.indices.firstOrNull { offsets[it]==null && abs(t-mark(it))<=.4 } ?: return
        offsets[i]=t-mark(i)
    }
    data class Result(val correction:Double,val uneven:Boolean)
    fun result():Result? {
        val used=offsets.filterNotNull().takeLast(6)
        if (used.size<6) return null
        fun median(data:List<Double>) = data.sorted().let { (it[2]+it[3])/2 }
        val mid=median(used)
        return Result(mid.coerceIn(0.0,.25),median(used.map { abs(it-mid) })>.015)
    }
}
