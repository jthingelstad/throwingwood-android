package com.throwingwood.app

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*
import com.throwingwood.engine.*
import com.throwingwood.renderer.*
import org.json.JSONArray
import org.json.JSONObject

import android.graphics.BitmapFactory
import android.media.MediaPlayer
import android.widget.ImageView
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.viewinterop.AndroidView
import com.github.penfeizhou.animation.apng.APNGDrawable
import kotlinx.coroutines.*
import java.io.File

@Composable fun Collection(g:Game) {
    when(g.page) {
        Page.BADGES -> Badges(g)
        Page.LOCKER -> {
            CardBox {
                Line {
                    Art("chip.png",Modifier.size(66.dp))
                    Column {
                        Title("${g.chips.optInt("balance")} chips",32)
                        val t=g.chips.child("today")
                        Copy("${t.optInt("paid")} of ${t.optInt("of")} games paid today")
                        Copy("Win streak · ${g.chips.optInt("streak")}")
                    }
                }
                if(g.enabled("emotes"))Act("Emote shop",id="emote-shop",color=Gold){g.push(Page.SHOP)}
            }
            CardBox {
                Title("Quick eight")
                Copy("Choose an emote to preview it or change your favorites.")
                Grid(g,g.favorites.mapNotNull { id->g.known.find{it.str("id")==id} })
                Title("My emotes · ${g.owned.size}")
                Grid(g,g.known.filter { it.str("id") in g.owned })
            }
            CardBox {
                Title("Recent chips")
                if(g.chips.items("recent").isEmpty())Copy("Play a game or earn a badge to collect chips.")
                g.chips.items("recent").forEach {entry->
                    Line {
                        Copy(listOf("kind","badge","level","emote","opponent").map{entry.str(it).title()}.filter{it.isNotEmpty()}.joinToString(" · "),Modifier.weight(1f))
                        val n=entry.optInt("amount")
                        Title(if(n>0)"+$n" else n.toString(),20)
                    }
                }
            }
        }
        Page.EMOTE -> {
            val item=g.selected
            val id=item.str("id")
            val owned=id in g.owned
            var attempt by remember {mutableIntStateOf(0)}
            var buy by remember {mutableStateOf(false)}
            val fav=g.favorites
            val price=g.emotes.child("prices").optInt(item.str("tier","flags"))
            CardBox {
                Title(item.str("name"))
                Copy(item.str("motion"))
                key(attempt){Emote(g,item,"collection",true,Modifier.fillMaxWidth())}
                Act("Preview again",id="preview-again"){attempt++}
                if(owned) {
                    val selected=id in fav
                    if(!selected && fav.size>=8) Copy("Remove a favorite to make room in your quick eight.")
                    Act(if(selected)"Remove favorite" else "Add favorite",color=Gold,enabled=!g.busy && if(selected)fav.size>1 else fav.size<8) {
                        val next=if(selected) fav-id else fav+id
                        g.runTask{g.api.send("account/emotes/fav","PUT",obj("fav" to JSONArray(next)));g.emotes=g.api.send("account/emotes")}
                    }
                    if(selected && fav.first()!=id) Act("Move to front",id="move-to-front"){
                        g.runTask {g.api.send("account/emotes/fav","PUT",obj("fav" to JSONArray(listOf(id)+(fav-id))));g.emotes=g.api.send("account/emotes")}
                    }
                    Copy("Used ${g.emotes.child("used").optInt(id)} times")
                } else {
                    Copy("Your balance · ${g.chips.optInt("balance")} chips")
                    Act("Buy · $price chips",color=Gold,enabled=g.signed && !g.busy && price>0 && price<=g.chips.optInt("balance")){buy=true}
                }
            }
            if(buy)Confirm("Buy ${item.str("name")}?","Spend $price chips from your Locker.","Buy",{buy=false}){
                g.runTask {
                    g.emotes=g.api.send("account/emotes/buy","POST",obj("id" to id))
                    g.chips=g.api.send("account/chips")
                    g.toast="Added to your Locker"
                }
            }
        }
        Page.PICK -> CardBox {
            Title("Quick eight")
            Grid(g,g.favorites.mapNotNull{id->g.known.find {it.str("id")==id}})
            Title("All my emotes")
            Grid(g,g.known.filter{it.str("id") in g.owned})
        }
        else -> {
            var tier by remember {mutableStateOf("all")}
            CardBox {
                Title("Emote shop")
                Choice("",tier,listOf("all","beginner","club","pro","flags")){tier=it}
                Grid(g,g.known.filter { tier=="all" || it.str("tier","flags")==tier })
            }
        }
    }
}
@Composable fun Badges(g:Game){
    val all=g.definitions.items("badges")
    val earned=g.badges.items("badges").associateBy {it.str("id")}
    var filter by remember {mutableStateOf("all")}
    var picked by remember {mutableStateOf<JSONObject?>(null)}
    val levels=g.badges.optInt("levels")
    Title("Badges · $levels "+if(levels==1)"level" else "levels",33)
    CardBox {
        Choice("",filter,listOf("all","earned","next")){filter=it}
        if(all.isEmpty())Copy("Connect to load badges.")
        all.filter {b->
            val have=earned[b.str("id")]?.str("level").orEmpty()
            filter=="all" || (filter=="earned" && have!="") || (filter=="next" && have !in listOf("one","pro"))
        }.chunked(3).forEach {row->
            Line { repeat(3){i->
                val b=row.getOrNull(i)
                if(b==null)Spacer(Modifier.weight(1f)) else {
                    val id=b.str("id")
                    val level=earned[id]?.str("level").orEmpty()
                    Column(Modifier.weight(1f).woodClick{picked=b},horizontalAlignment=Alignment.CenterHorizontally) {
                        Art("Art/badges/$id-${level.ifBlank{if(b.child("levels").has("one"))"one" else "beginner"}}-256.png",Modifier.fillMaxWidth().aspectRatio(1f))
                        Text(b.str("name"),fontFamily=Head,fontSize=17.sp)
                        Copy(level.ifEmpty{"Locked"}.title(),size=12)
                    }
                }
            }}
        }
    }
    picked?.let {b->
        val id=b.str("id")
        val row=earned[id] ?: obj()
        AlertDialog({picked=null},title={Title(b.str("name"))},text={
            Column(verticalArrangement=gap) {
                Copy(b.str("words"))
                for(level in listOf("one")+ranks) if(b.child("levels").has(level)) {
                    Line {
                        Art("Art/badges/$id-$level-256.png")
                        Copy(level.title()+" · "+if(row.child("earned").has(level))"Earned" else "${row.optInt("count")} / ${b.child("levels").optInt(level)}")
                    }
                }
            }
        }, confirmButton={Act("Done",id="done",Modifier,Gold){picked=null}})
    }
}
@Composable private fun Grid(g:Game,list:List<JSONObject>){
    list.chunked(3).forEach {row-> Line {
        repeat(3){i->
            val e=row.getOrNull(i)
            if(e==null)Spacer(Modifier.weight(1f)) else {
                val id=e.str("id")
                Column(Modifier.weight(1f).woodClick{
                    if(g.page==Page.PICK) {g.pitch?.emote(id);g.back();g.showEmote(id)}
                    else {g.selected=e;g.push(Page.EMOTE)}
                },horizontalAlignment=Alignment.CenterHorizontally) {
                    Emote(g,e,"collection",false,Modifier.fillMaxWidth())
                    Text(e.str("name"),fontFamily=Head,fontSize=15.sp)
                    if(g.page==Page.SHOP)Copy(if(id in g.owned)"Owned" else "${g.emotes.child("prices").optInt(e.str("tier","flags"))} chips",size=12)
                }
            }
        }
    }}
}
@Composable internal fun Still(g:Game,path:String,desc:String?) {
    val bmp by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null,path) {
        value=runCatching {
            val file=g.api.file(g.art,"art/emotes/$path")
            withContext(Dispatchers.IO) {BitmapFactory.decodeFile(file.path)?.asImageBitmap()}
        }.getOrNull()
    }
    bmp?.let {Image(it,desc,Modifier.fillMaxSize())}
}
@Composable fun Emote(g:Game,e:JSONObject,role:String,play:Boolean,mod:Modifier) {
    val id=e.str("id")
    val shell=g.catalog.child("bubbleShellsByTier").child(e.str("tier","flags")).str(role,g.catalog.child("bubbleShells").str(role))
    val animate=play && !g.reduced
    Box(mod.aspectRatio(164/124f)) {
        Still(g,shell,null)
        val file by produceState<File?>(null,id,animate){
            if(animate)value=runCatching {g.api.file(g.art,"art/emotes/"+e.str("asset"),e.str("sha256"),e.optLong("byteLength"))}.getOrNull()
        }
        if(file==null)Still(g,e.str("still"),e.str("name"))
        else key(file) {
            AndroidView({context->ImageView(context).apply {
                contentDescription=e.str("name")
                val apng=APNGDrawable.fromFile(file!!.path)
                setImageDrawable(apng);apng.start()
            }},Modifier.fillMaxSize(),onRelease={(it.drawable as? APNGDrawable)?.stop();it.setImageDrawable(null)})
            val sound=g.soundIndex.child("emotes").child(id)
            if(g.sound && role!="collection" && sound.str("animationRevision")==e.str("revision") &&
                g.soundIndex.str("catalogRevision")==g.catalog.str("catalogRevision")) {
                LaunchedEffect(file) {
                    val audio=MediaPlayer()
                    try {
                        val source=g.api.file(g.art,"art/emotes/"+sound.str("asset"),sound.str("sha256"),sound.optLong("byteLength"))
                        val v=if(role=="spectator").5f else 1f
                        audio.setVolume(v,v);audio.setDataSource(source.path)
                        audio.setOnPreparedListener{it.start()};audio.prepareAsync()
                        awaitCancellation()
                    } catch(_:java.io.IOException) {} catch(_:IllegalArgumentException) {} finally {audio.release()}
                }
            }
        }
    }
}
