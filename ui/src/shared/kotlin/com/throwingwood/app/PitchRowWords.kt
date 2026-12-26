package com.throwingwood.app

import com.throwingwood.engine.*
import com.throwingwood.pitch.Transport
import java.time.*
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import org.json.JSONObject

/** The words of a pitch in the list, as the web's src/net/pitch-list.js has them. */
object PitchRowWords {
    /** The house Need players offers when it found none: one row, not a list. */
    fun house(answer:JSONObject)=listOfNotNull(answer.optJSONObject("fallback")).filter {Transport.validCode(it.str("code"))}
    private val modes=mapOf("open" to "Open","nearby" to "Nearby","invite" to "Invite")
    /** A time the api sends: milliseconds, or a date as text. */
    private fun time(p:JSONObject,key:String):Instant? = when(val v=if(p.isNull(key))null else p.opt(key)) {
        is Number -> Instant.ofEpochMilli(v.toLong())
        is String -> runCatching {Instant.parse(v)}.getOrNull()
        else -> null
    }
    private fun daysBefore(at:Instant,now:ZonedDateTime)=ChronoUnit.DAYS.between(at.atZone(now.zone).toLocalDate(),now.toLocalDate())
    /** "today", "yesterday", "Sunday" within the week, "November" within the year, else the year. */
    fun whenWords(at:Instant,tx:Phrases,now:ZonedDateTime=ZonedDateTime.now()):String {
        val days=daysBefore(at,now)
        val then=at.atZone(now.zone)
        return when {
            days<=0 -> tx("today")
            days==1L -> tx("yesterday")
            days<7 -> then.dayOfWeek.getDisplayName(TextStyle.FULL,tx.locale)
            days<330 -> then.month.getDisplayName(TextStyle.FULL_STANDALONE,tx.locale)
            else -> then.year.toString()
        }
    }
    private fun agoWords(at:Instant,tx:Phrases,now:ZonedDateTime):String {
        val days=daysBefore(at,now)
        return if(days in 2..6)tx("{0} days ago",days) else whenWords(at,tx,now)
    }
    /** A pitch you made says when it fades, once that is within 14 days. */
    private fun fades(p:JSONObject,tx:Phrases,now:ZonedDateTime):String? {
        if(!p.optBoolean("mine"))return null
        val at=time(p,"fadesAt") ?: return null
        val days=Math.ceil((at.toEpochMilli()-now.toInstant().toEpochMilli())/86_400_000.0).toInt()
        return if(days !in 0..14)null else if(days<=1)tx("fades tomorrow") else tx("fades in {0} days",days)
    }
    private fun friends(p:JSONObject)=p.items("friends").map {it.str("name")}.filter {it!=""}.take(3)
    private fun last(p:JSONObject,tx:Phrases,now:ZonedDateTime)=time(p,"last")?.let {tx("last game {0}",whenWords(it,tx,now))}
    /** Under its name: the scene, a PIN, a house and its level, then why the pitch is in this list. */
    fun line(p:JSONObject,scene:String,tx:Phrases,filter:String="all",now:ZonedDateTime=ZonedDateTime.now()):List<String> {
        val people=p.optInt("players").takeIf {it>0}?.let {tx("{0} playing",it)}
        val games=p.optInt("games")
        val last=last(p,tx,now)
        val none=tx("no games yet")
        val why:List<String?> =when(p.str("why","open")) {
            "friends" -> listOf(friends(p).takeIf {it.isNotEmpty()}?.let {tx("{0} playing",it.joinToString(", "))} ?: people)
            // seats free beside a match under way: who plays, not how many it "needs"
            "need" -> listOf(people.takeIf {p.str("state") in listOf("playing","match")} ?: tx("needs {0} more",maxOf(1,if(p.isNull("free"))1 else p.optInt("free"))),
                if(p.optBoolean("house"))null else modes[p.str("mode")]?.let {tx(it)})
            "busy" -> listOf(people,p.optInt("watchers").takeIf {it>0}?.let {tx("{0} watching",it)})
            "played" -> listOf(tx("you played here"),time(p,"playedAt")?.let {agoWords(it,tx,now)})
            "yours","following" -> listOf(fades(p,tx,now) ?: people ?: last ?: none)
            "house" -> listOf(people)
            "new" -> listOf(people ?: if(games>0)tx.games(games) else none)
            else -> if(people!=null)listOf(people) else if(games>0)listOf(tx.games(games),last) else listOf(none)
        }
        val house=p.optBoolean("house")
        val far=if(filter=="near" && !p.isNull("km"))"${maxOf(1,Math.round(p.num("km")).toInt())} km" else null
        return (listOf(scene,"PIN".takeIf {p.optBoolean("pin")},if(house)tx("House") else null,
            if(house)tx(p.str("level","club").title()) else null)+why+far).filterNotNull()
    }
    /** What a wide screen's card says besides: who is on, seats free, games and the last one. */
    fun facts(p:JSONObject,said:List<String>,tx:Phrases,now:ZonedDateTime=ZonedDateTime.now()):List<String> {
        val playing=p.optInt("players")>0
        val free=if(p.isNull("free"))0 else p.optInt("free")
        val games=p.optInt("games")
        return listOfNotNull(
            friends(p).takeIf {it.isNotEmpty()}?.let {tx("{0} playing",it.joinToString(", "))} ?: if(playing)tx("{0} playing",p.optInt("players")) else null,
            p.optInt("watchers").takeIf {it>0}?.let {tx("{0} watching",it)},
            if(playing && free>0)if(free==1)tx("1 seat free") else tx("{0} seats free",free) else null,
            if(games>0)tx.games(games) else if(playing)null else tx("no games yet"),
            if(playing)null else last(p,tx,now)).filter {it !in said}
    }
    /** Over a wide card's picture while someone is on it: "Live 3–1", or "Waiting". */
    fun badge(p:JSONObject,tx:Phrases):Pair<String,Boolean>? {
        if(p.optInt("players")<=0)return null
        if(p.str("state") !in listOf("playing","match"))return tx("Waiting") to false
        val score=p.optJSONObject("score")
        val both=if(score==null)emptyList() else listOf("A","B").filter {score.opt(it) is Number}.map {score.optInt(it)}.filter {it in 0..999}
        return tx("Live")+(if(both.size==2)" ${both[0]}–${both[1]}" else "") to true
    }
}
