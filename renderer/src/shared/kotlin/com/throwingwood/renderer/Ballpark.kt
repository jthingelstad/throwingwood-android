package com.throwingwood.renderer

import com.throwingwood.renderer.graphics.*
import com.throwingwood.engine.*
import kotlin.math.*

/** Baseball Kubb's own place, the web's modes/baseball/ballpark.js: the ordinary pitch on the infield
 *  of a small park built to its size, with the plate behind home's baseline, a dirt infield, the wall,
 *  the bleachers and a grandstand. Every place is metres in home's frame, y = 0 its baseline; when
 *  the visitors throw, [turned], they look in at the plate. */
internal class Ballpark:Painter() {
    var turned=false
    private companion object {
        const val PLATE=-2.7
        const val MIDDLE=3.0
        const val WALL_R=9.0
        const val WALL_H=.6
        const val TRACK=.75
        const val ROWS=6
        const val INK=0x16130f
        const val PAPER=0xfbf6ea
        const val CAP=0xf2b705
        const val DIRT=0xc79a58
        const val DIRT_EDGE=0x8d6535
        const val POST=0x4c4438
        val SHIRTS=intArrayOf(PAPER,PAPER,CAP,0xe2483d,0x8e44ad,0xecd09a,0x2f6fb0,PAPER)
        val SKIN=intArrayOf(0xf0c9a0,0xd9a273,0xa9713f,0x6f4526)
        fun rowZ(r:Int)=WALL_H+.05+r*.3
        fun rowOut(r:Int)=.25+r*.55
    }
    private class Post(val x:Double,val y:Double,val part:Char) {
        var nx=0.0;var ny=0.0;var at=0.0
        fun out(d:Double,z:Double)=V(x+nx*d,y+ny*d,z)
    }
    // where a foul line meets the wall's circle
    private val pole=run {
        val b=-(PLATE+MIDDLE)
        val y=(-b+sqrt(b*b-4*(PLATE*PLATE+MIDDLE*MIDDLE-WALL_R*WALL_R)/2))/2
        V(y-PLATE,y)
    }
    /** The wall as a closed line, counterclockwise from the right foul pole. */
    private val wall:List<Post> =buildList {
        val a0=atan2(pole.y-MIDDLE,pole.x)
        for(i in 0..26) {
            val a=a0+(PI-2*a0)*i/26
            add(Post(cos(a)*WALL_R,MIDDLE+sin(a)*WALL_R,'o'))
        }
        val left=listOf(Triple(-8.7,4.2,'s'),Triple(-8.55,2.6,'s'),Triple(-8.1,1.0,'s'),Triple(-7.3,-.6,'s'),Triple(-6.2,-2.1,'s'),
            Triple(-4.8,-3.4,'b'),Triple(-3.2,-4.3,'b'),Triple(-1.6,-4.75,'b'),Triple(0.0,-4.9,'b'))
        for((x,y,part) in left)add(Post(x,y,part))
        for((x,y,part) in left.reversed().drop(1))add(Post(-x,y,part))
    }.also {all->
        for((i,w) in all.withIndex()) {
            val a=all[(i+all.size-1)%all.size];val b=all[(i+1)%all.size]
            val l=hypot(b.x-a.x,b.y-a.y)
            w.nx=(b.y-a.y)/l;w.ny=-(b.x-a.x)/l
            if(i>0)w.at=a.at+hypot(w.x-a.x,w.y-a.y)
        }
    }
    private fun along(at:Double):Post {
        for((a,b) in wall.zipWithNext())if(at<=b.at) {
            val u=(at-a.at)/(b.at-a.at)
            fun mix(p:Double,q:Double)=p+(q-p)*u
            return Post(mix(a.x,b.x),mix(a.y,b.y),a.part).also {it.nx=mix(a.nx,b.nx);it.ny=mix(a.ny,b.ny)}
        }
        return wall.last()
    }
    private class Fan(val at:V,val shirt:Int,val skin:Int,val beat:Double)
    private val crowd=buildList {
        var n=0
        for(r in 0 until ROWS) {
            var s=.52*(.4+r%2*.5)
            while(s<wall.last().at) {
                n++
                if(woodHash(n*7+3)<=.78) {
                    val w=along(s+(woodHash(n*11+1)-.5)*.12)
                    add(Fan(w.out(rowOut(r)+.2,rowZ(r)),(woodHash(n*13+5)*SHIRTS.size).toInt(),(woodHash(n*17+9)*SKIN.size).toInt(),woodHash(n*19+2)*2*PI))
                }
                s+=.52
            }
        }
    }
    private fun oval(x:Double,y:Double,rx:Double,ry:Double=rx)=List(28) {V(x+cos(it*PI/14)*rx,y+sin(it*PI/14)*ry)}
    private val infield=(0..36).map {it.let {i->(3+174*i/36.0)*PI/180}}.let {angles->
        // cut in pieces, each of them convex, so what is behind the lens clips right
        angles.zipWithNext {a,b->listOf(V(cos(a)*5.8,MIDDLE+sin(a)*5.8),V(cos(a)*7.3,MIDDLE+sin(a)*7.3),V(cos(b)*7.3,MIDDLE+sin(b)*7.3),V(cos(b)*5.8,MIDDLE+sin(b)*5.8))}
    }
    private val track=wall.indices.map {i->
        val a=wall[i];val b=wall[(i+1)%wall.size]
        listOf(a.out(0.0,0.0),b.out(0.0,0.0),b.out(-TRACK,0.0),a.out(-TRACK,0.0))
    }
    private val paths=listOf(1,-1).map {s->
        val k=sqrt(.5)*.75
        listOf(V(s*.5,PLATE+.5),V(s*6.45,3.75),V(s*(6.45+k),3.75-k),V(s*(.5+k),PLATE+.5-k))
    }
    private val trees=List(46) {i->
        val a=i*2*PI/46+woodHash(i*5+1)*.1
        val r=21+woodHash(i*7+2)*7
        V(cos(a)*r,3+sin(a)*r,5+woodHash(i*11+3)*2.6)
    }
    private fun h(v:V)=if(turned)V(-v.x,8-v.y,v.z) else v
    private fun seen(q:List<V>)=if(turned)q.map(::h) else q

    fun sky() {
        for(i in 0..6) {
            val az=-150+i*300/7.0+woodHash(i*13+2)*30+t*.3
            val at=sky((az+180)%360-180+if(turned)180 else 0,5+woodHash(i*17+3)*9)
            if(at.z<.05)continue
            val r=(2.5+woodHash(i*19+4)*3)*PI/180*cam.focal
            if(at.x+r<0 || at.x-r>cam.w || at.y+r<0)continue
            for((x,y,s) in listOf(Triple(-.62,0.0,.3),Triple(-.2,-.14,.42),Triple(.26,-.18,.36),Triple(.62,0.0,.26)))dot(0xffffff,at.x+x*r,at.y+y*r,s*r)
            c.drawRect((at.x-r*.9).toFloat(),at.y.toFloat(),(at.x+r*.9).toFloat(),(at.y+r*.2).toFloat(),p)
        }
    }
    /** The field under the pitch: the mown outfield, the track, the dirt and its chalk. */
    fun field() {
        fills(0x529434,(-5..4).map {val x=2.0*it;seen(listOf(V(x,-5.5),V(x+1,-5.5),V(x+1,13.0),V(x,13.0)))})
        fills(0xbd8d4b,track.map(::seen),.7f)
        fills(DIRT,infield.map(::seen),.7f)
        val rims=listOf(5.8,7.3).flatMap {r->(0..36).map {val a=(3+174*it/36.0)*PI/180;h(V(cos(a)*r,MIDDLE+sin(a)*r))}.zipWithNext()}
        lines(DIRT_EDGE,rims,1.4f)
        fills(DIRT,paths.map(::seen))
        fun patch(q:List<V>) {val s=seen(q);fills(DIRT,listOf(s));lines(DIRT_EDGE,(s+s.first()).zipWithNext(),1.4f)}
        patch(oval(0.0,PLATE,1.35))
        for(s in listOf(1,-1)) {
            patch(oval(s*6.15,.75,.62,1.05)) // a bullpen mound, with its rubber
            face(PAPER,seen(listOf(V(s*6.15-.3,.75),V(s*6.15+.3,.75),V(s*6.15+.3,.87),V(s*6.15-.3,.87))))
        }
        // the foul lines, and the boxes beside the plate
        for(s in listOf(1,-1))face(PAPER,seen(listOf(V(s*.55,PLATE+.55),V(s*pole.x,pole.y),V(s*(pole.x-.1),pole.y),V(s*.45,PLATE+.55))))
        lines(PAPER,listOf(1,-1).flatMap {s->
            val q=listOf(V(s*.32,PLATE-.75),V(s*.95,PLATE-.75),V(s*.95,PLATE+.6),V(s*.32,PLATE+.6)).map(::h)
            (q+q.first()).zipWithNext()
        },1.5f)
        val plate=seen(listOf(V(-.2,PLATE+.2),V(.2,PLATE+.2),V(.2,PLATE),V(0.0,PLATE-.2),V(-.2,PLATE)))
        face(PAPER,plate);lines(INK,(plate+plate.first()).zipWithNext(),1f)
    }
    fun stands(stage:Stage) {
        for((i,tree) in trees.withIndex().sortedByDescending {cam.depth(h(it.value.copy(z=0.0)))}) {
            val at=h(tree.copy(z=0.0))
            stand(at.x,at.y,tree.z*.6) {oak(tree.z,i+1)}
        }
        for((x,y) in listOf(-14.5 to 13.0,14.5 to 13.0,-14.0 to -7.0,14.0 to -7.0)) {
            val at=h(V(x,y))
            stand(at.x,at.y,9.0) {
                pen=(inkFor(8.5*unit)*.6/unit).toFloat()
                box(POST,-.09,0.0,.18,8.5);box(POST,-1.1,8.4,2.2,1.2)
                for(i in 0..3)for(j in 0..1)dot(0xfff6d0,(i-1.5)*.52,8.5+.24+j*.52,.2)
            }
        }
        board(stage)
        seats(stage.cheer(t))
        roof();net()
        for(s in listOf(1,-1)) {
            val at=h(V(s*pole.x,pole.y))
            stand(at.x,at.y,3.4) {pen=(inkFor(2*unit)*.6/unit).toFloat();box(CAP,-.045,0.0,.09,3.4)}
        }
        for((x,y) in listOf(6.45 to 3.75,0.0 to 9.65,-6.45 to 3.75))bag(h(V(x,y)))
    }
    private fun oak(h:Double,seed:Int) {
        val w=h*.055
        pen=(inkFor(h*unit)/unit).toFloat()
        poly(0x6b4a33,-1.3*w,0.0,-w,h*.42,w,h*.42,1.3*w,0.0)
        val r=h*.3
        for(pass in 0..2)for(i in 0..4) {
            val a=i*PI*.5+woodHash(seed*17+i)*1.2
            val d=r*(.45+woodHash(seed*29+i)*.2)
            val radius=if(i==4)r*.7 else r*(.62+woodHash(seed*41+i)*.22)
            val x=if(i==4)0.0 else cos(a)*d*1.15
            val y=h*.66+if(i==4)r*.25 else -sin(a)*d*.75
            when(pass) {
                0->dot(INK,x,y,radius+pen/2)
                1->dot(0x4a8642,x,y,radius)
                else->dot(0x5c9a52,x-radius*.18,y+radius*.22,radius*.55)
            }
        }
    }
    private fun bag(at:V) {
        val r=.27;val z=.07
        val q=listOf(V(at.x-r,at.y),V(at.x,at.y+r),V(at.x+r,at.y),V(at.x,at.y-r))
        val d=cam.depth(at)
        if(d<.3)return
        val w=inkFor(cam.focal/d*r*3)*.6f/dp
        fun side(rgb:Int,f:List<V>) {face(rgb,f);lines(INK,(f+f.first()).zipWithNext(),w,true)}
        for(i in 0..3) {
            val a=q[i];val b=q[(i+1)%4]
            val m=(a+b)*.5
            if((m.x-at.x)*(cam.eye.x-m.x)+(m.y-at.y)*(cam.eye.y-m.y)>0)side(0xcfc6b0,wall(a,b,0.0,z))
        }
        side(PAPER,q.map {it.copy(z=z)})
    }
    /** The run of wall the camera sees: from the farthest post both ways, while the posts are in front
     *  of the lens and not between it and the pitch. */
    private fun shown():List<Post> {
        val n=wall.size
        val high=(rowZ(ROWS-1)+.75)*cam.front.z
        val depth=wall.map {min(cam.depth(h(it.out(0.0,0.0))),cam.depth(h(it.out(rowOut(ROWS),0.0))))+min(0.0,high)}
        fun ok(i:Int)=depth[i]>2 && (depth[i]>near || abs(wall[i].x)>6)
        val far=depth.indices.maxBy {depth[it]}
        if(!ok(far))return emptyList()
        val run=ArrayDeque(listOf(far))
        for(i in 1 until n) {val j=(far+i)%n;if(!ok(j))break;run.addLast(j)}
        for(i in 1 until n) {val j=(far-i+n)%n;if(!ok(j) || j in run)break;run.addFirst(j)}
        return run.map(wall::get)
    }
    private fun strip(rgb:Int,a:List<V>,b:List<V>) {
        path.rewind()
        (a+b.reversed()).forEachIndexed {i,s->if(i==0)path.moveTo(s.x.toFloat(),s.y.toFloat()) else path.lineTo(s.x.toFloat(),s.y.toFloat())}
        path.finishContour();fill(rgb);c.drawPath(path,p)
    }
    private fun line(rgb:Int,a:List<V>,w:Float) {
        path.rewind()
        a.forEachIndexed {i,s->if(i==0)path.moveTo(s.x.toFloat(),s.y.toFloat()) else path.lineTo(s.x.toFloat(),s.y.toFloat())}
        edge(rgb,w);c.drawPath(path,p)
    }
    private fun seats(cheer:Double) {
        val run=shown()
        if(run.size<2)return
        fun row(out:Double,z:Double)=run.map {cam.screen(h(it.out(out,z)))}
        val foot=row(0.0,0.0);val top=row(0.0,WALL_H);val cap=row(0.0,WALL_H+.07)
        val up=row(rowOut(ROWS),rowZ(ROWS-1));val rail=row(rowOut(ROWS),rowZ(ROWS-1)+.75)
        val w=inkFor(cam.focal/foot[foot.size/2].z*1.2)
        strip(0x7a5530,up,rail);line(INK,rail,w)
        strip(DIRT,top,up)
        for(r in 1 until ROWS)line(DIRT_EDGE,row(rowOut(r),rowZ(r)-.02),w*.6f)
        people(cheer)
        strip(0x2f6b2a,foot,top)
        // the dugouts: a dark opening in the side walls, on the plate's side of the bases
        for((a,b) in run.zipWithNext()) {
            if(a.part!='s' || b.part!='s' || (a.y+b.y)/2 !in -1.4..1.9)continue
            face(0x1d2b1a,listOf(h(a.out(0.0,.06)),h(b.out(0.0,.06)),h(b.out(0.0,WALL_H-.08)),h(a.out(0.0,WALL_H-.08))))
        }
        for(i in 1 until run.size-1 step 2)line(0x275a23,listOf(foot[i],top[i]),w*.6f)
        strip(CAP,top,cap)
        line(INK,foot,w);line(INK,top,w*.7f);line(INK,cap,w*.7f)
        marks()
    }
    private val heads=List(SKIN.size) {ArrayList<Float>()}
    /** People in their seats: a shirt, a head. When something happens they jump. */
    private fun people(cheer:Double) {
        val shirts=List(SHIRTS.size) {Path()}
        heads.forEach {it.clear()}
        for(f in crowd) {
            val at=h(f.at)
            val d=cam.depth(at.copy(z=cam.eye.z))
            if(d<.6 || d<near && abs(f.at.x)<6)continue
            val s=cam.screen(if(cheer>0)at.copy(z=at.z+abs(sin(t*9+f.beat))*.16*cheer) else at)
            if(s.z<.05)continue
            val u=(cam.focal/s.z).toFloat()
            val x=s.x.toFloat();val y=s.y.toFloat()
            if(x < -u || x>cam.w+u || y < -u || y-u>cam.h)continue
            val m=.3f*u
            shirts[f.shirt].apply {
                moveTo(x-.17f*u,y+.06f*u);lineTo(x-.15f*u,y-m*.8f);lineTo(x-.08f*u,y-m)
                lineTo(x+.08f*u,y-m);lineTo(x+.15f*u,y-m*.8f);lineTo(x+.17f*u,y+.06f*u);finishContour()
            }
            heads[f.skin].apply {add(x);add(y-.38f*u);add(.1f*u)}
        }
        shirts.forEachIndexed {k,shape->fill(SHIRTS[k]);c.drawPath(shape,p)}
        heads.forEachIndexed {k,list->
            fill(SKIN[k])
            for(i in list.indices step 3)c.drawCircle(list[i],list[i+1],list[i+2],p)
        }
    }
    /** How far the wall stands from the plate, painted on it: true metres. */
    private val metres=listOf(.06,.28,.5,.72,.94).map {u->along(wall[26].at*u).let {it to "${hypot(it.x,it.y-PLATE).roundToInt()} M"}}
    var font:Typeface?=null
    private fun words(said:String,x:Double,y:Double,size:Double,wide:Double=1.0) {
        font?.let {p.typeface=it}
        p.textAlign=Align.CENTER;p.textSize=size.toFloat()
        c.save();c.translate(x.toFloat(),y.toFloat());c.scale(wide.toFloat(),1f)
        c.drawText(said,0f,(size*.33).toFloat(),p)
        c.restore()
    }
    private fun marks() {
        for((at,said) in metres) {
            val s=cam.screen(h(at.out(0.0,WALL_H*.5)))
            if(s.z<near || s.x !in -20.0*dp..cam.w+20.0*dp)continue
            // seen from the side the number narrows with the wall
            val n=if(turned)-1 else 1
            fill(PAPER)
            words(said,s.x,s.y,cam.focal/s.z*WALL_H*.68,max(.35,abs(n*at.nx*cam.front.x+n*at.ny*cam.front.y)))
        }
    }
    /** The scoreboard over the outfield bleachers: the score's own lines, its two totals large. */
    private fun board(stage:Stage) {
        val foot=h(V(5.6,17.5))
        val at=cam.screen(foot)
        if(at.z<near)return
        val s=cam.focal/at.z
        if(at.x+7*s<0 || at.x-7*s>cam.w)return
        val w=6.2*s;val h=2.3*s
        val x=at.x;val top=at.y-4.8*s
        pen=inkFor(s*3)
        box(POST,x-w*.36,top+h,s*.2,2.5*s);box(POST,x+w*.36-s*.2,top+h,s*.2,2.5*s)
        box(0x17351a,x-w/2,top,w,h)
        val cw=s*.62;val ch=s*.6
        poly(CAP,x-cw,top,x-cw,top-ch,x-cw*.5,top-ch*.5,x,top-ch*1.1,x+cw*.5,top-ch*.5,x+cw,top-ch,x+cw,top)
        val v=stage.variant
        val n=v.optInt("innings",6).coerceIn(1,12)
        val cell=w*.594/n
        val x0=x-w*.45
        val tall=h*.32
        val away=if(v.str("away")=="B")"B" else "A"
        listOf(away,if(away=="A")"B" else "A").forEachIndexed {r,side->
            val score=v.child("line").child(side)
            val y=top+h*(.29+r*.42)
            for(i in 0 until n)box(0x0f2412,x0+i*cell*1.13,y-tall/2,cell,tall,false)
            box(0x0f2412,x+w*.25,y-tall/2,w*.2,tall,false)
            val runs=score.optJSONArray("innings")
            fill(PAPER)
            if(tall>9*dp && runs!=null)for(i in 0 until min(n,runs.length()))if(!runs.isNull(i))
                words(runs.opt(i).toString(),x0+i*cell*1.13+cell/2,y,tall*.9)
            fill(CAP)
            words(score.optInt("R").toString(),x+w*.35,y,tall*1.05)
        }
    }
    private val back=wall.filter {it.part=='b'}
    /** The grandstand's roof behind the plate, on posts, and the net before it. */
    private fun roof() {
        fun at(out:Double,z:Double)=back.map {cam.screen(h(it.out(out,z)))}
        val rear=at(rowOut(ROWS)+.2,4.5);val front=at(.9,3.95);val lip=at(.9,3.65)
        if((front+rear+lip).any {it.z<near})return
        val s=cam.focal/front[4].z
        val w=inkFor(s*3)
        for(i in back.indices step 2)line(POST,listOf(cam.screen(h(back[i].out(.9,rowZ(1)))),cam.screen(h(back[i].out(.9,3.7)))),max(dp,(s*.09).toFloat()))
        fun panel(rgb:Int,a:List<V>,b:List<V>) {strip(rgb,a,b);line(INK,a+b.reversed()+a.first(),w)}
        panel(0x8f2f28,front,rear);panel(0x6f231e,front,lip)
    }
    private fun net() {
        val mid=back.drop(1).dropLast(1)
        val low=mid.map {cam.screen(h(it.out(0.0,WALL_H)))}
        val high=mid.map {cam.screen(h(it.out(0.0,2.9)))}
        if((low+high).any {it.z<near})return
        path.rewind()
        fun mix(a:V,b:V,u:Double)=V(a.x+(b.x-a.x)*u,a.y+(b.y-a.y)*u)
        for(i in 0 until mid.lastIndex)for(k in 0..3) {
            val a=mix(low[i],low[i+1],k/4.0);val b=mix(high[i],high[i+1],k/4.0)
            path.moveTo(a.x.toFloat(),a.y.toFloat());path.lineTo(b.x.toFloat(),b.y.toFloat())
        }
        for(z in 0..8)low.indices.forEach {i->
            val q=mix(low[i],high[i],z/8.0)
            if(i==0)path.moveTo(q.x.toFloat(),q.y.toFloat()) else path.lineTo(q.x.toFloat(),q.y.toFloat())
        }
        edge(INK,.8f*dp);p.alpha=89
        c.drawPath(path,p)
    }
}
