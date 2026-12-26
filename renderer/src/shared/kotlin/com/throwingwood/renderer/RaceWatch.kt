package com.throwingwood.renderer

import org.json.JSONObject

/** Which lane somebody watching Kubb 99 sees large (the web's modes/speed many-watch.js): a watcher, or a player who
 *  is out of a shared race. It goes to where something happens: a crack about to come, one that just came, a clear.
 *  While a person is still in, it is a person's lane, never a computer's, and never the empty pitch of somebody who
 *  is away while there is another to show. */
class RaceWatch(var lane:String?=null,private var since:Long=-1_000_000_000L) {
    private class Hot(val at:Long,val worth:Int)
    private var outAt=-1L
    private var was:JSONObject?=null
    private val hot=mutableMapOf<String,Hot>()

    /** What happened between the views, by lane. */
    private fun note(v:JSONObject,now:Long) {
        val before=was
        was=v
        if(before==null)return
        for(id in v.laneIds()) {
            val a=before.lane(id);val b=v.lane(id)
            val worth=if(!b.isNull("out") && a.isNull("out"))5 else if(b.optInt("cracks")>a.optInt("cracks"))4
                else if(b.optInt("clears")>a.optInt("clears"))3 else 0
            if(worth>0)hot[id]=Hot(now,worth)
        }
    }
    /** How much there is to see in a lane now. */
    private fun worth(v:JSONObject,id:String,t:Long,now:Long)=
        maxOf(hot[id]?.takeIf {now-it.at<FRESH}?.worth ?: 0,Races.danger(v,id,t)*2)
    /** The lane to show now. [t]: ms since GO; [now]: any steady clock, ms; [away]: whether a lane's person is gone. */
    fun at(v:JSONObject,t:Long,now:Long,away:(String)->Boolean):String {
        if(v!==was)note(v,now)
        val lanes=from(v,away)
        val age=now-since
        fun go(id:String):String {lane=id;since=now;outAt=-1;return id}
        val shown=lane?.takeIf {v.lane(it).length()>0} ?: return go(lanes.first())
        if(v.optString("phase")=="over")return shown
        if(!v.lane(shown).isIn) {
            if(outAt<0)outAt=now
            if(now-outAt<GONE)return shown
        } else if(shown in lanes && age<LEAST)return shown
        val others=lanes.filter {it!=shown}
        if(others.isEmpty())return shown
        val best=others.maxBy {worth(v,it,t,now)}
        if(shown !in lanes || worth(v,best,t,now)>worth(v,shown,t,now))return go(best)
        // nothing anywhere: the next one round, so everybody is seen
        return if(age>=MOST)go(others.firstOrNull {it>shown} ?: others.first()) else shown
    }
    companion object {
        /** ms a lane is shown at the least, and at the most while another could be. */
        const val LEAST=4000L
        const val MOST=12000L
        /** A lane that went out is seen this long; what just happened counts this long. */
        const val GONE=3000L
        const val FRESH=2500L
        /** The lanes there are to show: people in and here, else whoever is in and here, else whoever is in, else all. */
        fun from(v:JSONObject,away:(String)->Boolean):List<String> {
            val all=v.laneIds()
            val still=all.filter {v.lane(it).isIn}
            val here=still.filterNot(away)
            return here.filter {!v.lane(it).optBoolean("cpu")}.ifEmpty {here}.ifEmpty {still}.ifEmpty {all}
        }
    }
}
