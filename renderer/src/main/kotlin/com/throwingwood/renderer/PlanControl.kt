package com.throwingwood.renderer

import com.throwingwood.engine.*
import org.json.JSONObject

/** Apple PlanControl. A short drive gets extra travel below the 15-degree knee. */
class PlanControl(data:JSONObject) {
    val min=data.num("min")
    val max=data.num("max")
    val knee=data.num("knee")
    val value=data.num("value")
    val step=data.num("step",1.0)
    val tick=data.num("tick",1.0)
    val share=if(knee>min+1e-6 && knee<max && knee>0).3*((knee-min)/knee).coerceIn(0.0,1.0) else 0.0
    val drive get()=share>0 && value<knee-1e-6
    fun fraction(v:Double=value):Double {
        val x=v.coerceIn(min,max)
        return when {
            max<=min -> .5
            share==0.0 -> (x-min)/(max-min)
            x<knee -> (x-min)/(knee-min)*share
            else -> share+(x-knee)/(max-knee)*(1-share)
        }
    }
    fun at(f:Double):Double {
        val p=f.coerceIn(0.0,1.0)
        return when {
            share==0.0 -> min+p*(max-min)
            p<share -> min+(knee-min)*p/share
            else -> knee+(max-knee)*(p-share)/(1-share)
        }
    }
}
fun Session.control(key:String)=PlanControl(state.child("aim").child("controls").child(key))
fun Session.setPlan(key:String,value:Double)=aim("set"+key.replaceFirstChar {it.uppercase()},obj((if(key=="spin")"spin" else "deg") to value))

/** The iPhone ruler hides subdivisions which would be less than four points apart. */
fun PlanControl.marks(run: Double): List<Pair<Float, Boolean>> {
    val low = if (share > 0) knee else min
    if (tick <= 0 || run <= 0 || max <= low) return emptyList()
    val perStep = kotlin.math.round(step/tick).toInt().coerceAtLeast(1)
    val every = (1..perStep).firstOrNull {
        perStep % it == 0 && it*tick*run*(1-share)/(max-low) >= 4
    } ?: perStep
    val space = tick * every
    val first = kotlin.math.ceil(low/space - 1e-9).toInt()
    val last = kotlin.math.floor(max/space + 1e-9).toInt()
    return (first..last).map {
        val v = it * space
        fraction(v).toFloat() to (kotlin.math.abs(v) < 1e-6 || knee > 0 && kotlin.math.abs(v-90) < 1e-6)
    }
}
