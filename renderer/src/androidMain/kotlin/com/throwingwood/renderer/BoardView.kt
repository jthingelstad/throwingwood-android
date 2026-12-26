package com.throwingwood.renderer

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.*
import android.media.*
import android.view.*
import com.throwingwood.engine.*
import com.throwingwood.input.Touch
import com.throwingwood.input.Action

// ViewConstructor: made in code only, never from a layout file.
@SuppressLint("ViewConstructor")
class BoardView(context: Context, val session: Session, private val pitch: PitchCanvas) : View(context) {
    var running = false
        set(value) {
            field=value
            if(value)wake() else {previous=0L;removeCallbacks(ambient)}
        }
    var error: (Throwable) -> Unit = {}
    var sound = true
    var haptics = true
    var progress: (Double) -> Unit = {}
    private val audio = SoundPool.Builder().setMaxStreams(12).setAudioAttributes(
        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
    ).build()
    private val samples=List(9) { n ->
        context.assets.openFd("Sounds/knock-${n+1}.wav").use { audio.load(it,1) }
    }
    private var sample=0
    private var previous=0L
    private var scheduled=false
    private val touch=Touch()
    private val ambient=Runnable {
        if(running && isAttachedToWindow) {
            invalidate()
            wake()
        }
    }
    private val callback=Choreographer.FrameCallback { time ->
        scheduled=false
        if (running && isAttachedToWindow) runCatching {
            val dt=if(previous==0L) 1.0/60 else ((time-previous)*1e-9).coerceIn(.001,.1)
            previous=time
            val seconds=time*1e-9
            if (session.expire(seconds)) {
                session.notice=session.stroke.message
                session.changed()
            }
            if (session.stroke.phase!=TimedThrow.Phase.THROW) progress(session.stroke.arm(seconds))
            // While the meter moves the pitch is still. Only redraw it for camera
            // motion and simulation. Compose invalidates the overlay separately.
            if (session.wantsFrame) {
                session.tick(dt)
                invalidate()
            }
            if (session.wantsFrame || session.stroke.phase!=TimedThrow.Phase.THROW) wake()
            else {
                previous=0L
                if(!session.paused && !session.reduced && session.ready && session.scene!="bw" && session.scene!="court")
                    postDelayed(ambient,45)
            }
        }.onFailure { running=false; error(it) }
    }
    fun wake() {
        if (running && !scheduled && isAttachedToWindow) {
            removeCallbacks(ambient)
            scheduled=true
            Choreographer.getInstance().postFrameCallback(callback)
        }
    }
    fun knock(kind: String,strength: Double) {
        if (haptics) performHapticFeedback(if(kind=="king") HapticFeedbackConstants.LONG_PRESS else HapticFeedbackConstants.CLOCK_TICK)
        if (!sound) return
        val volume=(.24+.56*strength).toFloat().coerceIn(0f,1f)
        audio.play(samples[sample++ % samples.size],volume,volume,1,0,(94..106).random()/100f)
    }
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        session.feedback=::knock
        session.free.onMove=::wake
        wake()
    }
    override fun onDetachedFromWindow() {
        running=false
        scheduled=false
        Choreographer.getInstance().removeFrameCallback(callback)
        super.onDetachedFromWindow()
    }
    fun dispose() { audio.release(); session.feedback={_,_->}; session.free.onMove={} }
    override fun onDraw(canvas: Canvas) {
        if(session.reduced)session.sceneryTime=0.0
        else if(!session.paused)session.sceneryTime=(android.os.SystemClock.uptimeMillis()-session.openedAt)/1000.0
        session.dress(pitch.stage)
        pitch.draw(canvas,session.picture,session.scene,session.state.str("set"),session.showsAim,
            resources.displayMetrics.density,touch.lens,session.cursor,
            session.sceneryTime,
            if(session.reduced) emptyList() else session.bursts,session.playback,session.reduced,session.parkAway,session.free,session.view,session.marks,if(session.variant.str("id")=="power")session.fx else null)
    }
    /** A finger on a fallen kubb, or anywhere while a raise is watched. */
    private fun raising(e:MotionEvent):Boolean {
        val d=resources.displayMetrics.density
        when(e.actionMasked) {
            MotionEvent.ACTION_DOWN -> if(!session.raise.down(pitch,e.x,e.y,d))return false
            MotionEvent.ACTION_MOVE -> session.raise.move(e.x,e.y,d)
            MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL -> {
                session.raise.up(pitch,e.x,e.y,d,e.actionMasked==MotionEvent.ACTION_CANCEL)
                if(e.actionMasked==MotionEvent.ACTION_UP)performClick()
            }
        }
        wake();invalidate()
        return true
    }
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (running && (session.raise.lifting || session.raise.mine) && raising(event)) return true
        if (!running || session.busy || !session.local || session.stroke.phase!=TimedThrow.Phase.THROW) return false
        if (session.planning) return false
        val move=touch.read(event,resources.displayMetrics.density,session.placing)
        if(move!=null) {
            val x=move.x
            val y=move.y
            when(move.action) {
                Action.STAND -> {
                    val seat=session.state.child("aim").child("thrower")
                    session.aim("setStance",obj("x" to seat.num("x")+(x-move.fromX)*5/width,
                        "y" to seat.num("y")-(y-move.fromY)*5/width))
                }
                // a kubb in hand goes where the finger is, dragged or tapped
                Action.AIM -> if(session.placing) pitch.hit(x,y)?.let { at -> session.place(at.x,at.y) }
                else if(move.snap)session.aimAt(pitch,x,y) else {
                    val before=pitch.hit(move.fromX,move.fromY)
                    val at=pitch.hit(x,y)
                    val target=session.state.child("aim").child("marker")
                    if(at!=null && before!=null && session.ready && target.has("x")) {
                        val delta=at-before
                        val scale=if(target.has("on") || delta.dot(delta)<.005) .28 else 1.0
                        session.aim("setTarget",obj("x" to target.num("x")+delta.x*scale,
                            "y" to target.num("y")+delta.y*scale,"snap" to false))
                    }
                }
                else -> Unit
            }
        }
        if(event.actionMasked==MotionEvent.ACTION_UP)performClick()
        invalidate()
        return true
    }
    override fun performClick(): Boolean { super.performClick(); return true }
}
