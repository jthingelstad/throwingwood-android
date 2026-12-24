package com.throwingwood.desktop

import com.throwingwood.pitch.*
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.InetAddress
import kotlin.test.*

/**
 * The web's recorded api exchanges (contract/api-exchanges.json, the web's contract/README.md
 * "Api exchanges"), vendored by scripts/vendor.py, against this app.
 *
 * - Every route the main sources send (`send("path", "METHOD")`) is a recorded route with
 *   that method, and is in [CALLED]; every recorded route is in [CALLED] or [NOT_CALLED]
 *   with the reason, so a new route fails until it is handled.
 * - Every exchange of a called route is served from 127.0.0.1 and asked through the app's
 *   own [Transport]: a 2xx answer comes back as its body, any other status as a [Refusal]
 *   with its status and error code, a sign-in keeps the session and `signed-out`, a sign-out
 *   and an erased account drop it.
 * - Every answer that succeeds is decoded with what the app reads from it: its readers
 *   where it has them (GameLog, PitchList, PitchChips, Gifts, ApiReaders), and otherwise the
 *   fields its screens read, as [Shape]s.
 *
 * The recordings are production's: the session cookie is `__Host-tw_session`, Secure. A
 * loopback build reads it as `tw_session` (Transport, local endpoints), so the served
 * answers name it so; nothing else is changed.
 */
class ApiExchangesTest {
    private val file = JSONObject(javaClass.getResource("/api-exchanges.json")!!.readText())
    private fun JSONArray.records()=List(length()) { getJSONObject(it) }
    private val exchanges = file.getJSONArray("exchanges").records()
    private val routes = file.getJSONArray("routes").let { a -> (0 until a.length()).map { a.getString(it) } }.toSet()

    /** A field the app reads: `path` dotted, `[]` for each element of an array; `?` may be null or absent. */
    private class Shape(vararg val fields: String)

    private val ACCOUNT = arrayOf("account:O", "account.id:S", "account.tag:S", "account.email:S?", "account.newsletter:B?", "account.card:O?",
        "account.language:S?", "account.deviceLanguage:S?")
    private val EMOTES = arrayOf("owned:A", "fav:A", "prices:O", "balance:I", "used:O?")
    private val PITCH = arrayOf("pitch:O", "pitch.code:S", "pitch.tag:S?", "pitch.scene:S", "pitch.mode:S", "pitch.games:I",
        "pitch.pin:B", "pitch.mine:B", "pitch.quick:B?", "pitch.pinCode:S?", "pitch.followed:B?", "pitch.house:B?")

    /** Each route the app calls, with what it reads from a 2xx answer. */
    private val CALLED: Map<String, Shape> = mapOf(
        "DELETE /account" to Shape(),
        "DELETE /account/device" to Shape(),
        "DELETE /account/watch/{code}" to Shape(),
        "DELETE /pitch/{code}" to Shape(),
        "GET /modes" to Shape("engine:S","public:A","disabled:A","beta:A"),
        "GET /account" to Shape(*ACCOUNT),
        "GET /account/badges" to Shape("badges:A", "badges[].id:S", "badges[].level:S?", "levels:I?"),
        "GET /account/chips" to Shape("balance:I", "streak:I?", "today:O?", "recent:A", "preview:B?"),
        "GET /account/emotes" to Shape(*EMOTES),
        "GET /account/export" to Shape(),
        "GET /account/games" to Shape("games:A", "games[].tag:S?", "next:S?"),
        "GET /account/news" to Shape("news:A", "news[].id:S"),
        "GET /account/watch" to Shape("watching:A", "watching[].code:S", "watching[].auto:B?"),
        "GET /pitch/{code}" to Shape(*PITCH),
        "GET /pitch/{code}/players" to Shape("players:A", "players[].tag:S?", "players[].games:I", "total:I"),
        "GET /account/pitches" to Shape("pitches:A","pitches[].code:S","pitches[].scene:S",
            "pitches[].mode:S","pitches[].variant:S?","pitches[].name:S?"),
        "GET /pitches/list" to Shape("pitches:A", "pitches[].code:S?", "pitches[].scene:S", "pitches[].mode:S",
            "pitches[].house:B?", "pitches[].state:S?", "pitches[].free:I?", "next:S?"),
        "GET /places" to Shape("places:A"),
        "GET /replay" to Shape("sealed:B", "replay:O?"),
        "GET /tag/{tag}" to Shape("kind:S", "tag:S"),
        "POST /account/card-token" to Shape("card:S"),
        "POST /account/chips/match" to Shape("status:S", "amount:I?", "balance:I?", "preview:B?"),
        "POST /account/claim" to Shape(),
        "POST /account/create" to Shape(*ACCOUNT),
        "POST /account/emotes/buy" to Shape(*EMOTES),
        "POST /account/news/seen" to Shape(),
        "POST /account/signout" to Shape(),
        "POST /account/start" to Shape(),
        "POST /account/steam" to Shape(*ACCOUNT),
        "POST /account/steam/link" to Shape("linked:B"),
        "POST /account/steam/pair/cancel" to Shape("cancelled:B"),
        "POST /account/steam/pair/finish" to Shape("linked:B"),
        "POST /account/steam/pair/poll" to Shape(),
        "POST /account/steam/pair/start" to Shape("code:S", "poll:S", "expires:I", "every:I"),
        "POST /account/tv/confirm" to Shape(),
        "POST /account/use-here" to Shape(),
        "POST /account/verify" to Shape(),
        "POST /game" to Shape("tag:S?", "reward:O?"),
        "POST /pitch/{code}/open-again" to Shape(*PITCH),
        "POST /pitches" to Shape(*PITCH),
        "POST /report" to Shape(),
        "POST /share" to Shape("code:S?", "why:S?"),
        "PUT /account/card" to Shape(*ACCOUNT),
        "PUT /account/device" to Shape(),
        "PUT /account/emotes/fav" to Shape(*EMOTES),
        "PUT /account/language" to Shape(*ACCOUNT),
        "PUT /account/turn-notices" to Shape(*ACCOUNT,"account.turnNotices:B"),
        "PUT /account/newsletter" to Shape(*ACCOUNT),
        "PUT /account/watch/{code}" to Shape(),
        "PUT /pitch/{code}/scene" to Shape(*PITCH),
    )

    /** Each route the app does not call, and why. */
    private val NOT_CALLED: Map<String, String> = mapOf(
        "GET /health" to "the build an api runs, for the web's deploy check",
        "GET /account/link" to "the web's sign-in link page (`?t=` from the mailed link); the apps sign in with the code",
        "GET /account/sheet" to "a game's score sheet as text; the app has no score-sheet download",
        "GET /account/device/web-key" to "the web's push key; the app pushes through Firebase",
        "GET /pitch/{code}/place" to "a pitch's place, the web's map card; not in the app",
        "PUT /pitch/{code}/place" to "moving a pitch's place, the web's map card; not in the app",
        "GET /pitches/near" to "the web's map of pitches near a point; the app lists nearby pitches with pitches/list",
        "POST /account/tv" to "the Apple TV asks for a code; this app is never the TV",
        "POST /account/tv/poll" to "the Apple TV waits for its code; this app is never the TV",
        "POST /account/apple/cancel" to "Sign in with Apple: the Apple apps' and the web's",
        "POST /account/apple/challenge" to "Sign in with Apple: the Apple apps' and the web's",
        "POST /account/apple/create" to "Sign in with Apple: the Apple apps' and the web's",
        "POST /account/apple/link" to "Sign in with Apple: the Apple apps' and the web's",
        "POST /account/apple/notify" to "Apple's server notifications, from Apple only",
        "POST /account/apple/verify" to "Sign in with Apple: the Apple apps' and the web's",
        "POST /account/disconnect" to "unlinking Sign in with Apple, the Apple apps' and the web's",
        "POST /account/disconnect/check" to "unlinking Sign in with Apple, the Apple apps' and the web's",
        "POST /account/recovery/start" to "recovering an Apple-linked account by email, the web's",
        "POST /account/recovery/verify" to "recovering an Apple-linked account by email, the web's",
        "POST /account/steam/pair/approve" to "a phone approves a Steam pairing: the web's /steam/ page and the Apple app",
        "POST /push" to "the pitch server's signed pushes, never a client",
        "POST /reel" to "retired (API.md: it answers every call with an error)",
    )

    @Test fun everyRouteIsCalledOrListed() {
        assertEquals(1, file.getInt("schema"))
        assertEquals(emptySet(), CALLED.keys intersect NOT_CALLED.keys)
        assertEquals(emptySet(), (CALLED.keys + NOT_CALLED.keys) - routes, "listed here but not recorded")
        assertEquals(emptySet(), routes - CALLED.keys - NOT_CALLED.keys, "recorded but neither called nor listed: handle it")
        for (r in CALLED.keys) assertTrue(exchanges.any { it.str("route") == r && it.getJSONObject("response").getInt("status") in 200..299 },
            "no answer that succeeds for $r")
    }

    /** Every `send` in the main sources names a recorded route with its method, and one in [CALLED]. */
    @Test fun theSourcesSendOnlyRecordedRoutes() {
        val root = File(System.getProperty("user.dir")).parentFile
        val main = Regex("/src/(main|shared|commonMain|androidMain|desktopMain)/")
        val send = Regex("""\.send\(\s*"((?:\$\{[^}]*\}|[^"])+)"(?:\s*,\s*(?:if\s*\([^)]*\)\s*"([A-Z]+)"\s*else\s*"([A-Z]+)"|"([A-Z]+)"))?""")
        val sent = mutableMapOf<String, MutableSet<String>>()
        for (m in listOf("pitch", "ui", "desktop", "app")) File(root, m).walkTopDown()
            .filter { it.isFile && it.extension == "kt" && main.containsMatchIn(it.invariantSeparatorsPath) }.forEach { f ->
                for (hit in send.findAll(f.readText())) {
                    val path = hit.groupValues[1].substringBefore('?').split('/').let { parts ->
                        parts.mapIndexed { i, p -> if ('$' in p) (if (i > 0 && parts[i - 1] == "tag") "{tag}" else "{code}") else p }
                    }.joinToString("/")
                    val methods = listOf(hit.groupValues[2], hit.groupValues[3], hit.groupValues[4]).filter { it.isNotEmpty() }.ifEmpty { listOf("GET") }
                    for (method in methods) sent.getOrPut("$method /$path") { mutableSetOf() }.add(f.name)
                }
            }
        assertTrue(sent.size > 40, "the scan found too few calls: $sent")
        val unknown = sent.filterKeys { it !in routes }
        assertTrue(unknown.isEmpty(), "sent but not an api route (a wrong method or path): $unknown")
        val unlisted = sent.keys - CALLED.keys
        assertTrue(unlisted.isEmpty(), "sent but not in CALLED: $unlisted")
    }

    /** What the app's feedback says of its match is what the web's says. */
    @Test fun feedbackNamesTheModeAndItsGame() {
        fun sent(mode: KubbMode) = feedback(" One more race, please. ", "solo", mode, "4.1.0", "android", "da").getJSONObject("r")
        val web = exchanges.single { it.str("id") == "report-feedback-mode" }.getJSONObject("request").getJSONObject("body").getJSONObject("r")
        val race = sent(KubbMode.SPEED)
        for (key in web.keys()) assertEquals(web.get(key), race.get(key), key)
        assertEquals("many", sent(KubbMode.MANY).str("game"))
        assertEquals("da", race.str("language"))
        for ((mode, variant) in listOf(KubbMode.BASEBALL to "baseball", KubbMode.POWER to "power")) {
            assertEquals(variant, sent(mode).str("variant"))
            assertFalse(sent(mode).has("game"))
        }
        assertEquals(setOf("kind", "mode", "text", "engine", "client", "language"), sent(KubbMode.KUBB).keySet())
    }

    @Test fun everyExchangeOfACalledRoute() {
        val server = MockWebServer()
        var answer: MockResponse = MockResponse()
        var asked: RecordedRequest? = null
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse { asked = request; return answer }
        }
        server.start(InetAddress.getByName("127.0.0.1"), 0)
        val site = "http://127.0.0.1:${server.port}"
        val checked = mutableListOf<String>()
        try {
            for (e in exchanges.filter { it.str("route") in CALLED.keys }) {
                val route = e.str("route")
                val request = e.getJSONObject("request")
                val response = e.getJSONObject("response")
                val status = response.getInt("status")
                val body = response.opt("body")
                answer = MockResponse().setResponseCode(status).apply {
                    if (body != null) setHeader("content-type", "application/json").setBody(body.toString())
                    response.optJSONObject("headers")?.let { h ->
                        for (k in h.keys()) {
                            val values = h.get(k).let { v -> if (v is JSONArray) (0 until v.length()).map { v.getString(it) } else listOf(v.toString()) }
                            for (v in values) addHeader(k, if (k == "set-cookie") local(v) else v)
                        }
                    }
                }
                val vault = mutableMapOf<String, String?>()
                request.optJSONObject("headers")?.optString("cookie")?.takeIf { it.isNotBlank() }?.let { vault["account"] = local(it) }
                val api = Transport(Endpoints(site, site.replace("http", "ws"), site, true), object : Credentials {
                    override fun read(key: String) = vault[key]
                    override fun put(key: String, value: String?) { vault[key] = value }
                }, "4.0.0")
                val path = request.str("path").removePrefix("/api/") + (request.optJSONObject("query")?.let { q ->
                    "?" + q.keys().asSequence().sorted().joinToString("&") { "$it=" + java.net.URLEncoder.encode(q.get(it).toString(), "UTF-8") }
                } ?: "")
                val method = request.str("method")
                val sentBody = request.opt("body") as? JSONObject
                val where = "${e.str("id")} ($route $status)"
                val outcome = runCatching {
                    runBlocking {
                        if (route == "GET /replay") {
                            val q = request.getJSONObject("query")
                            // the app's own ask; a bad code or n is refused before it is sent
                            val code = q.str("pitch")
                            val n = q.optString("n").toIntOrNull()
                            if (!Transport.validCode(code) || (q.has("n") && n == null)) api.send(path, method, sentBody)
                            else api.replay(code, n)
                        } else api.send(path, method, sentBody)
                    }
                }
                assertEquals(method, asked!!.method, where)
                if (status in 200..299) {
                    val got = outcome.getOrElse { throw AssertionError("$where: the app refused an answer that succeeds: $it", it) }
                    if (body is JSONObject) assertEquals(body.toString(), got.toString(), where) else assertEquals("{}", got.toString(), where)
                    read(route, got, where)
                    if (route in setOf("POST /account/verify", "POST /account/steam", "POST /account/create") && got.has("account"))
                        assertTrue(api.signedIn && vault["account"]!!.startsWith("tw_session="), "$where: the sign-in keeps its session")
                    if (route in setOf("POST /account/signout", "DELETE /account"))
                        assertFalse(api.signedIn, "$where: signed out")
                } else {
                    val refusal = outcome.exceptionOrNull() as? Refusal ?: fail("$where: expected a refusal, got $outcome")
                    assertEquals(status, refusal.status, where)
                    assertEquals((body as JSONObject).str("error"), refusal.payload.str("error"), where)
                    if (status == 401 && body.str("error") == "signed-out") assertFalse(api.signedIn, "$where: signed-out drops the session")
                }
                checked += e.str("id")
            }
        } finally { server.shutdown() }
        assertTrue(checked.size > 100, "checked only ${checked.size}")
    }

    /** The production cookie as a loopback build keeps it. */
    private fun local(cookie: String) = cookie.replace("__Host-tw_session", "tw_session").replace("; Secure", "")

    /** What the app reads from route's 2xx answer [a]: its readers, then its screens' fields. */
    private fun read(route: String, a: JSONObject, where: String) {
        val problems = CALLED.getValue(route).fields.flatMap { check(a, it) }.toMutableList()
        when (route) {
            "GET /account/games" -> a.items("games").forEach { GameLog.rowWords(it); GameLog.pitchTitle(it) }
            "GET /account/news", "POST /account/news/seen" -> Gifts.of(a)
            "GET /account/chips" -> PitchChips.paymentFor(a, "xxxxxxxx", 1)
            "GET /pitches/list" -> a.items("pitches").forEach { PitchList.action(it) }
            "GET /replay" -> a.optJSONObject("replay")?.let { r ->
                if (!r.has("start") && !r.has("setup")) problems += "replay: neither start nor setup (Game.watch)"
            }
            "POST /account/steam/pair/poll" ->
                if (a.opt("waiting") != true && !Regex("#[23456789ABCDEFGHJKMNPQRSTVWXYZ]{8}").matches(a.optString("tag")))
                    problems += "neither waiting nor a tag (SteamPairing.poll)"
            "GET /tag/{tag}" -> {
                val kind = a.str("kind")
                val p = a.optJSONObject(kind) ?: return fail("$where: no $kind")
                when (kind) {
                    "player" -> {
                        problems += listOf("name:S", "king:S?", "country:S?", "city:O?", "city.name:S?", "withYou:I?",
                            "pitchList:A", "pitchList[].code:S", "badges:O?").flatMap { check(p, it) }
                        ApiReaders.earnedBadges(p).forEach { (id, level) ->
                            if (id.isBlank() || level !in 1..3) problems += "player.badges: $id level $level"
                        }
                        if (p.optJSONObject("badges")?.length() ?: 0 > 0 && ApiReaders.earnedBadges(p).isEmpty())
                            problems += "player.badges: none read"
                    }
                    "game" -> problems += listOf("players:A", "players[].side:S", "players[].tag:S?", "pitch:O?").flatMap { check(p, it) } +
                        check(a, "replay:O?")
                    "pitch" -> problems += listOf("code:S", "scene:S", "mode:S", "games:I").flatMap { check(p, it) }
                    else -> problems += "kind $kind"
                }
            }
        }
        assertTrue(problems.isEmpty(), "$where: $problems")
    }

    /** The problems with [field] (`path:T`, T one of S I B O A, `?` optional) in [o]. */
    private fun check(o: JSONObject, field: String): List<String> {
        val (path, type) = field.split(':')
        val optional = type.endsWith('?')
        fun ok(v: Any?) = when (type.trimEnd('?')) {
            "S" -> v is String; "I" -> v is Int || v is Long; "B" -> v is Boolean
            "O" -> v is JSONObject; "A" -> v is JSONArray; else -> error(type)
        }
        fun walk(at: Any?, parts: List<String>, seen: String): List<String> {
            if (parts.isEmpty()) return if (at == null || at == JSONObject.NULL) (if (optional) emptyList() else listOf("$seen missing"))
                else if (ok(at)) emptyList() else listOf("$seen is ${at::class.simpleName}, the app reads $type")
            val head = parts.first()
            val obj = at as? JSONObject ?: return if (optional || at == null || at == JSONObject.NULL) emptyList() else listOf("$seen is not an object")
            return if (head.endsWith("[]")) {
                val key = head.removeSuffix("[]")
                val arr = obj.opt(key) as? JSONArray ?: return emptyList()
                (0 until arr.length()).flatMap { walk(arr.get(it), parts.drop(1), "$seen$key[$it].") }
            } else walk(obj.opt(head), parts.drop(1), "$seen$head".let { if (parts.size > 1) "$it." else it })
        }
        return walk(o, path.split('.'), "")
    }

    private fun JSONObject.str(k: String) = optString(k)
    private fun JSONObject.items(k: String) = optJSONArray(k)?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }.orEmpty()
}
