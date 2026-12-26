package com.throwingwood.app

import androidx.compose.runtime.*
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.throwingwood.engine.*
import com.throwingwood.pitch.*
import com.throwingwood.renderer.*
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** How long a resignation waits for the board to be still and the pitch to listen. */
private const val RESIGN_WAIT_MS=15_000L

/**
 * The game's platform-neutral state and logic, one copy for Android and the desktop. Each
 * platform's `Game` extends it and gives it what only that platform has: the engines it
 * carries, a coroutine scope that ends with the game, the drawing surface and the catalog
 * store. Behaviour that must match on both platforms lives here, with JVM tests in
 * desktop/src/test (CoreTest).
 */
abstract class GameCore(
    /** Every engine this build carries (docs/ENGINES.md); each its own Lua state, an older one made when a match needs it. */
    val engines:EngineCatalog,
    protected val scope:CoroutineScope,
) {
    /** The newest engine: new solo, practice and local matches, the lobby's reducers. */
    val engine=engines.engine()
    val session=Session(engine)
    /** Power Kubb's meter while its match is on the screen, and whether the pause menu asked for its moves. */
    var meter by mutableStateOf<PowerMeter?>(null)
    var meterAsked=false
    /** How high a replay's controls stand from the foot of the screen, for Power's meters over them. */
    var replayFoot by mutableStateOf(0.dp)
    /** Closes a card open over the board, or null: Back closes it before it opens the menu. */
    var closeCard:(()->Unit)?=null
    val scenes:List<JSONObject> = engine.call("scenes").items("scenes")
    /** The board plays and draws from [e]: the newest, or a pitch's, kept match's or replay's own. */
    fun useEngine(e:Engine) { session.use(e); drawWith(e) }
    /** The platform's drawing follows the board's engine. */
    protected abstract fun drawWith(e:Engine)

    abstract var page:Page
    /** What the Make your pitch card holds. */
    var draft by mutableStateOf(PitchDraft("day"))
    abstract val signed:Boolean
    /** The account itself has answered, not only what was kept of it. */
    open val accountHeard get()=signed
    /** Asks for an account that could not be read when the app opened. */
    open fun findAccount() {}
    /** Whether a new pitch, match or rematch of [mode] may be made with others. */
    open fun modeAccess(mode:KubbMode)=false
    val baseballAccess get()=modeAccess(KubbMode.BASEBALL)
    /** The pitch this device is in, or null. */
    var pitch by mutableStateOf<Pitch?>(null)
        protected set
    /** The player's name on a pitch. */
    abstract val name:String
    /** The signed-in player's saved card, empty until there is one. */
    abstract val card:JSONObject
    abstract fun push(next:Page)
    /** What waits for the card (Page.EDIT): saving goes on with it, leaving the page drops it. */
    internal var afterCard:(()->Unit)?=null
    /** A mode's pitch takes a player by their card, so a new player makes one on the way in, as
     *  at the web's door (its src/modes/door.js). */
    internal fun withCard(go:()->Unit) {
        if(!signed || card.length()>0) { go();return }
        push(Page.EDIT)
        afterCard=go
    }
    var revision by mutableIntStateOf(0)
    /** The right end and the foot of the header's row on the board, px: SKIP and a wide pitch's verdict keep off it. */
    /** What the player asked for while the others still race: done once the race is over. */
    internal var raceAfter by mutableStateOf<(()->Unit)?>(null)
    var strip by mutableStateOf(androidx.compose.ui.unit.IntSize.Zero)
    /** Where practice's buttons begin in a wide header, px. */
    var tray by mutableIntStateOf(Int.MAX_VALUE)
    var busy by mutableStateOf(false)
    var error by mutableStateOf("")
    var toast by mutableStateOf("")
    /** The Shop refused a purchase because another device is in use, until USE HERE or a purchase that went through. */
    var shopElsewhere by mutableStateOf(false)
        internal set
    var selected by mutableStateOf(obj())
    /** A small card over the page it was opened on (Shell.kt). */
    var over by mutableStateOf<Over?>(null)
    /** The throw picked for the next Backyard match alone; the kept one stays as it is. */
    var gameThrow by mutableStateOf<String?>(null)
    /** The Backyard as the next match is played in it. */
    internal val yard get()=backyard.copy(level=gameThrow ?: backyard.level)
    /** The bar's tab last stood on (Shell.kt). */
    internal var lastTab by mutableStateOf(Page.PLAY)
    /** The api's lists of each mode's games, by the mode Home names. */
    val modeOnline=mutableStateMapOf<String,ModeOnline>()
    /** The emotes bought since the app opened: the Locker marks them NEW. */
    var freshEmotes by mutableStateOf(setOf<String>())
    /** The favorites are being saved (Locker.kt). */
    internal var starring=false
    /** The account's games, and its pitches once the You page asked for them. */
    var games by mutableStateOf(obj())
    /** The list of pitches on the Pitches tab. */
    var pitches by mutableStateOf(obj())
    /** The pitch opened from it. */
    var detail by mutableStateOf(obj())
    /** The scene of the pitch being joined, until the pitch itself has said. */
    val lobbyFallback get()=if(detail.str("code")==pitch?.code)detail.str("scene","day") else "day"
    /** The pitch cards open now (PitchCard.kt), and what the Pitches tab is looking for. */
    internal val pitchCards=PitchCards()
    internal val pitchSearch=Finding()
    var yourPitches by mutableStateOf<List<JSONObject>?>(null)
    /** The signed-in account as the api gives it, or empty. */
    abstract val me:JSONObject
    /** The emote picker's page turn while it shows (Page Up and Down, LB and RB). */
    var pickTurn:((Boolean)->Boolean)?=null

    // Remote settings (the web's versions.json, docs/VERSIONS.md)
    var versions by mutableStateOf(obj())
        protected set
    /** Read versions.json again after an opening with no signal: until then nobody can sign in. */
    protected open fun readSettings()=Unit
    fun settingsIfMissing() {if(versions.length()==0)readSettings()}
    /** A social switch: on only for a JSON true (ReleaseSettings.social). */
    open fun enabled(key:String)=ReleaseSettings.social(versions,key)
    /** versions.json's `features` switch for a riskier way in: off hides it, never stops what is under way. */
    fun feature(key:String)=ReleaseSettings.feature(versions,key)

    // The catalogs: emotes, their sounds and the badges
    var lists by mutableStateOf(Catalogs())
    /** Where the catalogs come from, or null where this build has no site to ask. */
    protected abstract val store:CatalogStore?
    /** The site's badge pictures kept here, or null where this build has no site to ask. */
    open val badgeArt:BadgeArt? get()=null
    fun refreshLists() {
        val from=store ?: return
        scope.launch { lists=from.refresh() }
    }

    // Emotes (the web's docs/EMOTES.md)
    var emotes by mutableStateOf(obj())
    var bubble by mutableStateOf<Bubble?>(null)
    private var bubbleJob:Job?=null
    protected var botJob:Job?=null
    /** Stops a bot's emote waiting to show and the bubble on screen. */
    protected fun quietEmotes() { botJob?.cancel(); bubbleJob?.cancel(); bubble=null }

    val showEmotes get()=MatchEnd.showEmotes(signed,enabled("emotes"),session.mode==Session.Mode.REPLAY)
    /** An emote this player sends: one they own or a favorite, to the pitch or, alone, to the board. */
    fun sendEmote(id:String) {
        if(signed && (id in owned || id in favorites)) {
            react(id,pitch,::showEmote)
            if(pitch?.let { it.watching || it.observer } != true)session.banterAnswer(id,session.viewerSide)?.let(::botEmote)
        }
    }
    /** An emote at [role]'s place: one the catalog lacks waits for a refresh, and shows only if the match is the same. */
    fun showEmote(id:String,role:String="you",member:String="") {
        if(!lists.has(id)) {
            val from=store ?: return
            val r=pitch
            val match=r?.n
            scope.launch {
                lists=from.refresh(id)
                if(pitch===r && match==r?.n && lists.has(id))display(id,role,member)
            }
        } else {
            display(id,role,member)
            if(soundIndex.str("catalogRevision")!=catalog.str("catalogRevision"))refreshLists()
        }
    }
    private fun display(id:String,role:String,member:String) {
        if(known.none { it.str("id")==id }) return
        val name=pitch?.members?.objects()?.find { it.str("id")==member }?.child("me")?.str("name").orEmpty()
        show(Bubble(id,role,member,name))
    }
    private fun show(b:Bubble) {
        bubbleJob?.cancel()
        bubble=b
        bubbleJob=scope.launch { delay(BUBBLE_MS); bubble=null }
    }
    /**
     * A bot's emote (the web's docs/EMOTES.md "Bots"): after the engine's delay, at the bot's
     * place with its name, unless a throw is playing by then. Shown whether signed in or not;
     * never sent or counted.
     */
    fun botEmote(e:JSONObject) {
        val id=e.str("id")
        if(id.isEmpty() || !enabled("emotes")) return
        botJob?.cancel()
        val asked=session.matchKey()
        botJob=scope.launch {
            delay(e.optLong("delay").coerceAtLeast(0))
            if(session.matchKey()!=asked) return@launch
            if(session.busy || onScreen!=Page.BOARD && onScreen!=Page.END) return@launch
            if(!lists.has(id) || known.none { it.str("id")==id }) return@launch
            show(Bubble(id,session.botRole(e),"",e.str("name")))
        }
    }

    /** The throw's controls stand at the left. */
    open val leftHanded get()=false
    /** The page under this one, or under the account card on it; null at the bottom. */
    open val under:Page? get()=null
    /** What is on the screen: the emote tray lies over the pitch or the end card, which goes on under it, and an account card over any page. */
    val onScreen get()=if(page==Page.PICK || page in accountPages)under ?: page else page

    // The player's choices for solo play
    var backyard by mutableStateOf(Backyard())
    /** What the host last chose in a pitch's options: a new pitch starts with them. */
    var pitchOptions=emptyMap<String,String>()

    // The account and its rewards (the web's backend/api/API.md "Badges")
    abstract val api:Transport
    /** False in a build with no site, which has no [api] either. */
    open val hasApi get()=true
    /** The signed-in account's id, or "" signed out. */
    abstract val accountId:String
    val language=LanguagePreference(scope,{ body ->
        check(body.str("account")==accountId && api.signedIn)
        api.send("account/language","PUT",body).getJSONObject("account")
    },::requestEnded)

    /** Picking up a preference set elsewhere must not restart login or replace player data. */
    internal suspend fun refreshLanguage() {
        if(!signed || !api.signedIn || language.saving)return
        val read=language.beginRead()
        val id=accountId
        try {
            val account=api.send("account").getJSONObject("account")
            if(id==accountId && account.str("id")==id)language.load(account,read)
        } catch(e:CancellationException) { throw e }
        catch(e:Exception) { if(id==accountId)requestEnded(e) }
    }

    var chips by mutableStateOf(obj())
    var badges by mutableStateOf(obj())
    var prize by mutableStateOf(obj())
    protected val matchEnd=MatchEnd()
    /** The badge levels the match just finished earned, for its end card (BadgeGains). */
    var newBadges by mutableStateOf(emptyList<BadgeGains.Gain>())
        private set
    private var badgeMatch=0
    /** What this device has counted since the account was read: the api's list may not have it yet. */
    private var counted=emptyMap<String,BadgeGains.Had>()
    /** Another match, or none: the last one's levels go. */
    protected fun clearNewBadges() { badgeMatch++;newBadges=emptyList() }
    /** Works out what a finished Kubb match earned. Nothing is claimed as new before the account's badges are read. */
    private fun earnBadges(engine:String,match:JSONObject,where:String,side:String?=null,seat:Int=0) {
        clearNewBadges()
        if(!signed || !enabled("badges") || !badges.has("badges") || !canTrackHand())return
        val mine=badgeMatch
        val owner=accountId
        val known=BadgeGains.more(BadgeGains.known(badges),counted)
        val date=java.time.LocalDate.now(java.time.ZoneOffset.UTC).toString()
        scope.launch {
            val found=try {
                withContext(Dispatchers.Default) { engines.spare(engine).use { BadgeGains.of(it,match,where,date,known,side,seat) } }
            } catch(e:CancellationException) { throw e } catch(e:Exception) { report(e);null } ?: return@launch
            if(owner!=accountId)return@launch
            counted=BadgeGains.more(counted,found.after)
            if(mine==badgeMatch)newBadges=found.gains
        }
    }
    private var rewardsJob:Job?=null
    /**
     * After every account request: [failure] is what went wrong, or null. The platform
     * drops the account when the api no longer knows the session.
     */
    protected abstract fun requestEnded(failure:Exception?)
    /** Before the rewards load (the desktop reads versions.json again then). */
    protected open suspend fun beforeRewards() {}
    /** True while the account this was asked for is still the one in use (the desktop's account generation). */
    protected open fun sameAccount():()->Boolean = { true }
    /** Signed out or another account: nothing the last one loaded stays. */
    protected fun forgetRewards() {
        matchEnd.clear()
        clearNewBadges();counted=emptyMap()
        rewardsJob?.cancel()
        chips=obj(); badges=obj(); emotes=obj(); prize=obj()
        games=obj(); yourPitches=null; modeOnline.clear(); freshEmotes=emptySet(); over=null
        gifts=emptyList(); giftBalance=null; giftAsks.forget()
    }
    /** A link can arrive before the account has answered: signed in here, it is waited for a moment.
     *  False when it is still not known, which is not the same as signed out. */
    internal suspend fun accountKnown():Boolean {
        withTimeoutOrNull(ACCOUNT_WAIT_MS) { while(api.signedIn && !accountHeard)delay(50) }
        return signed || !api.signedIn
    }
    private suspend fun account(work:suspend ()->Unit) {
        var failure:Exception?=null
        try { work() }
        catch(e:CancellationException) { throw e }
        catch(e:Exception) { failure=e }
        finally { requestEnded(failure) }
    }
    /** The balance and Kubb's day, with every mode's day (`modes`) and payments (`payments`):
     *  from an api older than 4.0, which refuses to say those, Kubb's alone. */
    internal suspend fun readChips():JSONObject=try { api.send("account/chips?variant=any") }
        catch(e:Refusal) { if(e.status==400)api.send("account/chips") else throw e }
    /** The chips, badges and emotes (the emotes behind their own switch); the newest ask wins. */
    fun loadRewards() {
        if(!signed) return
        rewardsJob?.cancel()
        rewardsJob=scope.launch {
            beforeRewards()
            if(!enabled("badges")) return@launch
            var heard=0
            coroutineScope {
                launch { account { chips=readChips();heard++ } }
                launch { account { badges=api.send("account/badges");heard++ } }
                if(enabled("emotes"))launch { account { emotes=api.send("account/emotes");heard++ } } else heard++
            }
            if(heard==3)keepRewards()
        }
    }
    /** Where the last chips, badges and emotes stay, for a start with no signal (the web's kept answers). */
    protected open val keptRewards:Checkpoints?=null
    private suspend fun keepRewards() {
        val file=keptRewards ?: return
        val whose=accountId
        val now=obj("account" to whose,"at" to System.currentTimeMillis(),"chips" to chips,"badges" to badges,"emotes" to emotes).toString()
        withContext(Dispatchers.IO) {runCatching {file.save(JSONObject(now))}}
        // signed out while it was written
        if(accountId!=whose)forgetKept()
    }
    protected fun forgetKept() {runCatching {keptRewards?.clear()}}
    /** The same player's from the last day; loadRewards replaces them. */
    protected fun showKept() {
        val kept=runCatching {keptRewards?.takeIf {it.exists}?.read()}.getOrNull() ?: return
        if(!signed || kept.str("account")!=accountId || System.currentTimeMillis()-kept.optLong("at") !in 0..KEPT_MS)return
        chips=kept.child("chips");badges=kept.child("badges");emotes=kept.child("emotes")
    }

    // Gifts (API.md "The gift screen")
    private var gifts by mutableStateOf<List<JSONObject>>(emptyList())
    var giftBalance by mutableStateOf<Int?>(null)
        private set
    private val giftAsks=GiftAsks { awakeMs() }
    /** Milliseconds that go on while the device sleeps. */
    protected open fun awakeMs()=System.nanoTime()/1_000_000
    /** The Locker over the home, as each platform opens it. */
    protected open fun openLocker()=push(Page.LOCKER)
    /** Asks for gifts not yet seen (it pays any that are due), signed in: as the account is
     *  heard, and when the player comes back to the app or the home ([GiftAsks]). Not while a
     *  card waits or shows. A failed call shows nothing and never holds up the home. */
    protected fun loadNews() {
        if(!signed) return
        if(Gifts.needsCatalog(gifts)) refreshLists()
        val whose=accountId
        if(giftView()!=null || !giftAsks.begin(whose)) return
        val same=sameAccount()
        scope.launch {
            var answered=false
            try {
                account {
                    beforeRewards()
                    if(!enabled("badges")) return@account
                    val answer=api.send("account/news")
                    answered=true
                    if(accountId!=whose || !same()) return@account
                    val list=Gifts.of(answer)
                    giftBalance=if(answer.opt("balance") is Number) answer.optInt("balance") else null
                    gifts=list
                    if(list.isEmpty()) return@account
                    if(Gifts.needsCatalog(list)) refreshLists()
                    loadRewards()
                }
            } finally { giftAsks.end(whose,answered) }
        }
    }
    /** What the gift card shows now, or null. A gift with an emote waits for the catalog. */
    fun giftView()=Gifts.view(gifts,catalog.has("emotes"),{ id-> known.any { it.str("id")==id } },
        shop=enabled("emotes") && (enabled("chips") || chips.optBoolean("preview")),locker=enabled("emotes"))
    /** Either button or back: every gift the card showed is seen, on every device. */
    fun giftChosen(view:Gifts.View,go:Gifts.Go?) {
        // one held back for its emote stays, to show when it can
        gifts=gifts.filterNot { it.str("id") in view.ids }
        scope.launch { account { api.send("account/news/seen","POST",obj("ids" to JSONArray(view.ids))) } }
        when(go) {
            Gifts.Go.SHOP -> { openLocker(); push(Page.SHOP) }
            Gifts.Go.LOCKER -> {
                // the Locker with the emote's own card open: it plays, owned; back closes it.
                // It stars nothing: every player starts with the free eight as the favorites.
                val id=view.items.first().emote ?: return
                openLocker()
                scope.launch { account {
                    emotes=api.send("account/emotes")
                    if(page==Page.LOCKER) known.find { it.str("id")==id }?.let(::offerEmote)
                } }
            }
            else -> Unit
        }
    }
    /**
     * A pitch match is paid when the api verifies it, after the end card is up: ask
     * account/chips for the payment naming this pitch and match (PitchChips) and show it on
     * the card, then load the badges, which the same verification counted. Signed in, a seat.
     */
    protected fun pitchPayment(r:Pitch,arrived:Boolean=false) {
        // Modes have a separate ledger. Never look up a Baseball result as a Kubb reward.
        if(r.modePitch || !signed || !enabled("badges") || r.observer || r.playingSide==null) return
        val n=r.n
        val owner=accountId
        val made=r.paymentMade
        val current=matchEnd.begin(r,n,owner,made) ?: return
        // one already over when it was opened was counted before
        if(!arrived)r.playingSide?.let { side->
            val seat=r.match.child("players").items(side).indexOfFirst { it.str("id")==r.you }+1
            val since=session.trail()?.optJSONArray("actions") ?: JSONArray()
            if(seat>0)earnBadges(session.engine.version,r.played(since),"pitch",side,seat)
        }
        val same=sameAccount()
        val still={ current() && same() && r.paymentMade==made && owner==accountId && pitch===r && r.n==n &&
            !r.elsewhere && session.mode==Session.Mode.ONLINE }
        scope.launch {
            account {
                val found=PitchChips.lookup(api,owner,r.code,made,n,still)
                if(!still()) return@account
                found?.let { (paid,answer)->
                    prize=paid.put("preview",answer.optBoolean("preview"))
                    if (made==null) chips=answer
                }
                loadRewards()
            }
        }
    }

    // Solo matches: the kept game and the finished ones waiting for the api
    protected abstract val checkpoints:Checkpoints
    protected abstract val results:ResultQueue
    /** The `client` a finished solo match names (the api's `game`). */
    protected abstract val client:String
    private var legacySave by mutableStateOf(false)
    var saveExists:Boolean
        get()=legacySave || localGames?.saved(KubbMode.KUBB)==true
        set(value) {legacySave=value}
    internal var localGames:LocalGames?=null
        private set
    /** A signed-in player with a card who has played before: Home says "Back for more", as the web. */
    val returning get()=card.has("name") && localGames?.progress?.returning==true
    private var publicRead=0
    fun refreshModes() {
        val modes=localGames?.public ?: return
        // a new player may have played on another device meanwhile
        if(finding?.isActive!=true)gamesOf=""
        findGames()
        val number=++publicRead
        scope.launch {
            try {
                val data=api.send("modes")
                if(number==publicRead)modes.update(data)
            } catch(e:CancellationException) { throw e }
            catch(_:Exception) { /* What the last good answer paused stays paused, and nothing else is hidden. */ }
        }
    }
    /** The kept match is on an engine this build no longer carries: it is dropped and the player told
     *  once, so the next PLAY starts a new one (the iPhone's `resumeKept`). */
    protected fun droppedOld(kept:JSONObject):Boolean {
        val minor=EngineCatalog.majorMinor(kept.str("engine")) ?: return false
        if(minor in engines.carries)return false
        checkpoints.clear();saveExists=false
        error=if(kept.optBoolean("done"))EngineWords.OLD_REPLAY else EngineWords.OLD_SAVE
        return true
    }
    /** A throw of the player's in the game kept from before 4.0. */
    protected fun threwBefore()=checkpoints.exists && runCatching {checkpoints.read()}.getOrNull()
        ?.items("log").orEmpty().map {it.child("a")}.any {it.str("type")=="throw" && !it.optBoolean("cpu")}
    private var gamesOf=""
    private var finding:Job?=null
    /** Somebody signed in on a new device has played before: their games say so, once an account.
     *  Kubb's list holds no mode's matches (API.md "Its matches"), so each is asked until one has some. */
    protected fun findGames() {
        val progress=localGames?.progress ?: return
        val owner=accountId
        if(progress.returning || !signed || owner.isBlank() || gamesOf==owner)return
        gamesOf=owner
        finding=scope.launch {
            try {
                for(id in KubbMode.entries.map {it.variant}.distinct()) {
                    val games=api.send("account/games"+id?.let {"?variant=$it"}.orEmpty()).items("games")
                    if(accountId!=owner || progress.returning)return@launch
                    if(games.isNotEmpty())return@launch progress.played()
                }
            } catch(e:CancellationException) { throw e }
            catch(_:Exception) { if(gamesOf==owner)gamesOf="" }
        }
    }
    // Legacy Kid pitches count nothing toward hand milestones or hit bins.
    internal fun canTrackHand()=pitch?.computerLevel!="kid" && session.computer!="kid"
    /** A guest's games of today, for Your games. */
    var guestGames:GuestGames?=null
        private set
    protected fun loadCheckpoints(root:File) {
        guestGames=GuestGames(root)
        if(engines.newest==Supported.NEWEST) {
            localGames=LocalGames(root,counts::add,::canTrackHand){gameOwner}
            session.releasedBaton={hit-> localGames?.progress?.released(hit)}
            session.letDown={if(canTrackHand())counts.add(Counts.Event.LET_DOWN)}
        }
        claimGames()
        saveExists=checkpoints.exists
    }
    /** Whose a game started now is: [accountId], also before the account is first heard from. */
    val gameOwner get()=accountId.ifEmpty { if(hasApi)api.games else "" }
    /** The account of this session was heard from: what was played before that is theirs. A write
     *  that fails (a full disk) keeps the name they wait under, and the next time goes on from there. */
    private fun claimGames() {
        if(!hasApi)return
        val from=api.unheard
        val owner=api.owner
        if(from.isEmpty() || owner.isEmpty())return
        try {
            localGames?.claim(from,owner)
            if(checkpoints.exists)runCatching {checkpoints.read()}.getOrNull()?.takeIf {it.str("owner")==from}
                ?.let {checkpoints.save(it.put("owner",owner))}
            for(uuid in results.recent())results.read(uuid)?.takeIf {it.str("owner")==from}?.let {results.add(uuid,it.put("owner",owner))}
        } catch(e:Exception) { report(e);return }
        if(session.track.str("owner")==from)session.track.put("owner",owner)
        api.claimed()
    }
    /** The solo match the api kept (`game`'s `{ ok, tag }`): its uuid and its tag, for an error report. */
    @Volatile protected var keptGame:Pair<String,String>?=null
    private val submitting=mutableStateMapOf<String,Boolean>()
    internal fun sending(uuid:String)=uuid in submitting
    fun queued(uuid:String)=results.contains(uuid)
    /** The session's `save`: a match in play is kept; a finished one is queued for the api once. */
    protected fun saveSolo(t:JSONObject) {
        val staged=localGames?.takeIf {session.engine.minor==Supported.NEWEST}
        // the few words its mode's Games lists it by, in the language it was played in
        if(session.variant.has("id"))t.put("brief",modeBrief(session.variant,
            if(session.kind=="over")session.need.child("winner").str("winner") else null,phrases,Messages(language.effective)))
            .put("rivals",(session.variant.child("lanes").length()-1).coerceAtLeast(1))
        if(!t.has("uuid")) t.put("uuid",UUID.randomUUID().toString()).put("level",backyard.level).put("owner",gameOwner)
        if(staged!=null) {
            if(!t.optBoolean("done")) {
                staged.save(t,session.stroke.level)
                saveExists=checkpoints.exists
                return
            }
        } else if (!t.optBoolean("done")) {
            checkpoints.save(t); saveExists=true
            return
        }
        if(t.optBoolean("submitted")) return
        t.put("submitted",true)
        // with the last snapshot as `final` when it lines up and fits, so the api pays at once
        val g=SoloGame.message(t,t.str("engine").ifEmpty { engine.version },client)
        // the checkpoint goes only once the result is safely queued: a failed write (a full
        // disk) keeps the match to be queued again, so the finished match is never lost
        val entry=obj("owner" to t.str("owner"),"g" to g)
        if(staged==null || staged.target?.mode==KubbMode.KUBB)
            earnBadges(t.str("engine"),obj("start" to t.str("start"),"h0" to t.str("h0").ifEmpty { null },
                "log" to JSONArray(t.optJSONArray("log")?.objects().orEmpty())),"device")
        staged?.target?.mode?.takeIf {it!=KubbMode.KUBB}?.let {entry.put("mode",it.name)}
        // a guest's waits for whoever signs in here; one too long to send could never be theirs
        if(t.str("owner").isNotEmpty() || SoloGame.fits(g))try { results.add(t.str("uuid"),entry) }
        catch(e:Exception) { t.remove("submitted"); throw e }
        if(t.str("owner").isEmpty() && guestHere && (staged==null || staged.target?.mode==KubbMode.KUBB)) {
            val winner=session.need.child("winner").str("winner")
            guestGames?.keep(obj("kind" to "device","uuid" to t.str("uuid"),"scene" to t.str("scene",backyard.scene),
                "vs" to JSONArray(backyard.b.map(phrases::bot)),"with" to JSONArray(backyard.a.map(phrases::bot)))
                .also {if(winner=="A" || winner=="B")it.put("won",winner=="A")})
        }
        if(staged==null)checkpoints.clear() else staged.save(t,session.stroke.level)
        saveExists=checkpoints.exists
        retryResults()
    }
    /**
     * Sends the waiting results this account owns, newest first. A result finished signed
     * out belongs to the first account that signs in here; others wait for their own.
     */
    protected fun retryResults() {
        claimGames()
        val owner=accountId
        if(owner.isNotEmpty())guestGames?.clear()
        for(uuid in results.recent()) {
            if(uuid in submitting) continue
            if(owner.isEmpty()) continue
            val entry=results.read(uuid) ?: continue
            if(entry.str("owner").isEmpty()) {
                runCatching { results.add(uuid,entry.put("owner",owner)) }
                KubbMode.entries.find {it.name==entry.str("mode")}?.let {localGames?.adopt(it,owner,uuid)}
                if(session.track.str("uuid")==uuid)session.track.put("owner",owner)
            }
            if(entry.str("owner")!=owner) continue
            submitting[uuid]=true
            scope.launch {
                try {
                    account {
                        if(accountId!=owner) return@account
                        val mode=KubbMode.entries.find {it.name==entry.str("mode") && it!=KubbMode.KUBB}
                        val r=try {
                            api.send("game","POST",obj("forAccount" to owner,"g" to entry.child("g")))
                        } catch(e:Refusal) {
                            // Only terminal refusals for this variant. Network failures
                            // and account changes keep the original owner's submission.
                            if(mode!=null && e.payload.str("error") in listOf("variant","bad-message","bad-variant","too-big")) {
                                localGames?.submitted(mode,owner,uuid,null)
                                results.remove(uuid)
                            }
                            throw e
                        }
                        if(mode!=null) {
                            if(!ModeLedger.gameId.matches(r.str("id")))return@account
                            localGames?.submitted(mode,owner,uuid,r.str("id"))
                        }
                        results.remove(uuid)
                        if(accountId==owner && session.mode==Session.Mode.BACKYARD && session.track.str("uuid")==uuid) {
                            prize=r.child("reward")
                            r.str("tag").takeIf { ErrorDetail.MATCH_TAG.matches(it) }?.let { keptGame=uuid to it }
                        }
                        loadRewards()
                    }
                } finally { submitting.remove(uuid) }
            }
        }
    }

    // Being seen: the counts and the error reports
    abstract val counts:Counts
    /** The screen a page counts as (the fixed list, docs/ANALYTICS.md); both UIs add it when the page changes. */
    fun screen():Counts.Event? = when(page) {
        Page.PLAY -> Counts.Event.HOME
        Page.SETTINGS -> Counts.Event.SETTINGS
        Page.LOBBY -> Counts.Event.LOBBY
        Page.BOARD -> when(session.mode) {
            Session.Mode.BACKYARD -> Counts.Event.SOLO
            Session.Mode.WATCH -> Counts.Event.WATCH
            Session.Mode.ONLINE -> Counts.Event.ONLINE
            Session.Mode.PRACTICE -> Counts.Event.PRACTICE
            Session.Mode.REPLAY -> Counts.Event.REPLAY
        }
        else -> null
    }
    abstract val reports:ErrorReporter
    /** Where in the app the player is, for an error report's `mode`. */
    fun errorMode()=when(page) {
        Page.PLAY->ErrorMode.HOME
        Page.SETTINGS->ErrorMode.SETTINGS
        Page.LOBBY->if(pitch?.observer==true)ErrorMode.OBSERVE else ErrorMode.PITCH
        Page.BOARD,Page.END,Page.MENU,Page.RESIGN,Page.RULES,Page.SHEET->when(session.mode) {
            Session.Mode.PRACTICE->ErrorMode.PRACTICE
            Session.Mode.BACKYARD->ErrorMode.SOLO
            Session.Mode.REPLAY,Session.Mode.WATCH->ErrorMode.WATCH
            Session.Mode.ONLINE->if(pitch?.observer==true)ErrorMode.OBSERVE else ErrorMode.PITCH
        }
        else->ErrorMode.OTHER
    }
    /** A caught error worth a report (ErrorReporter decides), and a crumb for the next one. */
    fun report(e:Throwable) {
        reports.report(e,session.engine.version,errorMode())
        Crumbs.add("error",e.javaClass.simpleName)
    }

    // Online play: joining and leaving a pitch (the web's backend/pitch-server/PROTOCOL.md)
    /** Replaces what is shown with [p], back to an empty history (a tab on Android). */
    abstract fun showPage(p:Page)
    /** A replay opened over an end card goes back to it. */
    var replayReturn=false
    /** While a shared match is replayed its pitch stays joined, and its news waits. */
    private var replaysPitch=false
    /** The shared match on the end card, from its first throw. */
    fun replayPitch() {
        val r=pitch ?: return
        val t=r.replay ?: return
        val recorded=engines.engineFor(t.str("engine"))
        replaysPitch=true;replayReturn=true
        useEngine(recorded)
        session.open(Session.Mode.REPLAY,t)
        showPage(Page.BOARD)
    }
    /** Back from it: the match stands as the pitch has it now, or its lobby. False when no pitch was replayed. */
    protected fun leavePitchReplay():Boolean {
        val r=pitch
        if(!replaysPitch || r==null)return false
        replaysPitch=false
        session.abandon()
        r.showAgain()
        return true
    }
    /** Joined [r], before it connects. */
    protected open fun joined(r:Pitch,watch:Boolean,make:Boolean) {}
    /** A new match on [r] is on the board. */
    protected open fun matchBegins(r:Pitch,watch:Boolean) {}

    /** Every change [r] reports. */
    protected open fun pitchChanged(r:Pitch) {}
    /** The host asked [r] for the next match. */
    protected abstract fun startAgain(r:Pitch)
    /**
     * Why this build may not play online now, in the player's words, or null: the
     * platform's floor ([online]), then the `pitches` switch.
     */
    open fun onlineRefusal():String? = refusal(online(),enabled("pitches"))
    /** This build against its platform's online floor in versions.json. */
    protected open fun online()=ReleaseSettings.Online.OPEN
    /** Back to no pitch: the pitch is left, the board is the newest engine's and empty. */
    protected fun leavePitch() {
        quietEmotes()
        val left=pitch!=null
        pitch?.leave(); pitch=null;arriving=null;replaysPitch=false
        // a card about the pitch that was left goes with it
        if(left)over=null
        // a friend's link may have been a new player's first game: ask the account again
        if(left) {gamesOf="";findGames()}
        session.gate={true}; session.allowed={true}; session.observes={false}; session.theirAim={null}; session.laneAway={false}; session.drives={false}; session.aimComes={false}; session.letGo={}; session.hurry={false}; session.commit={_,_->}; session.held={}
        session.abandon(); session.stroke.cancel()
        useEngine(engine)
    }
    /** Only one lobby transfer can be outstanding for this room. */
    internal var moving by mutableStateOf<Pitch?>(null)
    /** Somebody who has never thrown, at a pitch by its link: the welcome stands in front of its lobby. */
    internal var arriving by mutableStateOf<Arriving?>(null)
    /** Where the header's own words end and how far in they begin (the map beside them), in pixels: who is watching goes there. */
    internal var headerWords by mutableStateOf(IntOffset.Zero)
    /** Where those words end beside an upright screen's map, which hangs lower than they do; null with no such row. */
    internal var wordsFoot by mutableStateOf<Int?>(null)
    /** Whether the welcome stands before the pitch, and its PLAY. */
    val welcomed get()=arriving!=null
    fun enter() {arriving=null;pitch?.sit()}
    /** Joins (or [make]s, or [watch]es) the pitch [id]: the lobby, then the board for each match. */
    fun join(id:String,watch:Boolean=false,pin:String="",make:Boolean=false,invite:ModePitch?=null,moved:Boolean=false) {
        if(invite!=null && (localGames==null || accountId!=invite.account)) {
            error=NO_CONNECTION
            return
        }
        onlineRefusal()?.let { error=it; return }
        require(Transport.validCode(id))
        if(pitch!=null)over=null
        pitch?.leave()
        if(moved)quietEmotes()
        if(session.mode==Session.Mode.ONLINE) session.abandon()
        val r=Pitch(api,engines,scope,id,watch,name,backyard.level,pin,make,invite)
        // (a guest who signs in here keeps the place they came with)
        r.modeAccess={modeAccess(r.mode) && (invite?.account==accountId || invite?.account=="")}
        r.welcoming={pitch===r && arriving!=null}
        pitch=r
        // (a replay of its match holds the pitch's news until it is left: finishReplay)
        r.available={!replaysPitch && (session.mode!=Session.Mode.ONLINE || !session.busy)}
        var remembered=false
        r.update={
            if(!remembered && r.modePitch && pitch===r && !watch && r.live && accountId==invite?.account &&
                (r.playingSide!=null || r.you in ModePitch.racers(r.doc))) {
                remembered=true
                api.vault.put(lastKey(r.mode),id)
            }
            // the account went to another device: the lobby says so, with USE HERE
            if((r.elsewhere || r.modePitch && r.stopped)
                && pitch===r && page!=Page.LOBBY) { matchEnd.clear(); session.abandon(); showPage(Page.LOBBY) }
            pitchChanged(r)
            if(r.n==0 && r.connected && (session.mode==Session.Mode.ONLINE || replayReturn && session.mode==Session.Mode.REPLAY) && page in listOf(Page.BOARD,Page.END)) showPage(Page.LOBBY)
            revision++
        }
        if(localGames!=null) {
            val owner=accountId
            if(moved && watch)r.waitForPlayers()
            r.onTransfer={code,target->
                if(pitch===r && accountId==owner) {
                    if(target==null || !canFollow(r,target,code))toast=OTHERS_LEFT
                    else scope.launch {followHost(r,owner,target,code)}
                }
            }
        }
        r.onHouse={ go -> if(!r.modePitch && Transport.validCode(go)) join(go) }
        r.problem=::report
        var lastMatch=0
        r.installed={
            // the same match again, after a blip in the line: the menu, or whatever else is
            // open over the board, stays (a race is always made again whole)
            val stays=lastMatch==r.n && page !in listOf(Page.BOARD,Page.LOBBY,Page.END,Page.PLAY)
            if(lastMatch!=r.n) {
                lastMatch=r.n
                matchEnd.clear()
                clearNewBadges()
                prize=obj()
                if(!watch)counts.add(Counts.Event.START_ONLINE)
                matchBegins(r,watch)
            }
            session.hurry={ pitch===r && r.behind }
            // only while the pitch can take an action: none is waiting for its answer
            session.onlineClock=r::raceMillis
            session.canResign={pitch===r && r.canWrite && r.playingSide!=null}
            session.laneAway=r::laneAway; session.drives={r.many && r.mine}
            session.gate=r::permission; session.allowed={ r.canWrite && r.shown }; session.observes={r.n>0 && r.playingSide==null}; session.commit=r::act; session.held=r::remember
            // the match's own engine: a pitch on an older one plays on that Lua state
            useEngine(engines.engine(checkNotNull(r.matchEngine?.minor)))
            session.open(Session.Mode.ONLINE,level=backyard.level,viewerSide=r.playingSide)
            if(session.kind=="over")showPage(Page.END) else if(!stays)showPage(Page.BOARD)
            if(page==Page.END) pitchPayment(r,arrived=true)
        }
        r.controlChanged={
            if(pitch===r && session.mode==Session.Mode.ONLINE && !session.busy) {
                if(!r.race)session.stroke.cancel()
                session.refresh()
            }
        }
        r.onMove={ result,action ->
            if(r.race)session.refresh() else {session.stroke.cancel();session.remote(result,action)}
        }
        r.resignRefused={ if(pitch===r)toast=FAILED }
        r.startAgain={ startAgain(r) }
        r.onEmote=::showEmote
        session.theirAim=r::aimNow
        session.aimComes={r.aimComes}
        session.letGo={if(pitch===r)r.castAim(it,release=true)}
        r.onAim={if(pitch===r && page==Page.BOARD)session.changed()}
        scope.launch {
            while(pitch===r) {
                delay(1000L/AimTune.HZ)
                if(page==Page.BOARD)runCatching {session.aimState(FrameClock.millis()/1000.0)}.getOrNull()?.let {r.castAim(it)}
            }
        }
        counts.add(when{ make->Counts.Event.CREATED; watch->Counts.Event.WATCHED; else->Counts.Event.JOINED })
        arriving=if(watch || make || moved)null else arriving?.takeIf {it.code==id}
            ?: if(localGames?.progress?.newcomer==true)Arriving(id,signed) else null
        joined(r,watch,make)
        showPage(Page.LOBBY)
        r.connect()
    }
    private var resigning:Job?=null
    /**
     * Resign, from the menu. On a pitch it is always this player's own side, whoever's turn it is:
     * a host standing in for somebody away never gives up their side. Confirmed while a throw is
     * still being shown, or an answer is on its way, it goes in after them (the web's resignNext).
     */
    fun resign() {
        if(resigning?.isActive==true)return
        if(pitch==null && !session.racing)return try {session.resign("A")} catch(e:Exception) {report(e);toast=FAILED}
        val room=pitch
        val match=room?.n
        val opened=session.matchKey()
        // not another match, nor one the player has left meanwhile; a pitch may open its match again
        fun current()=pitch===room && room?.n==match && (room!=null || session.matchKey()==opened) &&
            page in listOf(Page.BOARD,Page.MENU,Page.RESIGN) && session.kind!="over"
        resigning=scope.launch(start=CoroutineStart.UNDISPATCHED) {
            try {
                val ready=withTimeoutOrNull(RESIGN_WAIT_MS) {
                    while(current() && (session.busy || room?.canWrite==false))delay(20)
                    true
                }==true
                if(!current())return@launch
                val side=if(room==null)"A" else room.playingSide ?: return@launch
                if(ready)session.act(obj("type" to "resign","side" to side)) else toast=FAILED
            }
            catch(e:CancellationException) { throw e }
            catch(e:Exception) { report(e);toast=FAILED }
        }
    }
    /**
     * A match this device plays a seat in runs: the pitch keeps the seat's throw (server 40),
     * so Settings shows the Throw row locked (PitchSocial.THROW_LOCKED), free again at the end.
     */
    val throwLocked get()=pitch?.let { r-> session.mode==Session.Mode.ONLINE && r.n>0 && session.kind!="over" &&
        ModePitch.sidesIn(r.match.child("players")).any { side-> r.match.child("players").items(side).any { it.str("id")==r.you } } } ?: false

    companion object {
        /** How long an emote stays up, as on the web. */
        const val BUBBLE_MS=com.throwingwood.pitch.Tunes.EMOTE_PLAY_MS
        private const val ACCOUNT_WAIT_MS=6_000L
        private const val KEPT_MS=24*3_600_000L
        internal const val NO_CONNECTION="Can't connect. Check your connection and try again."
        const val UNAVAILABLE="Online play is temporarily unavailable."
        /** The floor's verdict, then the `pitches` switch, in the player's words; null: may play. */
        fun refusal(online:ReleaseSettings.Online,pitches:Boolean):String? = when(online) {
            ReleaseSettings.Online.UPDATE -> "Update to play online."
            ReleaseSettings.Online.OFF -> UNAVAILABLE
            ReleaseSettings.Online.OPEN -> if(pitches) null else UNAVAILABLE
        }
    }
}

/**
 * The settings a player chooses, as each platform keeps them: one JSON object (Android's
 * DataStore `settings` key, the desktop's `preferences` file). Keys a platform does not use
 * keep their defaults and round-trip unchanged.
 */
data class Preferences(
    /** A first launch plays a Beginner computer, as both platforms always read an empty config. */
    val backyard:Backyard=Backyard(b=listOf("beginner")),
    val guest:String="",
    val sound:Boolean=true,
    val reduced:Boolean=false,
    /** Android: the throws made, for the first-throws hints; haptics; the left-handed layout. */
    val throws:Int=0,
    val haptics:Boolean=true,
    val left:Boolean=false,
    /** Desktop: the display's measured lag, seconds, 0 to 0.25. */
    val lag:Double=0.0,
    val guestLanguage:String?=null,
    /** What the host last chose for a pitch, by option. */
    val pitchOptions:Map<String,String> =emptyMap(),
    /** The computer's 1x, 2x or 4x. */
    val pace:Int=1,
) {
    fun json():JSONObject {
        val b=backyard
        return obj("throws" to throws,"guest" to guest,"guestLanguage" to guestLanguage,"sound" to sound,"haptics" to haptics,"left" to left,
            "reduced" to reduced,"lag" to lag,"scene" to b.scene,"level" to b.level,"opening" to b.opening,
            "raising" to b.raising,"wind" to b.wind,"togo" to b.togo,"stacking" to b.stacking,
            "a" to JSONArray(b.a),"b" to JSONArray(b.b),"pitchOptions" to JSONObject(pitchOptions),"cpuSpeed" to pace)
    }
    companion object {
        fun of(config:JSONObject)=Preferences(
            Backyard(config.str("scene","day"),config.str("level","standard"),config.str("opening","2-4-6"),
                config.str("raising","hand"),config.str("wind","off"),config.optBoolean("togo",true),
                config.strings("a"),config.strings("b").ifEmpty { listOf("beginner") },
                stacking=config.optBoolean("stacking")),
            guest=config.str("guest"),sound=config.optBoolean("sound",true),reduced=config.optBoolean("reduced"),
            throws=config.optInt("throws"),haptics=config.optBoolean("haptics",true),left=config.optBoolean("left"),
            lag=config.num("lag").coerceIn(0.0,.25),guestLanguage=LanguagePreference.supported(config.str("guestLanguage")),
            pitchOptions=config.child("pitchOptions").let {o->o.keys().asSequence().associateWith {o.str(it)}},
            pace=config.optInt("cpuSpeed",1).takeIf {it in listOf(1,2,4)} ?: 1)
    }
}

/**
 * Finished solo matches waiting for the api, one atomic file each: `<prefix><uuid>` in
 * [dir]. The newest [KEEP], at most [AGE] old: the end card says a game goes by itself later.
 */
class ResultQueue(private val dir:File,private val prefix:String="",private val now:()->Long=System::currentTimeMillis) {
    private fun file(uuid:String):Checkpoints {
        require(ID.matches(uuid))
        return Checkpoints(dir,prefix+uuid)
    }
    fun contains(uuid:String)=ID.matches(uuid) && file(uuid).exists
    fun add(uuid:String,entry:JSONObject)=file(uuid).save(entry)
    fun read(uuid:String):JSONObject?=runCatching { file(uuid).read() }.getOrNull()
    fun remove(uuid:String)=file(uuid).clear()
    /** The results to send, newest first; past [KEEP] or [AGE], each is deleted. */
    fun recent():List<String> {
        val found=dir.listFiles()?.filter { it.isFile && it.name.startsWith(prefix) && ID.matches(it.name.removePrefix(prefix)) }
            ?.sortedByDescending { it.lastModified() }.orEmpty()
        return found.mapIndexedNotNull { i,f->
            val uuid=f.name.removePrefix(prefix)
            if(i>=KEEP || now()-f.lastModified()>AGE) { remove(uuid); null } else uuid
        }
    }
    companion object {
        private val ID=Regex("[a-f0-9-]{36}")
        const val KEEP=40
        const val AGE=14*86_400_000L
    }
}
