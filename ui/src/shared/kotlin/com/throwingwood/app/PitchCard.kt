package com.throwingwood.app

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import com.throwingwood.engine.*
import com.throwingwood.pitch.*
import com.throwingwood.renderer.Session
import kotlinx.coroutines.CancellationException
import org.json.*
import java.time.*
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit

// A pitch's card, as the web's (src/ui/pitch-card.js): a page of its own with what it is, who made it,
// who played here, the emotes used most here, Follow, and for its owner the scene, the PIN and pulling up
// stakes. A player's page (the web's openPlayer, src/ui/you.js) is a sheet over whatever it was opened from.

private const val LOADING="Loading the pitch..."
private const val NO_RECORD="This pitch was made before pitches kept a record, so there is nothing to show."
private const val NOT_LOADED="Couldn't load this pitch."
/** How many players the card names before SEE ALL. */
private const val CARD_PLAYERS=4
private val Line=Color(0xffecd09a)

/** What the platform does here: [share] hands a link on, true when it was only copied; [follow] asks for notifications after a follow and says how that went; [account] reads the account again. */
internal class PitchDesk(val share:(String)->Boolean,val account:()->Unit={},val follow:((Boolean?)->Unit)->Unit={it(null)})

/** Who played there, all of them, 20 at a time. */
internal class PlayedHere {
    var sort by mutableStateOf("games")
    var rows by mutableStateOf(listOf<JSONObject>())
    var next by mutableStateOf("")
    var total by mutableIntStateOf(0)
    var said by mutableStateOf("")
    var busy by mutableStateOf(false)
    /** A newer sort wins: an answer for an older ask is dropped. */
    var asked=0
}
/** One pitch's card while it is open. [code] is empty for one found by its tag alone: the answer keeps an invite only pitch's code back. */
internal class PitchOpen(val code:String) {
    var record by mutableStateOf<JSONObject?>(null)
    var said by mutableStateOf(LOADING)
    /** The first page of who played here. */
    var players by mutableStateOf<JSONObject?>(null)
    /** Null for a guest, or while it is not known. */
    var follows by mutableStateOf<Boolean?>(null)
    var followSaid by mutableStateOf("")
    var sceneSaid by mutableStateOf("")
    var busy by mutableStateOf(false)
    var all by mutableStateOf<PlayedHere?>(null)
    /** Whose answers these are: read again once somebody signs in or out. */
    var owner:String?=null
}
/** The cards open, one over another: each stands on a page of its own. */
internal class PitchCards {
    val open:SnapshotStateList<PitchOpen> =mutableStateListOf()
    /** A pitch in the list has changed since it was read. */
    var stale=false
    /** Back on a card: true when something on it closed and the page stays. */
    fun back():Boolean {
        val c=open.lastOrNull() ?: return false
        if(c.all!=null) {c.all=null;return true}
        open.removeAt(open.lastIndex)
        return false
    }
}

/** "today", "last week", "in May": how long ago, in the web's words. */
internal fun ago(at:Long,tx:Phrases,now:ZonedDateTime=ZonedDateTime.now()):String {
    if(at<=0)return ""
    val then=Instant.ofEpochMilli(at).atZone(now.zone)
    val days=ChronoUnit.DAYS.between(then.toLocalDate(),now.toLocalDate())
    if(days<=0)return tx("today")
    if(days==1L)return tx("yesterday")
    if(days<7)return then.dayOfWeek.getDisplayName(TextStyle.FULL,tx.locale)
    if(days<14)return tx("last week")
    val month=then.month.getDisplayName(TextStyle.FULL_STANDALONE,tx.locale)
    return if(then.year==now.year)tx("in {0}",month) else tx("in {0} {1}",month,then.year.toString())
}
internal val JSONObject.faded get()=!isNull("faded") && opt("faded")!=false
private fun JSONObject.long(key:String)=if(isNull(key))0L else optLong(key)
private fun peopleWords(n:Int,tx:Phrases)=if(n==1)tx("1 player") else tx("{0} players",tx.count(n))

fun Game.pitchCard(code:String) {
    if(!Transport.validCode(code)) {error="Check the pitch code.";return}
    openPitch(PitchOpen(code))
}
/** The card of a pitch already read: a link's or a tag's. */
fun Game.showPitch(p:JSONObject)=openPitch(PitchOpen(p.str("code")).also {it.record=p})
internal fun Game.openPitch(c:PitchOpen) {
    over=null
    pitchCards.open.add(c)
    push(Page.PITCH)
    if(c.code.isNotEmpty())loadPitch(c)
}
/** The pitch [code] names, looked for from the list's field. A house is a lobby with no card of its own. */
internal suspend fun Game.openCode(code:String,reportMissing:Boolean) {
    val from=page
    val c=PitchOpen(code)
    try {c.record=pitchRecord(code)} catch(e:Refusal) {
        if(e.status!=404)throw e
        val house=api.send("pitches/list?filter=house").items("pitches").find {it.optBoolean("house") && it.str("code")==code}
        if(house!=null) {detail=house;join(code)} else if(reportMissing)error="Check the pitch code."
        return
    }
    if(page==from)openPitch(c)
}
internal fun Game.loadPitch(c:PitchOpen,again:Boolean=false)=runTask(false) {
    c.owner=accountId.takeIf {signed}.orEmpty()
    if(c.record==null || again) {
        if(!again)c.said=LOADING
        try {c.record=pitchRecord(c.code)}
        catch(e:CancellationException) {throw e}
        catch(e:Exception) {c.said=if((e as? Refusal)?.status==404)NO_RECORD else NOT_LOADED;if(!again)return@runTask}
    }
    c.follows=null
    if(c.record?.optBoolean("quick")!=false)return@runTask
    // either may fail, and the card is drawn from the record
    try {c.players=api.send("pitch/${c.code}/players?sort=games")} catch(e:CancellationException) {throw e} catch(_:Exception) {}
    if(signed)try {
        c.follows=api.send("account/watch").items("watching").any {it.str("code")==c.code && !it.optBoolean("auto")}
    } catch(e:CancellationException) {throw e} catch(_:Exception) {}
}
/** The page [r] is on now: its lobby, its match or the end of it. */
internal fun Game.standOn(r:Pitch)=showPage(if(r.n<1 || session.mode!=Session.Mode.ONLINE)Page.LOBBY else if(session.kind=="over" && !session.busy)Page.END else Page.BOARD)
/** The card's OPEN: the pitch's lobby, or the match there. */
private fun Game.enterPitch(p:JSONObject) {
    val here=pitch
    if(here!=null && here.code==p.str("code")) {
        pitchCards.open.clear()
        return standOn(here)
    }
    runTask {openInvitation(p.str("code"),pin=p.str("pinCode"))}
}
private fun Game.askPlayed(c:PitchOpen,all:PlayedHere,reset:Boolean) {
    val ask=++all.asked
    if(reset) {all.rows=emptyList();all.next=""}
    all.said="Loading..."
    all.busy=true
    runTask(false) {
        try {
            val cursor=if(all.next.isEmpty())"" else "&cursor="+java.net.URLEncoder.encode(all.next,"UTF-8")
            val got=api.send("pitch/${c.code}/players?sort=${all.sort}$cursor")
            if(ask!=all.asked)return@runTask
            all.rows+=got.items("players");all.next=got.str("next");all.total=got.optInt("total");all.said=""
        } catch(e:CancellationException) {throw e}
        catch(_:Exception) {if(ask==all.asked)all.said=NOT_LOADED}
        finally {if(ask==all.asked)all.busy=false}
    }
}

// ---------- the page ----------

/** Full screen, its head and foot fixed and its middle scrolled; the column is no wider than 560. */
@Composable private fun CardPage(head:@Composable ColumnScope.()->Unit,foot:(@Composable RowScope.()->Unit)?,body:@Composable ColumnScope.()->Unit) {
    val edge=Modifier.widthIn(max=596.dp).fillMaxWidth()
    Column(Modifier.fillMaxSize().background(Paper).windowInsetsPadding(WindowInsets.safeDrawing),horizontalAlignment=Alignment.CenterHorizontally) {
        Column(edge.padding(18.dp,14.dp,18.dp,12.dp),Arrangement.spacedBy(10.dp),content=head)
        Rule()
        Box(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),Alignment.TopCenter) {
            Column(edge,Arrangement.spacedBy(4.dp),content=body)
        }
        if(foot!=null) {
            Rule(Ink,3)
            Row(edge.padding(18.dp,10.dp,18.dp,12.dp),Arrangement.spacedBy(10.dp,Alignment.End),Alignment.CenterVertically,content=foot)
        }
    }
}
@Composable private fun Rule(color:Color=Line,weight:Int=2)=Box(Modifier.fillMaxWidth().height(weight.dp).background(color))
@Composable private fun Kicker(words:String,modifier:Modifier=Modifier,color:Color=Muted)=Strong(words,modifier,15,color)
/** The sheet's first line: what it is, and the way out. */
@Composable private fun Bar(kicker:String,done:String,id:String,leave:()->Unit)=
    Row(Modifier.fillMaxWidth(),Arrangement.SpaceBetween,Alignment.CenterVertically) {
        Kicker(kicker,Modifier.weight(1f))
        Quiet(done,id,action=leave)
    }
/** A part of the page: its name at the left, a count at the right, a rule over it but for the first. */
@Composable private fun Part(title:String,note:String?=null,first:Boolean=false,side:Dp=18.dp,content:@Composable ColumnScope.()->Unit)=
    Column(Modifier.fillMaxWidth().padding(horizontal=side)) {
        if(!first)Rule()
        Column(Modifier.padding(top=12.dp,bottom=8.dp),Arrangement.spacedBy(4.dp)) {
            Row(Modifier.fillMaxWidth().padding(bottom=4.dp).semantics(mergeDescendants=true) {heading()},Arrangement.SpaceBetween,Alignment.CenterVertically) {
                Kicker(title);if(note!=null)Copy(note,color=Muted,size=14)
            }
            content()
        }
    }
/** Rows with a rule between them. */
@Composable private fun <T> Rows(items:List<T>,row:@Composable (T)->Unit)=Column {
    items.forEachIndexed {i,it-> if(i>0)Rule();row(it)}
}
@Composable private fun KingFace(king:String,size:Dp) {
    val face=king.ifEmpty {"day"}.let {if('-' in it)it else "$it-king"}
    Art("Art/avatars/$face-256.png",Modifier.size(size).clip(CircleShape).background(LocalSkin.current.field).border(3.dp,Ink,CircleShape))
}
@Composable private fun PersonRow(name:String,king:String,line:String?=null,note:String?=null,chevron:Boolean=true,open:(()->Unit)?=null)=
    Row((if(open!=null)Modifier.press(id="card-person",onClick=open) else Modifier).fillMaxWidth().heightIn(min=52.dp).semantics(mergeDescendants=true) {}
        .padding(vertical=6.dp),Arrangement.spacedBy(12.dp),Alignment.CenterVertically) {
        KingFace(king,40.dp)
        Column(Modifier.weight(1f),Arrangement.spacedBy(2.dp)) {
            Strong(name,size=16)
            if(line!=null)Copy(line,color=Muted,size=14)
        }
        if(note!=null)Copy(note,color=Muted,size=14)
        if(open!=null && chevron)Drawing(listOf("M9 18l6-6-6-6"),20.dp)
    }
/** The three emotes used most, on grass; nothing when none was. */
@Composable private fun MostUsed(g:Game,title:String,list:List<JSONObject>,side:Dp=18.dp) {
    val tx=LocalPhrases.current
    if(!g.enabled("emotes"))return
    val known=g.known.associateBy {it.str("id")}
    val top=list.filter {it.optInt("count")>0 && it.str("id") in known}.sortedByDescending {it.optInt("count")}.take(3)
    if(top.isEmpty())return
    Part(title,side=side) {
        Cells(top,3,8.dp,8.dp) {used,cell->
            val e=known.getValue(used.str("id"))
            Column(cell.semantics(mergeDescendants=true) {},horizontalAlignment=Alignment.CenterHorizontally) {
                Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Grass).padding(8.dp,6.dp)) {EmoteTile(g,e,Modifier.fillMaxWidth())}
                Text(tx(e.str("name")),Modifier.padding(4.dp,4.dp,4.dp,2.dp),fontFamily=Body,fontWeight=FontWeight.ExtraBold,fontSize=14.sp,lineHeight=17.sp,
                    color=Ink,maxLines=1,overflow=TextOverflow.Ellipsis)
                val n=used.optInt("count")
                Strong(if(n==1)tx("1 time") else tx("{0} times",tx.count(n)),size=13,color=Muted)
            }
        }
    }
}

@Composable internal fun PitchPage(g:Game,desk:PitchDesk) {
    val c=g.pitchCards.open.lastOrNull() ?: return
    val all=c.all
    if(all!=null)key(c,all) {PlayedPage(g,c,all)} else key(c) {PitchFront(g,c,desk)}
}
@Composable private fun PitchFront(g:Game,c:PitchOpen,desk:PitchDesk) {
    val tx=LocalPhrases.current
    LaunchedEffect(Unit) {if(g.known.isEmpty())g.refreshLists()}
    val owner=g.accountId.takeIf {g.signed}.orEmpty()
    LaunchedEffect(owner) {if(c.code.isNotEmpty() && c.owner!=null && c.owner!=owner)g.loadPitch(c,true)}
    val p=c.record
    if(p==null)return CardPage({Bar(tx("Pitch"),tx("DONE"),"pitch-card-done") {g.back()}},null) {
        Column(Modifier.padding(18.dp,12.dp),Arrangement.spacedBy(12.dp)) {
            Copy(tx(c.said),Modifier.semantics {liveRegion=LiveRegionMode.Polite},Muted)
            if(c.said==NOT_LOADED)Act(tx("TRY AGAIN"),"pitch-card-again",Modifier) {g.loadPitch(c)}
        }
    }
    val faded=p.faded
    val mine=p.optBoolean("mine")
    val quick=p.optBoolean("quick")
    val hidden=c.players?.optBoolean("hidden")==true || p.optBoolean("playersHidden")
    // another mode's pitch asks for an account, and for an app that has the mode
    val variant=!p.isNull("variant")
    val mode=if(variant)KubbMode.of(p.str("variant"),p.str("game")) else KubbMode.KUBB
    val old=variant && (mode==null || g.localGames==null || !mode.validRecord(p))
    val opens=!variant || g.signed
    CardPage({
        Bar(tx("Pitch"),tx("DONE"),"pitch-card-done") {g.back()}
        PitchTop(g,c,p,desk)
        if(faded)Column(Modifier.fillMaxWidth().outline(WoodFill,8).padding(12.dp),Arrangement.spacedBy(4.dp)) {
            Heading(tx("This pitch has faded."),22);Copy(tx(c.said.takeIf {it!=LOADING} ?: "Nobody played here for 90 days."))
        }
    },if(faded && !mine || c.code.isEmpty() || old)null else {{
        if(faded)FootButton(tx("OPEN AGAIN"),"pitch-card-reopen",enabled=!c.busy) {g.openAgain(c)}
        else if(!opens)SignInFirst(g,desk)
        else Box(Modifier.widthIn(min=140.dp),propagateMinConstraints=true) {FootButton(tx("OPEN (action)"),"pitch-card-open",enabled=!g.busy) {g.enterPitch(p)}}
    }}) {
        if(old)return@CardPage Copy(tx(ModePitch.UPDATE),Modifier.padding(18.dp,12.dp))
        val maker=p.child("maker")
        val made=!mine && maker.str("name").isNotEmpty()
        if(made)Part(tx("Made by"),first=true) {
            val when_=ago(p.long("made"),tx)
            PersonRow(maker.str("name"),maker.str("king"),if(when_.isEmpty())tx("made it") else tx("made it {0}",when_),
                open=maker.str("tag").takeIf {it.isNotEmpty()}?.let {{g.openPlayer(it)}})
        }
        if(!quick) {
            val rows=(c.players ?: p).items("players")
            val total=c.players?.optInt("total") ?: rows.size
            Part(tx("Played here"),if(total>0)peopleWords(total,tx) else null,first=!made) {
                if(rows.isEmpty())Copy(tx(if(hidden)PitchSocial.PLAYED_HIDDEN else "Nobody signed in has played here yet."),color=Muted)
                Rows(rows.take(CARD_PLAYERS)) {r->
                    val you=r.optBoolean("you")
                    PersonRow(if(you)tx("You") else r.str("name"),r.str("king"),note=tx.games(r.optInt("games")),chevron=false,
                        open=r.str("tag").takeIf {!you && it.isNotEmpty()}?.let {{g.openPlayer(it)}})
                }
                if(total>CARD_PLAYERS)Quiet(tx("SEE ALL {0}",tx.count(total)),"pitch-card-players-all") {
                    c.all=PlayedHere().also {all->
                        val first=c.players
                        if(first!=null) {all.rows=first.items("players");all.next=first.str("next");all.total=first.optInt("total")} else g.askPlayed(c,all,true)
                    }
                }
            }
            MostUsed(g,tx("Most used here"),p.items("emotes"))
        }
        val follows=c.follows
        if(follows!=null && PitchSocial.cardFollowShown(g.signed,p))FollowBand(g,c,follows,hidden,desk)
        if(mine && !faded)OwnerBand(g,c,p)
        if(c.code.isEmpty())Copy(tx("An invitation is needed to join this pitch."),Modifier.padding(18.dp,12.dp),Muted)
    }
}
/** In OPEN's place on a mode's pitch, for a guest; or signed in, with the account still to be read. */
@Composable private fun RowScope.SignInFirst(g:Game,desk:PitchDesk) {
    val tx=LocalPhrases.current
    val waits=g.api.signedIn
    Copy(tx(if(waits)"Connecting…" else "Sign in to play with a friend."),Modifier.weight(1f))
    if(waits)FootButton(tx("Try again"),"invite-again",go=false,onTap=desk.account)
    else if(g.accounts)FootButton(tx("Sign in"),"invite-sign-in") {g.push(Page.ACCOUNT)}
}
/** The scene, the name and what the pitch is; its tag and SHARE; its games. */
@Composable private fun PitchTop(g:Game,c:PitchOpen,p:JSONObject,desk:PitchDesk) {
    val tx=LocalPhrases.current
    val scene=p.str("scene","day")
    val quick=p.optBoolean("quick")
    Row(Modifier.fillMaxWidth(),Arrangement.spacedBy(14.dp),Alignment.CenterVertically) {
        SceneArt(scene,Modifier.size(84.dp,58.dp).outline(Mint,6,2))
        Column(Modifier.weight(1f),Arrangement.spacedBy(2.dp)) {
            Heading(p.str("name").ifEmpty {p.str("tag").ifEmpty {tx(if(quick)LobbyWords.QUICK else "Pitch")}},30,Modifier.semantics {heading()})
            Row(horizontalArrangement=Arrangement.spacedBy(4.dp),verticalAlignment=Alignment.CenterVertically) {
                Copy(listOfNotNull(g.sceneName(scene),if(quick)tx(LobbyWords.QUICK) else when(p.str("mode")) {
                    "invite"->tx("Invite");"open"->tx("Open");"nearby"->tx("Nearby");else->null}).joinToString(" · ")+if(p.optBoolean("pin"))" ·" else "",color=Muted,size=14)
                if(p.optBoolean("pin")) {Drawing(LOCK,13.dp,Muted,2.5f);Copy(tx("PIN"),color=Muted,size=14)}
            }
        }
    }
    val tag=if(quick)"" else p.str("tag")
    val named=p.str("name").isNotEmpty()
    if(tag.isNotEmpty() && (!p.faded || named))Row(Modifier.fillMaxWidth(),Arrangement.spacedBy(10.dp),Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {if(named)TagChip(tag)}
        if(!p.faded)ShareWord(desk,if(c.code.isEmpty())g.tagLink(tag) else "https://play.throwingwood.com/p/${c.code}")
    }
    val yours=p.child("you").optInt("games")
    val last=ago(p.long("last"),tx)
    val rest=listOfNotNull(if(!p.optBoolean("mine") && yours>0)tx("you played {0}",tx.count(yours)) else if(last.isNotEmpty())tx("last one {0}",last) else null,
        p.optInt("on").takeIf {!p.isNull("on") && !p.faded}?.let {if(it==0)tx("nobody on now") else tx("{0} on now",tx.count(it))})
    Row(Modifier.semantics(mergeDescendants=true) {}) {
        Strong(tx.games(p.optInt("games")),size=15)
        Copy(rest.joinToString("") {" · $it"})
    }
}
/** SHARE, which says so for a moment when the link was only copied. */
@Composable private fun ShareWord(desk:PitchDesk,url:String) {
    val tx=LocalPhrases.current
    var copied by remember {mutableIntStateOf(0)}
    LaunchedEffect(copied) {if(copied>0) {kotlinx.coroutines.delay(2000);copied=0}}
    Quiet(tx(if(copied>0)"LINK COPIED" else "SHARE"),"pitch-card-share") {if(desk.share(url))copied++}
}
@Composable private fun Band(words:String,note:String,said:String,act:(@Composable ()->Unit)?)=
    Row(Modifier.fillMaxWidth(),Arrangement.spacedBy(12.dp),Alignment.CenterVertically) {
        Column(Modifier.weight(1f),Arrangement.spacedBy(2.dp)) {
            Strong(words,size=15);Copy(note,color=Muted,size=14);Said(said,0.dp)
        }
        act?.invoke()
    }
/** Follow this pitch: signed in, on somebody else's. A PIN that has not let this player in says why instead. */
@Composable private fun FollowBand(g:Game,c:PitchOpen,follows:Boolean,hidden:Boolean,desk:PitchDesk) {
    val tx=LocalPhrases.current
    val shut=!follows && hidden
    Column(Modifier.padding(horizontal=18.dp)) {
        Rule()
        Box(Modifier.padding(top=12.dp,bottom=8.dp)) {
            Band(tx(if(follows)"Following" else "Follow this pitch"),
                tx(if(follows)"Find it under Following." else if(shut)PitchSocial.FOLLOW_PIN else "Find it under Following on Pick a pitch."),tx(c.followSaid),
                if(shut)null else {{FootButton(tx(if(follows)"UNFOLLOW" else "FOLLOW"),"pitch-card-follow",go=false,enabled=!c.busy) {
                    c.busy=true;c.followSaid=""
                    g.runTask(false) {
                        try {
                            g.api.send("account/watch/${c.code}",if(follows)"DELETE" else "PUT")
                            c.follows=!follows;g.pitchCards.stale=true
                            if(!follows) {
                                g.counts.add(Counts.Event.FOLLOWED)
                                desk.follow {on-> c.followSaid=if(on==null)"" else PitchSocial.followSaid(on)}
                            }
                        } catch(e:CancellationException) {throw e}
                        catch(e:Exception) {c.followSaid=PitchSocial.followRefused((e as? Refusal)?.payload?.str("error"))}
                        finally {c.busy=false}
                    }
                }}})
        }
    }
}
/** The owner's: the scene, the PIN, what is fixed, and pulling up stakes. */
@Composable private fun OwnerBand(g:Game,c:PitchOpen,p:JSONObject) {
    val tx=LocalPhrases.current
    Column(Modifier.padding(top=8.dp).fillMaxWidth()) {
        Rule(Ink,3)
        Column(Modifier.fillMaxWidth().background(WoodFill).padding(18.dp,12.dp,18.dp,16.dp),Arrangement.spacedBy(10.dp)) {
            Kicker(tx("You made this pitch"),color=Ink)
            if(!p.optBoolean("quick") && p.long("made")>0)Band(tx("Scene: {0}",g.sceneName(p.str("scene","day"))),
                tx("A new scene starts with the next game."),c.sceneSaid) {
                FootButton(tx(LobbyWords.CHANGE_SCENE),"pitch-card-scene",go=false,enabled=!c.busy) {
                    g.chooseScene {if(it!=p.str("scene"))g.newScene(c,it)}
                    g.initialScene=p.str("scene","day")
                }
            }
            if(p.str("pinCode").isNotEmpty())Band(tx("PIN {0}",p.str("pinCode")),tx("Only you see it."),"",null)
            Copy(tx("Who can find it and the PIN were set when you made it. A pitch fades after 90 days without a game."),color=Muted,size=14)
            Quiet(tx("PULL UP STAKES"),"pitch-card-stakes",enabled=!c.busy) {
                val n=p.optInt("games")
                g.ask(tx("Pull up stakes at {0}?",p.label(tx)),listOf(tx("The pitch, its link and its tag stop working. Nobody can join or watch."),
                    if(n==1)tx("The 1 game played here stays in each player's game log.") else if(n>0)tx("The {0} games played here stay in each player's game log.",tx.count(n))
                    else tx("Nothing is lost from anyone's game log.")),tx("PULL UP STAKES"),"stakes") {g.pullStakes(c)}
            }
        }
    }
}
private fun Game.change(c:PitchOpen,failed:(Refusal?)->Unit,work:suspend ()->Unit) {
    if(c.busy)return
    c.busy=true
    runTask(false) {
        try {work();pitchCards.stale=true;if(signed)askPitches()}
        catch(e:CancellationException) {throw e}
        catch(e:Exception) {failed(e as? Refusal)}
        finally {c.busy=false}
    }
}
/** What the api answered, over what the card had: an answer may leave parts out. */
private fun PitchOpen.take(p:JSONObject) {
    val now=JSONObject(checkNotNull(record).toString())
    for(k in p.keys())now.put(k,p.get(k))
    record=now
}
private fun Game.newScene(c:PitchOpen,scene:String)=change(c,{
    c.sceneSaid=if(it?.payload?.str("error")=="not-owner")"Only the player who made this pitch can change its scene." else "Couldn't change the scene. Try again."
}) {
    c.take(obj("scene" to api.send("pitch/${c.code}/scene","PUT",obj("scene" to scene)).child("pitch").str("scene",scene)))
    c.sceneSaid=phrases("The scene is now {0}. The next game uses it.",sceneName(checkNotNull(c.record).str("scene")))
    if(pitch?.code==c.code) {detail=checkNotNull(c.record);pitch?.askRecord()}
}
private fun Game.pullStakes(c:PitchOpen)=change(c,{
    toast=if(it?.payload?.str("error")=="not-owner")"Only the player who made this pitch can pull up stakes." else "Couldn't pull up stakes. Try again."
}) {
    api.send("pitch/${c.code}","DELETE")
    c.said="You pulled up stakes. Its games stay in each player's game log."
    c.take(obj("faded" to System.currentTimeMillis()))
}
private fun Game.openAgain(c:PitchOpen)=change(c,{c.said="Couldn't open it again. Try again."}) {
    val p=api.send("pitch/${c.code}/open-again","POST").child("pitch")
    c.take(p.put("faded",JSONObject.NULL))
    c.said=LOADING
}

/** Who played here, all of them: Most games or Last played. */
@Composable private fun PlayedPage(g:Game,c:PitchOpen,all:PlayedHere) {
    val tx=LocalPhrases.current
    val p=c.record ?: return
    CardPage({
        Bar(tx("{0} · played here",p.label(tx)),tx("BACK"),"pitch-players-back") {g.back()}
        Strong(peopleWords(all.total,tx)+" · "+tx.games(p.optInt("games")),size=15)
        Segments(listOf("games","last"),all.sort,Modifier.fillMaxWidth(),words={tx(if(it=="games")"Most games" else "Last played")}) {
            if(it!=all.sort) {all.sort=it;g.askPlayed(c,all,true)}
        }
    },null) {
        Column(Modifier.padding(18.dp,6.dp,18.dp,16.dp),Arrangement.spacedBy(8.dp)) {
            Rows(all.rows) {r->
                val you=r.optBoolean("you")
                val maker=r.optBoolean("maker")
                val line=listOfNotNull(tx("Made it").takeIf {maker},tx.games(r.optInt("games")),
                    ago(r.long("last"),tx).takeIf {it.isNotEmpty() && !(maker && r.optInt("games")==0)}).joinToString(" · ")
                PersonRow(if(you)tx("You") else r.str("name"),r.str("king"),line,open=r.str("tag").takeIf {!you && it.isNotEmpty()}?.let {{g.openPlayer(it)}})
            }
            if(all.said.isNotEmpty())Copy(tx(all.said),Modifier.semantics {liveRegion=LiveRegionMode.Polite},Muted)
            if(all.next.isNotEmpty())Act(tx("SHOW {0} MORE",(all.total-all.rows.size).coerceIn(1,20)),"pitch-players-more",enabled=!all.busy) {g.askPlayed(c,all,false)}
        }
    }
}

// ---------- a player ----------

/** The tag in its box, and COPY. */
@Composable private fun TagChip(tag:String)=TagLine(tag,true)

private class PlayerOpen(val tag:String) {
    var player by mutableStateOf<JSONObject?>(null)
    var said by mutableStateOf("Loading...")
}
/** Another player's page, over this one. */
internal fun Game.openPlayer(tag:String,found:JSONObject?=null) {
    val it=PlayerOpen(tag)
    it.player=found
    if(found==null)loadPlayer(it)
    if(known.isEmpty())refreshLists()
    sheet(phrases("Player")) {PlayerSheet(this@openPlayer,it)}
}
private fun Game.loadPlayer(o:PlayerOpen)=runTask(false) {
    o.said="Loading..."
    try {
        val got=tagRecord(o.tag.removePrefix("#"))
        if(got.str("kind")=="player")o.player=got.child("player") else o.said=GONE
    } catch(e:CancellationException) {throw e}
    catch(e:Exception) {o.said=if((e as? Refusal)?.status==404)GONE else NO_PLAYER}
}
private const val GONE="Nobody has that tag."
private const val NO_PLAYER="Couldn't load this player. Check the connection and try again."
@Composable private fun ColumnScope.PlayerSheet(g:Game,o:PlayerOpen) {
    val tx=LocalPhrases.current
    val p=o.player
    Column(Modifier.fillMaxWidth().background(WoodFill).padding(18.dp,10.dp,18.dp,12.dp),Arrangement.spacedBy(10.dp)) {
        Bar(tx("Player"),tx("DONE"),"player-done") {g.back()}
        if(p!=null) {
            val king=p.str("king").ifEmpty {"day"}.let {if('-' in it)it else "$it-king"}
            val city=p.child("city")
            Row(Modifier.fillMaxWidth(),Arrangement.spacedBy(14.dp),Alignment.CenterVertically) {
                KingFace(king,76.dp)
                Column(Modifier.weight(1f),Arrangement.spacedBy(2.dp)) {
                    Heading(p.str("name").ifEmpty {tx("A player")},34,Modifier.semantics {heading()})
                    Copy(listOf(g.faceName(king,tx),PitchSocial.place(city.str("name"),city.str("region"),p.str("country"))).filter {it.isNotEmpty()}.joinToString(" · "),color=Muted,size=14)
                    val n=p.optInt("withYou")
                    if(n>0)Copy(if(n==1)tx("1 game with you") else tx("{0} games with you",tx.count(n)),color=Muted,size=14)
                }
            }
            TagChip(p.str("tag").ifEmpty {o.tag})
        }
    }
    Column(Modifier.weight(1f,false).verticalScroll(rememberScrollState()).padding(bottom=16.dp),Arrangement.spacedBy(4.dp)) {
        if(p==null)return@Column Column(Modifier.padding(18.dp,12.dp),Arrangement.spacedBy(12.dp)) {
            Copy(tx(o.said),Modifier.semantics {liveRegion=LiveRegionMode.Polite},Muted)
            if(o.said==NO_PLAYER)Act(tx("TRY AGAIN"),"player-again",Modifier) {g.loadPlayer(o)}
        }
        BadgeShelf(g,p)
        MostUsed(g,tx("Most used"),p.items("emotes"))
        val list=p.items("pitchList")
        val total=if(p.has("pitchesTotal"))p.optInt("pitchesTotal") else list.size
        Part(tx("Plays on"),if(total==0)null else if(total==1)tx("1 pitch") else tx("{0} pitches",tx.count(total))) {
            if(list.isEmpty())Copy(tx("No pitches yet."),color=Muted)
            Rows(list) {q->
                val yours=g.yourPitches.orEmpty().any {it.str("code")==q.str("code") && it.optInt("plays")>0}
                val line=listOfNotNull(g.sceneName(q.str("scene","day")),tx("made it").takeIf {q.optBoolean("made")},
                    tx.games(q.optInt("games")).takeIf {!q.isNull("games")},tx("you play here too").takeIf {yours}).joinToString(" · ")
                val code=q.str("code")
                Row((if(code.isNotEmpty())Modifier.press(id="player-pitch") {g.pitchCard(code)} else Modifier).fillMaxWidth().heightIn(min=56.dp)
                    .semantics(mergeDescendants=true) {}.padding(vertical=8.dp),Arrangement.spacedBy(12.dp),Alignment.CenterVertically) {
                    SceneArt(q.str("scene","day"),Modifier.size(58.dp,40.dp).outline(Mint,6,2))
                    Column(Modifier.weight(1f),Arrangement.spacedBy(2.dp)) {
                        Text(q.label(tx),fontFamily=Head,fontSize=20.sp,lineHeight=23.sp,color=Ink,maxLines=1,overflow=TextOverflow.Ellipsis)
                        Copy(line,color=Muted,size=14)
                    }
                    if(code.isNotEmpty())Drawing(listOf("M9 18l6-6-6-6"),20.dp)
                }
            }
        }
    }
}
/** Wider than its place by [by] on both sides: a row that scrolls runs to the sheet's edges. */
private fun Modifier.bleed(by:Dp)=layout {inside,room->
    val more=by.roundToPx()
    val it=inside.measure(room.copy(minWidth=room.maxWidth+more*2,maxWidth=room.maxWidth+more*2))
    layout(room.maxWidth,it.height) {it.place(-more,0)}
}
/** Their badges, the newest first, and ALL. */
@Composable private fun BadgeShelf(g:Game,p:JSONObject) {
    val tx=LocalPhrases.current
    if(!g.enabled("badges"))return
    val rows=remember(p,g.definitions) {theirBadges(g.definitions,p)}
    val had=newestBadges(rows)
    Part(tx("Badges"),if(had.isEmpty())null else tx("{0} · newest first",tx.count(had.size)),first=true) {
        if(had.isEmpty())Copy(tx("No badges yet. Every game counts toward one."),color=Muted)
        else Row(Modifier.bleed(18.dp).horizontalScroll(rememberScrollState()).padding(18.dp,4.dp,18.dp,8.dp),Arrangement.spacedBy(12.dp)) {
            for(b in had.take(8)) {
                val level=if(b.steps.size==1)tx.level("one") else tx.level(b.steps[b.level-1])
                Shelf({Coin(g,b,64.dp)},tx(b.name),level) {g.badgeCard(b)}
            }
            Shelf({Box(Modifier.size(64.dp).background(LocalSkin.current.field,CircleShape).border(3.dp,Ink,CircleShape),Alignment.Center) {Heading(tx.count(had.size),24)}},tx("ALL"),"") {
                g.badgesCard(had)
            }
        }
    }
}
@Composable private fun Shelf(coin:@Composable ()->Unit,name:String,level:String,open:()->Unit)=
    Column(Modifier.width(84.dp).press(id="player-badge",onClick=open).semantics(mergeDescendants=true) {},Arrangement.spacedBy(4.dp),Alignment.CenterHorizontally) {
        coin()
        Text(name,fontFamily=Body,fontWeight=FontWeight.Bold,fontSize=14.sp,lineHeight=17.sp,color=Ink,textAlign=TextAlign.Center)
        if(level.isNotEmpty())Text(level,fontFamily=Body,fontSize=14.sp,lineHeight=17.sp,color=Muted,textAlign=TextAlign.Center)
    }
/** A tag's answer counts a badge as `[count, level]`, level 1 the first there is. */
internal fun theirBadges(list:JSONObject,player:JSONObject):List<BadgeRow> {
    val had=player.child("badges")
    val earned=player.child("earned")
    val rows=JSONArray()
    for(id in had.keys()) {
        val v=had.optJSONArray(id) ?: continue
        val row=obj("id" to id,"count" to v.optInt(0),"earned" to if(earned.has(id))obj("at" to earned.optLong(id)) else obj())
        listOf("beginner","club","pro").getOrNull(v.optInt(1)-1)?.let {row.put("level",it)}
        rows.put(row)
    }
    return badgeRows(list,JSONObject().put("badges",rows))
}
/** What a tag names: a pitch's card, a player's page or a game's replay. */
fun Game.byTag(tag:String) {
    val id=tag.trim().removePrefix("#").uppercase()
    if(!id.matches(Regex("[A-Z0-9]{8}"))) {error="Check the tag.";return}
    runTask {
        val found=try {tagRecord(id)} catch(e:Refusal) {
            if(e.status!=404)throw e
            error=GONE;return@runTask
        }
        val record=found.child("pitch")
        when(found.str("kind")) {
            "player" -> openPlayer("#$id",found.child("player"))
            "pitch" -> openTagged(record)
            else -> openTaggedGame(found)
        }
    }
}
/** A pitch found by its tag. The answer may hold its code back: then there is a card and no way in. */
private fun Game.openTagged(p:JSONObject) {
    if(Transport.validCode(p.str("code")))pitchCard(p.str("code"))
    else openPitch(PitchOpen("").also {it.record=p})
}
