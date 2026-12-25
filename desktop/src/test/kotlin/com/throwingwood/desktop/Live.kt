package com.throwingwood.desktop

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.unit.Density
import com.throwingwood.app.*
import com.throwingwood.input.*
import com.throwingwood.pitch.Endpoints
import kotlinx.coroutines.*
import java.awt.Canvas
import java.awt.event.KeyEvent
import java.io.File

/**
 * The real desktop app, running with no window, played by hand from a terminal: `./gradlew
 * :desktop:live -Pdir=DIR [-Psize=1280x800] [-Pscale=1]` reads DIR/in, a command a line, and answers
 * in DIR/out. Its own data folder, no Steam, and at most the local servers (docs/DESKTOP.md).
 *
 *   tap X Y · move X Y · down X Y · up X Y · wheel X Y N · key NAME · hold NAME · let NAME
 *   type WORDS · size W H · shot NAME · wait MS · do ACTION · quit
 */
@OptIn(ExperimentalComposeUiApi::class,androidx.compose.ui.InternalComposeUiApi::class)
fun main(args:Array<String>)=runBlocking(Dispatchers.Main) {
    val dir=File(args[0]).apply { mkdirs() }
    var (w,h)=args[1].split("x").map { it.toInt() }
    val scale=args[2].toFloat()
    val input=File(dir,"in").apply { writeText("") }
    val out=File(dir,"out").apply { writeText("") }
    // -Plocal, or -Plocal=API,PITCH,SITE for servers of this session's own on other ports
    val local=args.getOrNull(3)?.takeIf { it.startsWith("local") }?.substringAfter("=","")
    val site=local?.split(",")?.takeIf { it.size==3 }?.map { it.toInt() }?.let { (api,pitch,web)->
        Endpoints("http://127.0.0.1:$api","ws://127.0.0.1:$pitch","http://127.0.0.1:$web",true)
    } ?: local?.let { Endpoints.debug }
    val game=Game(File(dir,"data").apply { mkdirs() },site=site,localAccounts=local!=null)
    game.active=true
    val keyboard=Keyboard()
    val pane=Canvas()
    fun open()=ImageComposeScene((w*scale).toInt(),(h*scale).toInt(),Density(scale),Dispatchers.Main) { DesktopUI(game) }
    var scene=open()
    var read=0
    fun say(it:String)=out.appendText(it+"\n")
    fun at(x:String,y:String)=Offset(x.toFloat()*scale,y.toFloat()*scale)
    fun press(name:String,id:Int) {
        val code=KeyEvent::class.java.getField("VK_"+name.uppercase()).getInt(null)
        val char=if(code in 32..90)code.toChar().lowercaseChar() else KeyEvent.CHAR_UNDEFINED
        val e=KeyEvent(pane,id,System.currentTimeMillis(),0,code,char)
        game.controls.source=Source.KEYBOARD
        game.keys(e,keyboard)
    }
    // the pitch and the plates read the moment and the button off AWT's own event
    fun native(id:Int)=java.awt.event.MouseEvent(pane,id,System.currentTimeMillis(),0,0,0,1,false,java.awt.event.MouseEvent.BUTTON1)
    fun touch(type:PointerEventType,x:String,y:String)=scene.sendPointerEvent(type,at(x,y),button=PointerButton.Primary,
        nativeEvent=native(if(type==PointerEventType.Press)java.awt.event.MouseEvent.MOUSE_PRESSED else java.awt.event.MouseEvent.MOUSE_RELEASED))
    var pauseUntil=0L
    // a swing: a hand's three presses, [early] degrees from the middle of the release
    var swing:Double?=null
    while(isActive) {
        swing?.let {early->
            val hand=game.session.stroke.hand
            val now=System.nanoTime()*1e-9
            val t=hand.timing
            when(hand.step) {
                com.throwingwood.input.HandStroke.Step.POWER -> if(t!=null && -hand.arm(now)>=(t.powerLo+t.powerHi)/2)
                    {press("SPACE",KeyEvent.KEY_PRESSED);press("SPACE",KeyEvent.KEY_RELEASED)}
                com.throwingwood.input.HandStroke.Step.RELEASE -> if(t!=null && hand.arm(now)>=(t.releaseLo+t.releaseHi)/2-early)
                    {press("SPACE",KeyEvent.KEY_PRESSED);press("SPACE",KeyEvent.KEY_RELEASED);swing=null}
                else -> swing=null
            }
        }
        val image=scene.render(System.nanoTime())
        val lines=input.readLines()
        while(swing==null && read<lines.size && System.currentTimeMillis()>=pauseUntil) {
            val a=lines[read++].trim().split(" ")
            try {
                when(a[0]) {
                    "","#"->Unit
                    "tap"->{
                        game.controls.source=Source.MOUSE
                        scene.sendPointerEvent(PointerEventType.Move,at(a[1],a[2]))
                        touch(PointerEventType.Press,a[1],a[2])
                        scene.render(System.nanoTime()).close()
                        touch(PointerEventType.Release,a[1],a[2])
                        pauseUntil=System.currentTimeMillis()+250
                    }
                    "move"->scene.sendPointerEvent(PointerEventType.Move,at(a[1],a[2]))
                    "down"->touch(PointerEventType.Press,a[1],a[2])
                    "up"->touch(PointerEventType.Release,a[1],a[2])
                    "wheel"->scene.sendPointerEvent(PointerEventType.Scroll,at(a[1],a[2]),scrollDelta=Offset(0f,a[3].toFloat()))
                    "key"->{press(a[1],KeyEvent.KEY_PRESSED);press(a[1],KeyEvent.KEY_RELEASED);pauseUntil=System.currentTimeMillis()+150}
                    "swing"->{press("SPACE",KeyEvent.KEY_PRESSED);press("SPACE",KeyEvent.KEY_RELEASED);swing=a.getOrNull(1)?.toDouble() ?: 0.0}
                    "hold"->press(a[1],KeyEvent.KEY_PRESSED)
                    "let"->press(a[1],KeyEvent.KEY_RELEASED)
                    "type"->for(c in a.drop(1).joinToString(" "))scene.sendKeyEvent(androidx.compose.ui.input.key.KeyEvent(
                        androidx.compose.ui.input.key.Key(0),androidx.compose.ui.input.key.KeyEventType.Unknown,c.code,
                        nativeEvent=KeyEvent(pane,KeyEvent.KEY_TYPED,System.currentTimeMillis(),0,KeyEvent.VK_UNDEFINED,c)))
                    "size"->{w=a[1].toInt();h=a[2].toInt();scene.close();scene=open();pauseUntil=System.currentTimeMillis()+400}
                    // a pitch by its code, as a link brings a player to it
                    "link"->game.pitchCard(a[1])
                    "wait"->pauseUntil=System.currentTimeMillis()+a[1].toLong()
                    "shot"->{
                        File(dir,a[1]+".png").writeBytes(image.encodeToData()!!.bytes)
                        say("shot ${a[1]} page=${game.onScreen} kind=${game.session.kind} ready=${game.session.ready}")
                    }
                    "quit"->{say("bye");scene.close();game.close();kotlin.system.exitProcess(0)}
                    else->say("? ${a[0]}")
                }
            } catch(e:Exception) {say("failed: ${lines[read-1]}: $e")}
        }
        image.close()
        delay(12)
    }
}
