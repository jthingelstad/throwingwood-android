package com.throwingwood.desktop

import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.ExperimentalComposeUiApi
import java.awt.KeyEventDispatcher
import java.awt.KeyboardFocusManager
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.*
import com.throwingwood.app.*
import com.throwingwood.input.*
import com.throwingwood.pitch.Endpoints
import com.throwingwood.pitch.SteamTickets
import java.util.UUID
import kotlinx.coroutines.delay
import java.awt.Dimension
import java.awt.event.KeyEvent
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import java.io.File

internal fun appData(): File {
    val home=File(System.getProperty("user.home"))
    val os=System.getProperty("os.name")
    val root=when {
        os.startsWith("Mac") -> File(home,"Library/Application Support")
        os.startsWith("Windows") -> System.getenv("LOCALAPPDATA")?.let(::File) ?: File(home,"AppData/Local")
        else -> System.getenv("XDG_DATA_HOME")?.let(::File)?.takeIf { it.isAbsolute } ?: File(home,".local/share")
    }
    return File(root,"Throwing Wood")
}

fun main(args:Array<String>) {
    // A packaged image's smoke test (SelfCheck.kt): no window, one line, an exit status.
    if ("--self-check" in args) kotlin.system.exitProcess(selfCheck())
    val bridge=SteamBridge.load()
    if(Steam.relaunches(bridge))return
    play(args,Steam.open(bridge))
}

@OptIn(ExperimentalComposeUiApi::class)
private fun play(args:Array<String>,steam:Steam?) = application {
    if(steam!=null) {
        DisposableEffect(steam) { onDispose { steam.close() } }
        LaunchedEffect(steam) { while(true) { steam.pump();delay(50) } }
    }
    // A loopback-only ticket double for testing the app before the SDK is available.
    val simulated="--local-steam" in args
    val accounts="--local-accounts" in args
    require("--production" !in args || !simulated && !accounts && "--local-pitches" !in args)
    val user=remember {
        if(simulated) SteamUser("local-test", "Local player") {
            SteamTickets.Ticket("aa"+UUID.randomUUID().toString().replace("-","")) {}
        } else steamUser(args,steam)
    }
    val game=if(user!=null) {
        val players=remember { SteamPlayers(appData(), Endpoints.debug).apply { select(user) } }
        DisposableEffect(players) { onDispose { players.close() } }
        players.game ?: return@application
    } else remember { Game(appData(),site=when {
            "--production" in args -> Endpoints.production
            accounts || "--local-pitches" in args -> Endpoints.debug
            else -> null
        },
        localAccounts=accounts) }
    key(game) { GameWindow(game,steam?.input) }
}

/** What a key does before the window's own controls see it. True: nothing else gets it. */
internal fun Game.keys(event:KeyEvent,keyboard:Keyboard):Boolean {
    // Enter sends the focused field (an email, a code, a search), as the web's forms do.
    val submit=controls.submit
    if(submit!=null && Keyboard.submits(event.keyCode) && !event.isAltDown) {
        if(event.id==KeyEvent.KEY_PRESSED)submit()
        return true
    }
    // Normal text editing in any field, including letters bound to play.
    val editing=controls.typing!=null && event.keyCode !in
        listOf(KeyEvent.VK_ESCAPE,KeyEvent.VK_TAB,KeyEvent.VK_ENTER) && event.id!=KeyEvent.KEY_RELEASED
    // Power Kubb's own keys on the board: P the tray, a number the nth move in it
    if(!editing && page==Page.BOARD && event.id==KeyEvent.KEY_PRESSED && !event.isMetaDown && !event.isControlDown && !event.isAltDown) meter?.let {
        val n=event.keyCode-KeyEvent.VK_1
        if(it.canBuy && (event.keyCode==KeyEvent.VK_P || n in 0..7)) {
            controls.source=Source.KEYBOARD
            if(event.keyCode==KeyEvent.VK_P)it.toggle() else it.number(n)
            return true
        }
    }
    return !editing && keyboard.dispatch(event,::press) { fullscreen=!fullscreen }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable private fun ApplicationScope.GameWindow(game:Game,steam:SteamInput?) {
    LaunchedEffect(game) { if(game.friends) game.refreshModes() }
    val keyboard=remember { Keyboard() }
    val state=rememberWindowState(width=1280.dp,height=800.dp)
    LaunchedEffect(game.fullscreen) {
        state.placement=if(game.fullscreen) WindowPlacement.Fullscreen else WindowPlacement.Floating
    }
    Window(onCloseRequest={if(game.mayClose(::exitApplication))exitApplication()},title="Kubb: Throwing Wood",state=state) {
        DisposableEffect(window) {
            window.minimumSize=Dimension(880,600)
            val listener=object:WindowAdapter() {
                override fun windowLostFocus(event:WindowEvent) {
                    keyboard.reset()
                    game.active=false
                    game.session.stroke.cancel()
                    game.revision++
                }
                override fun windowGainedFocus(event:WindowEvent) {
                    if(!game.active && game.friends)game.refreshModes()
                    game.active=true
                    game.cameBack()
                }
                override fun windowIconified(event:WindowEvent) { game.hidden=true;game.session.holdRace() }
                override fun windowDeiconified(event:WindowEvent) { game.hidden=false }
            }
            // Intercept AWT before Compose wraps the native event or moves Tab focus.
            val manager=KeyboardFocusManager.getCurrentKeyboardFocusManager()
            val dispatcher=KeyEventDispatcher { event -> manager.focusedWindow===window && game.keys(event,keyboard) }
            manager.addKeyEventDispatcher(dispatcher)
            window.addWindowFocusListener(listener)
            window.addWindowListener(listener)
            onDispose {
                manager.removeKeyEventDispatcher(dispatcher)
                window.removeWindowFocusListener(listener)
                window.removeWindowListener(listener)
                game.close()
            }
        }
        LaunchedEffect(Unit) {
            // Without SDL (missing library, no udev) the keyboard and mouse still play.
            val pads = runCatching { Gamepads() }.getOrElse {
                System.err.println("Controllers are off: ${it.message}")
                if(steam==null)return@LaunchedEffect
                null
            }
            pads.use {
                fun readLanguages() {
                    val ordered=pads?.preferredLanguages()?.toList().orEmpty()
                    game.language.deviceChanged(ordered.ifEmpty { LanguagePreference.desktopLanguages() })
                }
                pads?.localeChanged=::readLanguages
                var focused=false
                while(true) {
                    if(game.active && !focused)readLanguages()
                    focused=game.active
                    controllers(game,steam,pads)
                    delay(if(game.active)4 else 100)
                }
            }
        }
        DesktopUI(game,Modifier.onPointerEvent(PointerEventType.Press,PointerEventPass.Initial) {
            game.controls.source=Source.MOUSE
        })
    }
}

/** One round of the controllers: Steam Input's where it has them, otherwise SDL's. */
internal fun controllers(game:Game,steam:SteamInput?,pads:Gamepads?) {
    val now=System.nanoTime()*1e-9
    steam?.poll(now,{ game.context(it,now) },game::press)
    game.controls.steamGlyphs=steam?.glyphs
    game.controls.steamPlaying=steam?.playing
    // SDL's events are read either way: the language changes come with them.
    pads?.poll { if(steam?.active!=true)game.press(it) }
}
