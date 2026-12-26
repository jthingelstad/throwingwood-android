package com.throwingwood.app

import android.annotation.SuppressLint
import android.content.Intent
import android.view.KeyEvent
import android.view.MotionEvent
import com.throwingwood.input.*
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.ui.Modifier

class WoodApplication : android.app.Application() {
    override fun onCreate() {
        super.onCreate()
        AndroidBuild.configure(BuildConfig.DEBUG, BuildConfig.BETA, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE)
    }
}

// RestrictedApi: lint takes Activity.dispatchKeyEvent for androidx.core's own override of it.
@SuppressLint("RestrictedApi")
class MainActivity:ComponentActivity() {
    private val model by viewModels<GameModel>()
    private val game get()=model.game
    private val controller = Controller()
    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked==MotionEvent.ACTION_DOWN) game.controls.source=Source.TOUCH
        return super.dispatchTouchEvent(event)
    }
    override fun dispatchKeyEvent(event: KeyEvent) =
        controller.key(event,::press).also { repeat() } || super.dispatchKeyEvent(event)
    override fun dispatchGenericMotionEvent(event: MotionEvent) =
        controller.motion(event,::press).also { repeat() } || super.dispatchGenericMotionEvent(event)
    // While a stick or the d-pad is held, its direction repeats each frame it falls due.
    private var ticking=false
    private val tick=object:Runnable {
        override fun run() {
            controller.tick(android.os.SystemClock.uptimeMillis()*.001,::press)
            ticking=controller.holding
            if(ticking) window.decorView.postOnAnimation(this)
        }
    }
    private fun repeat() {
        if(!ticking && controller.holding) { ticking=true; window.decorView.postOnAnimation(tick) }
    }

    private fun press(press: Press) {
        val c=game.controls
        c.source=press.source
        val context=c.context(game)
        if(c.closesMoves(game,press)) return
        val input=press.resolve(context) ?: return
        // a move being aimed over the pitch has the stick, the d-pad and the button
        if(context==Context.MENU && game.page==Page.BOARD && game.meter?.aiming!=null) {
            if(input.action==Action.SELECT) {game.meter?.choose();return}
            if(input.action==Action.FOCUS) {game.meter?.nudge(input.direction);return}
        }
        val scroll=when(input.action) {
            Action.NEXT -> true
            Action.PREVIOUS -> false
            Action.FOCUS -> when(input.direction) {
                Direction.UP -> false
                Direction.DOWN -> true
                else -> null
            }
            else -> null
        }
        // The left stick moves a penalty kubb waiting to be placed; the d-pad keeps focus.
        if (input.action==Action.FOCUS && press.control==Control.LEFT_STICK && game.page==Page.BOARD &&
            c.placePenalty(game.session,input.direction)) return
        if (scroll!=null && c.scrollPage?.invoke(scroll)==true) return
        // Send focus and select to the current Android focus owner, including text fields.
        val key=when(input.action) {
            Action.SELECT -> {
                c.select?.let { it();return }
                KeyEvent.KEYCODE_DPAD_CENTER
            }
            Action.FOCUS -> when(input.direction) {
                Direction.LEFT -> KeyEvent.KEYCODE_DPAD_LEFT
                Direction.RIGHT -> KeyEvent.KEYCODE_DPAD_RIGHT
                Direction.UP -> KeyEvent.KEYCODE_DPAD_UP
                else -> KeyEvent.KEYCODE_DPAD_DOWN
            }
            Action.NEXT,Action.PREVIOUS -> {
                if (c.changePage?.invoke(input.action==Action.NEXT)==true) return
                if (input.action==Action.NEXT) KeyEvent.KEYCODE_DPAD_DOWN else KeyEvent.KEYCODE_DPAD_UP
            }
            Action.BACK -> { onBackPressedDispatcher.onBackPressed(); return }
            else -> {
                runCatching { c.play(game,input) }.onFailure(game::problem)
                return
            }
        }
        super.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN,key))
        super.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP,key))
    }

    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(colorScheme=lightColorScheme(primary=Ink,onPrimary=Paper,surface=Paper,onSurface=Ink)) {
                if(game.loaded) Wood(game) else Box(Modifier.fillMaxSize().background(Sky))
            }
        }
        if(savedInstanceState==null) game.link(intent.data)
    }
    override fun onResume(){super.onResume();game.refreshModes();game.cameBack()}
    override fun onStop(){game.counts.flush();super.onStop()}
    override fun onWindowFocusChanged(hasFocus:Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if(!hasFocus) controller.release()
    }
    override fun onNewIntent(intent:Intent) {
        super.onNewIntent(intent)
        game.link(intent.data)
    }
}
