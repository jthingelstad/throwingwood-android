package com.throwingwood.desktop

/** Drives the scripted Steam client (desktop/src/test/cpp/steam_stub.c). One per JVM. */
internal object SteamStub {
    val bridge=checkNotNull(SteamBridge.load("steamstub")) { "no steamstub library" }
    external fun reset(running:Boolean,relaunches:Boolean=false)
    external fun started():Int
    external fun pumps():Int

    // Steam Input: pads 1 and 2, actions by their names in game_actions.vdf.
    /** Steam has loaded the game's actions; its pictures are in this folder, if any. */
    external fun know(pictures:String?=null)
    external fun connect(pad:Int,family:Int,here:Boolean=true)
    external fun press(pad:Int,action:String,down:Boolean)
    external fun tilt(pad:Int,action:String,x:Float,y:Float)
    /** The controls an action is on, by label. */
    external fun bind(pad:Int,action:String,first:String,second:String?=null)
    /** The set the game asked for. */
    external fun active(pad:Int):String
}
