package com.throwingwood.pitch

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class ErrorReportsTest {
    private class Memory : ErrorTally {
        var d: String? = null
        var n = 0
        override fun day() = d
        override fun count() = n
        override fun set(day: String, count: Int) { d = day; n = count }
    }

    private fun reporter(tally: ErrorTally = Memory(), allowed: Boolean = true, now: Long = 0L,
                         sent: MutableList<JSONObject> = mutableListOf()) =
        ErrorReporter(allowed, "http://127.0.0.1:8798/api/report", "3.2.0", "1", tally, { now }) { _, body -> sent += body }

    @Test fun scrubsAsTheWebDoes() {
        // the same cases as the web's scrubMessage and the Apple apps' ErrorScrub
        assertEquals("GET https://throwingwood.com/api/pitch failed",
            ErrorScrub.message("GET https://throwingwood.com/api/pitch?code=abc#x failed"))
        assertEquals("open https://play.throwingwood.com/p/-", ErrorScrub.message("open https://play.throwingwood.com/p/k7m2p9qx"))
        assertEquals("pitch - closed", ErrorScrub.message("pitch k7m2p9qxr3 closed"))
        assertEquals("tag #- and /t/-", ErrorScrub.message("tag #K7M2P9QX and /t/k7m2p9qx"))
        assertEquals("at /home/-/app and -", ErrorScrub.message("at /home/someone/app and 123e4567-e89b-12d3-a456-426614174000"))
        assertEquals("a b", ErrorScrub.message("a\u0007b"))
        // ordinary words are not pitch codes: no digit
        assertEquals("the pitch closed before the match began", ErrorScrub.message("the pitch closed before the match began"))
    }

    @Test fun carriesOnlyTheApisFields() {
        val sent = mutableListOf<JSONObject>()
        assertTrue(reporter(sent = sent).report("PitchError: lost k7m2p9qx2", listOf("app/Game.kt:12"), "3.2.0", ErrorMode.PITCH))
        val r = sent.single().getJSONObject("r")
        assertEquals(setOf("kind", "source", "message", "stack", "version", "build", "engine", "client", "mode", "os"), r.keys().asSequence().toSet())
        assertEquals("error", r.getString("kind"))
        assertEquals("PitchError: lost -", r.getString("message"))
        assertEquals("android", r.getString("client"))
        assertEquals("android", r.getString("os"))
        assertEquals("pitch", r.getString("mode"))
        assertEquals("1", r.getString("build"))
    }

    @Test fun clipsMessageAndStack() {
        val r = ErrorReport.make("x".repeat(400), List(90) { "app/F.kt:$it" + "y".repeat(200) }, "3.2.0-preview", "1234567", "3.2.0", null)!!
        assertEquals(300, r.message.length)
        assertTrue(r.stack.size <= 60)
        assertTrue(r.stack.joinToString("\n").length <= 8000)
        assertTrue(r.stack.joinToString("\n").length + 212 > 8000)
        val short = ErrorReport.make("x", List(90) { "app/F.kt:$it" }, null, null, null, null)!!
        assertEquals(60, short.stack.size)
        val body = r.body().getJSONObject("r")
        assertFalse(body.has("version"))
        assertFalse(body.has("build"))
        assertNull(ErrorReport.make("   ", emptyList(), null, null, null, null))
    }

    @Test fun keepsTheCaps() {
        val tally = Memory()
        val sent = mutableListOf<JSONObject>()
        val one = reporter(tally, sent = sent)
        assertTrue(one.report("A", emptyList()))
        assertFalse("the same error once a launch", one.report("A", emptyList()))
        for (i in 1..10) one.report("B$i", emptyList())
        assertEquals(ErrorReporter.PER_LAUNCH, sent.size)
        // later launches the same day stop at the day's cap
        repeat(5) { launch -> val r = reporter(tally, sent = sent); for (i in 1..5) r.report("L$launch-$i", emptyList()) }
        assertEquals(ErrorReporter.PER_DAY, sent.size)
        assertTrue("a new UTC day starts again", reporter(tally, now = 86_400_000L, sent = sent).report("next", emptyList()))
    }

    @Test fun sendsNothingWhenNotAllowedOrSwitchedOff() {
        val sent = mutableListOf<JSONObject>()
        assertFalse(reporter(allowed = false, sent = sent).report("A", emptyList()))
        val off = reporter(sent = sent).apply { isOn = { false } }
        assertFalse(off.report("A", emptyList()))
        assertTrue(sent.isEmpty())
    }

    @Test fun skipsExpectedErrors() {
        val sent = mutableListOf<JSONObject>()
        val r = reporter(sent = sent)
        assertFalse(r.report(IOException("offline")))
        assertFalse(r.report(Refusal(404, JSONObject())))
        assertTrue(r.report(IllegalStateException("Kubb engine execution failed: session/api:88: boom")))
        assertTrue(sent.single().getJSONObject("r").getString("stack").startsWith("pitch/ErrorReportsTest.kt:"))
    }

    @Test fun keptCrashKeepsItsOwnVersion() {
        val sent = mutableListOf<JSONObject>()
        assertTrue(reporter(sent = sent).report("Crash X", emptyList(), "3.1.1", null, "3.1.0", "7"))
        val r = sent.single().getJSONObject("r")
        assertEquals("3.1.0", r.getString("version"))
        assertEquals("7", r.getString("build"))
        assertEquals("3.1.1", r.getString("engine"))
    }

    @Test fun jsonErrorsSayOnlyTheirType() {
        assertEquals("JSONException", ErrorReport.describe(org.json.JSONException("Value Sneaky Name at 0")))
    }

    // ---------- version 2: the web's tests/net/error-detail.test.mjs, ported ----------

    private val names = listOf("Mighty Moose", "Gerda Fjord", "Ole Ask", "Oak Owls", "Bot Bjorn")

    private fun noNames(text: String) {
        val lower = text.lowercase()
        for (n in names + listOf("gerda_fjord", "ole_ask", "bot_bjorn", "m_7f3a9c"))
            assertFalse("\"$n\" is still in it", lower.contains(n.lowercase()))
    }

    /** A snapshot as the engine writes it, with typed-looking names, player ids and a member id. */
    private fun snapshot(turn: Int, line: String): String {
        val teams = """{"A":{"name":"Mighty Moose","players":[{"name":"Gerda Fjord","id":"gerda_fjord","key":"m_7f3a9c"},""" +
            """{"name":"Ole Ask","id":"ole_ask"}]},"B":{"name":"Oak Owls","players":[{"name":"Bot Bjorn","id":"bot_bjorn","cpu":true,"level":"club"}]}}"""
        return """{"v":1,"opts":{"mode":"match","scene":"beach","seed":11,"raising":"hand","opening":"2-4-6",""" +
            """"wind":"off","togo":true,"teams":$teams},"save":{"turn":$turn,"game":{"teams":$teams},"sheet":["$line"],""" +
            """"x":0.10,"y":1e-7,"z":-0.0}}"""
    }

    private fun matchTrail() = JSONObject()
        .put("kind", "match")
        .put("start", snapshot(0, "Mighty Moose to throw"))
        .put("actions", org.json.JSONArray("""[{"type":"thrower","id":"ole_ask"},{"type":"throw","p":0.5,"q":1.25},{"type":"raise","choice":"auto"}]"""))
        .put("now", snapshot(3, "Oak Owls resigned: Mighty Moose wins"))

    @Test fun aMatchsNamesIdsAndMemberIdsBecomePlaceholders() {
        val trail = matchTrail()
        val game = ErrorDetail.placeholderGame(trail, engine = "3.2.0")!!
        noNames(game.toString())
        assertEquals("match", game.getString("kind"))
        assertEquals("3.2.0", game.getString("engine"))
        assertFalse(game.has("cut"))
        assertEquals(3, game.getJSONArray("actions").length())
        assertEquals("pab", game.getJSONArray("actions").getJSONObject(0).getString("id"))
        assertNull(ErrorDetail.gameProblem(game))
        val now = JSONObject(game.getString("now"))
        assertEquals("Team A", now.getJSONObject("opts").getJSONObject("teams").getJSONObject("A").getString("name"))
        val players = now.getJSONObject("save").getJSONObject("game").getJSONObject("teams").getJSONObject("A").getJSONArray("players")
        assertEquals(listOf("Player A1" to "paa", "Player A2" to "pab"),
            List(players.length()) { players.getJSONObject(it).let { p -> p.getString("name") to p.getString("id") } })
        assertEquals("member1", now.getJSONObject("opts").getJSONObject("teams").getJSONObject("A").getJSONArray("players").getJSONObject(0).getString("key"))
        assertEquals("Team B resigned: Team A wins", now.getJSONObject("save").getJSONArray("sheet").getString(0))
        // nothing else touched: the numbers keep their exact text, the engine reads it as written
        assertTrue(game.getString("now").contains(""""x":0.10,"y":1e-7,"z":-0.0"""))
        // and outside the strings every byte is the same
        val outside = { t: String -> t.replace(Regex("\"(?:[^\"\\\\]|\\\\.)*\""), "\"\"") }
        assertEquals(outside(trail.getString("now")), outside(game.getString("now")))
        assertEquals(outside(trail.getString("start")), outside(game.getString("start")))
    }

    @Test fun aNameThatIsAlsoTheEnginesOwnWordIsSwappedOnlyWhereAPlayerStands() {
        // web #538 (Codex on throwingwood-apple#339): a player typed "Turn" has the id `turn`
        val sw = listOf("Turn" to "Player A1", "turn" to "paa")
        val text = """{"save":{"game":{"turn":2,"phase":"turn","inkast":{"turn":1},"teams":{"A":{"players":[{"id":"turn","name":"Turn"}]}}},"order":{"ids":["turn"]},"text":"Turn throws"}}"""
        val out = ErrorDetail.swapTokens(text, sw)
        assertEquals("""{"save":{"game":{"turn":2,"phase":"turn","inkast":{"paa":1},"teams":{"A":{"players":[{"id":"paa","name":"Player A1"}]}}},"order":{"ids":["paa"]},"text":"Player A1 throws"}}""", out)
        // the engine's own "turn" is still there, so the leak check cuts the part: safe, never broken
        assertTrue(ErrorDetail.leaks(out, sw))
        // an id is never swapped as a word inside other text
        assertEquals("""{"line":"gerda_fjord threw"}""", ErrorDetail.swapTokens("""{"line":"gerda_fjord threw"}""", listOf("gerda_fjord" to "paa")))
    }

    @Test fun aNameInsideOtherTextIsSwappedAsAWordAndAPartThatStillHoldsOneIsCut() {
        val swaps = listOf("Oak Owls" to "Team B", "Mighty Moose" to "Team A")
        assertEquals("""{"text":"Team B resigned: Team A wins","n":0.0}""",
            ErrorDetail.swapTokens("""{"text":"Oak Owls resigned: Mighty Moose wins","n":0.0}""", swaps))
        // a word that only holds a name is not touched
        assertEquals("""{"t":"Oak Owlsome"}""", ErrorDetail.swapTokens("""{"t":"Oak Owlsome"}""", swaps))
        // a name written with an escape the swap cannot see is caught by the check, and the part goes
        val start = """{"opts":{"teams":{"A":{"name":"Åsa","players":[{"name":"Åsa"}]}}}}"""
        val escaped = start.replaceFirst("Åsa", "\\u00c5sa").replace(""""name":"Åsa"}""", """"name":"\u00c5sa"}""")
        assertFalse(escaped.contains("Åsa"))
        val g = ErrorDetail.placeholderGame(JSONObject().put("kind", "match").put("start", escaped)
            .put("actions", org.json.JSONArray()).put("now", escaped))!!
        assertFalse(g.has("now"))
        assertFalse(g.has("start"))
        assertEquals(listOf("now-names", "start-names"), g.getJSONArray("cut").let { a -> List(a.length()) { a.getString(it) } })
        assertEquals(listOf("Åsa" to "Team A"), ErrorDetail.placeholderSwaps(listOf(JSONObject(start))))
    }

    @Test fun theApiKeepsOnlyPlaceholders() {
        val trail = matchTrail()
        val game = ErrorDetail.placeholderGame(trail, engine = "3.2.0")!!
        assertNull(ErrorDetail.gameProblem(game))
        val named = JSONObject(game.toString()).put("now", trail.getString("now"))
        assertTrue(ErrorDetail.gameProblem(named)!!.contains("not a placeholder"))
        val thrower = JSONObject(game.toString()).apply { getJSONArray("actions").put(JSONObject().put("type", "thrower").put("id", "gerda_fjord")) }
        assertTrue(ErrorDetail.gameProblem(thrower)!!.contains("thrower"))
        assertTrue(ErrorDetail.gameProblem(JSONObject(game.toString()).put("extra", 1))!!.contains("carries no `extra`"))
        assertTrue(ErrorDetail.gameProblem(JSONObject("""{"kind":"practice","opts":{"note":"Hi Gerda"}}"""))!!.contains("token"))
        assertNull(ErrorDetail.gameProblem(JSONObject("""{"kind":"practice","opts":{"scene":"day","mode":"practice"},"ops":[{"type":"throw","p":0.5}]}""")))
    }

    @Test fun contextAndCrumbsHoldOnlyNumbersBooleansAndShortTokensFromCode() {
        assertNull(ErrorDetail.contextProblem(JSONObject("""{"since":312400,"hidden":false,"online":true,"conn":"open",
            "screen":"/pitch","level":"club","phase":"aim","need":"throw","side":"A","turn":3,"actions":41,
            "settings":{"raising":"hand","cpuSpeed":2,"fastCpu":false},"device":"phone","viewport":{"w":390,"h":844},
            "dpr":3,"memory":4,"heap":120,"osVersion":"15","pressure":"warning",
            "pitchTag":"#K7QM3RXT","gameTag":"#2B9CDXYZ"}""")))
        // a match's tags in their one form only; never a player's, which no field carries
        assertTrue(ErrorDetail.contextProblem(JSONObject("""{"gameTag":"K7QM3RXT"}"""))!!.contains("gameTag"))
        assertTrue(ErrorDetail.contextProblem(JSONObject("""{"pitchTag":"#k7qm3rxt"}"""))!!.contains("pitchTag"))
        assertTrue(ErrorDetail.contextProblem(JSONObject("""{"pitchTag":"#K7QM3RXI"}"""))!!.contains("pitchTag"))
        assertTrue(ErrorDetail.contextProblem(JSONObject("""{"playerTag":"#K7QM3RXT"}"""))!!.contains("no `playerTag`"))
        assertTrue(ErrorDetail.contextProblem(JSONObject("""{"ua":"Mozilla"}"""))!!.contains("no `ua`"))
        assertTrue(ErrorDetail.contextProblem(JSONObject("""{"screen":"hello there"}"""))!!.contains("screen"))
        assertTrue(ErrorDetail.contextProblem(JSONObject("""{"device":"Pixel 9"}"""))!!.contains("device"))
        assertTrue(ErrorDetail.contextProblem(JSONObject("""{"osVersion":"Baklava"}"""))!!.contains("osVersion"))
        assertTrue(ErrorDetail.contextProblem(JSONObject("""{"settings":{"name":"Gerda Fjord"}}"""))!!.contains("setting"))
        assertNull(ErrorDetail.crumbsProblem(org.json.JSONArray("""[{"t":-5,"k":"screen","n":"/solo"}]""")))
        assertTrue(ErrorDetail.crumbsProblem(org.json.JSONArray("""[{"t":5,"k":"screen","n":"/solo"}]"""))!!.contains("before the error"))
        assertTrue(ErrorDetail.crumbsProblem(org.json.JSONArray("""[{"t":-5,"k":"typed","n":"x"}]"""))!!.contains("`k`"))
        assertTrue(ErrorDetail.crumbsProblem(org.json.JSONArray("""[{"t":-5,"k":"tap","n":"Gerda Fjord"}]"""))!!.contains("token"))
        val many = org.json.JSONArray().apply { repeat(ErrorDetail.CRUMBS + 1) { put(JSONObject("""{"t":0,"k":"page","n":"online"}""")) } }
        assertTrue(ErrorDetail.crumbsProblem(many)!!.contains("at most"))
    }

    @Test fun theCrumbsAreTheLastOnesOldestFirstNeverACodeShapedOrTypedWord() {
        var now = 1000L
        val c = Crumbs({ now }, max = 3)
        c.add("screen", "/home")
        now = 2000
        c.add("tap", "Gerda Fjord") // not a token: dropped
        c.add("tap", "pitch-7k3m9p2q") // shaped like a pitch code: dropped
        c.add("net", "open")
        now = 2500
        c.add("tap", "solo-start")
        c.add("play", "throw")
        assertEquals("""[{"t":-1000,"k":"net","n":"open"},{"t":-500,"k":"tap","n":"solo-start"},{"t":-500,"k":"play","n":"throw"}]""",
            c.read(3000).toString().let { org.json.JSONArray(it) }.let { a -> List(a.length()) { a.getJSONObject(it) } }
                .joinToString(",", "[", "]") { """{"t":${it.getLong("t")},"k":"${it.getString("k")}","n":"${it.getString("n")}"}""" })
        assertEquals("open", c.conn)
        assertEquals("/home", c.screen)
    }

    @Test fun theGameSaysItsMoment() {
        val d = ErrorDetail.gameDetail(matchTrail(), "3.2.0", "aim", JSONObject("""{"kind":"throw","side":"A"}"""),
            mapOf("cpuSpeed" to 2, "throwLevel" to "standard", "typed" to "Gerda Fjord"))
        val c = d.getJSONObject("context")
        assertEquals("aim", c.getString("phase"))
        assertEquals("throw", c.getString("need"))
        assertEquals("A", c.getString("side"))
        assertEquals(3, c.getInt("turn"))
        assertEquals(3, c.getInt("actions"))
        assertEquals("beach", c.getString("scene"))
        assertEquals("club", c.getString("level"))
        val settings = c.getJSONObject("settings")
        assertEquals("hand", settings.getString("raising"))
        assertEquals(2, settings.getInt("cpuSpeed"))
        assertFalse(settings.has("typed"))
        assertNull(ErrorDetail.contextProblem(c))
        assertEquals("match", d.getJSONObject("game").getString("kind"))
        // practice: its options and steps
        val practice = ErrorDetail.gameDetail(JSONObject("""{"kind":"practice","opts":{"scene":"snow","mode":"practice"},"ops":[{"type":"throw"}]}"""),
            "3.2.0", "aim", null)
        assertEquals("snow", practice.getJSONObject("context").getString("scene"))
        assertEquals("pro", ErrorDetail.gameDetail(JSONObject("""{"kind":"practice","opts":{}}"""), null, null, null, level = "pro")
            .getJSONObject("context").getString("level"))
        assertNull(ErrorDetail.gameProblem(practice.getJSONObject("game")))
    }

    @Test fun theReporterSendsVersion2AndCutsTheGameThenTheCrumbsToFit() {
        val crumbs = Crumbs()
        Crumbs.shared = crumbs
        crumbs.add("screen", "/solo")
        crumbs.add("tap", "play")
        val sent = mutableListOf<JSONObject>()
        val r = reporter(sent = sent).apply {
            detail = { crumbs.detail(JSONObject("""{"since":5000,"hidden":false,"device":"phone","nickname":"Gerda"}"""),
                ErrorDetail.gameDetail(matchTrail(), "3.2.0", "aim", JSONObject("""{"kind":"throw","side":"A"}"""))) }
        }
        assertTrue(r.report(IllegalStateException("boom")))
        val body = sent.single().getJSONObject("r")
        assertEquals(2, body.getInt("v"))
        val context = body.getJSONObject("context")
        assertEquals("/solo", context.getString("screen"))
        assertEquals("none", context.getString("conn"))
        assertEquals("throw", context.getString("need"))
        assertFalse("a field the api has not is left out", context.has("nickname"))
        assertNull(ErrorDetail.contextProblem(context))
        assertEquals(listOf("screen:/solo", "tap:play"), body.getJSONArray("crumbs").let { a -> List(a.length()) { a.getJSONObject(it).let { c -> "${c.getString("k")}:${c.getString("n")}" } } })
        assertNull(ErrorDetail.crumbsProblem(body.getJSONArray("crumbs")))
        assertNull(ErrorDetail.gameProblem(body.getJSONObject("game")))
        noNames(sent.single().toString())
        // over the limit: the game goes first, then the crumbs, then the stack
        val big = { n: Int -> JSONObject().put("context", JSONObject().put("since", 1))
            .put("crumbs", org.json.JSONArray().put(JSONObject("""{"t":0,"k":"page","n":"memory"}""")))
            .put("game", JSONObject().put("kind", "match").put("now", "x".repeat(n))) }
        val fits = ErrorReport.make("A", listOf("app/F.kt:1"), null, null, null, null, big(100))!!.body().getJSONObject("r")
        assertTrue(fits.has("game") && fits.has("crumbs") && fits.has("stack"))
        val over = ErrorReport.make("A", listOf("app/F.kt:1"), null, null, null, null, big(ErrorReport.REPORT_BYTES))!!.body()
        assertFalse(over.getJSONObject("r").has("game"))
        assertTrue(over.getJSONObject("r").has("crumbs"))
        assertTrue(over.toString().encodeToByteArray().size <= ErrorReport.REPORT_BYTES)
        // the game itself: practice drops its oldest steps
        val ops = org.json.JSONArray().apply { repeat(ErrorDetail.OPS) { put(JSONObject().put("type", "throw").put("pad", "x".repeat(200))) } }
        val fitted = ErrorDetail.fitGame(JSONObject().put("kind", "practice").put("ops", ops))!!
        assertTrue(fitted.getJSONArray("ops").length() < ErrorDetail.OPS)
        assertEquals("ops-size", fitted.getJSONArray("cut").getString(0))
        // a match too big: start and actions first, then now
        val huge = ErrorDetail.fitGame(JSONObject().put("kind", "match").put("start", "s".repeat(100_000))
            .put("actions", org.json.JSONArray()).put("now", "n".repeat(100_000)))!!
        assertFalse(huge.has("start") || huge.has("actions"))
        assertTrue(huge.has("now"))
        assertEquals("start-size", huge.getJSONArray("cut").getString(0))
        Crumbs.shared = Crumbs()
    }

    @Test fun aKeptCrashCarriesItsOwnDetailAndVersion1StaysAsItWas() {
        val sent = mutableListOf<JSONObject>()
        val r = reporter(sent = sent).apply { detail = { JSONObject().put("context", JSONObject().put("since", 9)) } }
        assertTrue(r.report("Crash X", emptyList(), kept = JSONObject().put("context", JSONObject().put("since", 7))))
        assertEquals(7, sent.single().getJSONObject("r").getJSONObject("context").getInt("since"))
        sent.clear()
        assertTrue(reporter(sent = sent).report("Plain", emptyList()))
        assertFalse(sent.single().getJSONObject("r").has("v"))
    }

    @Test fun quotesAsJavaScriptDoes() {
        assertEquals("\"a\\\"b\\\\c\\n\\u0001/é\"", ErrorDetail.quote("a\"b\\c\n\u0001/é"))
    }

    @Test fun aReportNamesTheMatchsTagsOnlyInTheirOneForm() {
        val tags = ErrorDetail.matchTags("#K7QM3RXT", "#2B9CDXYZ")
        assertEquals("#K7QM3RXT", tags.getString("pitchTag"))
        assertEquals("#2B9CDXYZ", tags.getString("gameTag"))
        assertEquals(0, ErrorDetail.matchTags("k7qm3rxt", "#K7QM3RXI").length())
        assertEquals(0, ErrorDetail.matchTags(null, "").length())
        // through the crumbs' detail, as the app sends them
        val extra = JSONObject().put("context", JSONObject().put("phase", "over").put("gameTag", "#2B9CDXYZ"))
        val context = Crumbs().detail(JSONObject(), extra).getJSONObject("context")
        assertEquals("#2B9CDXYZ", context.getString("gameTag"))
        assertNull(ErrorDetail.contextProblem(context))
    }
}
