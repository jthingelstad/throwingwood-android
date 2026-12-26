package com.throwingwood.app

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import com.throwingwood.engine.*
import com.throwingwood.pitch.*
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject

// The Locker and its Shop, as the web's (src/ui/look/locker.jsx, shop.jsx, src/ui/chips.js).

/** Every emote to buy, by its price: a tier with none left is out. */
internal fun GameCore.market()=listOf("beginner","club","pro","flags").map {tier->
    tier to known.filter {it.str("tier","flags")==tier && it.str("id") !in owned}
}.filter {it.second.isNotEmpty()}

/** What is left of today's paid games, Kubb's and the modes' together. */
internal fun chipsToday(chips:JSONObject,tx:Phrases):String {
    val kubb=chips.child("today")
    val days=modeDays(chips)
    val of=kubb.optInt("of",5)+days.sumOf {it.of}
    val paid=kubb.optInt("paid").coerceIn(0,kubb.optInt("of",5))+days.sumOf {it.paid}
    return chipGames(of-paid,paid,tx)
}
internal fun chipGames(left:Int,paid:Int,tx:Phrases)=when {
    left<=0 -> tx("More at midnight")
    paid==0 -> if(left==1)tx("1 chip game today") else tx("{0} chip games today",left)
    else -> if(left==1)tx("1 more chip game today") else tx("{0} more chip games today",left)
}

/** A tap on an owned emote: into the favorites at the end, or out. Shown at once, saved behind it. */
fun Game.star(id:String) {
    val now=favorites
    val next=if(id in now)now-id else now+id
    if(next.size>Tunes.FAV_MAX) {toast="You have eight favorites. Take one off first.";return}
    if(next.isEmpty()) {toast="Keep at least one favorite.";return}
    emotes=JSONObject(emotes.toString()).put("fav",JSONArray(next))
    // one save at a time, each with the newest list
    if(starring)return
    starring=true
    runTask(false) {
        val owner=accountId
        try {
            do {
                val sent=favorites
                val answer=api.send("account/emotes/fav","PUT",obj("fav" to JSONArray(sent)))
                if(owner!=accountId)return@runTask
                val changed=favorites!=sent
                if(!changed)emotes=answer
            } while(changed)
        } catch(e:CancellationException) {throw e}
        catch(_:Exception) {
            toast="That did not work. Try again."
            if(owner==accountId)loadRewards()
        } finally {starring=false}
    }
}

/** The chips card, the day's chips and SHOP beside the emotes in a wide window, above them on a phone. */
@Composable internal fun LockerPage(g:Game,wide:Boolean,modifier:Modifier=Modifier) {
    val tx=LocalPhrases.current
    val shop=g.enabled("emotes")
    TabPage(g,tx("Locker"),wide,modifier,action={
        if(shop && !wide)Act(tx("SHOP"),"emote-shop",Modifier,Gold) {g.push(Page.SHOP)}
    }) {
        if(wide)Row(horizontalArrangement=Arrangement.spacedBy(28.dp)) {
            Column(Modifier.width(340.dp).plateShadow(14,5).outline(LocalSkin.current.field,14).padding(16.dp),Arrangement.spacedBy(16.dp)) {
                ChipsCard(g,true)
                ChipsDay(g)
                if(shop)Act(tx("SHOP"),"emote-shop",color=Gold) {g.push(Page.SHOP)}
            }
            Column(Modifier.weight(1f),Arrangement.spacedBy(16.dp)) {OwnEmotes(g,8,3)}
        } else {
            ChipsCard(g,false)
            OwnEmotes(g,4,3)
            ChipsDay(g)
        }
        MostUsed(g)
    }
}
@Composable private fun ChipsCard(g:Game,plain:Boolean) {
    val tx=LocalPhrases.current
    val known=chipsKnown(g.chips)
    val n=g.chips.optInt("balance")
    Row(if(plain)Modifier else Modifier.fillMaxWidth().outline(WoodFill,14).padding(14.dp,12.dp),
        Arrangement.spacedBy(12.dp),Alignment.CenterVertically) {
        Chip(if(plain)72.dp else 64.dp)
        Column(Modifier.semantics(mergeDescendants=true) {}) {
            if(known)Heading(tx.count(n),if(plain)48 else 40)
            Strong(if(known)tx(if(n==1)"chip" else "chips")+" · "+chipsToday(g.chips,tx) else tx("Chips"),size=15)
        }
    }
}
/** Today's five kubbs, a line for each game mode's day and what the last chips were for. */
@Composable private fun ChipsDay(g:Game) {
    if(!chipsKnown(g.chips))return
    val tx=LocalPhrases.current
    val today=g.chips.child("today")
    val of=today.optInt("of",5)
    val left=of-today.optInt("paid").coerceIn(0,of)
    val streak=g.chips.optInt("streak")
    val days=modeDays(g.chips)
    Column(verticalArrangement=Arrangement.spacedBy(10.dp)) {
        Box(Modifier.fillMaxWidth().height(2.dp).background(WoodFill))
        Row(Modifier.fillMaxWidth(),Arrangement.SpaceBetween) {
            Strong(tx("Chips"),Modifier.semantics {heading()},15,Muted)
            if(streak>=2)Copy(tx("{0} wins in a row",streak),color=Muted)
        }
        if(days.isNotEmpty())Strong("Kubb")
        Row(horizontalArrangement=Arrangement.spacedBy(10.dp),verticalAlignment=Alignment.CenterVertically) {
            Row(Modifier.height(24.dp).semantics {contentDescription=tx("{0} of {1} kubbs standing",left,of)},Arrangement.spacedBy(5.dp),Alignment.Bottom) {
                val round=RoundedCornerShape(2.dp)
                for(i in 0 until of)if(i<left)Box(Modifier.size(10.dp,22.dp).background(WoodFill,round).border(2.dp,Ink,round))
                    else Box(Modifier.size(22.dp,10.dp).border(2.dp,Muted,round))
            }
            Copy(when {
                left==of -> tx("{0} matches today earn chips.",of)
                left==1 -> tx("1 more match earns chips today.")
                left>0 -> tx("{0} more matches earn chips today.",left)
                else -> tx("All five down. More at midnight.")
            },Modifier.weight(1f),Muted)
        }
        for(day in days)Row(Modifier.fillMaxWidth().semantics(mergeDescendants=true) {},Arrangement.spacedBy(10.dp)) {
            Strong(day.name,Modifier.weight(1f))
            Copy(chipGames(day.of-day.paid,day.paid,tx),color=Muted)
        }
        val payments=chipPayments(g.chips).take(5)
        if(payments.isEmpty() && g.chips.optInt("balance")==0)Copy(tx("Play a match to earn your first chips."),color=Muted)
        for(entry in payments) {
            val (words,parts)=chipRow(entry,tx,{id->g.definitions.items("badges").find {it.str("id")==id}?.str("name")},
                {id->g.known.find {it.str("id")==id}?.str("name")})
            Row(Modifier.fillMaxWidth().semantics(mergeDescendants=true) {},Arrangement.spacedBy(10.dp)) {
                Column(Modifier.weight(1f)) {
                    Strong(words)
                    if(parts.isNotEmpty())Copy(parts,color=Muted,size=14)
                }
                Gifts.amount(entry,tx::count)?.let {Strong(it)}
            }
        }
    }
}
@Composable private fun OwnEmotes(g:Game,per:Int,newest:Int) {
    val tx=LocalPhrases.current
    val fav=g.favorites
    if(g.known.isEmpty() || !g.emotes.has("owned")) {Copy(tx("Loading..."),color=Muted);return}
    val byId=g.known.associateBy {it.str("id")}
    val mine=fav.mapNotNull(byId::get)+g.known.filter {it.str("id") in g.owned && it.str("id") !in fav}
    PartHead(tx("Your emotes"),tx("{0} of {1}",mine.size,g.known.size))
    Cells(mine,per,10.dp,10.dp) {e,cell->
        val id=e.str("id")
        val on=id in fav
        val name=tx(e.str("name"))
        Box(cell.press(id="emote-star") {g.star(id)}
            .clearAndSetSemantics {contentDescription=name;selected=on;role=Role.Checkbox;onClick {g.star(id);true}}) {
            Box((if(on)Modifier.plateShadow(10,3) else Modifier).fillMaxWidth().outline(LocalSkin.current.field,10,if(on)3 else 2).padding(6.dp)) {
                EmoteTile(g,e,Modifier.fillMaxWidth())
            }
            if(id in g.freshEmotes)FixedType {
                Text(tx("NEW"),Modifier.padding(4.dp).background(Gold,RoundedCornerShape(6.dp)).border(2.dp,Ink,RoundedCornerShape(6.dp)).padding(5.dp,1.dp),
                    fontFamily=Head,fontSize=13.sp,lineHeight=15.sp,color=LocalSkin.current.onGold)
            }
            if(on)Box(Modifier.align(Alignment.TopEnd).offset(9.dp,(-9).dp).size(24.dp).outline(Gold,12,2),Alignment.Center) {Star()}
        }
    }
    Row(horizontalArrangement=Arrangement.spacedBy(6.dp),verticalAlignment=Alignment.CenterVertically) {
        Star();Copy(tx("{0} of {1} favorites",fav.size,Tunes.FAV_MAX),color=Muted)
    }
    if(g.enabled("emotes")) {
        PartHead(tx("New in the shop"))
        val new=g.known.withIndex().filter {it.value.str("id") !in g.owned}.sortedByDescending {it.value.optInt("n",it.index)}.take(newest).map {it.value}
        if(new.isEmpty())Copy(tx("You have every emote. Nice!"),color=Muted) else BoxWithConstraints {
            // a phone's three fill the row; a wide window's are the Shop's own size
            ShopTiles(g,new,if(per>4)shopRow(maxWidth) else 3,if(per>4)16.dp else 10.dp)
        }
    }
}
@Composable private fun Star()=Drawing(listOf("M12 2.6l2.9 5.9 6.5.9-4.7 4.6 1.1 6.5-5.8-3-5.8 3 1.1-6.5L2.6 9.4l6.5-.9z"),14.dp,LocalSkin.current.onGold,filled=true)
@Composable private fun MostUsed(g:Game) {
    val tx=LocalPhrases.current
    val used=g.emotes.child("used")
    val top=g.known.filter {used.optInt(it.str("id"))>0}.sortedByDescending {used.optInt(it.str("id"))}.take(3)
    if(top.isEmpty())return
    PartHead(tx("Most used"),size=22)
    Cells(top,3,10.dp,10.dp) {e,cell->
        Column(cell.semantics(mergeDescendants=true) {},horizontalAlignment=Alignment.CenterHorizontally) {
            EmoteTile(g,e,Modifier.widthIn(max=140.dp).fillMaxWidth())
            Heading(tx(e.str("name")),16)
            Copy(tx("{0} times",tx.count(used.optInt(e.str("id")))),color=Muted,size=14)
        }
    }
}
/** How many tiles of at least 168 stand in a wide window's row. */
private fun shopRow(room:Dp)=((room+16.dp)/184.dp).toInt().coerceAtLeast(3)
/** Emotes to buy: each on grass with its price; one that costs more than the balance is paler. */
@Composable private fun ShopTiles(g:Game,list:List<JSONObject>,per:Int,gap:Dp) {
    val tx=LocalPhrases.current
    Cells(list,per,gap,gap) {e,cell->
        val price=g.price(e)
        val short=price>g.chips.optInt("balance")
        val name=tx(e.str("name"))
        Column(cell.press(id="emote-shop-tile") {g.offerEmote(e)}.outline(LocalSkin.current.field,12,2)
            .clearAndSetSemantics {contentDescription=name+", "+tx.balance(price);role=Role.Button;onClick {g.offerEmote(e);true}},
            horizontalAlignment=Alignment.CenterHorizontally) {
            BoxWithConstraints(Modifier.fillMaxWidth().background(Grass).clipToBounds().padding(4.dp,4.dp,4.dp,2.dp)) {
                EmoteTile(g,e,Modifier.fillMaxWidth().padding(top=maxWidth*.1f),1.6f)
            }
            Box(Modifier.fillMaxWidth().height(2.dp).background(Ink))
            Price(price,15,Modifier.padding(6.dp),if(short)Muted else Ink,if(short).45f else 1f)
        }
    }
}
@Composable private fun Price(n:Int,size:Int,modifier:Modifier=Modifier,color:Color=Ink,chip:Float=1f) {
    val tx=LocalPhrases.current
    Row(modifier.semantics(mergeDescendants=true) {contentDescription=tx.balance(n)},Arrangement.spacedBy(5.dp),Alignment.CenterVertically) {
        Box(Modifier.alpha(chip)) {Chip((size+3).dp)}
        Text(tx.count(n),Modifier.clearAndSetSemantics {},fontFamily=if(size>20)Head else Body,fontWeight=FontWeight.Bold,fontSize=size.sp,color=color)
    }
}

@Composable internal fun ShopPage(g:Game,wide:Boolean,modifier:Modifier=Modifier) {
    val tx=LocalPhrases.current
    TabPage(g,tx("Shop"),wide,modifier,back=true) {
        val market=g.market()
        when {
            g.known.isEmpty() || !g.emotes.has("owned") -> Copy(tx("Loading..."),color=Muted)
            market.isEmpty() -> Copy(tx("You have every emote. Nice!"),color=Muted)
            else -> BoxWithConstraints {
                val per=if(wide)shopRow(maxWidth) else 3
                Column(verticalArrangement=Arrangement.spacedBy(16.dp)) {
                    for((tier,list) in market) {PartHead(tx(tier.title()));ShopTiles(g,list,per,if(wide)16.dp else 10.dp)}
                }
            }
        }
    }
}

/** The Shop's card: the emote plays, heard, and BUY is the one tap. */
internal fun GameCore.offerEmote(e:JSONObject) {
    shopElsewhere=false
    show(phrases(e.str("name"))) {EmoteOffer(e)}
}
@Composable private fun EmoteOffer(e:JSONObject) {
    val g=LocalGame.current
    val tx=LocalPhrases.current
    val id=e.str("id")
    val price=g.price(e)
    val balance=g.chips.optInt("balance")
    val had=remember {id in g.owned}
    val owned=id in g.owned
    var again by remember {mutableIntStateOf(0)}
    // smaller in a low window (a phone on its side), so the card fits
    val most=with(LocalDensity.current) {LocalWindowInfo.current.containerSize.height.toDp()}*.4f*(164/124f)
    Box(Modifier.fillMaxWidth().outline(Grass,12,2).clipToBounds().padding(start=16.dp,top=4.dp,end=16.dp),Alignment.TopCenter) {
        key(again) {EmoteTile(g,e,Modifier.widthIn(max=minOf(360.dp,most)).fillMaxWidth(),play=true)}
    }
    Row(horizontalArrangement=Arrangement.spacedBy(12.dp),verticalAlignment=Alignment.CenterVertically) {
        Heading(tx(e.str("name")),28,Modifier.weight(1f).semantics {heading()})
        RoundButton("M3 12a9 9 0 1 0 9-9 9.75 9.75 0 0 0-6.74 2.74L3 8M3 3v5h5",tx("Replay"),"emote-replay") {again++}
    }
    Row(Modifier.fillMaxWidth().heightIn(min=52.dp),Arrangement.spacedBy(12.dp),Alignment.CenterVertically) {
        if(price>0)Price(price,28)
        Spacer(Modifier.weight(1f))
        when {
            owned -> Strong(tx(if(had)"Owned" else "Yours!"),Modifier.background(Gold,RoundedCornerShape(20.dp)).border(2.dp,Ink,RoundedCornerShape(20.dp))
                .padding(16.dp,6.dp).semantics {liveRegion=LiveRegionMode.Polite},17,LocalSkin.current.onGold)
            price>balance -> Strong(tx("Need {0} more",tx.count(price-balance)),size=17,color=Muted)
            else -> Act(tx("BUY"),"emote-buy",Modifier.widthIn(min=110.dp),Gold,g.signed && !g.busy && price>0) {g.runTask {g.buy(id)}}
        }
    }
    if(g.shopElsewhere) {
        Copy(tx(ACTIVE_SHOP))
        Act(tx(ACTIVE_USE_HERE),"shop-use-here",enabled=!g.busy) {g.runTask {g.useHere()}}
    }
    // bought here: seen for a moment, then the card goes and the Locker has it
    if(owned && !had)LaunchedEffect(Unit) {
        g.freshEmotes+=id
        delay(1400)
        g.over=null
    }
}
