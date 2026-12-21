package com.throwingwood.app

import android.content.Intent
import android.graphics.Bitmap
import android.os.SystemClock
import android.view.MotionEvent
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.throwingwood.engine.*
import com.throwingwood.renderer.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** Opt-in local screenshots. Runs the real views against seeded, offline engine sessions. */
class ReviewTest {
    @Test fun pictures() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("review")=="yes")
        val i=InstrumentationRegistry.getInstrumentation()
        check(BuildConfig.DEBUG && localDevice())
        val context=i.targetContext
        val dir=File(context.filesDir,"review").apply { mkdirs() }
        dir.listFiles()?.filter {it.extension=="png"}?.forEach {it.delete()}
        val activity=i.startActivitySync(Intent(context,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        lateinit var g:Game
        fun main(block:()->Unit)=i.runOnMainSync(block)
        fun capture(name:String,delay:Long=720) {
            SystemClock.sleep(delay)
            i.waitForIdleSync()
            val bitmap=checkNotNull(i.uiAutomation.takeScreenshot())
            File(dir,"$name.png").outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG,100,it)) }
            bitmap.recycle()
        }
        fun tap(x:Float,y:Float) {
            val view=activity.window.decorView
            val now=SystemClock.uptimeMillis()
            for(action in 0..1) {
                val event=MotionEvent.obtain(now,now,action,x*view.width,y*view.height,0)
                i.sendPointerSync(event)
                event.recycle()
            }
        }
        SystemClock.sleep(4300)
        main {
            g=ViewModelProvider.create(activity as MainActivity)[GameModel::class.java].game
            check(g.local && g.loaded)
            check(!g.signed && g.pitch==null)
            g.guest="Brave Birch"
            g.saveExists=false
            g.throwsMade=10
            g.backyard=Backyard(togo=false)
            g.session.save={}
            g.home()
        }
        val s=g.session
        fun start(id:String) {
            g.home()
            s.open(Session.Mode.BACKYARD,g.backyard.copy(scene=id).options(g.name,12))
            g.tab(Page.BOARD)
        }
        capture("play")
        main {
            g.page=Page.PITCHES
            g.pitches=obj("pitches" to org.json.JSONArray(g.scenes.take(6).mapIndexed {n,scene->
                obj("code" to "abcdefg"+('a'+n),"name" to scene.str("name")+" Pitch","scene" to scene.str("id"),"players" to 1,"free" to 1)
            }))
        }
        capture("home")
        main {g.home();g.push(Page.SETUP)}
        capture("options")
        main {g.push(Page.SCENES)}
        capture("scenes")
        main {start("day");g.back()}
        capture("menu")
        main {g.sheet=g.engine.call("sheet");g.push(Page.SHEET)}
        capture("sheet")
        main {g.back();g.push(Page.SETTINGS)}
        capture("settings")
        main {g.home();s.open(Session.Mode.PRACTICE);g.tab(Page.BOARD);g.back()}
        capture("practicemenu")
        val wide=activity.window.decorView.width>activity.window.decorView.height
        for (id in g.scenes.map { it.str("id") }) {
            if(wide && id!="day")continue
            main {start(id)}
            if(id in listOf("night","neon","bw")) {
                main {g.back()}
                capture("$id-menu")
                main {g.back()}
            }
            capture("$id-aim")
            if(wide)break
            tap(.1f,.926f)
            main {s.setPlan("arc",130.0)}
            capture("$id-arc",825)
            check(s.planning)
            tap(.5f,.55f)
            SystemClock.sleep(610)
            main {
                s.setPlan("arc",60.0)
                s.aim("setTarget",obj("x" to 1,"y" to 8,"snap" to true))
                val d=s.state.child("dial")
                val power=(d.num("powerHi")+d.num("powerLo"))/2
                s.tap(10.0);s.tap(10+power/90);s.tap(10+power/90+(power+60)/400)
                repeat(19){ s.tick(.02) }
                s.paused=true
                g.revision++
            }
            capture("$id-flight",325)
            if(id=="day"){
                main {
                    s.paused=false
                    repeat(400){if(s.busy && s.picture.has("camera") && !s.picture.optBoolean("done")) s.tick(.025)}
                    s.paused=true;g.revision++
                }
                capture("verdict")
            }
        }
        main {
            start("day")
            s.act(obj("type" to "resign","side" to "A"))
        }
        capture("winner")
        main {activity.finish()}
    }
}
