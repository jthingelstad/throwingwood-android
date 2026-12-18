package com.throwingwood.renderer

import android.graphics.*
import com.throwingwood.engine.*
import org.json.JSONObject
import kotlin.math.*

/** PracticeHUD.burst uses recording time for the cue, then real seconds
 * for the flash, star and falling chips, even in slow motion. */
internal class HitArt {
    private class Hit(val at:V,val kind:String,var age:Double=0.0)
    private val live=mutableListOf<Hit>()
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeJoin=Paint.Join.ROUND
        textAlign=Paint.Align.CENTER
    }
    private val path=Path()
    fun add(b:JSONObject) { live.add(Hit(V(b.child("anchor")),b.str("kind"))) }
    fun clear()=live.clear()
    fun tick(dt:Double) {
        if(live.isEmpty())return
        live.removeAll {it.age+=dt;it.age>=if(it.kind=="double").7 else .6}
    }
    fun draw(c:Canvas,cam:Camera,scene:String,dp:Float,font:Typeface) {
        if(live.isEmpty())return
        val width=max(90*dp,min(cam.w,cam.h)*.3f)
        paint.typeface=font
        val rim=when(scene) {"neon"->0x5ff0ff;"night"->0xdbe9ff;"bw"->0;else->0x16130f} or Color.BLACK
        val inside=when(scene) {"neon"->0x02050a;"night"->0x1c2a45;"bw"->0xffffff;else->0xffd23f} or Color.BLACK
        val text=if(scene=="bw")Color.BLACK else Color.WHITE
        fun star(x:Float,y:Float,w:Float,age:Double,word:String,seed:Int) {
            if(age<0 || age>=.6)return
            var state=seed
            fun random():Float {
                state=state xor (state shl 13)
                state=state xor (state ushr 17)
                state=state xor (state shl 5)
                return (state.toUInt()%10000u).toFloat()/10000f
            }
            val cx=x-w*.42f;val cy=y-w*.5f
            paint.style=Paint.Style.FILL
            if(age<2.0/30) {
                val r=w*(.25f+5.25f*age.toFloat())
                paint.color=rim;c.drawCircle(x,y,r,paint)
                paint.color=Color.WHITE;c.drawCircle(x,y,r-w*.03f,paint)
                paint.color=rim;paint.strokeWidth=w*.03f
                for(i in 0..7) {
                    val a=PI*i/4+.2
                    val dx=r*cos(a).toFloat();val dy=r*sin(a).toFloat()
                    c.drawLine(x+dx*1.15f,y+dy*1.15f,x+dx*1.6f,y+dy*1.6f,paint)
                }
            } else if(age<14.0/30) {
                val grow=min(1.0,.7+5*(age-2.0/30)).toFloat()
                val direction=atan2(y-cy,x-cx)
                path.rewind();path.moveTo(x,y)
                for(i in 1..21) {
                    val a=direction+i*PI/11
                    val radius=w*.5f*grow*if(i%2==0).86f+random()*.16f else .58f+random()*.08f
                    path.lineTo(cx+cos(a).toFloat()*radius,cy+sin(a).toFloat()*radius*.78f)
                }
                path.close()
                paint.color=rim
                c.save();c.translate(w*.056f,w*.056f);c.drawPath(path,paint);c.restore()
                c.drawPath(path,paint)
                c.save();c.scale(.84f,.84f,cx,cy);paint.color=inside;c.drawPath(path,paint);c.restore()
                paint.textSize=w*.27f*grow
                val line=cy-(paint.ascent()+paint.descent())*.5f
                paint.color=if(scene=="bw")Color.WHITE else Color.BLACK
                paint.style=Paint.Style.STROKE;paint.strokeWidth=.041f*w
                c.drawText(word,cx,line,paint)
                paint.style=Paint.Style.FILL;paint.color=text;c.drawText(word,cx,line,paint)
            } else {
                val k=(age-14.0/30)*7.5
                repeat(9) {i->
                    val a=random()*PI*2
                    val d=w*(.25+random()*.35)*(.5+k)
                    val side=(w*(.05+random()*.05)*(1-k*.6)).toFloat()
                    c.save()
                    c.translate((cx+cos(a)*d).toFloat(),(cy+sin(a)*d*.8+k*k*w*.25).toFloat())
                    c.rotate((random()*180+k*(random()-.5)*344).toFloat())
                    paint.color=if(i%3==0 || scene=="bw")rim else if(scene=="night" || scene=="neon")text else 0xff996633.toInt()
                    c.drawRect(-side*.5f,-side*.35f,side*.5f,side*.35f,paint)
                    c.restore()
                }
            }
        }
        for(hit in live) {
            val at=cam.screen(hit.at)
            if(at.z<=.05)continue
            val x=at.x.toFloat();val y=at.y.toFloat()
            when(hit.kind) {
                "double"->{
                    star(x,y,width*.82f,hit.age,"KLAK",11)
                    star(x+width*.5f,y-width*.3f,width*.82f,hit.age-.1,"KLAK!",23)
                }
                "king"->star(x,y,width,hit.age,"KING!",31)
                else->star(x,y,width,hit.age,"TOK!",7)
            }
        }
    }
}
