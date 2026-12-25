package com.throwingwood.app

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.vector.PathParser
import com.throwingwood.engine.*
import org.json.JSONObject

/** Power Kubb's moves as a player sees them (the web's modes/power/moves.js): the picture, a few words,
 *  and what to ask for while one is aimed. The engine's view says which there are, their cost and whether
 *  one may be bought; nothing here decides a rule. */
internal val POWER_INK=Color(0xff16130f)
internal val POWER_PAPER=Color(0xfffbf6ea)
private val WOOD=Color(0xffecd2a0)
private val GOLD=Color(0xfff2b705)
private val RED=Color(0xffe5482d)
private val made=mutableMapOf<String,Path>()
private fun parsed(d:String)=made.getOrPut(d) {PathParser().parsePathString(d).toPath()}
private const val BOLT="M27 3 9 27h12l-3 18 21-26H26z"

private fun DrawScope.shape(d:String,fill:Color?=null,pen:Float=2.6f,ink:Color=POWER_INK) {
    if(fill!=null)drawPath(parsed(d),fill)
    drawPath(parsed(d),ink,style=Stroke(pen,cap=StrokeCap.Round,join=StrokeJoin.Round))
}
private fun DrawScope.block(x:Float,y:Float,w:Float,h:Float,r:Float,fill:Color,turn:Float=0f,at:Offset=Offset(x+w/2,y+h/2)) = rotate(turn,at) {
    drawRoundRect(fill,Offset(x,y),Size(w,h),CornerRadius(r))
    drawRoundRect(POWER_INK,Offset(x,y),Size(w,h),CornerRadius(r),style=Stroke(2.6f,join=StrokeJoin.Round))
}
private fun DrawScope.baton(x:Float,y:Float,w:Float,h:Float,turn:Float,fill:Color=WOOD)=block(x,y,w,h,w/2.6f,fill,turn)
private fun DrawScope.crater(x:Float,y:Float,r:Float) {
    drawCircle(Color(0xff9fb0c9),r,Offset(x,y));drawCircle(POWER_INK,r,Offset(x,y),style=Stroke(1.6f))
}

@Composable internal fun MoveIcon(id:String,mod:Modifier)=Canvas(mod) {
    scale(size.width/48,size.width/48,Offset.Zero) {when(id) {
        "bonus" -> {baton(13f,5f,9f,36f,24f);shape("M32 21h7v7h7v7h-7v7h-7v-7h-7v-7h7z",GOLD)}
        "giant" -> {baton(15f,-1f,17f,48f,38f);shape("M13 31l9 7M29 8l8 6",pen=2f)}
        "lowg" -> {
            shape("M3 45a30 22 0 0 1 42 0z",Color(0xffcfd8e6));crater(17f,40f,2.4f);crater(30f,41f,1.8f)
            baton(19.5f,3f,8f,27f,62f);shape("M10 27v-6M38 29v-6")
        }
        "boulder" -> {shape("M4 41 8 22 19 8l14 2 11 14-1 17z",Color(0xffb98a6c));shape("M19 8l5 13-16 1M24 21l20 3M24 21l-3 20",pen=2f)}
        "bomb" -> {
            baton(16f,10f,13f,35f,32f,RED);shape("M33 13c1-6 6-7 9-4")
            shape("M42 3l1.4 4 3.6-.6-2.4 3 2 3-3.8-.6-1.8 3-.8-3.8-3.6-1.4 3.4-1.8z",GOLD,1.6f)
        }
        "shield" -> {shape("M24 3 42 9v14c0 12-8 19-18 22C14 42 6 35 6 23V9z",Color(0xff7fd0ee));block(17.5f,14f,13f,19f,1.5f,WOOD)}
        "bandit" -> {
            baton(20f,1f,9f,46f,48f)
            shape("M4 19c6-4 13-3 20 1 7-4 14-5 20-1 1 9-3 14-9 14-5 0-8-3-11-7-3 4-6 7-11 7C7 33 3 28 4 19z",POWER_INK)
            shape("M11 22.5l8 3M37 22.5l-8 3",pen=3.6f,ink=POWER_PAPER)
        }
        "heal" -> {
            block(13f,6f,22f,38f,2.5f,WOOD)
            rotate(-28f,Offset(24f,25f)) {block(6f,19f,36f,12f,6f,POWER_PAPER);shape("M24 21.5v7M20.5 25h7",pen=3f,ink=RED)}
        }
        else -> shape(BOLT,GOLD)
    }}
}
@Composable internal fun Bolt(color:Color,mod:Modifier)=Canvas(mod) {
    scale(size.width/48,size.width/48,Offset.Zero) {shape(BOLT,color)}
}

private val DOES=mapOf("bonus" to "One more baton this turn","giant" to "Twice as long, for one throw",
    "lowg" to "This throw floats at half gravity","boulder" to "Blocks their next turn","bomb" to "Blows up where it stops",
    "shield" to "Saves one of your kubbs once","bandit" to "Take a baton from their next turn","heal" to "Stand a fallen kubb back up")
internal fun does(m:JSONObject,tx:Phrases)=tx(m.str("words").ifEmpty {DOES[m.str("id")].orEmpty()})
internal fun askFor(m:JSONObject,tx:Phrases)=tx(when(m.str("id")) {
    "boulder"->"Tap the pitch to set the boulder"
    "shield"->"Tap one of your kubbs to shield it"
    "heal"->"Tap where it should stand"
    else->if(m.str("aim")=="point")"Tap a spot on the pitch" else "Tap a kubb"
})
/** Why a move cannot be bought now. The engine's one `used` is a turn's limit for the Bonus Baton, a game's for the rest. */
internal fun whyWords(why:String,id:String,tx:Phrases)=tx(when(why) {
    "turn"->"Not at this point"
    "armed"->"One move a throw"
    "used"->if(id=="bonus")"Used up for this turn" else "Used up for this game"
    "out"->"Yours is still in play"
    "full"->"No more batons fit"
    "none"->"Nothing to use it on"
    "own"->"Only in your own half"
    "king"->"Too close to the king"
    "blocked"->"A kubb is in the way"
    "target"->"Not there"
    else->"Not right now"
})
/** What can be bought first, then the rest, each cheapest first. */
internal fun trayOrder(moves:List<JSONObject>)=moves.sortedWith(compareBy({!it.optBoolean("ok")},{it.optInt("cost")}))
internal fun multiWord(felled:Int,tx:Phrases)=when(felled) {
    0,1->"";2->tx("DOUBLE");3->tx("TRIPLE");4->tx("FOUR DOWN");5->tx("FIVE DOWN");else->tx("{0} DOWN",felled)
}
