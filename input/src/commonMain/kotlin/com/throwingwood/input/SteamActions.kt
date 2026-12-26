package com.throwingwood.input

/**
 * Steam Input's two action sets (INPUTS.md call 9: "game" and "menus"), as in
 * `desktop/steam/game_actions.vdf`, the In-Game Actions file Steam reads. Steam sends the
 * game an action's name; the player's own Steam bindings decide the button (call 8: Steam
 * Input is the rebinding, our map its default).
 *
 * Each Steam action stands for one control of the controller map (the right trigger aside:
 * the default bindings put it on `throw`, as A) and goes through the
 * same binding table as an SDL controller ([Press.resolve]), so A throws on the pitch,
 * skips during playback and selects in a menu, whichever way a press arrives. The game set
 * holds playback too: Steam swaps sets only between the pitch and the menus.
 *
 * The desktop's SteamInput reads them (docs/STEAM.md). SteamActionsTest holds this table, the file and the controller map
 * together.
 */
object SteamActions {
    enum class Kind { BUTTON, STICK }
    data class Entry(val name: String, val kind: Kind, val control: Control, val direction: Direction, val title: String)
    enum class Set(val id: String, val title: String) { GAME("game", "Playing"), MENUS("menus", "Menus") }

    private fun b(name: String, control: Control, title: String, direction: Direction = Direction.FORWARD) =
        Entry(name, Kind.BUTTON, control, direction, title)
    private fun s(name: String, control: Control, title: String) = Entry(name, Kind.STICK, control, Direction.FORWARD, title)

    val sets: Map<Set, List<Entry>> = mapOf(
        Set.GAME to listOf(
            b("throw", Control.SOUTH, "Throw, skip"),
            s("aim", Control.LEFT_STICK, "Aim"),
            s("stand", Control.RIGHT_STICK, "Where you stand"),
            b("target_previous", Control.LB, "Previous kubb", Direction.LEFT),
            b("target_next", Control.RB, "Next kubb", Direction.RIGHT),
            b("plan_up", Control.DPAD, "Plan: row up", Direction.UP),
            b("plan_down", Control.DPAD, "Plan: row down", Direction.DOWN),
            b("plan_left", Control.DPAD, "Plan: less", Direction.LEFT),
            b("plan_right", Control.DPAD, "Plan: more", Direction.RIGHT),
            b("view", Control.NORTH, "View"),
            b("moves", Control.WEST, "Power moves"),
            b("back", Control.EAST, "Back"),
            b("menu", Control.START, "Menu"),
        ),
        Set.MENUS to listOf(
            // the left stick, not the D-pad, moves a penalty kubb being placed (Game.press)
            s("move", Control.LEFT_STICK, "Move"),
            b("up", Control.DPAD, "Up", Direction.UP),
            b("down", Control.DPAD, "Down", Direction.DOWN),
            b("left", Control.DPAD, "Left", Direction.LEFT),
            b("right", Control.DPAD, "Right", Direction.RIGHT),
            b("select", Control.SOUTH, "Select"),
            b("back", Control.EAST, "Back"),
            b("menu", Control.START, "Menu"),
            b("previous", Control.LB, "Previous", Direction.LEFT),
            b("next", Control.RB, "Next", Direction.RIGHT),
            // the open tray is a menu, and the button that opened it closes it
            b("moves", Control.WEST, "Power moves"),
        ),
    )

    /** The set Steam should have active in a context. */
    fun setFor(context: Context) = if (context == Context.MENU) Set.MENUS else Set.GAME

    /** A Steam button action pressed in [context], as the controller press it stands for. */
    fun press(context: Context, name: String, source: Source, seconds: Double): Press? =
        sets.getValue(setFor(context)).firstOrNull { it.name == name }?.let { Press(it.control, source, seconds, it.direction) }
}

/** The controls of the controller map (keyboard, mouse and touch aside). */
val controllerControls = listOf(Control.SOUTH, Control.EAST, Control.WEST, Control.NORTH, Control.START, Control.TRIGGER,
    Control.LEFT_STICK, Control.RIGHT_STICK, Control.LB, Control.RB, Control.DPAD)
