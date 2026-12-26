package com.throwingwood.pitch

import com.throwingwood.engine.*
import kotlinx.coroutines.*
import org.json.JSONObject
import java.net.URLEncoder

/** The server's mode ledger. Never infer earnings from a local score, clock or replay. */
object ModeLedger {
    val gameId=Regex("[0-9a-f]{32}")
    data class Key(val mode:KubbMode,val id:String="",val code:String="",val n:Int=0) {
        init {
            require(mode!=KubbMode.KUBB)
            require(if(id.isNotEmpty())gameId.matches(id) && code.isEmpty() && n==0
                else Transport.validCode(code) && n>0)
        }
        fun matches(row:JSONObject):Boolean {
            if(!row.optBoolean("over") || !belongs(row,mode))return false
            return if(id.isNotEmpty())row.str("id")==id && row.isNull("pitch")
                else row.isNull("id") && row.child("pitch").str("code")==code && row.optInt("n")==n
        }
    }

    fun belongs(row:JSONObject,mode:KubbMode)=row.str("variant")==mode.id &&
        row.str("game",if(mode.race)"kingrace" else "")==mode.game.orEmpty()

    enum class Status { WAITING, COUNTING_BADGES, DONE, REFUSED, OLD }
    fun status(row:JSONObject?)=when {
        row==null -> Status.WAITING
        row.optBoolean("old") -> Status.OLD
        row.opt("checked")==false -> Status.REFUSED
        row.opt("checked")!=true || row.optInt("chips",-1)<0 -> Status.WAITING
        row.optJSONArray("badges")==null -> Status.COUNTING_BADGES
        else -> Status.DONE
    }

    /** A resumed pitch can have started several pages ago. Match the same
     * server id, or pitch + match number, across every retry. */
    suspend fun follow(key:Key,read:suspend (String)->JSONObject,live:()->Boolean,
                       waits:List<Long> = listOf(0,4000,6000,10000,20000,35000,45000),
                       update:(JSONObject)->Unit) {
        suspend fun find():JSONObject? {
            var cursor=""
            repeat(5) {
                if(!live())return null
                val after=if(cursor.isEmpty())"" else "&cursor="+URLEncoder.encode(cursor,"UTF-8")
                val page=read("account/games?variant=${key.mode.id}$after")
                if(!live())return null
                page.items("games").find(key::matches)?.let {return it}
                cursor=page.str("next")
                if(cursor.isBlank())return null
            }
            return null
        }
        var extra=false
        for(ms in waits) {
            delay(ms)
            if(!live())return
            try {
                val row=find() ?: continue
                when(status(row)) {
                    Status.WAITING -> continue
                    Status.COUNTING_BADGES -> {
                        update(row)
                        // Counting badge levels is a separate job after verification.
                        if(!extra) {
                            extra=true
                            delay(2000)
                            val again=find() ?: continue
                            if(status(again) !in listOf(Status.WAITING,Status.COUNTING_BADGES)) {
                                update(again)
                                return
                            }
                        }
                    }
                    else -> { update(row); return }
                }
            } catch(e:CancellationException) {throw e}
              catch(e:Refusal) {if(e.status in listOf(401,403,409))return}
              catch(_:Exception) { /* A missing answer is still pending. */ }
        }
    }

    /** The API exposes only a player's current groups and earned levels. A
     * stale response may include a mode whose switch closed meanwhile. */
    fun groups(list:JSONObject,access:Set<String>):List<JSONObject> =
        if(access.isEmpty())emptyList() else list.items("groups").filter {
            it.str("variant") in access || it.str("id")=="across" && it.isNull("variant")
        }
    fun awards(row:JSONObject,list:JSONObject,access:Set<String>):List<Pair<JSONObject,String>> {
        if(status(row)!=Status.DONE)return emptyList()
        val allowed=groups(list,access).map {it.str("id")}
        val known=list.items("badges").filter {it.str("group") in allowed}.associateBy {it.str("id")}
        return row.items("badges").mapNotNull {item->
            val badge=known[item.str("id")] ?: return@mapNotNull null
            val level=item.str("level")
            if(!badge.child("levels").has(level))null else badge to level
        }
    }
    fun icon(badge:JSONObject,level:String):String? {
        val id=badge.str("id")
        if(Catalogs.badge(id,level)==null || !badge.child("levels").has(level))return null
        if(badge.str("icon")!="/art/modes/$id-{level}-{size}.png")return null
        return "art/modes/$id-$level-256.png"
    }
}
