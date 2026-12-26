package com.throwingwood.input

import org.json.JSONObject
import java.awt.event.KeyEvent.*
import kotlin.test.*

/**
 * The desktop's keyboard against the web's key table (contract/platforms.json `input.keys`,
 * the web's src/game/inputs.js keyRows): each row is [action, KeyboardEvent codes, `only`],
 * `only` null where every client with a keyboard has the action, else the fronts that do
 * (["web"]). Every action for every client does here what it does on the web; a web-only
 * key this app does not have is in [ABSENT] with why; every key this app reads is the
 * web's, or in [DESKTOP_ONLY].
 */
class DesktopKeysContractTest {
    private val rows = JSONObject(javaClass.getResource("/platforms.json")!!.readText()).getJSONObject("input")
        .getJSONArray("keys").let { a -> (0 until a.length()).map { a.getJSONArray(it) } }
        .map { Triple(it.getString(0), it.getJSONArray(1).let { k -> (0 until k.length()).map { i -> k.getString(i) } },
            if (it.isNull(2)) null else it.getJSONArray(2).let { o -> (0 until o.length()).map { i -> o.getString(i) } }) }

    /** KeyboardEvent.code (the key's place) as AWT's key code. */
    private val awt = mapOf(
        "Space" to VK_SPACE, "Enter" to VK_ENTER, "Escape" to VK_ESCAPE, "Tab" to VK_TAB,
        "ArrowLeft" to VK_LEFT, "ArrowRight" to VK_RIGHT, "ArrowUp" to VK_UP, "ArrowDown" to VK_DOWN,
        "PageUp" to VK_PAGE_UP, "PageDown" to VK_PAGE_DOWN, "Home" to VK_HOME, "End" to VK_END,
        "ShiftLeft" to VK_SHIFT, "ShiftRight" to VK_SHIFT, "Equal" to VK_EQUALS, "Minus" to VK_MINUS,
        "NumpadAdd" to VK_ADD, "NumpadSubtract" to VK_SUBTRACT, "Digit0" to VK_0, "Numpad0" to VK_NUMPAD0,
    ) + ('A'..'Z').associate { "Key$it" to (VK_A + (it - 'A')) }

    /** What a web action is here: the context, our action, and the direction or step it carries. */
    private data class Means(val context: Context, val action: Action, val direction: Direction? = null, val step: Int? = null)
    private val MEANS = mapOf(
        "throw" to Means(Context.PITCH, Action.THROW),
        "aimLeft" to Means(Context.PITCH, Action.AIM, Direction.LEFT),
        "aimRight" to Means(Context.PITCH, Action.AIM, Direction.RIGHT),
        "aimUp" to Means(Context.PITCH, Action.AIM, Direction.UP),
        "aimDown" to Means(Context.PITCH, Action.AIM, Direction.DOWN),
        "standLeft" to Means(Context.PITCH, Action.STAND, Direction.LEFT),
        "standRight" to Means(Context.PITCH, Action.STAND, Direction.RIGHT),
        "standUp" to Means(Context.PITCH, Action.STAND, Direction.UP),
        "standDown" to Means(Context.PITCH, Action.STAND, Direction.DOWN),
        "arcUp" to Means(Context.PITCH, Action.ARC, step = 1),
        "arcDown" to Means(Context.PITCH, Action.ARC, step = -1),
        "sideLeft" to Means(Context.PITCH, Action.SIDE, step = -1),
        "sideRight" to Means(Context.PITCH, Action.SIDE, step = 1),
        "skip" to Means(Context.PLAYBACK, Action.SKIP),
        "menu" to Means(Context.PITCH, Action.MENU),
        "back" to Means(Context.MENU, Action.BACK),
        "view" to Means(Context.PITCH, Action.VIEW),
        "focus" to Means(Context.MENU, Action.FOCUS),
        "up" to Means(Context.MENU, Action.FOCUS, Direction.UP),
        "down" to Means(Context.MENU, Action.FOCUS, Direction.DOWN),
        "left" to Means(Context.MENU, Action.FOCUS, Direction.LEFT),
        "right" to Means(Context.MENU, Action.FOCUS, Direction.RIGHT),
        "select" to Means(Context.MENU, Action.SELECT),
        "next" to Means(Context.MENU, Action.NEXT),
        "previous" to Means(Context.MENU, Action.PREVIOUS),
    )

    /**
     * Web actions a text field does here, not the game: Enter sends the desktop's Email and
     * Code fields (DesktopAccount), as it sends the web's account, make-pitch and pin forms.
     * The desktop has no make-pitch or pin field.
     */
    private val FIELDS = setOf("submit")

    /** The web's keys this app does not have (each `only` ["web"] in the table), and why. */
    private val ABSENT = mapOf(
        "planHold" to "holding Shift or B to keep the plan open: the desktop's plan keys step it directly (R F Q E), with no hold",
        "first" to "Home in the web's plan sliders and scene tiles: the desktop has neither control",
        "last" to "End in the web's plan sliders and scene tiles: the desktop has neither control",
        "pause" to "the desktop's replay uses its Play and Pause buttons",
        "moves" to "the Power moves button is also reachable from Menu on keys and pad",
        "pickMove" to "the desktop uses the D-pad or arrows and Select on its move list",
    ) + listOf("Left", "Right", "Up", "Down", "Ahead", "Back", "West", "East", "In", "Out", "Reset").associate {
        "camera$it" to "a watcher's free camera (the web's docs/OBSERVER.md): the desktop's watching has none"
    }

    /** Keys this app reads that the web's table does not have, and why. */
    private val DESKTOP_ONLY = mapOf(
        VK_F11 to "full screen, the window's own (Alt+Enter too): a browser has its own",
    )

    @Test fun everyWebKeyIsHandledOrListed() {
        val actions = rows.map { it.first }
        assertEquals(actions.size, actions.toSet().size, "an action twice")
        val listed: List<Set<String>> = listOf(MEANS.keys, FIELDS, ABSENT.keys)
        assertEquals(listed.sumOf { it.size }, listed.flatten().toSet().size, "an action listed twice")
        assertEquals(emptySet<String>(), actions.toSet() - listed.flatten().toSet(), "a web key action neither handled nor listed")
        assertEquals(emptySet<String>(), listed.flatten().toSet() - actions.toSet(), "listed here but not the web's")
        for ((action, _, only) in rows) {
            if (only == null) assertTrue(action in MEANS || action in FIELDS, "every client has $action: the desktop must too")
            else assertTrue(action in ABSENT, "$action is only ${only}'s: the desktop has none")
        }
    }

    @Test fun everyKeyDoesWhatItDoesOnTheWeb() {
        for ((action, codes, _) in rows) {
            val means = MEANS[action] ?: continue
            for (code in codes) {
                val key = assertNotNull(awt[code], "no AWT key for $code")
                val control = assertNotNull(Keyboard.control(key), "$action: the desktop does not read $code")
                val input = assertNotNull(Press(control, Source.KEYBOARD, 1.0, Keyboard.direction(key, false)).resolve(means.context),
                    "$action: $code does nothing in ${means.context}")
                assertEquals(means.action, input.action, "$action: $code")
                means.direction?.let { assertEquals(it, input.direction, "$action: $code") }
                means.step?.let { assertEquals(it, input.step, "$action: $code") }
            }
        }
    }

    @Test fun everyKeyTheDesktopReadsIsTheWebs() {
        val web = rows.filter { it.first in MEANS }.flatMap { it.second }.map { awt.getValue(it) }.toSet()
        val read = (0..0xFFFF).filter { Keyboard.control(it) != null }.toSet()
        assertEquals(emptySet(), read - web, "the desktop reads a key the web's table gives no action")
        for (key in DESKTOP_ONLY.keys) assertNull(Keyboard.control(key), "${getKeyText(key)} is the window's, not the game's")
    }

    @Test fun enterSendsAFieldAsOnTheWeb() {
        val web = rows.filter { it.first == "submit" }.flatMap { it.second }.map { awt.getValue(it) }.toSet()
        assertTrue(web.isNotEmpty(), "the web's table has no submit key")
        val sends = (0..0xFFFF).filter { Keyboard.submits(it) }.toSet()
        assertEquals(web, sends, "the keys that send a desktop field are not the web's submit keys")
    }
}
