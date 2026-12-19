package com.throwingwood.input

import android.view.MotionEvent
import kotlin.math.hypot
import kotlin.math.abs

fun touch(control:Control,seconds:Double,context:Context=Context.PITCH) =
    checkNotNull(Press(control,Source.TOUCH,seconds).resolve(context))

/** Contacts in screen pixels. The renderer alone projects these onto the ground. */
class Touch {
    private var drag=false
    private var multi=false
    private var ox=0f
    private var oy=0f
    private var lastX=0f
    private var lastY=0f
    val lens get()=drag && !multi

    data class Move(val action:Action,val fromX:Float,val fromY:Float,val x:Float,val y:Float,val snap:Boolean)

    fun read(e:MotionEvent,density:Float,placing:Boolean):Move? {
        val x=e.x
        val y=e.y
        fun motion(control:Control,snap:Boolean=false) =
            Move(touch(control,e.eventTime/1000.0).action,lastX,lastY,x,y,snap)
        var move:Move?=null
        when(e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { ox=x;oy=y;drag=false;multi=false }
            MotionEvent.ACTION_POINTER_DOWN -> multi=true
            MotionEvent.ACTION_MOVE -> {
                if(e.pointerCount>1)move=motion(Control.TWO_FINGERS)
                else if(!multi && hypot(x-ox,y-oy)>5*density) {
                    move=motion(Control.DRAG)
                    drag=true
                }
            }
            MotionEvent.ACTION_UP -> {
                if(!multi && (!drag || placing))move=motion(Control.DRAG,true)
                drag=false;multi=false
            }
            MotionEvent.ACTION_CANCEL -> { drag=false;multi=false }
        }
        lastX=x;lastY=y
        return move
    }
}

/** Keep the tray's drag thresholds and coordinates in density-independent pixels. */
class PlanSlide(private val k:String) {
    private val start=FloatArray(4)
    private val arc=k=="arc"

    fun read(e:MotionEvent,density:Float,fraction:()->Float,open:(String)->Unit,current:()->String,
             track:Boolean,change:(Input,Double)->Unit) {
        val p=if(arc)-e.rawY else e.rawX
        if(e.actionMasked==MotionEvent.ACTION_DOWN) {
            start[0]=p
            start[1]=fraction()
            start[2]=0f
            start[3]=if(current()==k)1f else 0f
        }
        val delta=(p-start[0])/density
        if((e.actionMasked==MotionEvent.ACTION_MOVE || track) && (track || abs(delta)>=8 || start[2]!=0f)) {
            if(start[2]==0f) {start[2]=if(delta>0)8f else -8f;open(k)}
            val f=(if(track) (if(arc)210-e.y/density else e.x/density-16)/(if(arc)192 else 168)
                else start[1]+(delta-start[2])/(if(arc)192 else 168)).coerceIn(0f,1f)
            change(touch(Control.SLIDER,e.eventTime/1000.0),f.toDouble())
        }
        if(e.actionMasked==MotionEvent.ACTION_CANCEL && start[3]==0f && start[2]!=0f)open("")
        if(e.actionMasked==MotionEvent.ACTION_UP && !track) {
            if(start[2]==0f) open(if(current()==k)"" else k) else if(start[3]==0f) open("")
        }
    }
}
