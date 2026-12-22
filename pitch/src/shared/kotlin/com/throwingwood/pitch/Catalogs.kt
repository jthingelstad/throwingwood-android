package com.throwingwood.pitch

import com.throwingwood.engine.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.io.File

/** Public files only. Account answers are never written to the art cache. */
data class Catalogs(val catalog:JSONObject=obj(),val sounds:JSONObject=obj(),val badges:JSONObject=obj()) {
    val entries get()=catalog.items("emotes")
    fun has(id:String)=entries.any { it.str("id")==id }
    companion object {
        /** Where the site has a badge's picture, or null for what is no badge's name. */
        fun badge(id:String,level:String)="art/badges/$id-$level-256.png".takeIf {
            id.matches(Regex("[a-zA-Z]{1,24}")) && level in listOf("beginner","club","pro","one")
        }
        /** The level a card's number names (API.md "Badges": 1 to 3), 1 being a one-level badge's `one`. */
        fun level(rank:Int,single:Boolean)=when(rank) { 1->if(single)"one" else "beginner";2->"club";3->"pro";else->"" }
        /** [badge], once the served list says the badge has that level and its picture is there. */
        fun icon(badges:JSONObject,id:String,level:String):String? {
            val path=badge(id,level) ?: return null
            val badge=badges.items("badges").find { it.str("id")==id } ?: return null
            if(!badge.child("levels").has(level))return null
            return badge.str("icon").replace("{level}",level).replace("{size}","256")
                .takeIf { it=="/$path" }?.drop(1)
        }
    }
}

class CatalogStore(private val api:Transport,private val dir:File,
                   private val now:()->Long={System.nanoTime()/1_000_000}) {
    private val mutex=Mutex()
    private var current=Catalogs()
    private var next=Long.MIN_VALUE
    private var unknownAfter=Long.MIN_VALUE

    /** Coalesce simultaneous requests. An unfamiliar reaction can bypass the normal five minutes. */
    suspend fun refresh(unknown:String?=null):Catalogs=mutex.withLock {
        val time=now()
        if(time<next && (unknown==null || current.has(unknown) || time<unknownAfter))return current
        if(unknown!=null)unknownAfter=time+30_000
        val (fresh,complete)=withContext(Dispatchers.IO) {
            suspend fun read(path:String,valid:(JSONObject)->Boolean):Pair<JSONObject,Boolean> {
                val file=File(dir,path.encodeToByteArray().sha())
                return try {
                    JSONObject(api.file(dir,path,validate=valid).readText()).also { require(valid(it)) } to true
                } catch(e:CancellationException) { throw e }
                catch(_:Exception) {
                    (runCatching { JSONObject(file.readText()).takeIf(valid) }.getOrNull() ?: obj()) to false
                }
            }
            val list=async { read("badges.json") { b->
                b.optInt("v")==1 && b.items("badges").isNotEmpty() && b.items("badges").all {
                    it.str("id").isNotBlank() && it.str("name").isNotBlank() && it.child("levels").length()>0
                }
            } }
            val (raw,ok)=read("art/emotes/catalog.json") { c->
                val entries=c.items("emotes")
                c.optInt("schemaVersion")==1 && c.str("catalogRevision").isNotBlank() &&
                    entries.isNotEmpty() && entries.map { it.str("id") }.distinct().size==entries.size &&
                    entries.all { it.str("id").matches(Regex("[a-z0-9-]{1,40}")) &&
                        it.optInt("n") in 1..512 && it.str("still").isNotBlank() && it.str("asset").isNotBlank() &&
                        it.str("revision").isNotBlank() && it.str("sha256").matches(Regex("[a-f0-9]{64}")) &&
                        it.optLong("byteLength") in 1..8388608L }
            }
            val cat=if(raw.has("emotes"))raw else current.catalog
            val (sound,matched)=read("art/emotes/sound-index.json") { s->
                s.optInt("schemaVersion")==1 && s.str("format")=="wav" && cat.has("catalogRevision") &&
                    s.str("catalogRevision")==cat.str("catalogRevision") && cat.items("emotes").all { e->
                        val row=s.child("emotes").child(e.str("id"))
                        row.str("animationRevision")==e.str("revision") && row.str("asset").isNotBlank() &&
                            row.str("sha256").matches(Regex("[a-f0-9]{64}")) && row.optLong("byteLength") in 1..8388608L
                    }
            }
            val (badges,loaded)=list.await()
            Catalogs(cat,if(sound.has("emotes"))sound else current.sounds,
                if(badges.has("badges"))badges else current.badges) to (ok && loaded && matched)
        }
        current=fresh
        next=now()+if(complete)300_000 else 30_000
        fresh
    }
}

/** A device match has no socket or usage tally. The sender still sees the same bubble. */
fun react(id:String,pitch:Pitch?,show:(String,String,String)->Unit) {
    pitch?.emote(id)
    if(pitch!=null && (pitch.watching || pitch.observer))show(id,"spectator",pitch.you)
    else show(id,"you","")
}
