package com.throwingwood.renderer

import android.graphics.*
import com.throwingwood.engine.*
import org.json.JSONObject
import kotlin.math.*

/** Local animation state. Follow showAt's clock, including slow motion, and
 * age the final particles over the rest. Never write poses back to the game. */
class PlaybackArt {
    private data class Sample(val id:String,val time:Double,val point:V)
    internal val hits=HitArt()
    private val trail=ArrayDeque<Sample>()
    private var impacts=emptyList<JSONObject>()
    private var t=0.0
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
    private val path=Path()
    private val sand=intArrayOf(0xe8cf98,0xdcbd80,0xf3e2b8)
    private val dust=intArrayOf(0xdfa07b,0xebbd96,0xc98766)
    private val snow=intArrayOf(0xffffff,0xeef4fb,0xdfe9f4)
    internal fun clear() {hits.clear();trail.clear();impacts=emptyList();t=0.0}
    internal fun watch(timeline:JSONObject) { impacts=timeline.items("impacts") }
    internal fun rest(seconds:Double) { t+=seconds }
    internal fun observe(frame:JSONObject,scene:String,reduced:Boolean) {
        t=frame.num("t")
        if(reduced || scene!="neon" && scene!="night")return
        while(trail.isNotEmpty() && t-trail.first().time>.8)trail.removeFirst()
        if(trail.isNotEmpty() && t-trail.last().time<.015)return
        val ids=frame.optJSONArray("projectileIds") ?: return
        val items=frame.items("items")
        for(i in 0 until ids.length()) {
            val id=ids.getString(i)
            val piece=items.find {it.str("id")==id} ?: continue
            trail.add(Sample(id,t,V(piece)))
        }
    }

    internal fun draw(c:Canvas,cam:Camera,scene:String,dp:Float,reduced:Boolean) {
        if(!reduced && (scene=="night" || scene=="neon")) {
            val previous=mutableMapOf<String,V>()
            for((i,s) in trail.withIndex()) {
                val u=(t-s.time)/if(scene=="night").8 else .29
                if(u !in 0.0..1.0)continue
                if(scene=="night") {
                    val drift=V((woodHash(i)-.5)*u*.12,0.0,-.29*u*u)
                    val v=cam.screen(s.point+drift)
                    if(v.z<.1)continue
                    paint.style=Paint.Style.FILL
                    paint.color=if(i%3==0)Color.WHITE else 0xffffd56a.toInt()
                    paint.alpha=(245*(1-u)).toInt()
                    c.drawCircle(v.x.toFloat(),v.y.toFloat(),min(dp*3.0,.011*cam.focal/v.z).toFloat(),paint)
                } else {
                    val v=cam.screen(s.point)
                    val prior=previous.put(s.id,v) ?: continue
                    if(v.z<.1 || prior.z<.1)continue
                    paint.style=Paint.Style.STROKE
                    paint.strokeCap=Paint.Cap.ROUND
                    for(k in 0..1) {
                        paint.color=if(k==0)0xff2be4ff.toInt() else Color.WHITE
                        paint.alpha=((if(k==0)108 else 236)*(1-u)).toInt()
                        paint.strokeWidth=(dp*(if(k==0)6.0 else 1.8)*(1-u)).toFloat()
                        c.drawLine(prior.x.toFloat(),prior.y.toFloat(),v.x.toFloat(),v.y.toFloat(),paint)
                    }
                }
            }
        }
        if(scene!="neon" && scene!="beach" && scene!="snow" && scene!="mars")return
        val life=when {scene=="neon"->.75;scene=="mars" && !reduced->3.0/3.71;else->.55}
        for(impact in impacts) {
            val age=t-impact.num("t")
            if(age<0 || age>=life)continue
            val u=age/life
            val v=V(impact)
            val speed=impact.num("speed",1.0)
            if(scene=="neon") {
                if(cam.depth(v)<2.2)continue
                val last=min(.95,.22+.17*speed)
                val radius=if(reduced).45*last else .06+(last-.06)*(1-(1-u)*(1-u))
                val rgb=when {
                    impact.str("with")=="king"->0xff5c9d
                    impact.str("id").startsWith("a")->0xffc94a
                    impact.str("id").startsWith("b")->0xcf8cff
                    else->0x8ff4ff
                }
                path.rewind()
                for(i in 0..40) {
                    val a=i*PI/20
                    val s=cam.screen(v+V(cos(a)*radius,sin(a)*radius))
                    if(i==0)path.moveTo(s.x.toFloat(),s.y.toFloat()) else path.lineTo(s.x.toFloat(),s.y.toFloat())
                }
                paint.style=Paint.Style.STROKE
                paint.color=rgb or Color.BLACK
                for(i in 0..2) {
                    paint.alpha=((1-u)*(1-.3*u)*when(i){0->41;1->76;else->255}).toInt()
                    paint.strokeWidth=dp*when(i){0->7f;1->3.5f;else->1.4f}
                    c.drawPath(path,paint)
                }
            } else {
                if(speed<1.4 && scene!="mars")continue
                val k=min(1.5,.55+.28*speed)
                val colors=when(scene){"mars"->dust;"beach"->sand;else->snow}
                val grow=when {reduced->1-u;u<.4->1.2-.6*(1-u/.4).pow(2);else->1.2*((1-u)/.6).pow(2)}
                val rise=when {reduced->0.0;scene=="mars"->.5*3.71*age*(life-age);else->.12*(2*u-u*u)*k}
                paint.style=Paint.Style.FILL
                for(j in 0..2) {
                    val at=cam.screen(v+V((j-1)*.0495*k,0.0,.045*k*(if(j==1)1.3 else .9)+rise))
                    if(at.z<.05)continue
                    val r=min(11.0*dp,.045*k*cam.focal/at.z)*grow*(if(j==1)1.25 else .9)
                    paint.color=colors[j] or Color.BLACK
                    c.drawCircle(at.x.toFloat(),at.y.toFloat(),r.toFloat(),paint)
                }
            }
        }
    }
}
