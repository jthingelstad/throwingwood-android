package com.throwingwood.renderer

import android.content.Context
import android.graphics.*
import android.media.*
import android.view.*
import com.throwingwood.engine.*
import kotlin.math.*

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
    private var drag=false
    private var multi=false
    private var ox=0f
    private var oy=0f
    private var lastX=0f
    private var lastY=0f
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
            if (session.stroke.expire(seconds)) {
                session.notice=session.stroke.message
                session.changed()
            }
            if (session.stroke.phase!=TimedThrow.Phase.THROW) progress(session.stroke.arm(seconds))
            // While the meter moves the pitch is still. Only redraw it for camera
            // motion and simulation. Compose invalidates the overlay separately.
            if (session.wantsFrame && !session.paused) {
                session.tick(dt)
                invalidate()
            }
            if ((session.wantsFrame && !session.paused) || session.stroke.phase!=TimedThrow.Phase.THROW) wake()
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
        wake()
    }
    override fun onDetachedFromWindow() {
        running=false
        scheduled=false
        Choreographer.getInstance().removeFrameCallback(callback)
        super.onDetachedFromWindow()
    }
    fun dispose() { audio.release(); session.feedback={_,_->} }
    override fun onDraw(canvas: Canvas) {
        if(session.reduced)session.sceneryTime=0.0
        else if(!session.paused)session.sceneryTime=(android.os.SystemClock.uptimeMillis()-session.openedAt)/1000.0
        pitch.draw(canvas,session.picture,session.scene,session.state.str("set"),session.ready || session.kind=="punish",
            resources.displayMetrics.density,drag && !multi,session.cursor,
            session.sceneryTime,
            if(session.reduced) emptyList() else session.bursts,session.playback,session.reduced)
    }
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!running || session.busy || !session.local || session.stroke.phase!=TimedThrow.Phase.THROW) return false
        if (session.planning) return false
        val x=event.x
        val y=event.y
        val z=resources.displayMetrics.density
        when(event.actionMasked) {
            MotionEvent.ACTION_DOWN -> { ox=x; oy=y; drag=false; multi=false }
            MotionEvent.ACTION_POINTER_DOWN -> multi=true
            MotionEvent.ACTION_MOVE -> {
                if (event.pointerCount>1) {
                    val seat = session.state.child("aim").child("thrower")
                    session.aim("setStance",obj("x" to seat.num("x")+(x-lastX)*5/width,"y" to seat.num("y")-(y-lastY)*5/width))
                } else if (!multi && hypot(x-ox,y-oy)>5*z) {
                    val before=pitch.hit(lastX,lastY)
                    val at=pitch.hit(x,y)
                    val target=session.state.child("aim").child("marker")
                    if (at!=null && before!=null && session.ready && target.has("x")) {
                        val delta=at-before
                        val scale=if (target.has("on") || delta.dot(delta)<.005) .28 else 1.0
                        session.aim("setTarget",obj("x" to target.num("x")+delta.x*scale,
                            "y" to target.num("y")+delta.y*scale,"snap" to false))
                    }
                    drag=true
                }
            }
            MotionEvent.ACTION_UP -> {
                if (!multi && (!drag || session.kind=="punish")) pitch.hit(x,y)?.let { at ->
                    if (session.kind=="punish") {
                        session.cursor=obj("x" to at.x,"y" to at.y)
                        session.changed()
                    } else session.aim("setTarget",obj("x" to at.x,"y" to at.y,"snap" to true))
                }
                drag=false; multi=false
                performClick()
            }
            MotionEvent.ACTION_CANCEL -> { drag=false; multi=false }
        }
        lastX=x; lastY=y
        invalidate()
        return true
    }
    override fun performClick(): Boolean { super.performClick(); return true }
}
