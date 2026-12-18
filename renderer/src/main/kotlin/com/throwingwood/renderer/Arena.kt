package com.throwingwood.renderer

import android.graphics.*
import kotlin.math.*

/** Techno, in metres. Batch the grid at the same five depth bands as SceneRenderer.
 * The thin near lines fade out long before the grid on the horizon does. */
internal class Arena {
    private val p=Paint(Paint.ANTI_ALIAS_FLAG)
    private val bands=Array(5){Path()}
    private val alpha=doubleArrayOf(.7,.5,.32,.18,.08)
    private val line=Path()
    private val pane=Path()
    private lateinit var c:Canvas
    private lateinit var cam:Camera
    private var dp=1f

    private fun draw(path:Path,rgb:Int,width:Float,a:Double=1.0) {
        p.style=if(width==0f)Paint.Style.FILL else Paint.Style.STROKE
        p.strokeWidth=width*dp
        p.color=rgb or Color.BLACK
        p.alpha=(255*a).roundToInt().coerceIn(0,255)
        c.drawPath(path,p)
    }
    private fun light(rgb:Int,wide:Float,thin:Float) {
        draw(line,rgb,wide,.25)
        draw(line,rgb,thin)
    }
    private fun segment(a:V,b:V,to:Path=line) {
        val d0=cam.depth(a);val d1=cam.depth(b)
        if(max(d0,d1)<.15)return
        val u=cam.screen(if(d0<.15)a+(b-a)*((.15-d0)/(d1-d0)) else a)
        val v=cam.screen(if(d1<.15)b+(a-b)*((.15-d1)/(d0-d1)) else b)
        if(max(u.x,v.x)<-10 || min(u.x,v.x)>cam.w+10 || max(u.y,v.y)<-10 || min(u.y,v.y)>cam.h+10)return
        to.moveTo(u.x.toFloat(),u.y.toFloat());to.lineTo(v.x.toFloat(),v.y.toFloat())
    }
    private fun panel(a:V,b:V) {
        val x=cam.screen(a);val y=cam.screen(b)
        if(min(x.z,y.z)<.15)return
        val bottom=cam.screen(a.copy(z=0.0))
        val end=cam.screen(b.copy(z=0.0))
        pane.moveTo(x.x.toFloat(),x.y.toFloat())
        pane.lineTo(y.x.toFloat(),y.y.toFloat())
        pane.lineTo(end.x.toFloat(),end.y.toFloat())
        pane.lineTo(bottom.x.toFloat(),bottom.y.toFloat())
        pane.close()
    }
    private fun grid(lines:List<Line>,minor:Boolean) {
        bands.forEach { it.rewind() }
        for(s in lines) {
            val d=cam.depth(s.mid)
            if(d < -3)continue
            val fade=when { d<5->0; d<10->1; d<18->2; d<32->3; else->4 }
            segment(s.a,s.b,bands[min(4,fade+s.fade)])
        }
        bands.forEachIndexed {i,path->
            draw(path,0x1fd7ee,if(minor).8f else 1.1f,alpha[i]*if(minor).3025 else .55)
        }
    }

    fun paint(canvas:Canvas,camera:Camera,density:Float,horizon:Float,t:Double,turned:Boolean) {
        fun colour(v:V)=if((v.y<4)!=turned)team[0] else team[1]
        c=canvas;cam=camera;dp=density
        c.drawColor(Color.BLACK)
        line.rewind();pane.rewind()
        for(i in ridge.indices) {
            val a=ridge[i];val b=ridge[(i+1)%ridge.size]
            if(cam.depth(a)<1 || cam.depth(b)<1)continue
            panel(a,b)
            segment(a,b)
        }
        draw(pane,0x020308,0f)
        p.shader=LinearGradient(0f,horizon-.14f*cam.h,0f,horizon,0xffff3df0.toInt(),0xff3d5bff.toInt(),Shader.TileMode.CLAMP)
        light(0xffffff,3.2f,1f)
        p.shader=null
        // The shine on the floor and the soft band of light at the horizon.
        p.style=Paint.Style.FILL;p.color=Color.WHITE
        p.shader=LinearGradient(0f,horizon,0f,horizon+.22f*cam.h,0xff0d3a4c.toInt(),0xff02060c.toInt(),Shader.TileMode.CLAMP)
        c.drawRect(0f,max(0f,horizon),cam.w,cam.h,p)
        p.shader=LinearGradient(0f,horizon-.1f*cam.h,0f,horizon+.16f*cam.h,
            intArrayOf(0x002be4ff,0x662be4ff,0x002be4ff),floatArrayOf(0f,.1f/.26f,1f),Shader.TileMode.CLAMP)
        c.drawPaint(p);p.shader=null
        grid(minor,true);grid(major,false)
        if(t>0)for(tr in trails) {
            val run=(tr.offset+t*tr.speed)%tr.length
            val head=tr.from+if(tr.direction>0)run else tr.length-run
            for(k in 0..2) {
                val a=head-tr.direction*k*5.0/3
                line.rewind()
                segment(tr.at(a),tr.at(a-tr.direction*5.0/3))
                draw(line,tr.rgb,1.6f,.85-k*.28)
            }
        }
        for(rgb in team) {
            pane.rewind();line.rewind()
            for(s in wall) {
                if(cam.depth(s.mid)<3 || colour(s.mid)!=rgb)continue
                val a=s.a.copy(z=.42);val b=s.b.copy(z=.42)
                panel(a,b);segment(a,b);segment(s.a,s.b)
            }
            draw(pane,rgb,0f,.14)
            light(rgb,4f,1.4f)
        }
        val nearest=cam.depth(V(0.0,4.0))
        for(base in corners) {
            if(cam.depth(base)<max(nearest,.15))continue
            val top=base.copy(z=3.4)
            val s=cam.screen(top)
            if(s.z<.15)continue
            val r=max(1.2*dp,.12*cam.focal/s.z).toFloat()
            if(s.x < -18*r || s.x>cam.w+18*r)continue
            val rgb=colour(base)
            line.rewind();segment(base,top);light(rgb,6f,1.8f)
            line.rewind()
            for(i in 0..2)ring(base.copy(z=3.4*(.45+i*.22)),.28+.06*sin(t*2.2+i*1.3+base.x))
            light(rgb,3.2f,1f)
            val u=if(t>0)((t+(base.x+base.y)*.1)%2.4+2.4)%2.4/2.4 else .4
            line.rewind();ring(base,.3+u*1.6)
            draw(line,rgb,1.2f,.8*(1-u))
            p.style=Paint.Style.FILL;p.color=rgb or 0x59000000
            c.drawCircle(s.x.toFloat(),s.y.toFloat(),r*2.2f,p)
            p.color=Color.WHITE
            c.drawCircle(s.x.toFloat(),s.y.toFloat(),r*.8f,p)
        }
    }
    private fun ring(base:V,r:Double) {
        var last=base+circle.last()*r
        for(v in circle) {
            val next=base+v*r
            segment(last,next);last=next
        }
    }
    private data class Line(val a:V,val b:V,val fade:Int=0) {
        val mid=(a+b)*.5
    }
    private data class Trail(val across:Boolean,val lane:Double,val direction:Int,val offset:Double,val speed:Double,val rgb:Int) {
        val length=if(across)120.0 else 60.0
        val from=if(across)-60.0 else 14.0
        fun at(u:Double)=if(across)V(u,lane) else V(lane,u)
    }
    private companion object {
        val team=intArrayOf(0xff2a55,0x2f6bff)
        val circle=List(16){i->V(cos(i*PI/8),sin(i*PI/8))}
        val corners=listOf(V(-6.5,-4.5),V(6.5,-4.5),V(6.5,12.5),V(-6.5,12.5))
        val wall=buildList {
            for(i in corners.indices) {
                val a=corners[i];val delta=corners[(i+1)%4]-a
                val n=hypot(delta.x,delta.y).toInt()
                for(j in 0 until n)add(Line(a+delta*(j.toDouble()/n),a+delta*((j+1.0)/n)))
            }
        }
        val ridge=List(120){i->
            val angle=i*PI/60
            var z=if(woodHash(i*13+1)>.9).75 else .5
            for((n,k) in listOf(2,5,9,14).withIndex())
                z+=doubleArrayOf(.38,.27,.2,.12)[n]*sin(k*angle+woodHash(n*7+3)*PI*2)*.5
            V(sin(angle)*260,4+cos(angle)*260,3+12*z.coerceIn(0.0,1.0))
        }
        val trails=List(8){i->
            val across=i%2==0
            val lane=if(across)20+4*floor(woodHash(i*3+1)*6)
                else (if(woodHash(i*5+2)<.5)-1 else 1)*(12+4*floor(woodHash(i*7)*4))
            Trail(across,lane,if(woodHash(i*11+4)<.5)1 else -1,woodHash(i*17+5)*(if(across)120 else 60),
                14*(.7+woodHash(i*19+6)*.6),intArrayOf(team[0],team[1],0xff3df0,0x2be4ff)[i%4])
        }
        fun makeGrid(major:Boolean)=buildList {
            val radius=if(major)88 else 16
            val spacing=if(major)4 else 1
            val len=if(major)6 else 2
            for(i in -radius..radius step spacing) {
                if(!major && i%4==0)continue
                for(j in -radius until radius step len) {
                    val x=i.toDouble();val y=j.toDouble()
                    val r=hypot(x,y+len*.5)
                    if(!major && r>16)continue
                    val fade=if(major || r<=9)0 else if(r<=12.5)1 else 2
                    add(Line(V(x,4+y),V(x,4+y+len),fade))
                    add(Line(V(y,4+x),V(y+len,4+x),fade))
                }
            }
        }
        val major=makeGrid(true)
        val minor=makeGrid(false)
    }
}
