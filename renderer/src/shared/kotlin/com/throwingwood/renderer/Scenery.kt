package com.throwingwood.renderer

import com.throwingwood.renderer.graphics.*
import com.throwingwood.engine.*
import org.json.JSONObject
import kotlin.math.*

internal fun woodHash(x:Int):Double {
    var n=(x xor 61 xor (x ushr 16))*9
    n=(n xor (n ushr 4))*0x27d4eb2d
    return (n xor (n ushr 15)).toUInt().toDouble()/4294967296.0
}

/** The same metre and azimuth coordinates as the Apple painter. Ground marks
 * are projected, upright scenery turns to face the lens and the sky is at infinity. */
internal class Scenery {
    private lateinit var c:Canvas
    private lateinit var cam:Camera
    private val p=newPaint().apply { strokeJoin=Join.ROUND }
    private val path=Path()
    private var t=0.0
    private var dp=1f
    private var ink=0x16130f
    private var pen=.02f
    private var horizon=0f
    private var near=0.0
    private var ground=JSONObject()
    private var scene="day"
    var turned=false
    private val arena by lazy { Arena() }
    private val mono by lazy {
        val rows=intArrayOf(255,159,255,255,255,249,255,255)
        repeatTile(IntArray(64){i->
            if((rows[i/8] and (128 shr (i%8)))!=0) Color.WHITE else Color.BLACK
        },8,8)
    }
    private fun fill(rgb:Int,a:Double=1.0) {
        p.style=Style.FILL
        p.color=rgb or Color.BLACK
        p.alpha=(255*a).toInt().coerceIn(0,255)
    }
    private fun edge(rgb:Int=ink,width:Float=pen) {
        fill(rgb);p.style=Style.STROKE;p.strokeWidth=width
    }
    private fun poly(rgb:Int,vararg xy:Double,border:Boolean=true) {
        path.rewind()
        for(i in xy.indices step 2) {
            val x=xy[i].toFloat()
            val y=xy[i+1].toFloat()
            if(i==0)path.moveTo(x,y) else path.lineTo(x,y)
        }
        path.finishContour()
        fill(rgb);c.drawPath(path,p)
        if(border){edge();c.drawPath(path,p)}
    }
    private fun box(rgb:Int,x:Double,y:Double,w:Double,h:Double,border:Boolean=true) {
        fill(rgb)
        c.drawRect(x.toFloat(),y.toFloat(),(x+w).toFloat(),(y+h).toFloat(),p)
        if(border) {
            edge()
            c.drawRect(x.toFloat(),y.toFloat(),(x+w).toFloat(),(y+h).toFloat(),p)
        }
    }
    private fun dot(rgb:Int,x:Double,y:Double,r:Double,a:Double=1.0) {
        fill(rgb,a);c.drawCircle(x.toFloat(),y.toFloat(),r.toFloat(),p)
    }
    private fun stroke(rgb:Int,x:Double,y:Double,X:Double,Y:Double,w:Double) {
        edge(rgb,w.toFloat());c.drawLine(x.toFloat(),y.toFloat(),X.toFloat(),Y.toFloat(),p)
    }
    private fun face(rgb:Int,points:List<V>,a:Double=1.0,pattern:Boolean=false) {
        val clipped=cam.clip(points)
        if(clipped.size<3)return
        path.rewind()
        clipped.forEachIndexed {i,v->
            val s=cam.screen(v)
            if(i==0)path.moveTo(s.x.toFloat(),s.y.toFloat()) else path.lineTo(s.x.toFloat(),s.y.toFloat())
        }
        path.finishContour()
        fill(rgb,a)
        if(pattern) {
            p.shader=mono(dp)
        }
        c.drawPath(path,p)
        p.shader=null
    }
    private fun flat(rgb:Int,x:Double,y:Double,w:Double,h:Double,a:Double=1.0)=
        face(rgb,listOf(V(x,y),V(x+w,y),V(x+w,y+h),V(x,y+h)),a)
    private fun beam(rgb:Int,from:V,to:V,w:Float,alpha:Double=1.0) {
        val a=cam.screen(from)
        val b=cam.screen(to)
        if(a.z<=.05 || b.z<=.05)return
        edge(rgb,w*dp);p.alpha=(alpha*255).toInt()
        c.drawLine(a.x.toFloat(),a.y.toFloat(),b.x.toFloat(),b.y.toFloat(),p)
    }
    fun halo(v:V,r:Double,rgb:Int,alpha:Double) {
        val s=cam.screen(v)
        if(s.z<.15)return
        val x=s.x.toFloat();val y=s.y.toFloat();val radius=(r*cam.focal/s.z).toFloat()
        if(x+radius<0 || x-radius>cam.w || y+radius<0 || y-radius>cam.h || radius<=0)return
        fill(rgb,alpha)
        p.shader=RadialGradient(x,y,radius,rgb or Color.BLACK,rgb and 0xffffff,TileMode.CLAMP)
        c.drawCircle(x,y,radius,p)
        p.shader=null
    }
    private inline fun stand(x:Double,y:Double,h:Double,draw:()->Unit) {
        val s=cam.screen(V(x,y))
        if(s.z<near)return
        val u=cam.focal/s.z
        val r=u*h
        if(s.x+r<0 || s.x-r>cam.w || s.y-1.5*r>cam.h || s.y+r<0)return
        val top=cam.screen(V(x,y,1.0))
        pen=((r*.045).coerceIn(dp*.65,dp*2.7)/u).toFloat()
        c.save()
        c.translate(s.x.toFloat(),s.y.toFloat())
        c.rotate(Math.toDegrees(atan2(top.x-s.x,s.y-top.y)).toFloat())
        c.scale(u.toFloat(),-u.toFloat())
        draw()
        c.restore()
    }
    private fun sky(az:Double,el:Double):V {
        val a=Math.toRadians(az);val e=Math.toRadians(el)
        return cam.screen(cam.eye+V(-sin(a)*cos(e),cos(a)*cos(e),sin(e)))
    }
    private fun clouds() {
        val degree=cam.focal*PI/180
        for(i in 0..6) {
            val at=sky(-150.0+i*300.0/7+woodHash(i*13+2)*30+t*.35,2.2+woodHash(i*17+3)*6)
            val s=(2.5+woodHash(i*19+4)*3)*degree*.5
            if(at.z<.05 || at.x !in -2*s..cam.w+2*s || at.y < -s)continue
            c.save();c.translate(at.x.toFloat(),at.y.toFloat());c.scale(s.toFloat(),s.toFloat())
            for(j in 1 downTo 0) {
                val rgb=if(j==0)0xffffff else if(scene=="bw")0 else 0xdbe9f2
                val f=if(scene=="bw")j*.044 else j*.1
                dot(rgb,-.62,f,.36+f*.5);dot(rgb,-.22,f-.14,.5+f*.5)
                dot(rgb,.24,f-.20,.42+f*.5);dot(rgb,.6,f-.02,.32+f*.5)
            }
            c.restore()
        }
        val flight=(t+8)%46
        if(flight<16 && (scene=="day" || scene=="beach")) {
            for(i in 0..4) {
                val bird=sky(-40+flight*5+.93*i,5.5+abs(i-2)*.65+.3*sin(t+i))
                if(bird.z<.05)continue
                val w=degree*.33
                val flap=w*(.28+.65*sin(t*8+i))
                for(side in listOf(-1,1))stroke(ink,bird.x,bird.y,bird.x+w*side,bird.y-flap,.96*dp)
            }
        }
        if(scene!="day")return
        val kite=sky(14+sin(t*.21)*2.5,8.5+sin(t*.37)*.8)
        if(kite.z<=.05)return
        c.save();c.translate(kite.x.toFloat(),kite.y.toFloat())
        c.scale((degree*.6).toFloat(),(degree*.6).toFloat())
        c.rotate((sin(t*.9)*7).toFloat())
        pen=.08f
        for(i in 0..27) {
            fun dx(k:Int)=sin(k*.4+t*2)*.25+k*.048
            stroke(0x805e51,dx(i),i*.37,dx(i+1),(i+1)*.37,.055)
        }
        poly(0xe8463a,0.0,-1.0,.8,0.0,0.0,1.35,-.8,0.0)
        poly(0xf2c418,0.0,-1.0,.8,0.0,0.0,1.35)
        c.restore()
    }
    fun background(canvas:Canvas,camera:Camera,id:String,colors:JSONObject,seconds:Double,density:Float) {
        c=canvas;cam=camera;t=seconds;scene=id;dp=density
        ground=colors.child("ground")
        ink=if(id=="bw")0 else 0x16130f
        near=max(2.6,cam.depth(V(0.0,4.0)))
        val sky=colors.child("sky")
        horizon=cam.screen(cam.eye+V(cam.front.x,cam.front.y)*1000.0).y.toFloat()
        if(id=="neon") {
            val level=if(hypot(cam.front.x,cam.front.y)<.05)-2f else horizon
            arena.paint(c,cam,dp,level,t,turned)
            return
        }
        val top=if(id=="mars")0xd79e84 else sky.optInt("top",ground.optInt("sky"))
        val low=if(id=="mars")0xf0cbaa else sky.optInt("low",ground.optInt("haze"))
        fill(0xffffff)
        p.shader=if(id=="night") {
            val below=sky(Math.toDegrees(atan2(-cam.front.x,cam.front.y)),-3.0)
            LinearGradient(0f,0f,0f,max(20f,min(cam.h,below.y.toFloat())),
                intArrayOf(0xff02040b.toInt(),0xff081127.toInt(),0xff16264a.toInt()),
                floatArrayOf(0f,.6f,1f),TileMode.CLAMP)
        } else LinearGradient(0f,min(0f,horizon-cam.h),0f,max(1f,horizon),top or Color.BLACK,low or Color.BLACK,TileMode.CLAMP)
        c.drawPaint(p);p.shader=null
        when(id) {
            "day","tournament","bw","beach","ballpark"->clouds()
            "night"->{
                stars()
                flat(0x050b0c,-13.9,-14.4,27.8,32.4)
                flat(ground.optInt("rough"),-6.5,-7.0,13.0,17.6)
                return
            }
        }
        face(ground.optInt("rough"),listOf(V(-450.0,-440.0),V(450.0,-440.0),V(450.0,450.0),V(-450.0,450.0)),pattern=id=="bw")
        if(id=="ballpark") ballpark()
        if(id=="speedway")speedway()
        if(id=="forge")forge()
        if(id=="day" || id=="tournament") {
            val b=horizon+cam.h*.018f
            p.shader=LinearGradient(0f,horizon,0f,b,low or Color.BLACK,ground.optInt("rough") or Color.BLACK,TileMode.CLAMP)
            c.drawRect(0f,horizon-1,cam.w,b,p);p.shader=null
        }
    }
    // The web ballpark's metres in the home frame. Scenery only: the usual
    // pitch, boundary lines, targets and camera are still drawn over this.
    private fun speedway() {
        for(sign in listOf(-1,1)) {
            for(i in 1..4)flat(0xffe2ab,sign*(2.5+i*.85),-12.0,.04,32.0)
            for(i in 0..11)flat(if(i%2==0)0xffe2ab else 0x3d3b40,sign*3.1-.24,8+i*.24,.48,.24)
            for(i in 0..5)stand(sign*(4.0+3*i),14.0,3.0) {
                box(0x3a4a58,-.04,0.0,.08,2.65)
                poly(if(i%2==0)0xffcf59 else 0x427fa1,0.0,2.65,1.25,2.35,0.0,2.06)
            }
        }
        for(i in -7..7)stand(i*3.0,24.0,4.0) {
            box(0x3a4a58,-1.55,0.0,3.1,3.6,false)
            for(row in 0..3)box(if((i+row)%2==0)0x9b6056 else 0xe3bc7e,-1.5,.5+row*.8,3.0,.36,false)
        }
    }

    private fun forge() {
        for(i in -10..10)stand(i*3.0,28.0,7.0) {
            val h=1.7+woodHash(i+72)*4
            box(0x392d3c,-1.55,0.0,3.1,h,false)
            box(0x493140,-.5,h,1.0,1.5,false)
            for(k in 0..2) box(0xed8d47,-1.05+k*.8,h-.9,.35,.55,false)
        }
        for(sign in listOf(-1,1)) {
            for(n in 0..2)flat(0xf89540,sign*(3.0+.24*n),-9.0,.055,30.0)
            for(i in 0..4)stand(sign*(4.0+3*i),12.5,3.0) {
                box(0x543646,-.68,0.0,1.36,2.64)
                box(0xf48232,-.45,.34,.9,1.2)
                box(0xffda54,-.27,.32,.54,.68,false)
                box(0x3d3040,-.78,2.1,1.56,.28)
            }
        }
    }

    private fun ballpark() {
        fun at(x:Double,y:Double,z:Double=0.0)=if(turned)V(-x,8-y,z) else V(x,y,z)
        fun band(y:Double,z:Double,h:Double,color:Int)=face(color,listOf(
            at(-10.0,y,z),at(10.0,y,z),at(10.0,y,z+h),at(-10.0,y,z+h)))
        fun arc(radius:Double,i:Int)=at(radius*cos(i*PI/40),3+radius*sin(i*PI/40))
        for(i in 1..38)face(0xc79a58,listOf(arc(5.8,i),arc(7.3,i),arc(7.3,i+1),arc(5.8,i+1)))
        val chalk=0xfbf6ea
        for(side in listOf(1,-1)) {
            face(chalk,listOf(at(0.0,-2.7),at(side*9.0,6.3),at(side*9.0,6.37),at(0.0,-2.63)))
            val bag=at(side*6.45,3.75)
            flat(chalk,bag.x-.18,bag.y-.18,.36,.36)
        }
        for(y in listOf(-2.7,9.65))face(chalk,listOf(at(-.23,y),at(0.0,y-.23),at(.23,y),at(0.0,y+.23)))
        val end=if(turned)-6.0 else 12.0
        val sign=if(turned)-1 else 1
        for(side in listOf(1,-1)) {
            for(i in 0..6) {
                val x=side*(.9+3.0*i)
                val tree=at(x,end+sign*(10+woodHash(i+10)*7))
                stand(tree.x,tree.y,7.0){oak(4+woodHash(side*i)*3,i+31,true)}
            }
            val post=at(side*10.0,end+sign*2)
            stand(post.x,post.y,8.5) {
                box(0x4c4438,-.12,0.0,.24,7.6)
                box(0x1d2b1a,-1.3,7.6,2.6,1.2)
                for(i in 0..4)for(j in 0..1)dot(chalk,i*.5-1.0,7.95+.5*j,.18)
            }
        }
        val shirts=intArrayOf(chalk,0xf2b705,0xe2483d,0x8e44ad,0x2f6fb0,0xecd09a)
        val skin=intArrayOf(0xf0c9a0,0xd9a273,0xa9713f,0x6f4526)
        for(row in 5 downTo 0) {
            val y=end+sign*(.6+row*.55)
            val z=.5+row*.3
            band(y,z-.5,.55,0x7a5530)
            band(y,z,.08,0xc79a58)
            for(seat in 0..36) {
                val seed=row*37+seat
                if(woodHash(seed+13)>.78)continue
                val pos=at((seat-18)*.52,y)
                stand(pos.x,pos.y,2.5) {
                    box(shirts[(woodHash(seed+71)*shirts.size).toInt()],-.17,z,.34,.36,false)
                    dot(ink,0.0,z+.42,.145)
                    dot(skin[(woodHash(seed+171)*skin.size).toInt()],0.0,z+.42,.118)
                }
            }
        }
        band(end,0.0,.62,0x2f6b2a)
        band(end,.62,.075,0xf2b705)
    }
    fun surroundings() {
        when(scene) {
            "day"->park()
            "beach"->beach()
            "snow"->snow()
            "night"->woods()
            "tournament"->tournament()
            "court"->court()
            "mars"->mars()
            "bw"->ridge(110.0,9.0,17,0xffffff)
        }
    }
    private data class Tree(val x:Double,val y:Double,val h:Double,val seed:Int,val pine:Boolean=false)
    private val trees=List(120){i->
        val a=woodHash(i*11+5);val b=woodHash(i*7+1)
        val x=if(i%2==0)-130+260*a else (if(i%4==1)1 else -1)*(65+35*b)
        val y=if(i%2==0)105+35*b else -60+170*a
        Tree(x,y,5+woodHash(i*31+4)*3.5,i+1,woodHash(i*23+9)<.1)
    }+listOf(Tree(-13.0,24.0,9.0,101),Tree(15.0,21.0,10.0,102),Tree(-18.0,6.0,9.0,103),Tree(19.0,-2.0,9.5,104))
    private fun oak(h:Double,seed:Int,far:Boolean) {
        val w=h*.055
        poly(0x6b4a33,-1.3*w,0.0,-w,h*.44,w,h*.44,1.3*w,0.0)
        val r=h*.3
        for(pass in 0..2)for(i in 0..4) {
            val a=i*PI*.5+woodHash(seed*17+i)*1.2
            val d=r*(.45+woodHash(seed*29+i)*.2)
            val radius=if(i==4)r*.7 else r*(.62+woodHash(seed*41+i)*.22)
            val x=if(i==4)0.0 else cos(a)*d*1.15
            val y=h*.66+if(i==4)r*.25 else -sin(a)*d*.75
            when(pass) {
                0->dot(ink,x,y,radius+pen*.7)
                1->dot(if(far)0x4a8642 else 0x3f7f35,x,y,radius)
                else->dot(if(far)0x5c9a52 else 0x559a43,x-radius*.18,y+radius*.17,radius*.60)
            }
        }
    }
    private fun pine(h:Double,rgb:Int,snow:Boolean=false,outline:Boolean=true) {
        box(if(outline)0x5a4030 else rgb,-.035*h,0.0,.07*h,.3*h,outline)
        for(i in 0..2) {
            val w=h*(.32-i*.059)
            val y=h*(.2+i*.21)
            poly(rgb,-w,y,w,y,0.0,y+h*.395,border=outline)
            if(snow)poly(0xf7fafd,-w*.56,y+h*.183,w*.56,y+h*.183,0.0,y+h*.397,border=false)
        }
    }
    private val pathPoints=listOf(V(-26.0,4.0),V(-17.0,8.5),V(-10.5,12.8),V(-6.6,17.0),V(-4.5,24.0),V(-4.0,40.0))
    private val pathRing=listOf(1,-1).flatMap { side->
        pathPoints.mapIndexed {i,v->
            val d=(pathPoints[min(i+1,pathPoints.lastIndex)]-pathPoints[max(i-1,0)]).unit()
            v+V(-d.y,d.x)*(.8*side)
        }.let { if(side==1)it else it.reversed() }
    }
    private fun park() {
        face(0xc9b98f,pathRing)
        for(tree in trees)stand(tree.x,tree.y,tree.h) {
            if(tree.pine)pine(tree.h,0x2f6447) else oak(tree.h,tree.seed,abs(tree.x)>30 || tree.y>50)
        }
        for((x,y) in listOf(-7.0 to 9.0,7.6 to -1.5))stand(x,y,2.1) {
            for(dx in listOf(-.7,.7))box(0x2d2a26,dx,0.0,.07,.95)
            for(i in 0..2)box(0xb5793f,-1.0,.4+.21*i,2.0,.17)
        }
        stand(-7.1,11.2,.85) {box(0x2f6b3e,-.27,0.0,.54,.76);box(0x24522f,-.31,.76,.62,.13)}
        stand(-9.4,15.4,3.8) {box(0x2d2a26,-.06,0.0,.12,3.1);box(0xf6efc8,-.22,3.1,.44,.57);poly(ink,-.32,3.67,0.0,3.9,.32,3.67)}
        for(i in 0..5)for(j in 0..3)flat(if((i+j)%2==0)0xd9473b else 0xf6efe0,4.5+i*.3,10+j*.35,.3,.35)
        stand(5.75,11.1,.6) {box(0xd9b37a,-.28,0.0,.56,.38);for(i in -1..1)box(0xefd8a8,i*.115-.04,.38,.08,.12)}
        stand(4.75,10.05,.6) {box(0x2f7fc4,-.3,0.0,.6,.29);box(0xf6efe0,-.32,.29,.64,.09)}
    }

    private fun beach() {
        flat(0xd4b77c,-240.0,13.3,480.0,1.5)
        flat(0x2f8fc4,-240.0,14.5,480.0,440.0)
        for(i in 0 until 12)flat(0x65c5e2,-180.0,14.5+i*1.8,360.0,1.85,.69-i*.056)
        fun shore(i:Int)=V(i*.72,14.5+.10*sin(i*.74+t*.6)+.046*cos(i*1.3-t))
        for(i in -28..27) {
            val a=shore(i);val b=shore(i+1)
            face(0xffffff,listOf(a,b,b+V(0.0,.075),a+V(0.0,.075)))
        }
        for(i in 0..110) {
            val x=woodHash(i*7)*58-29+sin(t*.38+i)*.48
            val y=15+26*woodHash(i*13+5)
            beam(0xffffff,V(x,y),V(x+.45+woodHash(i)*1.2,y),1.05f,.65)
        }
        for(i in -1..1)stand(i*26.0-14+sin(t*.03)*6.0,55.0+i*7,4.0) {
            poly(0xe5484d,-2.4,.46,2.4,.46,1.7,0.0,-1.7,0.0)
            poly(0xffffff,-1.9,.75,.1,4.3,.1,.75)
            poly(0xf2b705,.37,.75,.37,3.65,1.65,.75)
        }
        for(i in 0..2) {
            val x=doubleArrayOf(-5.2,5.6,-6.4)[i];val y=doubleArrayOf(3.2,6.5,9.8)[i]
            flat(intArrayOf(0xd8343c,0x2a8fd0,0xf2b705)[i],x-.45,y-.9,.9,1.8)
            for(j in 0..3)flat(0xffffff,x-.45,y-.68+j*.4,.9,.12)
        }
        for(i in 0..3)stand(doubleArrayOf(-5.6,6.2,-7.0,7.4)[i],doubleArrayOf(4.6,8.2,11.4,1.0)[i],2.4) {
            box(0xefe6d6,-.037,0.0,.074,2.0)
            for(j in -3..2)poly(if(j%2==0)0xffffff else intArrayOf(0xd8343c,0x2a8fd0,0xf2b705,0x22a37a)[i],
                j*.36,1.65,(j+1)*.36,1.65,0.0,2.2)
        }
        stand(-7.4,10.3,2.6) {
            for(i in -1..1 step 2)stroke(0xffffff,i*.55,0.0,i*.38,2.4,.13)
            for(i in 1..5)box(0xffffff,-.45,.31*i,.9,.09)
            box(0xe5484d,-.55,1.8,1.1,.2);box(0xe5484d,-.55,2.2,1.1,.45)
        }
        stand(4.6,3.6,.5){dot(ink,0.0,.2,.212);dot(0xffffff,0.0,.2,.2);dot(0xe5484d,.05,.23,.135)}
    }
    private fun snow() {
        stand(-15.0,29.0,6.0) {
            box(0x8a5a3c,-2.0,0.0,4.0,2.4);box(0x5d3b2a,.96,2.4,.55,1.3)
            poly(0x5d3b2a,-2.4,2.35,0.0,3.6,2.4,2.35)
            poly(0xf7fafd,-2.5,2.4,0.0,3.8,2.5,2.4,0.0,3.35)
            box(0x502e26,-1.4,0.0,.9,1.85);box(0xffe5a5,.4,.85,.97,.76)
            for(i in 0..5) {
                val age=(t*.35+i/6.0)%1
                dot(0xf7fafd,1.2+age*age*1.9,3.8+age*4,.25+age*.53,.76*(1-age))
            }
        }
        for(i in 0..25) {
            val x=if(i<14)-16+2.4*i+woodHash(i) else (if(i%2==0)1 else -1)*(6.4+woodHash(i)*1.6)
            val y=if(i<14)17+woodHash(i*13)*9 else -2+(i-14)/2*2.6
            val h=3.5+woodHash(i*7+2)*1.45
            stand(x,y,h) {
                if(i%6==3) {
                    box(0xf4f1ea,-.08,0.0,.16,h)
                    for(j in 1..9)stroke(0x16130f,if(j%2==0)-.08 else .08,h*j/10,0.0,h*j/10,.035)
                    for(j in -1..1 step 2)stroke(0x4a3933,0.0,h*.58,j*.7,h*.9,.06)
                } else pine(h,0x2f5e48,true)
            }
        }
    }
    fun weather() {
        if(scene!="snow")return
        val n=(cam.w*cam.h/(dp*dp*2200)).toInt().coerceIn(32,340)
        for(i in 0 until n) {
            val size=.58+woodHash(i+2)*1.8
            val x=((woodHash(i*31)+2+t*.012+sin(t*.75+i)*.024)%1)*cam.w
            val y=((woodHash(i*17+2)+t*.03*size)%1)*cam.h
            dot(0x96b5d1,x,y,size*dp,.54)
            dot(0xffffff,x,y,size*dp*.75,.86)
        }
    }
    // SceneRenderer's band crosses the sky below horizontal in the aiming view.
    private data class Star(val dir:V,val magnitude:Double,val rgb:Int,val speed:Double)
    private val stars by lazy {
        val u=V(0.0,1.0,-.21).unit()
        val n=u.cross(V(-1.0,.25,-.46)).unit()
        val v=n.cross(u)
        val colors=intArrayOf(0xffffff,0xfff1d2,0xd6e4ff,0xc9d8ff)
        List(5200){i->
            val dir:V
            val m:Double
            if(woodHash(i*7+3)<.38) {
                val a=woodHash(i*11+1)*PI*2
                val off=(woodHash(i*13+2)+woodHash(i*17+5)+woodHash(i*19+7)-1.5)*.22
                dir=u*cos(a)+v*sin(a)+n*off
                m=.15+.5*woodHash(i*23+9).pow(3)
            } else {
                val z= -.75+woodHash(i*29+4)*1.7
                val r=sqrt(1-z*z)
                val a=woodHash(i*31+6)*PI*2
                dir=V(r*cos(a),r*sin(a),z)
                m=.12+.88*woodHash(i*37+8).pow(5)
            }
            Star(dir.unit(),m,colors[(woodHash(i*41+3)*4).toInt()],
                if(woodHash(i*43+1)<.025)2*PI/(3+woodHash(i*47+2)*4) else 0.0)
        }
    }
    private fun stars() {
        for(star in stars) {
            val z=star.dir.dot(cam.front)
            if(z<.05 || abs(star.dir.dot(cam.right))*cam.focal>cam.w*z)continue
            val s=cam.screen(cam.eye+star.dir)
            if(s.x !in 0.0..cam.w.toDouble() || s.y !in 0.0..cam.h.toDouble())continue
            val m=star.magnitude
            val strength=if(star.speed>0).6+.37*sin(t*star.speed) else if(m<.3).38 else if(m<.6).65 else .95
            dot(star.rgb,s.x,s.y,dp*max(.45,.35+1.3*m*m),strength)
        }
        val moon=sky(4.5,-12.4)
        if(moon.z>.05) {
            val r=cam.focal*.011
            for(i in 4 downTo 1)dot(0xc9d8ff,moon.x,moon.y,r*i,.07)
            dot(0xf6f3e4,moon.x,moon.y,r);dot(0xcfc7ad,moon.x-r*.4,moon.y-r*.31,.18*r)
        }
    }
    // Three staggered rows round the 13 × 17.6 m clearing in FullerScenes.
    private data class Fir(val base:V,val h:Double,val row:Int)
    private val forest by lazy {
        buildList {
            var n=0
            for(row in 0..2) {
                val off=.8+row*2.2
                val x=6.5+off;val y0=-7-off;val y1=10.6+off
                val rim=listOf(V(-x,y1),V(x,y1),V(x,y0),V(-x,y0))
                for(i in rim.indices) {
                    val a=rim[i];val d=rim[(i+1)%4]-a
                    val len=hypot(d.x,d.y)
                    val count=ceil(len/1.7).toInt()
                    for(k in 0 until count) {
                        n++
                        val u=(k+.3+woodHash(n*7+1)*.4)/count
                        val jitter=(woodHash(n*11+2)-.5)*.9/len
                        add(Fir(a+d*u+V(-d.y,d.x)*jitter,2.4+1.8*woodHash(n*13+3)+row*.5,row))
                    }
                }
            }
        }.asReversed()
    }
    private fun woods() {
        val fire=if(turned)3.8 else -3.8
        val light=cam.screen(V(fire,4.0,.85))
        for(tree in forest) {
            val (base,h,row)=tree
            val depth=cam.depth(base)
            if(depth<near || h*cam.focal/depth>cam.scale*200)continue
            stand(base.x,base.y,h) {
                val rgb=if(row==0)0x050b0c else 0x08110f
                val warm=row==0 && light.z>0 && hypot(base.x-fire,base.y-4)<8
                val side=if(light.x<cam.screen(base).x)-1 else 1
                box(rgb,-.05*h,0.0,.1*h,.16*h,false)
                for(i in 0..2) {
                    val w=h*(.3-i*.07)
                    val y=h*(.1+i*.26)
                    poly(rgb,-w,y,w,y,0.0,y+h*.44,border=false)
                    if(warm)poly(0x0d0e0d,0.0,y,side*w,y,0.0,y+h*.44,border=false)
                }
            }
        }
        for(i in 8 downTo 1)face(0xffae64,(0..31).map {
            val a=it*PI/16
            V(fire+i*.75*cos(a),4+i*.75*sin(a))
        },.018)
        halo(V(fire,4.0,.4),1.55,0xff9438,.63)
        stand(fire,4.0,1.6) {
            box(0x7a4125,-.45,0.0,.9,.14)
            box(0x915535,-.33,.13,.66,.11)
            for(i in 0..2) {
                val w=.25-i*.058
                val h=.92+.07*sin(t*6.8)-.21*i
                poly(intArrayOf(0xe16b35,0xffab3f,0xffea8a)[i],-w*.63,.18,-w,.37,-w*.74,.65,-w*.4,.52,
                    .06*sin(t*3.1),h+.18,w*.36,.51,w*.93,.66,w,.34,w*.63,.18,border=false)
            }
            for(i in 0..7) {
                val y=(i*.125+t*.44)%1
                dot(0xffc069,sin(i+t*4)*.13+y*.11,.66+y,.014,1-y)
            }
        }
    }
    private fun neighbour(x:Double,court:Boolean) {
        val base=if(court)0x25827f else 0x538f34
        flat(base,x-2.5,0.0,5.0,8.0)
        if(court)flat(0x36728a,x-2.5,4.0,5.0,4.0)
        else for(i in 0..2)flat(0x5c993c,x-2.5+2*i,0.0,1.0,8.0)
        for(dx in listOf(-2.5,2.5))flat(0xf4f8ee,x+dx,0.0,.018,8.0)
        for(y in listOf(0.0,4.0,8.0)) {
            flat(0xf4f8ee,x-2.5,y,5.0,.018)
            for(i in -2..2) {
                if(y==4.0 && i!=0 || y==8.0 && i==-1)continue
                val h=if(y==4.0).30 else .15
                stand(x+i,y,h) {box(0xecd2a0,-h*.2,0.0,h*.4,h);box(0x1f3a7a,-h*.2,h*.79,h*.4,h*.2,false)}
            }
        }
    }
    private fun tournament() {
        for(i in -2..2)if(i!=0)neighbour(i*8.0,false)
        for(i in -2..2) {
            val x=if(i==0)5.5 else -9.0+i*9.0
            stand(x,if(i==0)15.5 else 19.0+abs(i),5.0) {
                for(dx in listOf(-2.1,2.1))box(0xd7d0c2,dx,0.0,.073,2.3)
                poly(0xffffff,-2.5,2.3,0.0,3.55,2.5,2.3)
                for(j in -4..3)box(if(j%2==0)0x1f3a7a else 0xffffff,j*.625,2.07,.625,.23)
            }
        }
        val colors=intArrayOf(0x265fa3,0xf2b705,0xe5484d,0xffffff,0x30945c)
        for(i in -4..4)stand(i*5.1+2,30.0,4.4) {
            box(0xffffff,-.042,0.0,.084,4.2)
            val x=1.5+sin(t*2+i)*.19
            box(colors[(i+5)%5],0.0,3.23,x,.96)
            box(0xffffff,0.0,3.6,x,.18,false)
        }
        for(i in -3..3) {
            val x=i*6.4-2.8
            stand(x,10.9,2.0) {
                box(ink,-.05,0.0,.1,1.55);box(0x363e2a,-.57,.92,1.14,.64)
                fill(0xf2b705);p.textSize=.49f;p.textAlign=Align.CENTER
                c.save();c.scale(1f,-1f);c.drawText("5 : "+(3+i%3),0f,-1.08f,p);c.restore()
            }
            for(j in 0..13) {
                val k=j/14.0
                val a=V(x+6.4*k,10.8,1.1-.31*sin(k*PI))
                val b=V(a.x+.44,10.8,1.1-.31*sin((k+1.0/14)*PI))
                beam(ink,a,b,1f)
                face(colors[j%5],listOf(a,b,(a+b)*.5+V(.045*sin(t*3+j),0.0,-.31)))
            }
        }
    }
    private fun court() {
        val corners=listOf(V(-15.5,-11.0),V(15.5,-11.0),V(15.5,19.0),V(-15.5,19.0))
        for(i in corners.indices) {
            val a=corners[i];val d=corners[(i+1)%4]-a
            fun wall(l:Double,r:Double,lo:Double,hi:Double,rgb:Int) {
                val u=a+d*l;val v=a+d*r
                face(rgb,listOf(u.copy(z=lo),v.copy(z=lo),v.copy(z=hi),u.copy(z=hi)))
            }
            wall(0.0,1.0,0.0,7.1,0xd7d9cb);wall(0.0,1.0,0.0,.85,0x919f9b)
            wall(0.0,1.0,.78,.87,0x587477);wall(0.0,1.0,4.2,6.15,0x8ca6a8)
            for(j in 0..9) {
                wall((j+.07)/10,(j+.93)/10,4.34,5.99,if(j%3==0)0xeaf0de else 0xdae7df)
                wall(j*.1,j*.1+.006,0.0,7.1,0x72868a)
            }
            for(j in listOf(.14,.29,.71,.86)) {
                wall(j-.04,j+.04,2.05,4.1,if(j<.5)0x215776 else 0x933d2c)
                wall(j-.04,j+.04,2.3,2.55,0xffde71)
                wall(j-.006,j+.006,2.05,4.1,0xffde71)
            }
        }
        for(side in listOf(-1.0,1.0)) {
            neighbour(side*8,true)
            val x=side*4
            for(n in 0..7)beam(0x445d60,V(x,-3.5,n*.15),V(x,11.5,n*.15),.55f,.55)
            for(n in -14..46)beam(0x445d60,V(x,n*.25),V(x,n*.25,1.05),.45f,.53)
            beam(0xffffff,V(x,-3.5,1.05),V(x,11.5,1.05),2f)
        }
        for(y in listOf(-3.525,11.525)) {
            face(0x6e9e94,listOf(V(-3.5,y),V(3.5,y),V(3.5,y,.15),V(-3.5,y,.15)))
            beam(0x435d5c,V(-3.5,y,.15),V(3.5,y,.15),1.5f)
        }
    }
    private fun ridge(radius:Double,height:Double,seed:Int,rgb:Int) {
        fun point(i:Int):V {
            val j=i%48;val a=j*PI/24
            val h=height*(.25+woodHash(j/3+seed)*.9)*if(j%3==2).49 else 1.0
            return V(radius*cos(a),4+radius*sin(a),h)
        }
        for(i in 0..47) {
            val a=point(i);val b=point(i+1)
            face(rgb,listOf(a.copy(z=0.0),b.copy(z=0.0),b,a),pattern=scene=="bw")
            if(scene=="bw")beam(0,a,b,1.3f)
        }
    }
    private fun mars() {
        val earth=sky(-26.0,11.0)
        if(earth.z>.05)dot(0xa9e4f5,earth.x,earth.y,.00873*cam.focal)
        ridge(135.0,9.0,270,0xc6876e);ridge(76.0,5.0,327,0xb8735b)
        val angle=Math.toRadians(50+.6*t)
        stand(68*cos(angle),4+68*sin(angle),14.0) {
            for(i in 0..22) {
                val phase=(t*.27+i/23.0)%1
                dot(0xd19a76,sin(phase*10+t*2)*phase*1.8,phase*14,.32+phase*1.45,.41*(1-phase))
            }
        }
        ink=0x4e342e
        stand(21.0,48.0,8.0) {
            dot(ink,0.0,0.0,5.55);dot(0x91b2c0,0.0,0.0,5.36)
            box(0xb8735b,-5.6,-5.6,11.2,5.6,false);box(0xe8c1a1,-5.65,0.0,11.3,.6)
            for(i in -2..2)stroke(ink,i*2.0,.4,i*1.1,4.44,.12)
        }
        stand(-16.0,38.0,5.0) {
            for(i in -1..1 step 2) {
                stroke(ink,.8*i,1.5,1.95*i,0.0,.16);box(0x3a5c79,2.1*i-1,2.2,2.0,1.0)
            }
            box(0xeac47b,-1.35,1.05,2.7,1.5);box(0xeee2ce,-.96,2.55,1.92,1.27)
            box(0x344456,-.52,2.9,1.04,.62)
        }
        stand(-4.35,7.4,2.3) {
            box(0xddd6c3,-.85,.36,1.7,.49);box(0xf9f2e0,-.74,.85,1.33,.13)
            for(i in -1..1){dot(0x30282a,i*.69,.25,.25);dot(0x79716f,i*.69,.25,.11)}
            box(0xc9b6a1,-.49,.97,.09,.81);box(0xf0e8dd,-.67,1.7,.55,.29)
            for(j in 0..1)dot(0x343c42,-.52+j*.25,1.85,.085)
        }
    }
}
