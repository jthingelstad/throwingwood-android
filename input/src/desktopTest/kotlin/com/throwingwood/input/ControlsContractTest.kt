package com.throwingwood.input

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.test.*

/**
 * The action table against the web's control map (contract/platforms.json `input`, installed
 * by scripts/vendor.py sync): each standard-gamepad button and stick does in play and in a
 * menu what it does on the web, and shows the web's glyph. Rows are [button, play, menu,
 * Xbox, PlayStation, Switch, ...].
 */
class ControlsContractTest {
    private val input=JSONObject(File("../pitch/src/androidUnitTest/resources/platforms.json").readText()).getJSONObject("input")
    private val controls=input.getJSONArray("controls").let { a-> (0 until a.length()).map { a.getJSONArray(it) } }
    private fun JSONArray.text(i:Int)=if(isNull(i)) null else getString(i)

    /** A web button (its standard-gamepad index) or stick, as our control and the direction it presses. */
    private fun control(id:Any):Pair<Control,Direction> = when(id) {
        0 -> Control.SOUTH to Direction.FORWARD
        1 -> Control.EAST to Direction.FORWARD
        3 -> Control.NORTH to Direction.FORWARD
        4 -> Control.LB to Direction.FORWARD
        5 -> Control.RB to Direction.FORWARD
        7 -> Control.TRIGGER to Direction.FORWARD
        9 -> Control.START to Direction.FORWARD
        12 -> Control.DPAD to Direction.UP
        13 -> Control.DPAD to Direction.DOWN
        14 -> Control.DPAD to Direction.LEFT
        15 -> Control.DPAD to Direction.RIGHT
        "leftStick" -> Control.LEFT_STICK to Direction.FORWARD
        "rightStick" -> Control.RIGHT_STICK to Direction.FORWARD
        else -> fail("a control the table does not know: $id")
    }
    /** The web's play action as ours, with the step or direction it carries. */
    private fun play(name:String):Triple<Action,Int?,Direction?> = when(name) {
        "throw","trigger" -> Triple(Action.THROW,null,null)
        "back" -> Triple(Action.BACK,null,null)
        "view" -> Triple(Action.VIEW,null,null)
        "menu" -> Triple(Action.MENU,null,null)
        "targetLeft" -> Triple(Action.STEP_TARGET,-1,null)
        "targetRight" -> Triple(Action.STEP_TARGET,1,null)
        // the d-pad plans the throw: up arc, down side, left lower, right higher
        "arc" -> Triple(Action.PLAN,null,Direction.UP)
        "side" -> Triple(Action.PLAN,null,Direction.DOWN)
        "lower" -> Triple(Action.PLAN,null,Direction.LEFT)
        "higher" -> Triple(Action.PLAN,null,Direction.RIGHT)
        "aim" -> Triple(Action.AIM,null,null)
        "stand" -> Triple(Action.STAND,null,null)
        else -> fail("a play action the table does not know: $name")
    }
    /** The web's menu action as ours; its `trigger` is the trigger doing nothing in a menu. */
    private fun menu(name:String?):Pair<Action,Direction?>? = when(name) {
        null,"trigger" -> null
        "select" -> Action.SELECT to null
        "back" -> Action.BACK to null
        "menu" -> Action.MENU to null
        "previous" -> Action.PREVIOUS to null
        "next" -> Action.NEXT to null
        "focus" -> Action.FOCUS to null
        "up" -> Action.FOCUS to Direction.UP
        "down" -> Action.FOCUS to Direction.DOWN
        "left" -> Action.FOCUS to Direction.LEFT
        "right" -> Action.FOCUS to Direction.RIGHT
        else -> fail("a menu action the table does not know: $name")
    }

    @Test fun everyButtonDoesWhatItDoesOnTheWeb() {
        assertEquals(13,controls.size)
        for(row in controls) {
            val (control,direction)=control(row.get(0))
            val press=Press(control,Source.XBOX,1.0,direction)
            val (action,step,dir)=play(row.getString(1))
            val inPlay=assertNotNull(press.resolve(Context.PITCH),"${row.get(0)} in play")
            assertEquals(action,inPlay.action,"${row.get(0)} in play")
            step?.let { assertEquals(it,inPlay.step,"${row.get(0)} steps") }
            dir?.let { assertEquals(it,inPlay.direction,"${row.get(0)} plans") }
            val inMenu=press.resolve(Context.MENU)
            val expected=menu(row.text(2))
            assertEquals(expected?.first,inMenu?.action,"${row.get(0)} in a menu")
            expected?.second?.let { assertEquals(it,inMenu?.direction) }
        }
    }

    @Test fun theGlyphsAreTheWebs() {
        fun row(id:Any)=controls.first { it.get(0)==id }
        for((column,source) in listOf(3 to Source.XBOX,4 to Source.PLAYSTATION,5 to Source.SWITCH)) {
            val g=assertNotNull(source.glyphs)
            assertEquals(row(0).getString(column),g.south,"$source south")
            assertEquals(row(1).getString(column),g.east,"$source east")
            assertEquals(row(3).getString(column),g.north,"$source north")
            assertEquals(row(7).getString(column),g.trigger,"$source trigger")
            assertEquals(row(4).getString(column)+" "+row(5).getString(column),g.shoulders,"$source shoulders")
            // Known difference: the web draws the menu button as ☰ on Xbox and PlayStation;
            // these apps name it (Start, Options). Changing what players see is a product
            // call, reported 2026-12-21; the Switch's + agrees.
            val web=row(9).getString(column)
            if(source==Source.SWITCH) assertEquals(web,g.menu) else assertEquals("☰",web)
        }
    }

    @Test fun theMenuKeysAreTheWebs() {
        val keys=input.getJSONObject("menuKeys")
        val ours=mapOf("ArrowUp" to (Control.ARROWS to Direction.UP),"ArrowDown" to (Control.ARROWS to Direction.DOWN),
            "ArrowLeft" to (Control.ARROWS to Direction.LEFT),"ArrowRight" to (Control.ARROWS to Direction.RIGHT),
            "PageUp" to (Control.PAGE_UP to Direction.FORWARD),"PageDown" to (Control.PAGE_DOWN to Direction.FORWARD),
            "Escape" to (Control.ESC to Direction.FORWARD),"Enter" to (Control.ENTER to Direction.FORWARD),
            "Space" to (Control.SPACE to Direction.FORWARD))
        assertEquals(ours.keys,keys.keySet())
        for((key,pair) in ours) {
            val got=Press(pair.first,Source.KEYBOARD,1.0,pair.second).resolve(Context.MENU)
            val expected=assertNotNull(menu(keys.getString(key)))
            assertEquals(expected.first,got?.action,key)
            expected.second?.let { assertEquals(it,got?.direction,key) }
        }
    }
}
