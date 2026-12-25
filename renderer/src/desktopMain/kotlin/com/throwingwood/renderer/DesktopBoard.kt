package com.throwingwood.renderer

import com.throwingwood.engine.str
import com.throwingwood.renderer.graphics.Canvas

/** Same artwork, impacts and playback clock as BoardView. */
fun Session.drawBoard(canvas: Canvas, pitch: PitchCanvas, density:Float) {
    if (reduced) sceneryTime=0.0
    else if (!paused) sceneryTime=(FrameClock.millis()-openedAt)/1000.0
    dress(pitch.stage)
    pitch.draw(canvas,picture,scene,state.str("set"),ready || kind=="punish",density,false,
        cursor,sceneryTime,if(reduced) emptyList() else bursts,playback,reduced,parkAway,free,view,marks,if(variant.str("id")=="power")fx else null)
}
