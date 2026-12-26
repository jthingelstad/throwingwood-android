package com.throwingwood.renderer

import com.throwingwood.engine.*
import com.throwingwood.renderer.graphics.Typeface
import org.json.JSONObject
import kotlin.math.*

/** What a mode's own place shows of the game played in it: the Forge's furnaces, the Speedway's
 *  boards, the ballpark's score and crowd. Scenery only. */
class Stage {
    /** A side's fire (0 to 1): how full its power is, a payday's [flare], a purchase's [roar]. */
    class Fire {
        var level=0.0
        var flare=0.0
        var roar=0.0
        fun burn(full:Double,dt:Double) {
            level=full.coerceIn(0.0,1.0)
            flare=max(0.0,flare-dt*1.3)
            roar=max(0.0,roar-dt*.75)
        }
    }
    val fires=mapOf("A" to Fire(),"B" to Fire())
    /** The match's own ground. */
    var terrain:Terrain?=null
    /** The mode's view, as the engine gives it. */
    var variant=JSONObject()
        internal set
    /** The race's clock, ms since GO, and whose race this is; null in no race. */
    var clock:Long?=null
    var lane="A"
    /** What a board says of the race, in the player's language. */
    class Words(val left:(Int,Int)->String={n,of->"$n of $of in"},val name:(String)->String={it},val out:(String)->String={"$it out"})
    var words=Words()
    /** The race's own pieces and marks; null in no race. */
    internal var board:RaceBoard?=null
    internal var font:Typeface?=null
    /** The crowd is up: when that began, in the scenery's seconds. */
    var cheeredAt=-100.0
    companion object {
        /** The places only a mode has. */
        val PLACES=setOf("ballpark","speedway","forge")
    }
    internal fun cheer(t:Double)=((t-cheeredAt)/1.4).let {if(it in 0.0..1.0)1-it*it else 0.0}
}
