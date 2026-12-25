package com.throwingwood.pitch

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.util.regex.Pattern

// What an error report (the web's backend/api/API.md "An error report", version 2)
// carries beyond the error itself, so that a stored report alone leads to the cause and
// replays the game to the moment it failed (Jamie, 2026-12-18: "make sure the error
// reports have enough information for Claude to be able to investigate and work on it").
// A port of the web's src/net/error-detail.js and src/net/crumbs.js, the reference: the
// same limits, lists and checks, so nothing goes that the api would drop.
//
//   context  the moment: time since launch, in the background or not, online, the pitch
//            connection, the screen, the bot's level, the scene, the phase, the turn,
//            settings that change play, the device's class (never its model), its memory
//            in use and the OS's last memory warning, the OS version
//   crumbs   the last 30 things that happened, oldest first: screens, button ids, the
//            game's own actions, the connection, the app going to the background; each a
//            kind and a name from code, never anything typed
//   game     the match or practice it happened in, with every name, player id and member
//            id replaced by a placeholder (placeholderGame): the snapshot now, and the
//            start with the actions since, which replay it
//
// Never a name (generated or typed), member id, account id, email, address, pitch code,
// user agent, device model or anything typed, and nothing linked to the account.

object ErrorDetail {
    const val VERSION = 2
    const val CRUMBS = 30
    const val CRUMB_AGE_MS = 24 * 3600 * 1000L
    const val GAME_BYTES = 180 * 1024
    const val ACTIONS = 4000
    const val OPS = 2000
    const val SETTINGS = 16

    /** A short token from code: a screen's name, a button's id, an action's type. */
    val TOKEN = Regex("^[A-Za-z0-9_./:#+-]{1,48}$")
    val LOWER = Regex("^[a-z0-9_.-]{1,24}$")
    private val ENGINE = Regex("^[a-z0-9.+-]{1,64}$")
    private val OS_VERSION = Regex("^\\d{1,3}(\\.\\d{1,3}){0,2}$")
    private val FIELD = Regex("^[A-Za-z_]{1,24}$")
    /** A tag in its one form (the web's src/net/tags.js TAG_RULES): "#" and 8 of its alphabet. */
    val MATCH_TAG = Regex("^#[23456789ABCDEFGHJKMNPQRSTVWXYZ]{8}$")

    val CRUMB_KINDS = listOf("screen", "tap", "play", "count", "net", "page", "error")
    val CONN_STATES = listOf("none", "connecting", "open", "reconnecting", "closed", "replaced", "lobby", "match", "unreachable")
    val DEVICE_CLASSES = listOf("phone", "tablet", "desktop", "tv", "vision", "other")
    val LEVELS = listOf("kid", "beginner", "club", "pro")
    val PRESSURES = listOf("normal", "warning", "critical")

    // ---------- the JSON values a check reads (org.json's, as JavaScript sees them) ----------

    private fun number(v: Any?): Double? = (v as? Number)?.toDouble()?.takeIf { it.isFinite() }
    private fun int(v: Any?, lo: Double, hi: Double) = number(v)?.let { it == Math.floor(it) && it >= lo && it <= hi } == true
    private fun num(v: Any?, lo: Double, hi: Double) = number(v)?.let { it >= lo && it <= hi } == true
    private fun bool(v: Any?) = v is Boolean
    private fun token(v: Any?, re: Regex) = v is String && re.matches(v)

    /** Every field `context` may carry, and what it may hold (the web's CONTEXT_FIELDS). */
    val CONTEXT_FIELDS: Map<String, (Any?) -> Boolean> = mapOf(
        "since" to { v -> int(v, 0.0, 1e11) },
        "hidden" to ::bool,
        "online" to ::bool,
        "conn" to { v -> v in CONN_STATES },
        "screen" to { v -> token(v, TOKEN) },
        "level" to { v -> v in LEVELS },
        "scene" to { v -> token(v, LOWER) },
        "phase" to { v -> token(v, LOWER) },
        "need" to { v -> token(v, LOWER) },
        "turn" to { v -> int(v, 0.0, 9999.0) },
        "side" to { v -> v is String && v.length == 1 && v[0] in 'A'..'H' },
        "actions" to { v -> int(v, 0.0, 100000.0) },
        "settings" to { v -> settingsProblem(v) == null },
        "osVersion" to { v -> token(v, OS_VERSION) },
        "device" to { v -> v in DEVICE_CLASSES },
        "viewport" to { v -> v is JSONObject && v.keys().asSequence().all { it == "w" || it == "h" } &&
            int(v.opt("w"), 0.0, 20000.0) && int(v.opt("h"), 0.0, 20000.0) },
        "dpr" to { v -> num(v, 0.0, 10.0) },
        "memory" to { v -> num(v, 0.0, 4096.0) },
        "heap" to { v -> int(v, 0.0, 1e6) },
        "pressure" to { v -> v in PRESSURES },
        // the match's tags (the web's API.md "Tags"), never a player's: the pitch's, on any
        // pitch; the game's once the api keeps it
        "pitchTag" to { v -> token(v, MATCH_TAG) },
        "gameTag" to { v -> token(v, MATCH_TAG) },
    )

    /**
     * The match's tags for a report's context: `pitchTag` and `gameTag`, each only in its one
     * form. Never a player's tag: the caller passes the pitch's own and a kept game's own.
     */
    fun matchTags(pitch: String?, game: String?): JSONObject = JSONObject().also { out ->
        for ((key, tag) in listOf("pitchTag" to pitch, "gameTag" to game))
            if (tag != null && MATCH_TAG.matches(tag)) out.put(key, tag)
    }

    private fun settingsProblem(v: Any?): String? {
        if (v !is JSONObject) return "`settings` must be an object"
        val keys = v.keys().asSequence().toList()
        if (keys.size > SETTINGS) return "`settings` holds at most $SETTINGS"
        for (k in keys) {
            if (!FIELD.matches(k)) return "a setting's name is not one"
            val x = v.opt(k)
            if (!(bool(x) || num(x, -1e6, 1e6) || token(x, LOWER)))
                return "the setting `$k` is not a number, a boolean or a short token"
        }
        return null
    }

    /** Why a `context` is refused, or null. */
    fun contextProblem(c: Any?): String? {
        if (c !is JSONObject) return "`context` must be an object"
        for (k in c.keys()) {
            val ok = CONTEXT_FIELDS[k] ?: return "`context` carries no `$k`"
            if (!ok(c.opt(k))) return "`context.$k` is not one the game has"
        }
        return null
    }

    /** Why `crumbs` are refused, or null. */
    fun crumbsProblem(list: Any?): String? {
        if (list !is JSONArray) return "`crumbs` must be a list"
        if (list.length() > CRUMBS) return "`crumbs` holds at most $CRUMBS"
        for (i in 0 until list.length()) {
            val c = list.opt(i) as? JSONObject ?: return "a crumb must be { t, k, n }"
            for (k in c.keys()) if (k !in listOf("t", "k", "n")) return "a crumb carries no `$k`"
            if (!int(c.opt("t"), -CRUMB_AGE_MS.toDouble(), 0.0)) return "a crumb's `t` is ms before the error (0 or less)"
            if (c.opt("k") !in CRUMB_KINDS) return "a crumb's `k` is not one the game has"
            if (!token(c.opt("n"), TOKEN)) return "a crumb's `n` must be a short token"
        }
        return null
    }

    // ---------- the game, with placeholders for every name ----------

    // A side's team "Team A" or "Team B"; its players "Player A1", "Player A2", ...; each
    // player's id "paa", "pab", ... (the side, then a letter by place); each member id
    // "member1", ...
    val PLACEHOLDER_NAME = Regex("^(Team [AB]|Player [AB]\\d{1,2})$")
    val PLACEHOLDER_ID = Regex("^p[ab][a-z]{1,2}$")
    val PLACEHOLDER_KEY = Regex("^member\\d{1,3}$")
    private const val LETTERS = "abcdefghijklmnopqrstuvwxyz"
    private fun placeId(side: String, i: Int) =
        "p" + side.lowercase() + if (i < 26) "${LETTERS[i]}" else "${LETTERS[i / 26 - 1]}${LETTERS[i % 26]}"

    private fun parse(text: String?): JSONObject? = runCatching { JSONTokener(text ?: return null).nextValue() as? JSONObject }.getOrNull()

    /** The team lists a snapshot names: its options' and its game's. */
    private fun teamsOf(snap: JSONObject?) = listOfNotNull(
        snap?.optJSONObject("opts")?.optJSONObject("teams"),
        snap?.optJSONObject("save")?.optJSONObject("game")?.optJSONObject("teams"))

    /** The swaps for the names, ids and member ids in these snapshots: [original, placeholder]. */
    fun placeholderSwaps(snapshots: List<JSONObject?>): List<Pair<String, String>> {
        val names = LinkedHashMap<String, String>()
        val ids = LinkedHashMap<String, String>()
        val keys = LinkedHashMap<String, String>()
        for (snap in snapshots) for (teams in teamsOf(snap)) for (side in listOf("A", "B")) {
            val t = teams.optJSONObject(side) ?: continue
            val players = t.optJSONArray("players") ?: JSONArray()
            (t.opt("name") as? String)?.let { if (it !in names) names[it] = "Team $side" }
            for (i in 0 until players.length()) {
                val p = players.optJSONObject(i) ?: continue
                (p.opt("name") as? String)?.let { if (it !in names) names[it] = "Player $side${i + 1}" }
                (p.opt("id") as? String)?.let { if (it !in ids) ids[it] = placeId(side, i) }
                (p.opt("key") as? String)?.let { if (it !in keys) keys[it] = "member${keys.size + 1}" }
            }
        }
        // a placeholder is never itself swapped
        return listOf(names, ids, keys).flatMap { m -> m.entries.filter { it.key != it.value }.map { it.key to it.value } }
    }

    /** A string as JavaScript's JSON.stringify writes it (org.json's quote escapes more). */
    fun quote(s: String): String = buildString {
        append('"')
        var i = 0
        while (i < s.length) {
            val c = s[i]
            when {
                c == '"' -> append("\\\"")
                c == '\\' -> append("\\\\")
                c == '\b' -> append("\\b")
                c == '\u000C' -> append("\\f")
                c == '\n' -> append("\\n")
                c == '\r' -> append("\\r")
                c == '\t' -> append("\\t")
                c < ' ' -> append("\\u%04x".format(c.code))
                Character.isHighSurrogate(c) && i + 1 < s.length && Character.isLowSurrogate(s[i + 1]) -> { append(c).append(s[i + 1]); i++ }
                Character.isSurrogate(c) -> append("\\u%04x".format(c.code))
                else -> append(c)
            }
            i++
        }
        append('"')
    }

    private const val WORD = "[\\p{L}\\p{N}_]"
    private fun word(text: String, flags: Int = 0) = Pattern.compile("(?<!$WORD)" + Pattern.quote(text) + "(?!$WORD)", flags)

    // Where the engine's JSON holds a player's name or id (its snapshot, and the engine's
    // session/namecheck.lua for the log): a whole string under one of these keys, or in a
    // list under one; and the keys of these objects, which are player ids. Anywhere else a
    // string that equals an id is the engine's own word (a player typed "Turn" has the id
    // `turn`, and the snapshot a `turn` of its own), so it is never swapped there; the leak
    // check then cuts that part rather than send one that no longer restores.
    private val IDENTITY_VALUES = setOf("id", "key", "name", "player", "inkaster", "lastThrower", "lastTosser",
        "inkBy", "ids", "deal", "inkastOrder")
    private val IDENTITY_OBJECTS = setOf("inkast", "inkastAt")

    private class Level(val obj: Boolean, val at: String?, var key: String? = null, var wantKey: Boolean = obj)
    private fun under(top: Level?) = top?.let { if (it.obj) it.key else it.at }

    /**
     * JSON text with every name, player id and member id swapped for its placeholder where
     * the engine keeps one ([IDENTITY_VALUES], [IDENTITY_OBJECTS]), and each name standing as
     * a whole word inside any other string (a line of the score sheet: "Oak Owls resigned:
     * Mighty Moose wins"). Nothing else is touched: numbers keep their text, so the hash holds.
     */
    fun swapTokens(text: String, swaps: List<Pair<String, String>>): String {
        val ordered = swaps.sortedByDescending { it.first.length }
        val exact = HashMap<String, String>()
        for ((from, to) in ordered) exact[quote(from)] = quote(to)
        val inner = ordered.filter { (from, to) -> from.length >= 2 && PLACEHOLDER_NAME.matches(to) }.map { (from, to) ->
            word(quote(from).let { it.substring(1, it.length - 1) }) to quote(to).let { it.substring(1, it.length - 1) }
        }
        fun words(literal: String) = inner.fold(literal) { t, (re, to) -> re.matcher(t).replaceAll(java.util.regex.Matcher.quoteReplacement(to)) }
        val stack = ArrayDeque<Level>()
        val out = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c == '"') {
                var j = i + 1
                while (j < text.length && text[j] != '"') j += if (text[j] == '\\') 2 else 1
                val raw = text.substring(i, minOf(j + 1, text.length))
                val top = stack.lastOrNull()
                if (top != null && top.obj && top.wantKey) {
                    out.append(if (top.at in IDENTITY_OBJECTS) exact[raw] ?: raw else raw)
                    top.key = runCatching { JSONTokener(raw).nextValue() as? String }.getOrNull()
                    top.wantKey = false
                } else if (under(top) in IDENTITY_VALUES && raw in exact) out.append(exact.getValue(raw))
                else out.append(words(raw))
                i = j + 1
                continue
            }
            when (c) {
                '{', '[' -> stack.addLast(Level(c == '{', under(stack.lastOrNull())))
                '}', ']' -> stack.removeLastOrNull()
                ',' -> stack.lastOrNull()?.let { if (it.obj) it.wantKey = true }
            }
            out.append(c)
            i++
        }
        return out.toString()
    }

    /** Every string in JSON text, keys too, as parsed (escapes read). */
    private fun stringsOf(text: String): List<String> {
        val out = mutableListOf<String>()
        fun walk(x: Any?) {
            when (x) {
                is String -> out += x
                is JSONArray -> for (i in 0 until x.length()) walk(x.opt(i))
                is JSONObject -> for (k in x.keys()) { out += k; walk(x.opt(k)) }
            }
        }
        runCatching { JSONTokener(text).nextValue() }.onSuccess(::walk).onFailure { out += text }
        return out
    }

    /** Whether an original name or id is still anywhere in the text as a word, in any case. */
    fun leaks(text: String, swaps: List<Pair<String, String>>): Boolean {
        val res = swaps.filter { it.first.length >= 2 }.map { word(it.first, Pattern.CASE_INSENSITIVE or Pattern.UNICODE_CASE) }
        if (res.isEmpty()) return false
        return stringsOf(text).any { s -> res.any { it.matcher(s).find() } }
    }

    /**
     * The game as an error report carries it, every name replaced (null when there is none
     * to send). `trail` is the app's: a match's { kind: "match", start, actions, now } or
     * practice's { kind: "practice", opts, ops }. Whatever part would still hold a name is
     * left out and listed in `cut`; when the whole is over [GAME_BYTES], start and actions
     * go first, then now.
     */
    fun placeholderGame(trail: JSONObject?, now: String? = null, engine: String? = null): JSONObject? {
        if (trail == null) return null
        val game = JSONObject().put("kind", if (trail.opt("kind") == "practice") "practice" else "match")
        if (engine != null && ENGINE.matches(engine)) game.put("engine", engine)
        val cut = mutableListOf<String>()
        if (game.getString("kind") == "practice") {
            val all = trail.optJSONArray("ops") ?: JSONArray()
            val ops = JSONArray()
            for (i in maxOf(0, all.length() - OPS) until all.length()) ops.put(all.opt(i))
            val opts = trail.opt("opts")
            if (opts is JSONObject || opts is JSONArray) game.put("opts", opts)
            game.put("ops", ops)
            if (ops.length() < all.length()) cut += "ops-before"
        } else {
            val nowText = now ?: trail.opt("now") as? String
            val start = trail.opt("start") as? String
            val swaps = placeholderSwaps(listOf(parse(start), parse(nowText)))
            fun put(key: String, text: String?) {
                if (text == null) return
                val out = swapTokens(text, swaps)
                if (leaks(out, swaps)) cut += "$key-names" else game.put(key, out)
            }
            put("now", nowText)
            put("start", start)
            val actions = trail.opt("actions") as? JSONArray
            if (game.has("start") && actions != null) {
                val out = swapTokens(actions.toString(), swaps)
                if (leaks(out, swaps) || actions.length() > ACTIONS) {
                    game.remove("start")
                    cut += "actions"
                } else game.put("actions", JSONArray(out))
            } else if (game.has("start")) game.remove("start")
        }
        if (cut.isNotEmpty()) game.put("cut", JSONArray(cut))
        return fitGame(game)
    }

    private fun size(x: Any) = x.toString().length

    /**
     * The game cut to [max]: start and actions first (the snapshot now still shows the
     * moment), then the snapshot now; practice drops its oldest steps.
     */
    fun fitGame(game: JSONObject?, max: Int = GAME_BYTES): JSONObject? {
        if (game == null) return null
        val g = JSONObject()
        for (k in game.keys()) g.put(k, game.opt(k))
        val cut = (game.optJSONArray("cut") ?: JSONArray()).let { a -> MutableList(a.length()) { a.optString(it) } }
        fun mark() = g.put("cut", JSONArray(cut))
        mark()
        if (size(g) > max && g.has("start")) {
            g.remove("start"); g.remove("actions"); cut += "start-size"; mark()
        }
        if (size(g) > max && g.has("now")) {
            g.remove("now"); cut += "now-size"; mark()
        }
        while (size(g) > max && (g.optJSONArray("ops")?.length() ?: 0) > 0) {
            val ops = g.getJSONArray("ops")
            val kept = JSONArray()
            for (i in (ops.length() + 1) / 2 until ops.length()) kept.put(ops.opt(i))
            g.put("ops", kept)
            if ("ops-size" !in cut) cut += "ops-size"
            mark()
        }
        if (cut.isEmpty()) g.remove("cut")
        return if (size(g) > max) null else g
    }

    private val GAME_FIELDS = listOf("kind", "engine", "now", "start", "actions", "opts", "ops", "cut")

    /**
     * Why a game is not kept (the api's check), or null. Every team and player name in a
     * snapshot must be a placeholder, every player id and member id too, and a thrower
     * action names a placeholder id; practice's options and steps hold only numbers,
     * booleans and short lower-case tokens.
     */
    fun gameProblem(g: Any?, max: Int = GAME_BYTES): String? {
        if (g !is JSONObject) return "`game` must be an object"
        for (k in g.keys()) if (k !in GAME_FIELDS) return "`game` carries no `$k`"
        val kind = g.opt("kind")
        if (kind != "match" && kind != "practice") return "`game.kind` is match or practice"
        if (g.has("engine") && !token(g.opt("engine"), ENGINE)) return "`game.engine` is not an engine"
        if (size(g) > max) return "`game` is limited to $max bytes"
        if (g.has("cut")) {
            val cut = g.opt("cut") as? JSONArray
            if (cut == null || (0 until cut.length()).any { !token(cut.opt(it), LOWER) }) return "`game.cut` is a list of tokens"
        }
        if (kind == "practice") {
            if (g.has("now") || g.has("start") || g.has("actions")) return "practice carries `opts` and `ops`"
            if (g.has("opts")) plainProblem(g.opt("opts"))?.let { return "practice's `opts`: $it" }
            if (g.has("ops")) {
                val ops = g.opt("ops") as? JSONArray
                if (ops == null || ops.length() > OPS) return "`game.ops` is a list"
                for (i in 0 until ops.length()) plainProblem(ops.opt(i))?.let { return "a step: $it" }
            }
            return null
        }
        if (g.has("opts") || g.has("ops")) return "a match carries no `opts` or `ops`"
        for (key in listOf("now", "start")) {
            if (!g.has(key)) continue
            val text = g.opt(key) as? String ?: return "`game.$key` is a snapshot's text"
            val snap = parse(text) ?: return "`game.$key` is not a snapshot"
            snapshotNamesProblem(snap)?.let { return "`game.$key`: $it" }
        }
        if (g.has("actions")) {
            if (!g.has("start")) return "`game.actions` go with `game.start`"
            val actions = g.opt("actions") as? JSONArray
            if (actions == null || actions.length() > ACTIONS) return "`game.actions` is a list"
            for (i in 0 until actions.length()) {
                val a = actions.opt(i) as? JSONObject ?: return "an action is an object"
                if (a.opt("type") == "thrower" && !PLACEHOLDER_ID.matches(a.opt("id").toString()))
                    return "a thrower action names a player's id"
            }
        } else if (g.has("start")) return "`game.start` goes with its `actions`"
        return null
    }

    private fun snapshotNamesProblem(snap: JSONObject): String? {
        for (teams in teamsOf(snap)) for (side in listOf("A", "B")) {
            val t = teams.optJSONObject(side) ?: continue
            if (t.has("name") && !PLACEHOLDER_NAME.matches(t.opt("name").toString())) return "a team's name is not a placeholder"
            val players = t.optJSONArray("players") ?: JSONArray()
            for (i in 0 until players.length()) {
                val p = players.optJSONObject(i) ?: continue
                if (p.has("name") && !PLACEHOLDER_NAME.matches(p.opt("name").toString())) return "a player's name is not a placeholder"
                if (p.has("id") && !PLACEHOLDER_ID.matches(p.opt("id").toString())) return "a player's id is not a placeholder"
                if (p.has("key") && !PLACEHOLDER_KEY.matches(p.opt("key").toString())) return "a member id is not a placeholder"
            }
        }
        return null
    }

    /** Options or a step of practice: numbers, booleans, short tokens and such objects or lists. */
    private fun plainProblem(x: Any?, depth: Int = 0): String? {
        if (depth > 4) return "too deep"
        if (x == null || x == JSONObject.NULL || x is Boolean || num(x, -1e9, 1e9)) return null
        if (x is String) return if (LOWER.matches(x) || x.isEmpty()) null else "a text that is not a token"
        if (x is JSONArray) {
            if (x.length() > 64) return "a list too long"
            for (i in 0 until x.length()) plainProblem(x.opt(i), depth + 1)?.let { return it }
            return null
        }
        if (x is JSONObject) {
            for (k in x.keys()) {
                if (!FIELD.matches(k)) return "a field's name is not one"
                plainProblem(x.opt(k), depth + 1)?.let { return it }
            }
            return null
        }
        return "not a plain value"
    }

    // ---------- the moment in the game (the web's src/game/error-game.js) ----------

    /**
     * What the app's game adds to a report: { context, game? }. Reads, never changes, and
     * never throws. `trail` is the session's (placeholderGame); `phase` the board's (aim,
     * play, raise, punish, over, wait, idle); `need` the engine's; `settings` the ones that
     * change play, kept when each is a number, a boolean or a short token.
     */
    fun gameDetail(trail: JSONObject?, engine: String?, phase: String?, need: JSONObject?,
                   settings: Map<String, Any?> = emptyMap(), scene: String? = null, level: String? = null): JSONObject {
        val context = JSONObject()
        runCatching {
            if (phase != null && LOWER.matches(phase)) context.put("phase", phase)
            (need?.opt("kind") as? String)?.let { if (LOWER.matches(it)) context.put("need", it) }
            (need?.opt("side") as? String)?.let { if (it.length == 1 && it[0] in 'A'..'H') context.put("side", it) }
            val snap = if (trail?.opt("kind") == "match") parse(trail.opt("now") as? String) else null
            val opts = if (trail?.opt("kind") == "practice") trail.optJSONObject("opts") else snap?.optJSONObject("opts")
            (trail?.opt("actions") as? JSONArray)?.let { context.put("actions", it.length()) }
            val turn = snap?.optJSONObject("save")?.opt("turn")
            if (int(turn, 0.0, 9999.0)) context.put("turn", (turn as Number).toInt())
            ((opts?.opt("scene") as? String) ?: scene)?.let { if (LOWER.matches(it)) context.put("scene", it) }
            // the computer's level: the options' own, a computer player's, or the app's
            // (a one-on-one match's options keep it only until the engine starts it)
            val players = listOf("A", "B").flatMap { side ->
                opts?.optJSONObject("teams")?.optJSONObject(side)?.optJSONArray("players")?.let { a -> List(a.length()) { a.optJSONObject(it) } }.orEmpty()
            }
            (listOf(opts?.opt("level")) + players.filter { it?.optBoolean("cpu") == true }.map { it?.opt("level") } + level)
                .firstOrNull { it in LEVELS }?.let { context.put("level", it) }
            val kept = JSONObject()
            fun put(k: String, v: Any?) {
                if (v is Boolean || (v is Number && v.toDouble().isFinite()) || (v is String && LOWER.matches(v))) kept.put(k, v)
            }
            settings.forEach { (k, v) -> put(k, v) }
            if (opts != null) for (k in listOf("raising", "wind", "surface", "set", "opening", "maxTurns", "togo", "stacking")) if (opts.has(k)) put(k, opts.opt(k))
            if (kept.length() > 0 && settingsProblem(kept) == null) context.put("settings", kept)
        }
        val out = JSONObject().put("context", context)
        runCatching { placeholderGame(trail, engine = engine) }.getOrNull()?.let { out.put("game", it) }
        return out
    }
}

/**
 * The app's breadcrumbs, for its error reports (the web's src/net/crumbs.js): the last
 * [ErrorDetail.CRUMBS] things that happened, each a kind and a name from code. A name that
 * is not a short token is dropped, and so is one shaped like a pitch code (letters and
 * digits mixed, 8 or more).
 */
class Crumbs(private val now: () -> Long = { System.nanoTime() / 1_000_000 }, private val max: Int = ErrorDetail.CRUMBS) {
    private class Crumb(val at: Long, val k: String, val n: String)
    private val list = ArrayDeque<Crumb>()
    /** The pitch connection, from the last `net` crumb that names one; "none" off a pitch. */
    @Volatile var conn = "none"
        private set
    /** The screen, from the last `screen` crumb. */
    @Volatile var screen: String? = null
        private set

    @Synchronized fun add(k: String, n: String?) {
        if (k !in ErrorDetail.CRUMB_KINDS) return
        val name = n ?: return
        if (!ErrorDetail.TOKEN.matches(name) || CODE_SHAPED.containsMatchIn(name)) return
        if (k == "net" && name in ErrorDetail.CONN_STATES) conn = name
        if (k == "screen") screen = name
        list.addLast(Crumb(now(), k, name))
        while (list.size > max) list.removeFirst()
    }

    /** The crumbs as a report carries them: oldest first, `t` the ms before `at` (0 or less). */
    @Synchronized fun read(at: Long = now()): JSONArray = JSONArray().also { out ->
        for (c in list) {
            val t = minOf(0L, c.at - at)
            if (t >= -ErrorDetail.CRUMB_AGE_MS) out.put(JSONObject().put("t", t).put("k", c.k).put("n", c.n))
        }
    }

    /**
     * The detail for a report made now: { context?, crumbs?, game? }, each part only when it
     * is as the api takes it, so nothing is sent that it would drop. `base` is the device's
     * moment, `extra` the game's ({ context, game }).
     */
    fun detail(base: JSONObject = JSONObject(), extra: JSONObject? = null): JSONObject {
        val out = JSONObject()
        val context = JSONObject()
        fun merge(o: JSONObject?) { o?.keys()?.forEach { k -> o.opt(k)?.takeIf { it != JSONObject.NULL }?.let { context.put(k, it) } } }
        merge(base)
        context.put("conn", conn)
        screen?.let { context.put("screen", it) }
        merge(extra?.optJSONObject("context"))
        if (ErrorDetail.contextProblem(context) == null) out.put("context", context)
        else {
            // keep each field the api would take
            val kept = JSONObject()
            for (k in context.keys()) if (ErrorDetail.contextProblem(JSONObject().put(k, context.opt(k))) == null) kept.put(k, context.opt(k))
            if (kept.length() > 0) out.put("context", kept)
        }
        val crumbs = read()
        if (crumbs.length() > 0 && ErrorDetail.crumbsProblem(crumbs) == null) out.put("crumbs", crumbs)
        extra?.optJSONObject("game")?.let { if (ErrorDetail.gameProblem(it) == null) out.put("game", it) }
        return out
    }

    companion object {
        private val CODE_SHAPED = Regex("(?=[A-Za-z0-9]*[0-9])(?=[A-Za-z0-9]*[A-Za-z])[A-Za-z0-9]{8,}")
        /** The app's one trail of crumbs. */
        @Volatile var shared = Crumbs()
        fun add(k: String, n: String?) = shared.add(k, n)
    }
}
