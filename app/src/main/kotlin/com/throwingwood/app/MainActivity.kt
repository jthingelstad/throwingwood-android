package com.throwingwood.app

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

class MainActivity:ComponentActivity() {
    private val game by viewModels<Game>()
    private val controller = Controller()
    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked==MotionEvent.ACTION_DOWN) game.controls.source=Source.TOUCH
        return super.dispatchTouchEvent(event)
    }
    override fun dispatchKeyEvent(event: KeyEvent) =
        controller.key(event,::press) || super.dispatchKeyEvent(event)
    override fun dispatchGenericMotionEvent(event: MotionEvent) =
        controller.motion(event,::press) || super.dispatchGenericMotionEvent(event)

    private fun press(press: Press) {
        val c=game.controls
        c.source=press.source
        val context=c.context(game)
        val input=press.resolve(context) ?: return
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
    override fun onStop(){game.counts.flush();super.onStop()}
    override fun onNewIntent(intent:Intent) {
        super.onNewIntent(intent)
        game.link(intent.data)
    }
}
