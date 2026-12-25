package com.throwingwood.app

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import com.throwingwood.engine.*
import com.throwingwood.pitch.*
import kotlinx.coroutines.CancellationException
import org.json.JSONObject
import kotlin.math.*

// The You tab, Your games and Settings, as the web's (src/ui/look/you.jsx, settings.jsx).

fun Game.tagLink(tag:String)="https://play.throwingwood.com/t/"+tag.removePrefix("#")

/** What each platform does its own way with the account: share its link, save its data, and leave, each at once. */
class AccountDesk(val share:()->Unit,val export:()->Unit,val signOut:(Boolean)->Unit,val erase:()->Unit)

/** "Snow king · Duluth, Minnesota": the face's name, and the city when it is set. */
internal fun Game.kingLine(tx:Phrases):String {
    val city=card.child("city")
    return listOf(faceName(face,tx),PitchSocial.place(city.str("name"),city.str("region")))
        .filter {it.isNotEmpty()}.joinToString(" · ")
}

@Composable internal fun YouPage(g:Game,wide:Boolean,modifier:Modifier=Modifier) {
    val tx=LocalPhrases.current
    val desk=accountDesk(g)
    LaunchedEffect(g.accountId) {g.askPitches()}
    val rows=badgeRows(g.definitions,g.badges)
    val pitches=g.yourPitches
    val made=g.card.length()>0
    val head:@Composable ()->Unit={YouHead(g,wide,made)}
    val main:@Composable ColumnScope.()->Unit={
        if(!made)Column(Modifier.outline(LocalSkin.current.field,12).padding(14.dp),Arrangement.spacedBy(12.dp)) {
            Copy(tx("No profile yet. Make one so players see your name and king."))
            Act(tx("MAKE YOUR PROFILE"),"make-card",color=Gold) {g.push(Page.EDIT)}
        }
        if(rows.any {it.id=="played"} && g.badges.has("badges")) {
            val games=rows.first {it.id=="played"}.count ?: 0
            val won=rows.find {it.id=="winner"}?.count ?: 0
            Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                Stat(tx.count(games),tx("games"))
                Stat("${if(games>0)(100.0*min(won,games)/games).roundToInt() else 0}%",tx("won"))
                if(pitches!=null)Stat(tx.count(pitches.size),tx("pitches"))
            }
        }
    }
    val acts:@Composable ()->Unit={
        if(made)Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            Act(tx("EDIT"),"edit-player-card",Modifier.weight(1f),Color.White) {g.push(Page.EDIT)}
            Act(tx("SHARE"),"share-card",Modifier.weight(1f),Color.White,onTap=desk.share)
        }
    }
    val links:@Composable ColumnScope.()->Unit={
        if(rows.isNotEmpty() && g.enabled("badges"))BadgeStrip(g,rows,if(wide)6 else 4)
        LinkRow(tx("Games and replays"),tx("Every game you played"),"your-games") {
            g.runTask {g.games=g.api.send("account/games");g.push(Page.GAMES)}
        }
        if(pitches!=null && g.enabled("pitches")) {
            val named=pitches.sortedWith(compareByDescending<JSONObject> {it.optInt("plays")}.thenByDescending {it.optLong("last")}).take(2)
            LinkRow(tx("Your pitches"),if(named.isEmpty())tx("None yet") else named.joinToString {it.label(tx)},"your-pitches") {g.tab(Page.PITCHES)}
        }
        LinkRow(tx("Settings and account"),tx("Sound, throw, sign out"),"settings-and-account") {g.push(Page.SETTINGS)}
    }
    if(wide)TabPage(g,tx("You"),true,modifier,head={
        Row(horizontalArrangement=Arrangement.spacedBy(32.dp)) {
            Column(Modifier.width(380.dp),Arrangement.spacedBy(16.dp)) {head();main();acts()}
            Column(Modifier.weight(1f),Arrangement.spacedBy(12.dp),content=links)
        }
    }) {} else TabPage(g,tx("You"),false,modifier,head=head) {
        main()
        Column(verticalArrangement=Arrangement.spacedBy(10.dp),content=links)
        acts()
    }
}
@Composable private fun YouHead(g:Game,wide:Boolean,made:Boolean) {
    val tx=LocalPhrases.current
    val face:@Composable ()->Unit={
        val size=if(wide)128.dp else 88.dp
        Art("Art/avatars/${g.face}-256.png",Modifier.size(size).plateShadow((size.value/2).toInt(),3).clip(CircleShape).background(Paper).border(3.dp,Ink,CircleShape))
    }
    val who:@Composable (Modifier)->Unit={m->
        Column(m) {
            PopTitle(if(made)g.name else tx("You"),36,Modifier.semantics {heading()})
            FlowRow(horizontalArrangement=Arrangement.spacedBy(10.dp),verticalArrangement=Arrangement.spacedBy(4.dp),itemVerticalAlignment=Alignment.CenterVertically) {
                val tag=g.me.str("tag")
                if(tag.isNotEmpty())TagLine(tag)
                if(made)Strong(g.kingLine(tx),size=15)
            }
        }
    }
    if(wide)Column(verticalArrangement=Arrangement.spacedBy(14.dp)) {face();who(Modifier)}
    else Row(horizontalArrangement=Arrangement.spacedBy(14.dp),verticalAlignment=Alignment.CenterVertically) {face();who(Modifier.weight(1f))}
}
/** A player's tag with COPY, which says COPIED for a moment (the web's src/ui/tag-line.jsx). */
@Composable internal fun TagLine(tag:String,chip:Boolean=false) {
    val tx=LocalPhrases.current
    @Suppress("DEPRECATION") // the clipboard that replaces it suspends and is made of each platform's own clip
    val clipboard=LocalClipboardManager.current
    var copied by remember(tag) {mutableStateOf(0)}
    LaunchedEffect(copied) {if(copied>0) {kotlinx.coroutines.delay(1600);copied=0}}
    if(chip)return Row(horizontalArrangement=Arrangement.spacedBy(10.dp),verticalAlignment=Alignment.CenterVertically) {
        Text(tag,Modifier.outline(LocalSkin.current.field,6,2).padding(7.dp,5.dp),fontFamily=androidx.compose.ui.text.font.FontFamily.Monospace,
            fontWeight=FontWeight.Bold,fontSize=14.sp,lineHeight=16.sp,color=Ink)
        Quiet(tx(if(copied>0)"COPIED" else "COPY"),"copy-tag",Modifier.semantics {contentDescription=tx("Copy")+" "+tag}) {clipboard.setText(AnnotatedString(tag));copied++}
    }
    val color=if(copied>0)Ink else Muted
    Row(horizontalArrangement=Arrangement.spacedBy(6.dp),verticalAlignment=Alignment.CenterVertically) {
        Text(tag,fontFamily=Body,fontWeight=FontWeight.Bold,fontSize=13.sp,letterSpacing=.52.sp,color=Muted)
        Box(Modifier.heightIn(min=40.dp).press(id="copy-tag") {clipboard.setText(AnnotatedString(tag));copied++}
            .semantics {contentDescription=tx("Copy")+" "+tag},Alignment.Center) {
            Text(tx(if(copied>0)"COPIED" else "COPY"),Modifier.border(2.dp,if(copied>0)Ink else Muted.copy(.4f),RoundedCornerShape(4.dp)).padding(6.dp,1.dp),
                fontFamily=Body,fontWeight=FontWeight.Bold,fontSize=11.sp,letterSpacing=.66.sp,color=color)
        }
    }
}
@Composable private fun RowScope.Stat(n:String,word:String)=
    Column(Modifier.weight(1f).outline(LocalSkin.current.field,10,2).semantics(mergeDescendants=true) {}.padding(6.dp,10.dp),horizontalAlignment=Alignment.CenterHorizontally) {
        Heading(n,30);Copy(word,color=Muted,size=14)
    }
@Composable private fun BadgeStrip(g:Game,rows:List<BadgeRow>,coins:Int) {
    val tx=LocalPhrases.current
    val had=newestBadges(rows)
    val words=when(had.size) {0->tx("NO BADGES YET");1->tx("1 BADGE");else->tx("{0} BADGES",had.size)}
    Row(Modifier.fillMaxWidth().heightIn(min=66.dp).press(id="you-badges") {g.tab(Page.BADGES)}.outline(WoodFill,10,2)
        .semantics(mergeDescendants=true) {}.padding(14.dp,8.dp),Arrangement.spacedBy(12.dp),Alignment.CenterVertically) {
        Row(Modifier.weight(1f),Arrangement.spacedBy(4.dp)) {for(b in had.take(coins))Coin(g,b,48.dp)}
        Heading(words,20)
    }
}
/** The account's own pitches, for the count and the two played most. */
internal suspend fun Game.askPitches() {
    if(!signed || !enabled("pitches"))return
    val owner=accountId
    try {
        val list=api.send("account/pitches").items("pitches")
        if(owner==accountId)yourPitches=list
    } catch(e:CancellationException) {throw e} catch(_:Exception) { /* the row waits for the next time */ }
}

// ---------- Settings ----------

@Composable internal fun SettingsPage(g:Game,wide:Boolean,modifier:Modifier=Modifier) {
    val tx=LocalPhrases.current
    val say=messages()
    val desk=accountDesk(g)
    val state=g.language
    LaunchedEffect(g,g.accountId) {g.refreshLanguage()}
    TabPage(g,tx("Settings"),wide,modifier,back=true) {
        Column(Modifier.align(Alignment.CenterHorizontally).widthIn(max=640.dp).fillMaxWidth(),Arrangement.spacedBy(16.dp)) {
            if(!g.signed)GuestName(g)
            SettingsPart(tx("This device")) {DeviceRows(g)}
            SettingsPart(tx("Your games")) {
                SettingRow(tx("Throw"),tx(g.backyard.level.title()),"throw",locked=if(g.throwLocked)tx(PitchSocial.THROW_LOCKED) else null) {
                    g.choose(tx("Throw"),listOf("easy","standard","hard").map {it to tx(it.title())},g.backyard.level,
                        tx("Easy swings slower. Hard has smaller targets.")) {next->
                        if(next!=g.backyard.level && g.localGames!=null && g.canTrackHand())g.counts.add(Counts.Event.LEVEL_CHANGED)
                        g.chooseThrow(next)
                    }
                }
                SettingRow(say("language.title"),say("language."+(state.choice ?: "automatic")),"language",
                    locked=if(state.saving)say("language.saving") else null) {
                    g.choose(say("language.title"),(listOf(null)+LanguagePreference.choices).map {(it ?: "auto") to say("language."+(it ?: "automatic"))},
                        state.choice ?: "auto",say(if(g.signed)"language.account" else "language.guest")) {next->
                        state.choose(next.takeIf {it!="auto"}) {g.saveGuestLanguage()}
                    }
                }
                if(state.failed)Copy(say("language.failed"),Modifier.padding(14.dp,8.dp).semantics {liveRegion=LiveRegionMode.Polite},Red,14)
                // English is what the game is written in: nothing is translated there
                if(state.effective!="en")SettingRow(tx("Does a translation sound wrong? Tell us."),"","translation-wrong") {g.push(Page.TRANSLATION)}
            }
            if(g.signed) {
                val me=g.me
                SettingsPart(tx("Account")) {
                    SettingRow(tx("Signed in as"),me.str("email").ifEmpty {me.str("tag")},"account-email",open=null)
                    MethodsRow(g,listOfNotNull(tx("Email").takeIf {!me.optBoolean("emailDisabled")},
                        "Apple".takeIf {"apple" in me.strings("linked")},"Steam".takeIf {"steam" in me.strings("linked")}).joinToString())
                    val news=me.optBoolean("newsletter")
                    SettingRow(tx("Newsletter"),tx(if(news)"On" else "Off"),"newsletter",enabled=!g.busy) {
                        g.onOff(tx("Newsletter"),news) {on->g.runTask {
                            val owner=g.accountId
                            val account=g.api.send("account/newsletter","PUT",obj("on" to on)).getJSONObject("account")
                            if(owner==g.accountId)g.accountSaved(account)
                        }}
                    }
                    SettingRow(tx("Download my data"),"","export-account",enabled=!g.busy,open=desk.export)
                }
            } else if(g.pitch==null && g.accounts && g.enabled("accounts"))Act(tx("Sign in"),"sign-in",color=Gold) {g.push(Page.ACCOUNT)}
            SettingsPart(tx("More")) {MoreRows(g)}
            if(g.signed) {
                Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                    Act(tx("Sign out"),"sign-out",Modifier.weight(1f),enabled=!g.busy) {desk.signOut(false)}
                    val all=tx("Sign out everywhere")
                    Act(tx("EVERYWHERE"),"sign-out-everywhere",Modifier.weight(1f).semantics {contentDescription=all},enabled=!g.busy) {
                        g.ask(tx("Sign out everywhere?"),listOf(tx("Every phone and browser signed in as you signs out. Your games and badges stay.")),
                            tx("SIGN OUT EVERYWHERE"),"signout-all") {desk.signOut(true)}
                    }
                }
                Box(Modifier.align(Alignment.CenterHorizontally).heightIn(min=48.dp).press(!g.busy,"delete-account") {
                    g.ask(tx("Delete your account?"),listOf(tx("Your name, profile, badges and pitches go for good."),
                        tx("Games you played stay in the other players' logs under your tag, {0}.",g.me.str("tag")),tx("This can't be undone.")),
                        tx("DELETE ACCOUNT"),"delete",desk.erase)
                },Alignment.Center) {
                    Text(tx("DELETE ACCOUNT"),fontFamily=Head,fontSize=18.sp,color=Red,textDecoration=TextDecoration.Underline)
                }
            }
            Box(Modifier.align(Alignment.CenterHorizontally)) {VersionLine(g)}
        }
    }
}
/** On or Off, in a card. */
internal fun GameCore.onOff(title:String,now:Boolean,set:(Boolean)->Unit)=
    choose(title,listOf("on" to phrases("On"),"off" to phrases("Off")),if(now)"on" else "off") {set(it=="on")}

/** Settings' rows on both platforms after their own. */
@Composable internal fun MotionRow(g:Game,now:Boolean,set:(Boolean)->Unit) {
    val tx=LocalPhrases.current
    SettingRow(tx("Reduce motion"),tx(if(now)"On" else "Off"),"reduce-motion") {g.onOff(tx("Reduce motion"),now,set)}
}
@Composable private fun GuestName(g:Game) {
    val tx=LocalPhrases.current
    SettingsPart(tx("Your name for now")) {
        Column(Modifier.padding(14.dp,10.dp,14.dp,12.dp),Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement=Arrangement.spacedBy(10.dp),verticalAlignment=Alignment.CenterVertically) {
                Art("Art/avatars/${g.face}-256.png",Modifier.size(46.dp).clip(CircleShape).border(3.dp,Ink,CircleShape))
                Heading(g.name,22,Modifier.weight(1f))
                Act(tx("Shuffle"),"shuffle",Modifier) {g.shuffleName()}
            }
            Copy(tx("A name we picked for you. Players see it on the pitch."),color=Muted,size=14)
        }
    }
}
/** A white part of Settings: its heading, then its rows from edge to edge. */
@Composable internal fun SettingsPart(title:String,rows:@Composable ColumnScope.()->Unit)=
    Column(Modifier.fillMaxWidth().outline(LocalSkin.current.field,10,2)) {
        Heading(title.uppercase(),19,Modifier.padding(14.dp,12.dp,14.dp,2.dp).semantics {heading()})
        // each row draws the line over it; the first one's is cut off under the heading
        Column(Modifier.clipToBounds().layout {rowsIn,room->
            val part=rowsIn.measure(room)
            val line=2.dp.roundToPx()
            layout(part.width,(part.height-line).coerceAtLeast(0)) {part.place(0,-line)}
        },content=rows)
    }
/** A setting: its name, what it is now and a chevron. [open] null: it is only shown; [locked] says why it cannot be opened now. */
@Composable internal fun SettingRow(label:String,value:String,id:String,enabled:Boolean=true,locked:String?=null,open:(()->Unit)?) {
    val go=if(locked==null)open else null
    Column(Modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().height(2.dp).background(WoodFill))
        Row((if(go!=null)Modifier.press(enabled,id,go) else Modifier).fillMaxWidth().heightIn(min=52.dp).semantics(mergeDescendants=true) {}
            .padding(14.dp,6.dp,12.dp,6.dp),Arrangement.spacedBy(10.dp),Alignment.CenterVertically) {
            // the name keeps its room; a long address beside it is cut short
            Text(label,if(value.isEmpty() && locked==null)Modifier.weight(1f) else Modifier.widthIn(max=200.dp),fontFamily=Body,fontWeight=FontWeight.SemiBold,fontSize=16.sp,lineHeight=20.sp,color=Ink)
            if(value.isNotEmpty())Text(value,Modifier.weight(1f),fontFamily=Body,fontWeight=FontWeight.Bold,fontSize=16.sp,lineHeight=20.sp,
                maxLines=1,overflow=TextOverflow.Ellipsis,textAlign=TextAlign.End,color=Muted)
            if(locked!=null)Text(locked,Modifier.widthIn(max=150.dp),fontFamily=Body,fontSize=13.sp,lineHeight=16.sp,textAlign=TextAlign.End,color=Muted)
            else if(go!=null)Drawing(listOf("M9 18l6-6-6-6"),20.dp)
        }
    }
}
