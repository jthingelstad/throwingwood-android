package com.throwingwood.renderer

import com.throwingwood.engine.*

/** The watcher's own view is up, the web's `wide`. The whole pitch in the thrower's view is not it. */
internal val Session.wide get()=free.lens!=null

/** Aims at what a tap or a click is on, as the web's tapPoint: a baton at the wood it shows before the
 *  ground behind it. A tap behind the thrower's line is no aim, but on the target itself ([on]) it is. */
internal fun Session.aimAt(pitch:PitchCanvas,x:Float,y:Float,on:Boolean=false) {
    val aim=state.child("aim")
    val piece=if(aim.str("projectile")=="baton" && !wide)pitch.woodAt(x,y)?.takeIf {it.y>maxOf(.5,aim.num("forwardY"))} else null
    val at=piece ?: pitch.hit(x,y) ?: return
    if(at.y>.5 || on)aim("setTarget",obj("x" to at.x,"y" to at.y,"snap" to true))
}
