package com.throwingwood.desktop

import com.throwingwood.input.*

/**
 * Steam Input: the controllers as the player bound them in Steam (INPUTS.md calls 8 and 9).
 * Reads the active set's actions (SteamActions) and hands them on as the presses an SDL
 * controller would make. Steam gives a state and no event time, so a press carries the time
 * it was read, a poll apart (4 ms). UI thread only.
 */
internal class SteamInput(private val bridge:SteamBridge) {
    private class Pad {
        var set:SteamActions.Set?=null
        val repeater=Repeater()
        val axes=Axes(repeater)
        val held=mutableSetOf<Any>()
        // Held when the set changed: the button that chose Play must not throw as well.
        val carried=mutableSetOf<Any>()
        var settled=0.0
    }
    private class Names(val sets:Map<SteamActions.Set,Long>,val actions:Map<SteamActions.Entry,Long>)

    private val pads=mutableMapOf<Long,Pad>()
    private val handles=LongArray(16)
    private val families=IntArray(16)
    private val at=FloatArray(2)
    private var names:Names?=null
    private var last=0L
    private var labelled=Double.NEGATIVE_INFINITY
    private var labels:Pair<Long,SteamActions.Set>?=null

    /** The labels and pictures of the pad last used, in the set it is in. Null with no pad. */
    var glyphs:Glyphs?=null
        private set
    /** The same for the pitch, whichever set is active: a menu page explains the throw with these. */
    var playing:Glyphs?=null
        private set
    /** Whether Steam Input reads the controllers. While it does, SDL's copy of them is left out:
     *  Steam shows the game a virtual pad as well, and a press must not count twice. */
    var active=false
        private set

    fun poll(now:Double,context:(Source)->Context,accept:(Press)->Unit) {
        val count=bridge.pads(handles,families)
        val names=if(count==0) null else names ?: names().also { this.names=it }
        active=names!=null
        pads.keys.retainAll(handles.take(count).toSet())
        if(names==null) {
            glyphs=null
            playing=null
            labels=null
            return
        }
        for(i in 0 until count) read(names,handles[i],source(families[i]),now,context,accept)
        if(last !in pads)last=handles[0]
        label(names,last,source(families[handles.indexOf(last)]),now)
    }

    private fun source(family:Int)=when(family) {
        1 -> Source.PLAYSTATION
        2 -> Source.SWITCH
        3 -> Source.STEAM_DECK
        else -> Source.XBOX
    }

    /** Null until Steam has loaded the game's actions; a missing file leaves it null and SDL in charge. */
    private fun names():Names? {
        val sets=SteamActions.Set.entries.associateWith { bridge.set(it.id) }
        val actions=SteamActions.sets.values.flatten().associateWith {
            if(it.kind==SteamActions.Kind.STICK) bridge.analog(it.name) else bridge.digital(it.name)
        }
        return Names(sets,actions).takeIf { 0L !in sets.values && 0L !in actions.values }
    }

    private fun read(names:Names,id:Long,source:Source,now:Double,context:(Source)->Context,accept:(Press)->Unit) {
        val pad=pads.getOrPut(id,::Pad)
        val set=SteamActions.setFor(context(source))
        // Steam asks for this every frame: it is cheap, and a pad may have just come back.
        bridge.activate(id,names.sets.getValue(set))
        if(pad.set!=set) {
            pad.carried.addAll(pad.held)
            pad.held.clear()
            pad.repeater.clear()
            pad.settled=now+SETTLE
            pad.set=set
        }
        fun send(press:Press) { last=id; accept(press) }
        for(e in SteamActions.sets.getValue(set)) {
            val action=names.actions.getValue(e)
            if(e.kind==SteamActions.Kind.STICK) {
                bridge.stick(id,action,at)
                // Steam's up is positive, the controller map's (SDL's) is negative.
                val (x,y)=at
                pad.axes.axis(e.control,false,x,source,now)?.let(::send)
                pad.axes.axis(e.control,true,-y,source,now)?.let(::send)
                continue
            }
            val key=e.control to e.direction
            if(!bridge.pressed(id,action)) {
                if(pad.held.remove(key))pad.repeater.up(key)
                if(now>=pad.settled)pad.carried.remove(key)
            } else if(pad.held.add(key) && key !in pad.carried) {
                val press=Press(e.control,source,now,e.direction)
                if(e.control==Control.DPAD)pad.repeater.down(key,press)
                send(press)
            }
        }
        pad.repeater.due(now).forEach(::send)
    }

    /** Asked again each second, since a player can rebind in Steam's overlay. */
    private fun label(names:Names,id:Long,source:Source,now:Double) {
        val set=pads.getValue(id).set ?: return
        if(labels==id to set && now<labelled+1)return
        labels=id to set
        labelled=now
        playing=glyphs(names,id,source,SteamActions.Set.GAME)
        glyphs=if(set==SteamActions.Set.GAME) playing else glyphs(names,id,source,set)
    }

    private fun glyphs(names:Names,id:Long,source:Source,set:SteamActions.Set):Glyphs {
        val pictures=mutableMapOf<String,List<String>>()
        fun origins(set:SteamActions.Set,name:String):IntArray {
            val e=SteamActions.sets.getValue(set).first { it.name==name }
            return bridge.origins(id,names.sets.getValue(set),names.actions.getValue(e),e.kind==SteamActions.Kind.STICK)
        }
        fun picture(label:String,origins:List<Int>) {
            val files=origins.map { bridge.picture(it).decodeToString() }
            if(origins.isNotEmpty() && files.none { it.isEmpty() })pictures[label]=files
        }
        /** The label of the action's control at [index], or [other] when it has none. */
        fun button(set:SteamActions.Set,name:String,other:String,index:Int=0):String {
            val origin=origins(set,name).getOrNull(index) ?: return other
            val label=bridge.label(origin).decodeToString().ifEmpty { return other }
            // The pair of bumpers is drawn as one, below: on the Switch they are L and R too.
            if(name !in listOf("target_previous","target_next","previous","next"))picture(label,listOf(origin))
            return label
        }
        val usual=checkNotNull(source.glyphs)
        val game=SteamActions.Set.GAME
        val menus=SteamActions.Set.MENUS
        val south=if(set==game) button(game,"throw",usual.south) else button(menus,"select",usual.south)
        // Blank when the player has put the throw on one button alone.
        val trigger=button(game,"throw",if(origins(game,"throw").isEmpty()) usual.trigger else "",1)
        val pair=if(set==game) listOf("target_previous","target_next") else listOf("previous","next")
        val (left,right)=usual.shoulders.split(" ")
        val shoulders=button(set,pair[0],left)+" "+button(set,pair[1],right)
        picture(shoulders,pair.mapNotNull { origins(set,it).firstOrNull() }.takeIf { it.size==2 }.orEmpty())
        // The hints write the sticks as L and R, which are the Switch's bumpers too.
        picture("L",origins(set,if(set==game) "aim" else "move").take(1))
        picture("R",origins(game,"stand").take(1))
        return Glyphs(south,button(set,"back",usual.east),button(game,"view",usual.north),button(game,"moves",usual.west),trigger,
            button(set,"menu",usual.menu),shoulders,pictures)
    }

    private companion object {
        /** How long a control held across a change of set may flicker before it counts as let go. */
        const val SETTLE=.15
    }
}
