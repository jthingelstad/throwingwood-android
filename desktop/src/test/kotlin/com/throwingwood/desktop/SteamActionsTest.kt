package com.throwingwood.desktop

import com.throwingwood.input.Context
import com.throwingwood.input.Control
import com.throwingwood.input.Press
import com.throwingwood.input.Source
import com.throwingwood.input.SteamActions
import com.throwingwood.input.controllerControls
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The In-Game Actions file Steam reads, the Steam action table and the controller map agree. */
class SteamActionsTest {
    /** A small reader for Valve's KeyValues text: quoted keys, quoted values or braces. */
    private fun parse(text: String): Map<String, Any> {
        val tokens = Regex("\"([^\"]*)\"|([{}])").findAll(text).map { it.groupValues[1].ifEmpty { it.groupValues[2] } }.iterator()
        fun block(): Map<String, Any> {
            val out = linkedMapOf<String, Any>()
            while (tokens.hasNext()) {
                val key = tokens.next()
                if (key == "}") return out
                val value = tokens.next()
                out[key] = if (value == "{") block() else value
            }
            return out
        }
        return block()
    }
    @Suppress("UNCHECKED_CAST")
    private fun Map<String, Any>.obj(key: String) = getValue(key) as Map<String, Any>

    private val file = parse(File("steam/game_actions.vdf").readText()).obj("In Game Actions")

    @Test fun theFileHoldsTheTableAndNothingElse() {
        val actions = file.obj("actions")
        assertEquals(SteamActions.Set.entries.map { it.id }.toSet(), actions.keys)
        val english = file.obj("localization").obj("english")
        for (set in SteamActions.Set.entries) {
            val s = actions.obj(set.id)
            assertEquals(set.title, english[(s["title"] as String).removePrefix("#")])
            val sticks = s.obj("StickPadGyro")
            val buttons = s.obj("Button")
            for (e in SteamActions.sets.getValue(set)) {
                val title = when (e.kind) {
                    SteamActions.Kind.STICK -> sticks.obj(e.name).also { assertEquals("joystick_move", it["input_mode"]) }["title"]
                    SteamActions.Kind.BUTTON -> buttons[e.name]
                } as String?
                assertNotNull(title, "${set.id}.${e.name} is not in the file")
                assertEquals(e.title, english[title.removePrefix("#")], "${set.id}.${e.name}")
            }
            assertEquals(SteamActions.sets.getValue(set).map { it.name }.toSet(), sticks.keys + buttons.keys + s.obj("AnalogTrigger").keys)
        }
    }

    /** Every control the controller map uses in a context has a Steam action standing for it:
     *  the game can act on which control it was (a penalty kubb moves with the left stick,
     *  focus with the D-pad), so the action alone is not enough. The right trigger is A's
     *  `throw` in the default bindings. */
    @Test fun everyControllerControlIsASteamAction() {
        for (context in Context.entries) {
            val set = SteamActions.sets.getValue(SteamActions.setFor(context))
            for (control in controllerControls - Control.TRIGGER) {
                val wanted = Press(control, Source.XBOX, 0.0).resolve(context)?.action ?: continue
                assertTrue(set.any { it.control == control },
                    "$control ($wanted in $context) has no Steam action in ${SteamActions.setFor(context).id}")
            }
        }
    }

    @Test fun aSteamPressIsTheControllersPress() {
        assertEquals("THROW", SteamActions.press(Context.PITCH, "throw", Source.XBOX, 1.0)!!.resolve(Context.PITCH)!!.action.name)
        assertEquals("SKIP", SteamActions.press(Context.PLAYBACK, "throw", Source.XBOX, 1.0)!!.resolve(Context.PLAYBACK)!!.action.name)
        assertEquals("SELECT", SteamActions.press(Context.MENU, "select", Source.XBOX, 1.0)!!.resolve(Context.MENU)!!.action.name)
        val next = SteamActions.press(Context.PITCH, "target_next", Source.XBOX, 1.0)!!.resolve(Context.PITCH)!!
        assertEquals("STEP_TARGET", next.action.name); assertEquals(1, next.step)
        assertEquals("NEXT", SteamActions.press(Context.MENU, "next", Source.XBOX, 1.0)!!.resolve(Context.MENU)!!.action.name)
    }
}
