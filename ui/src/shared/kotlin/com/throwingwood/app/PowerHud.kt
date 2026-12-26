package com.throwingwood.app

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.focus.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import com.throwingwood.engine.*
import com.throwingwood.input.Direction
import com.throwingwood.input.Source
import com.throwingwood.input.glyphs
import com.throwingwood.renderer.*
import org.json.JSONObject
import kotlin.math.*

// the web's modes/power/hud.js tune: seconds between a throw's amounts, over what paid it, to the tube;
// a tube's catch-up rate; how long a move newly within reach, a purchase and the whole pitch show
private const val STAGGER=.11
private const val RISE=.2
private const val FLY=.42
private const val EASE=13.0
private const val GOT=1.7
private const val CALL=2.1
private const val LOOK=1.7
private const val PICK=46f
private val ME=Color(0xfff2b705)
private val THEM=Color(0xff8e44ad)
private val FLASH=Color(0xfffffbea)
internal fun powerColor(side:String)=sideColor(side)
private fun sideColor(side:String)=if(side=="A")ME else THEM
private fun smooth(u:Double)=u*u*(3-2*u)
private fun clock()=System.nanoTime()*1e-9

/** Power Kubb's meter, tray and aiming for one match. The page shows a view only when the throw behind it
 *  has been shown; then each amount flies from the kubb or baton that paid it into its tube. Nothing waits
 *  for a flight: the engine has the state already. */
class PowerMeter(private val g:Game) {
    private val s=g.session
    val key=s.matchKey()
    /** The side this device plays; null for a watcher, who sees the two tubes and buys nothing. */
    val me=s.viewer.takeIf {s.mode==Session.Mode.BACKYARD || s.mode==Session.Mode.ONLINE}
    val mine=me ?: "A"
    val theirs=if(mine=="A")"B" else "A"
    var view by mutableStateOf(latest())
        private set
    private fun latest()=s.powerView.takeIf {it.has("power")} ?: s.variant
    val cap get()=view.num("cap",600.0)
    private fun has(side:String)=view.child("power").num(side)
    val shown=mutableMapOf("A" to has("A"),"B" to has("B"))
    private val pend=mutableMapOf("A" to 0.0,"B" to 0.0)
    private var seen=has(mine)
    val heat=mutableMapOf("A" to 0.0,"B" to 0.0)
    var numbers by mutableStateOf(mapOf("A" to shown.getValue("A").roundToInt(),"B" to shown.getValue("B").roundToInt()))
        private set
    class Flight(val side:String,val amount:Int,val words:String,val size:Float,val at:Double,val big:Boolean,val move:String="") {
        var from=Offset.Zero
    }
    val flights=mutableStateListOf<Flight>()
    class Named(val move:JSONObject,val top:Float,val at:Double)
    var names by mutableStateOf(emptyList<Named>())
        private set
    class Call(val move:JSONObject,val side:String,val cost:Int,val own:Boolean,val at:Double)
    var call by mutableStateOf<Call?>(null)
        private set
    var tip by mutableStateOf("")
        private set
    private var tipUntil=0.0
    var open by mutableStateOf(false)
        private set
    var aiming by mutableStateOf<JSONObject?>(null)
        private set
    /** Why the engine did not take the last spot. */
    var refused by mutableStateOf("")
        private set
    var preview by mutableStateOf<JSONObject?>(null)
    var picked by mutableStateOf("")
        private set
    var canBuy by mutableStateOf(false)
        private set
    var ready by mutableStateOf(false)
        private set
    var next by mutableStateOf<JSONObject?>(null)
        private set
    var popped by mutableStateOf(-1e9)
        private set
    val armed get()=view.items("moves").firstOrNull {it.str("id")==view.str("armed")}
    val moves get()=trayOrder(view.items("moves"))
    private var paid=s.paid
    private var taughtEarn=false
    private var taughtSpend=false
    private var due=false
    private var lookUntil=0.0
    private var last=clock()
    /** This has the arrows, Enter and Back. */
    val busy get()=open || aiming!=null
    // where things are, px on the board
    var size=Size.Zero
    var dock=Rect.Zero
    /** Where an open ARC or TILT slider stands. */
    var slider by mutableStateOf<Rect?>(null)
    val tubes=mutableMapOf<String,Rect>()
    var tall=false
    var low=false
    var dp=1f

    fun tubeTop(side:String)=tubes[side]?.let {Offset(it.center.x,it.top+it.height*(1-min(1.0,shown.getValue(side)/cap)).toFloat())} ?: Offset.Zero
    private fun say(words:String,seconds:Double=4.0) {tip=words;tipUntil=clock()+seconds}
    private fun hush() {tip="";tipUntil=0.0}

    fun toggle(on:Boolean=!open) {
        if(aiming!=null)return cancel()
        if(on==open || on && me==null)return
        open=on;preview=null;picked=""
        if(on) {hush();names=emptyList()}
    }
    /** Back closes the aim, then the tray: true when there was something here to close. */
    fun back():Boolean {
        if(aiming!=null)cancel() else if(open)toggle(false) else return false
        return true
    }
    /** The nth in the tray's order: its row first, the same number again buys it. */
    fun number(n:Int) {
        if(!canBuy || aiming!=null)return
        val m=moves.getOrNull(n) ?: return
        if(open && picked==m.str("id"))return buy(m)
        toggle(true)
        picked=if(m.optBoolean("ok"))m.str("id") else ""
        preview=m.takeIf {picked!=""}
    }
    fun buy(m:JSONObject,at:JSONObject=obj()) {
        if(!m.optBoolean("ok") || !canBuy)return
        if(m.str("aim").isNotEmpty() && at.length()==0)return aim(m)
        val placed=aiming!=null
        whole(false)
        if(!s.act(at.put("type","variant").put("act","buy").put("move",m.str("id")).put("frame",view.str("frame","A")))) {
            val why=whyWords(s.refusal,m.str("id"),g.phrases)
            s.notice=""
            if(placed) {refused=g.phrases("{0}. Try again",why);whole(true)} else say(why,3.0)
            return
        }
        if(placed)end()
        toggle(false)
        // a placed move is seen where it went: the whole pitch stays up a moment longer
        if(placed) {whole(true);lookUntil=clock()+LOOK}
    }
    private fun whole(on:Boolean) {lookUntil=0.0;if(s.view.asked!=on) {s.view.asked=on;s.changed()}}

    private fun aim(m:JSONObject) {
        val frame=view.str("frame","A")
        val fx=s.fx
        if(m.str("aim")=="kubb") {
            val on=s.picture.items("items")
            val all=m.items("targets")
            val list=all.mapNotNull {t->
                on.firstOrNull {it.str("id")==t.str("kubb")}?.let {obj("kubb" to t.str("kubb"),"x" to it.num("x"),"y" to it.num("y"))}
                    ?: t.takeIf {it.has("x") && !it.isNull("x")}?.let {fx.shown(it,frame)}?.let {obj("kubb" to t.str("kubb"),"x" to it.x,"y" to it.y)}
            }
            // nothing to choose between: a fallen kubb is not on the pitch to be tapped
            if(all.isNotEmpty() && list.isEmpty())return buy(m,obj("kubb" to all.first().str("kubb")))
            fx.targets=PowerFx.Targets(list,null)
        } else {
            val t=m.child("targets")
            val a=fx.shown(obj("x" to t.num("x0"),"y" to t.num("y0")),frame)
            val b=fx.shown(obj("x" to t.num("x1"),"y" to t.num("y1")),frame)
            fx.targets=PowerFx.Targets(null,PowerFx.Area(min(a.x,b.x),max(a.x,b.x),min(a.y,b.y),max(a.y,b.y),t.num("r",.35),
                t.items("keep").map {k->fx.shown(k,frame).let {Triple(it.x,it.y,k.num("r")+t.num("r",.35))}}))
        }
        toggle(false)
        aiming=m;refused=""
        names=emptyList();hush()
        whole(true)
        // from the keyboard or a controller there is a pick to move from the start
        if(g.controls.source.let {it==Source.KEYBOARD || it.glyphs!=null})nudge(Direction.DOWN)
    }
    private fun end() {aiming=null;s.fx.targets=null;whole(false)}
    fun cancel() {
        if(aiming==null)return
        end();toggle(true)
    }
    /** A finger or the mouse over the board, px, while a move is aimed. */
    fun point(at:Offset) {
        val t=s.fx.targets ?: return
        if(t.list!=null)t.kubb=t.list!!.map {it to (g.drawing.point(it.num("x"),it.num("y"),.08)?.let {(x,y)->hypot(x-at.x,y-at.y)} ?: Float.MAX_VALUE)}
            .filter {it.second<PICK*dp}.minByOrNull {it.second}?.first?.str("kubb")
        else t.at=g.drawing.spot(at.x,at.y)?.let {PowerFx.V2(it.num("x"),it.num("y"))}
    }
    fun choose() {
        val m=aiming ?: return
        val t=s.fx.targets ?: return
        t.kubb?.let {return buy(m,obj("kubb" to it))}
        // the colour under the finger is a hint: whether it may stand there is the engine's say
        val at=s.fx.asked(t.at ?: return,view.str("frame","A"))
        buy(m,obj("x" to (at.x*100).roundToInt()/100.0,"y" to (at.y*100).roundToInt()/100.0))
    }
    /** The arrows or a stick while aiming. */
    fun nudge(way:Direction):Boolean {
        if(aiming==null)return false
        val t=s.fx.targets ?: return false
        val list=t.list
        if(list!=null) {
            if(list.isEmpty())return true
            val i=list.indexOfFirst {it.str("kubb")==t.kubb}
            t.kubb=list[if(i<0)0 else (i+(if(way.x+way.y>0)1 else -1)).mod(list.size)].str("kubb")
            return true
        }
        val a=t.area ?: return true
        val was=t.at
        t.at=if(was==null)PowerFx.V2((a.x0+a.x1)/2,(a.y0+a.y1)/2)
            else PowerFx.V2((was.x+way.x*.1).coerceIn(a.x0,a.x1),(was.y+way.y*.1).coerceIn(a.y0,a.y1))
        return true
    }

    // ---------- a throw's earnings ----------
    private fun spot(e:JSONObject):Offset {
        val items=s.picture.items("items")
        val ids=s.picture.optJSONArray("projectileIds")?.let {a->(0 until a.length()).map(a::getString)}.orEmpty()
        val it=items.firstOrNull {e.str("kubb").isNotEmpty() && it.str("id")==e.str("kubb")}
            ?: items.firstOrNull {e.str("why")=="baton" && it.str("id") in ids} ?: items.lastOrNull {it.str("kind")=="baton"}
        val p=it?.let {g.drawing.point(it.num("x"),it.num("y"),.12)}?.let {(x,y)->Offset(x,y)} ?: Offset(size.width/2,size.height*.42f)
        return Offset(p.x.coerceIn(40*dp,max(40*dp,size.width-70*dp)),p.y.coerceIn(90*dp,max(90*dp,size.height-90*dp)))
    }
    private fun release(events:List<JSONObject>,now:Double) {
        hush()
        val earns=events.filter {it.str("kind")=="earn" && it.optInt("amount")>0}
        val felled=earns.count {it.str("why") in setOf("field","base","baseline")}
        val extra=earns.lastOrNull {it.str("why")=="extra"}
        val piles=mutableMapOf<String,MutableList<Pair<Flight,Float>>>()
        earns.forEachIndexed {i,e->
            val from=spot(e)
            val amount=e.optInt("amount")
            val word=if(e===extra)multiWord(felled,g.phrases) else ""
            val size=when(amount) {10->25f;20->32f;50->46f;else->25+min(26f,amount*.4f)}+if(word.isEmpty())0f else 10f
            val f=Flight(e.str("side"),amount,if(word.isEmpty())"+$amount" else "$word +$amount",size,now+i*STAGGER,amount>=50 || word.isNotEmpty())
            f.from=from
            pend[f.side]=pend.getValue(f.side)+amount
            flights+=f
            // what the other side gets goes under the kubb, the thrower's over it
            piles.getOrPut("${(from.x/(90*dp)).roundToInt()}${if(e.str("why")=="lost")"u" else ""}") {mutableListOf()}+=f to (size*1.02f+2)*dp
        }
        val roof=(if(tall)236 else if(low)70 else 90)*dp
        for((key,pile) in piles) {
            val under=key.endsWith("u")
            var y=pile[0].first.from.y+(if(under)34 else -18)*dp
            if(!under)y=max(y,min(roof+pile.sumOf {it.second.toDouble()}.toFloat(),size.height-120*dp))
            for((f,h) in pile) {f.from=Offset(f.from.x,y);y+=if(under)h else -h}
        }
        for(e in events)if(e.str("kind")=="buy")bought(e,now)
    }
    private fun bought(e:JSONObject,now:Double) {
        val id=e.str("move")
        val side=e.str("side")
        if(id=="bandit")flights+=Flight(side,0,"",54f,now,false,id).also {it.from=tubeTop(if(side=="A")"B" else "A")+Offset(90*dp,-40*dp)}
        val own=side==me
        if(own)names=emptyList()
        // what is armed shows on the baton already
        if(own && view.str("armed")==id)return
        call=Call(view.items("moves").firstOrNull {it.str("id")==id} ?: obj("id" to id),side,e.optInt("cost"),own,now)
    }
    private fun name(got:List<JSONObject>,now:Double) {
        val tube=tubes[mine] ?: return
        var y=Float.MAX_VALUE
        names=got.mapIndexed {i,m->
            y=max(120*dp,min(tube.top+tube.height*(1-m.num("cost")/cap).toFloat()-23*dp,y-50*dp))
            Named(m,y,now+i*.12)
        }
    }

    /** A frame. */
    fun step(still:Boolean) {
        val now=clock()
        val dt=(now-last).coerceIn(0.0,.1)
        last=now
        val fresh=latest()
        if(fresh!==view) {
            view=fresh
            if(aiming!=null && !s.ready)end()
        }
        if(paid!=s.paid) {paid=s.paid;release(view.items("events"),now)}
        if(lookUntil>0 && (now>lookUntil || s.stroke.phase!=TimedThrow.Phase.THROW))whole(false)
        canBuy=me!=null && s.ready && s.power && !s.fx.thrown && s.stroke.phase==TimedThrow.Phase.THROW
        if(!canBuy) {if(aiming!=null)end();if(open)toggle(false)}
        if(g.meterAsked) {g.meterAsked=false;if(canBuy)toggle(true)}
        for(f in flights.toList())if(now-f.at>=RISE+FLY) {
            pend[f.side]=pend.getValue(f.side)-f.amount
            heat[f.side]=if(f.big)1.0 else max(heat.getValue(f.side),.55)
            flights-=f
        }
        for(side in listOf("A","B")) {
            val goal=max(0.0,has(side)-pend.getValue(side))
            var v=shown.getValue(side)
            v+=(goal-v)*(if(still)1.0 else 1-exp(-dt*EASE))
            if(abs(goal-v)<.4)v=goal
            shown[side]=v
            heat[side]=max(0.0,heat.getValue(side)-dt*3.4)
            if(side==me && v==goal) {
                if(goal>seen) {
                    val got=view.items("moves").filter {it.num("cost")>seen && it.num("cost")<=goal}.sortedBy {it.num("cost")}.takeLast(3)
                    // not over the tray or an aim, nor what a purchase just put out of reach
                    if(got.isNotEmpty() && !busy && !view.optBoolean("bought")) {name(got,now);popped=now;due=true}
                }
                seen=goal
            }
        }
        val say=mapOf("A" to shown.getValue("A").roundToInt(),"B" to shown.getValue("B").roundToInt()).toMutableMap()
        preview?.let {say[mine]=has(mine).roundToInt()-it.optInt("cost")}
        if(say!=numbers)numbers=say
        names.filter {now<it.at+GOT}.let {if(it.size!=names.size)names=it}
        call?.let {if(now>it.at+CALL)call=null}
        // not before the power that pays for it has landed in the tube
        val there=has(mine)-pend.getValue(mine)
        val spend=canBuy && view.items("moves").any {it.optBoolean("ok") && it.num("cost")<=there}
        if(ready!=spend)ready=spend
        val up=if(s.kind=="over")null else view.items("moves").filter {it.num("cost")>there}.minByOrNull {it.num("cost")}
        if(up?.str("id")!=next?.str("id"))next=up
        if(view.str("armed").isNotEmpty() && tip.isNotEmpty())hush()
        teach(spend)
        if(tipUntil>0 && (now>tipUntil || !canBuy))hush()
    }
    /** Two sentences, each once: what fills the meter, and that it can be spent. */
    private fun teach(spend:Boolean) {
        if(me==null || busy || s.fx.thrown)return
        if(view.child("totals").child(mine).num("earned")>0)taughtEarn=true
        if(!taughtEarn && canBuy && has(mine)==0.0) {
            taughtEarn=true;say(g.phrases("Every baton earns power. Kubbs earn more."),6.0)
        } else if(!taughtSpend && spend && flights.isEmpty() && view.str("armed").isEmpty() && (due || has(mine)>0)) {
            taughtSpend=true;taughtEarn=true;say(g.phrases("You have power. Spend it before you throw."),6.0)
        }
    }
    fun close() {if(aiming!=null)end();whole(false)}
}

/** Paper type with an ink edge, no plate behind it. */
@Composable internal fun Inked(t:String,size:Float,edge:Float=6f,mod:Modifier=Modifier,lines:Int=1,color:Color=POWER_PAPER) {
    val pen=with(LocalDensity.current) {edge.dp.toPx()}
    val style=TextStyle(fontFamily=Head,fontSize=size.sp,lineHeight=(size*1.05f).sp)
    Box(mod) {
        Text(t,Modifier.clearAndSetSemantics {},color=POWER_INK,style=style.copy(drawStyle=Stroke(pen,join=StrokeJoin.Round)),maxLines=lines,softWrap=lines>1,overflow=androidx.compose.ui.text.style.TextOverflow.Visible)
        Text(t,color=color,style=style,maxLines=lines,softWrap=lines>1,overflow=androidx.compose.ui.text.style.TextOverflow.Visible)
    }
}
@Composable private fun Disc(id:String,size:Dp,edge:Dp=2.5.dp,pad:Dp=4.dp,fill:Color=POWER_PAPER,mod:Modifier=Modifier)=
    Box(mod.size(size).background(fill,CircleShape).border(edge,POWER_INK,CircleShape).padding(edge+pad)) {MoveIcon(id,Modifier.fillMaxSize())}

/** An open ARC or TILT slider lies over the meter, as the web's does: the meter leaves its place clear. */
@Composable internal fun Modifier.overMeter(g:Game):Modifier {
    val meter=g.meter
    DisposableEffect(meter) {onDispose {meter?.slider=null}}
    val edge=with(LocalDensity.current) {6.dp.toPx()}
    return onGloballyPositioned {val at=it.positionInRoot();meter?.slider=Rect(at.x,at.y,at.x+it.size.width+edge,at.y+it.size.height+edge)}
}
@Composable internal fun PowerHud(g:Game,mod:Modifier=Modifier) {
    val s=g.session
    g.revision
    if(!s.power || s.mode==Session.Mode.REPLAY && !s.powerView.has("power"))return
    val still=LocalStill.current
    val meter=remember(s.matchKey(),s.viewer) {PowerMeter(g)}
    var tick by remember {mutableLongStateOf(0L)}
    DisposableEffect(meter) {
        g.meter=meter
        onDispose {meter.close();if(g.meter===meter)g.meter=null}
    }
    LaunchedEffect(meter,still) {while(true) {val t=withFrameNanos {it};meter.step(still);tick=t}}
    val tx=LocalPhrases.current
    val density=LocalDensity.current
    FixedType {BoxWithConstraints(mod.fillMaxSize()) {
        val W=maxWidth;val H=maxHeight
        val tall=H.value>W.value*1.05f
        val low=!tall && H<460.dp
        val safe=WindowInsets.safeDrawing.asPaddingValues()
        val left=safe.calculateLeftPadding(LayoutDirection.Ltr)
        val foot=safe.calculateBottomPadding()
        val panel=!s.busy && (s.kind=="raise" || s.kind=="punish")
        // a replay's controls have the foot of a phone, and nothing is bought there
        val replay=s.mode==Session.Mode.REPLAY
        meter.dp=density.density;meter.tall=tall;meter.low=low
        meter.size=Size(constraints.maxWidth.toFloat(),constraints.maxHeight.toFloat())
        val swing=s.ready && s.stroke.phase!=TimedThrow.Phase.THROW
        val room=if(tall)min(270f,H.value*.32f) else if(low)H.value-foot.value-112-84-(if(replay)g.replayFoot.value.toInt()+8 else if(panel)74 else 0) else min(330f,H.value-186-130)
        val tube=max(90f,room).dp
        val now={tick;clock()}
        // ---- what is armed, beside the hand and left of the arc
        if(meter.call==null)meter.armed?.let {m->
            var born by remember(m.str("id")) {mutableDoubleStateOf(clock())}
            Column(Modifier.graphicsLayer {
                val t=now()
                val a=s.state.child("aim").items("arc").firstOrNull()
                val p=a?.let {g.drawing.point(it.num("x"),it.num("y"),it.num("z"))}
                val d=this.density
                val low0=(if(tall)206 else if(low)164 else 150)*d
                translationX=((p?.first ?: (meter.size.width/2))-64*d).coerceIn(min(150*d,meter.size.width/2),max(150*d,meter.size.width-110*d))-size.width/2
                translationY=((p?.second ?: meter.size.height)-30*d).coerceIn(120*d,max(120*d,meter.size.height-low0))+(if(still)0f else (sin(t*2.6)*3*d).toFloat())
                val u=((t-born)/.42).coerceIn(0.0,1.0)
                val k=if(still)1.0 else .3+.7*(1+2.7*(u-1).pow(3)+1.7*(u-1).pow(2))
                scaleX=k.toFloat();scaleY=k.toFloat()
                alpha=if(s.fx.thrown || meter.aiming!=null || swing)0f else min(1.0,u*2).toFloat()
            },Arrangement.spacedBy(2.dp),Alignment.CenterHorizontally) {
                Disc(m.str("id"),66.dp,3.dp,6.dp)
                Inked(tx(m.str("name")),21f,5f)
            }
        }
        // ---- the shade under an open tray
        if(meter.open)Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Color(0x9e16130f),.6f to Color(0x6616130f),1f to Color(0x1f16130f)))
            .pointerInput(meter) {detectTapGestures {meter.toggle(false)}})
        // ---- the meter
        val label=tx("Power: you have {0}, they have {1}.{2}",meter.view.child("power").optInt(meter.mine),meter.view.child("power").optInt(meter.theirs),if(meter.ready)tx(" Spend it") else "")
        val away=meter.aiming!=null || swing
        Column((if(!tall && !low)Modifier.align(Alignment.TopStart).padding(start=left+14.dp,top=safe.calculateTopPadding()+186.dp)
                else Modifier.align(Alignment.BottomStart).padding(start=left+8.dp,bottom=foot+(if(tall)(if(replay)g.replayFoot.value.toInt()+18 else if(panel)232 else 96) else if(replay)g.replayFoot.value.toInt()+14 else if(panel)80 else 6).dp))
            .alpha(if(away)0f else 1f)
            .onGloballyPositioned {meter.dock=Rect(it.positionInRoot(),it.size.toSize())}
            .drawWithContent {
                val over=meter.slider?.takeIf {it.overlaps(meter.dock)}
                if(over==null)drawContent()
                else clipRect(over.left-meter.dock.left,over.top-meter.dock.top,over.right-meter.dock.left,over.bottom-meter.dock.top,androidx.compose.ui.graphics.ClipOp.Difference) {this@drawWithContent.drawContent()}
            }
            .then(if(away || replay || meter.me==null || meter.slider?.overlaps(meter.dock)==true)Modifier else Modifier.pointerInput(meter) {detectTapGestures {meter.toggle()}})
            .semantics {contentDescription=label;role=Role.Button;if(!away && !replay)onClick {meter.toggle();true}}.padding(4.dp),
            Arrangement.spacedBy(if(low)5.dp else 8.dp)) {
            Row(horizontalArrangement=Arrangement.spacedBy(7.dp),verticalAlignment=Alignment.Bottom) {
                for(side in listOf(meter.mine,meter.theirs)) {
                    val own=side==meter.mine
                    Box(Modifier.width(if(own)46.dp else 32.dp)) {
                        Column(Modifier.fillMaxWidth(),Arrangement.spacedBy(4.dp),Alignment.CenterHorizontally) {
                            Inked(meter.numbers.getValue(side).toString(),if(own)(if(low)24f else 30f) else if(low)16f else 19f,if(own)6f else 5f,
                                Modifier.wrapContentWidth(unbounded=true).graphicsLayer {
                                    now();transformOrigin=androidx.compose.ui.graphics.TransformOrigin(.5f,1f)
                                    val k=1+.28f*meter.heat.getValue(side).toFloat();scaleX=k;scaleY=k
                                }.clearAndSetSemantics {})
                            Tube(meter,side,own,Modifier.size(if(own)34.dp else 16.dp,tube).onGloballyPositioned {meter.tubes[side]=Rect(it.positionInRoot(),it.size.toSize())},now)
                        }
                        val up=meter.next
                        if(!own && !replay && up!=null && !meter.busy && meter.names.isEmpty() && meter.armed==null && !(panel && (tall || low))) {
                            val d=if(low)30.dp else 34.dp
                            Box(Modifier.align(Alignment.BottomEnd).offset(d-1.dp,-tube*(up.num("cost")/meter.cap).toFloat()+d/2)) {
                                Box(Modifier.offset((-5).dp,d/2-3.dp).size(12.dp,6.dp).background(POWER_INK).padding(horizontal=1.5.dp,vertical=1.5.dp).background(POWER_PAPER))
                                Disc(up.str("id"),d,mod=Modifier.alpha(.94f))
                            }
                        }
                    }
                }
            }
            val word=tx(if(meter.open)"Close" else "Spend").uppercase()
            Box(Modifier.alpha(if(meter.ready || meter.open)1f else 0f).graphicsLayer {
                    val u=((now()-meter.popped)/.5).coerceIn(0.0,1.0)
                    val k=if(still)1f else if(u<.6)(.7+.43*smooth(u/.6)).toFloat() else (1.13-.13*smooth((u-.6)/.4)).toFloat()
                    scaleX=k;scaleY=k
                }.drawBehind {drawRoundRect(POWER_INK,Offset(3.dp.toPx(),3.dp.toPx()),size,CornerRadius(20.dp.toPx()))}
                .height(if(low)34.dp else 40.dp).widthIn(min=92.dp).background(if(meter.open)POWER_PAPER else ME,RoundedCornerShape(20.dp))
                .border(3.dp,POWER_INK,RoundedCornerShape(20.dp)).padding(horizontal=14.dp),Alignment.Center) {
                Text(word,Modifier.clearAndSetSemantics {},fontFamily=Head,fontSize=(if(low)19 else 22).sp,color=POWER_INK,maxLines=1)
                g.controls.mark("P") {it.west}?.let {KeyCap(it,Modifier.align(Alignment.TopStart).wrapContentSize(unbounded=true).offset((-24).dp,(-12).dp))}
            }
        }
        // ---- a hint, low on the screen where the arc is nearest and the target is not
        if(meter.tip.isNotEmpty() && !away)Box(Modifier.fillMaxSize().graphicsLayer {}) {
            Box(Modifier.layout {m,c->
                val p=m.measure(Constraints(maxWidth=min(220.dp.roundToPx(),max(0,c.maxWidth-meter.dock.right.toInt()-20.dp.roundToPx()))))
                layout(p.width,p.height) {p.place((meter.dock.right+10.dp.toPx()).toInt(),(meter.dock.bottom-4.dp.toPx()-p.height).toInt())}
            }) {Hint(meter.tip)}
        }
        for(f in meter.flights)key(f) {
            Row(Modifier.graphicsLayer {
                val t=now()-f.at
                if(t<0) {alpha=0f;return@graphicsLayer}
                val to=meter.tubeTop(f.side)
                val u=if(still)0.0 else smooth(((t-RISE)/FLY).coerceIn(0.0,1.0))
                val pop=min(1.0,t/.12)
                val half=size.width/2+8*this.density
                val x0=if(f.move.isNotEmpty())f.from.x else f.from.x.coerceIn(min(half,meter.size.width/2),max(half,meter.size.width-half))
                translationX=(x0+(to.x-x0)*u).toFloat()-size.width/2
                translationY=(f.from.y+(to.y-f.from.y)*u-sin(PI*u)*46*this.density-pop*8*this.density).toFloat()-size.height/2
                val k=((.5+.5*pop+.18*sin(PI*pop))*(1-.45*u)).toFloat()
                scaleX=k;scaleY=k
            }.wrapContentSize(unbounded=true).clearAndSetSemantics {},Arrangement.spacedBy(1.dp),Alignment.CenterVertically) {
                if(f.move.isNotEmpty())MoveIcon(f.move,Modifier.size(54.dp)) else {
                    Inked(f.words,f.size)
                    Bolt(sideColor(f.side),Modifier.size((f.size*.86f).dp))
                }
            }
        }
        for(n in meter.names)key(n) {
            Row(Modifier.graphicsLayer {
                val u=((now()-n.at)/GOT).coerceIn(0.0,1.0)
                val d=this.density
                val x=(meter.tubes[meter.theirs]?.right ?: 0f)+8*d
                translationY=n.top
                transformOrigin=androidx.compose.ui.graphics.TransformOrigin(0f,.5f)
                if(still) {translationX=x;return@graphicsLayer}
                val a=when {u<.1->u/.1;u>.85->1-(u-.85)/.15;else->1.0}
                val k=when {u<.1->.3+.82*(u/.1);u<.17->1.12-.12*(u-.1)/.07;u<.85->1.0;else->1-.6*(u-.85)/.15}
                translationX=x-(when {u<.1->30*(1-u/.1);u>.85->40*(u-.85)/.15;else->0.0}*d).toFloat()
                alpha=a.toFloat();scaleX=k.toFloat();scaleY=k.toFloat()
            }.wrapContentSize(unbounded=true),Arrangement.spacedBy(6.dp),Alignment.CenterVertically) {
                Disc(n.move.str("id"),46.dp,fill=ME)
                Inked(tx(n.move.str("name")),25f)
            }
        }
        meter.call?.let {k->key(k) {
            val top=if(tall)max(H.value*.27f,268f) else H.value*(if(low).3f else .27f)
            Row(Modifier.align(Alignment.TopCenter).padding(top=top.dp).graphicsLayer {
                val u=((now()-k.at)/CALL).coerceIn(0.0,1.0)
                if(still)return@graphicsLayer
                val z=when {u<.09->.6+.47*(u/.09);u<.15->1.07-.07*(u-.09)/.06;else->1.0}
                scaleX=z.toFloat();scaleY=z.toFloat()
                alpha=(when {u<.09->u/.09;u>.84->1-(u-.84)/.16;else->1.0}).toFloat()
                if(u>.84)translationY=-14*this.density*((u-.84)/.16).toFloat()
            }.semantics(mergeDescendants=true) {liveRegion=LiveRegionMode.Polite},Arrangement.spacedBy(12.dp),Alignment.CenterVertically) {
                Box(Modifier.drawBehind {
                    drawCircle(POWER_INK,size.width/2+5.dp.toPx(),center+Offset(4.dp.toPx(),4.dp.toPx()))
                    drawCircle(sideColor(k.side),size.width/2+5.dp.toPx())
                }) {Disc(k.move.str("id"),84.dp,3.5.dp,9.dp)}
                Column(Modifier.widthIn(max=W-128.dp),Arrangement.spacedBy(3.dp)) {
                    Said(if(k.own)does(k.move,tx) else tx("{0} spent {1}",g.powerName(k.side,tx),k.cost))
                    Inked(tx(k.move.str("name","Power")),(W.value*.11f).coerceIn(34f,56f),9f,lines=2)
                }
            }
        }}
        if(meter.open)PowerTray(meter,W,H,tall,low,Modifier.layout {m,c->
            val d=density.density
            val x=meter.dock.right+6*d
            val wide=if(low)min(600*d,meter.size.width-x-20*d) else min(330*d,min(meter.size.width-122*d,meter.size.width-x-10*d))
            val bottom=if(low)10*d else max(10*d,meter.size.height-meter.dock.bottom+4*d)
            val most=if(!tall && !low)meter.size.height-24*d else meter.size.height-bottom-(if(tall)78 else 10)*d
            val p=m.measure(Constraints(minWidth=wide.toInt(),maxWidth=wide.toInt(),maxHeight=max(0,most.toInt())))
            val y=if(!tall && !low)min(meter.dock.top,meter.size.height-p.height-12*d).coerceAtLeast(12*d) else meter.size.height-bottom-p.height
            layout(p.width,p.height) {p.place(x.toInt(),y.toInt())}
        })
        meter.aiming?.let {m->
            Box(Modifier.fillMaxSize().pointerInput(m) {
                awaitPointerEventScope {
                    var down=false
                    while(true) {
                        val e=awaitPointerEvent()
                        val c=e.changes.first()
                        when(e.type) {
                            PointerEventType.Press -> {if(!c.isConsumed) {down=true;meter.point(c.position)}}
                            PointerEventType.Move -> if(down || c.type==PointerType.Mouse)meter.point(c.position)
                            PointerEventType.Release -> if(down) {down=false;meter.point(c.position);c.consume();meter.choose()}
                        }
                    }
                }
            }) {
                Row(Modifier.align(Alignment.TopCenter).padding(top=safe.calculateTopPadding()+(if(tall)236 else if(low)112 else 110).dp),
                    Arrangement.spacedBy(10.dp),Alignment.CenterVertically) {
                    MoveIcon(m.str("id"),Modifier.size(50.dp))
                    Box(Modifier.widthIn(max=min(330f,W.value*.56f).dp)) {Hint(meter.refused.ifEmpty {askFor(m,tx)})}
                    Box(Modifier.height(48.dp).pointerInput(m) {awaitPointerEventScope {while(true)awaitPointerEvent(PointerEventPass.Initial)}}
                        .press(id="power-cancel") {meter.cancel()}.background(POWER_PAPER,RoundedCornerShape(24.dp)).border(3.dp,POWER_INK,RoundedCornerShape(24.dp))
                        .padding(horizontal=16.dp),Alignment.Center) {Text(tx("Cancel").uppercase(),fontFamily=Head,fontSize=20.sp,color=POWER_INK)}
                }
            }
        }
    }}
}
internal fun Game.powerName(side:String,tx:Phrases)=session.need.child("teams").str(side).let {name->
    if(session.mode==Session.Mode.BACKYARD && side=="B")tx.bot(session.computer ?: "beginner") else name.ifBlank {tx("The other side")}
}
@Composable private fun Said(words:String) {
    val pen=with(LocalDensity.current) {4.dp.toPx()}
    val style=TextStyle(fontFamily=Body,fontWeight=FontWeight.Bold,fontSize=16.sp,lineHeight=20.sp)
    Box {
        Text(words,Modifier.clearAndSetSemantics {},color=POWER_INK,style=style.copy(drawStyle=Stroke(pen,join=StrokeJoin.Round)))
        Text(words,color=POWER_PAPER,style=style)
    }
}
@Composable private fun Hint(words:String)=Box(Modifier.background(Color(0xd616130f),RoundedCornerShape(14.dp)).padding(13.dp,9.dp)
    .semantics {liveRegion=LiveRegionMode.Polite}) {
    Text(words,color=POWER_PAPER,fontFamily=Body,fontWeight=FontWeight.SemiBold,fontSize=15.sp,lineHeight=19.5.sp)
}
@Composable private fun Tube(meter:PowerMeter,side:String,own:Boolean,mod:Modifier,now:()->Double)=Canvas(mod) {
    now()
    val u=1.dp.toPx()
    val corner=CornerRadius((if(own)10 else 8)*u)
    val room=Rect(3*u,3*u,size.width-3*u,size.height-3*u)
    drawRoundRect(POWER_INK.copy(.5f),Offset.Zero,size,corner)
    val round=Path().apply {addRoundRect(androidx.compose.ui.geometry.RoundRect(room,CornerRadius(corner.x-3*u)))}
    clipPath(round) {
        val full=(meter.shown.getValue(side)/meter.cap).coerceIn(0.0,1.0).toFloat()
        val top=room.bottom-room.height*full
        val fill=Size(room.width,room.height*full)
        drawRect(sideColor(side),Offset(room.left,top),fill)
        drawRect(FLASH.copy((.7*meter.heat.getValue(side)).toFloat()),Offset(room.left,top),fill)
        if(own)meter.preview?.let {m->
            val have=meter.view.child("power").num(side)
            val high=room.bottom-room.height*(have/meter.cap).toFloat()
            val h=room.height*(m.num("cost")/meter.cap).toFloat()
            clipRect(room.left,high,room.right,high+h) {
                drawRect(FLASH,Offset(room.left,high),Size(room.width,h))
                var x=-h
                while(x<room.width+h) {
                    drawLine(Color(0xffe5482d),Offset(room.left+x,high+h),Offset(room.left+x+h,high),5*u);x+=10*u*sqrt(2f)
                }
            }
        }
        for(i in 1..10) {
            val y=room.bottom-room.height*i/10
            drawRect(POWER_INK.copy(.55f),Offset(room.left,y),Size(room.width,2*u))
        }
        if(full>0)drawRect(FLASH,Offset(room.left,top),Size(room.width,5*u))
    }
    drawRoundRect(POWER_INK,Offset(1.5f*u,1.5f*u),Size(size.width-3*u,size.height-3*u),CornerRadius(corner.x-1.5f*u),style=Stroke(3*u))
}
@Composable private fun PowerTray(meter:PowerMeter,W:Dp,H:Dp,tall:Boolean,low:Boolean,mod:Modifier) {
    val tx=LocalPhrases.current
    val moves=meter.moves
    val have=meter.view.child("power").optInt(meter.mine)
    // a controller has no pointer: the first move that can be bought is lit from the start
    val pad=LocalGame.current.controls.source.glyphs!=null
    val first=remember {FocusRequester()}
    val lit=moves.firstOrNull {it.optBoolean("ok")}?.str("id")
    LaunchedEffect(Unit) {if(pad && lit!=null)runCatching {first.requestFocus()}}
    // (and room over it for its button's mark, which the scroll would cut)
    Column(mod.verticalScroll(rememberScrollState()).padding(top=if(pad)10.dp else 0.dp).semantics {contentDescription=tx("Power moves")},Arrangement.spacedBy(4.dp)) {
        for((at,pair) in moves.withIndex().chunked(if(low)2 else 1).withIndex())key(at) {Row(Modifier.fillMaxWidth(),Arrangement.spacedBy(4.dp)) {
            for((_,m) in pair) {
                val ok=m.optBoolean("ok") && meter.canBuy
                val cost=m.optInt("cost")
                val on=ok && meter.preview?.str("id")==m.str("id")
                val text=if(on)POWER_INK else POWER_PAPER
                Row(Modifier.weight(1f).heightIn(min=if(ok)52.dp else 44.dp)
                    .then(if(ok)Modifier.pointerInput(m.str("id")) {awaitPointerEventScope {while(true) {
                        when(awaitPointerEvent(PointerEventPass.Initial).type) {
                            PointerEventType.Enter,PointerEventType.Press -> meter.preview=m
                            PointerEventType.Exit -> if(meter.preview?.str("id")==m.str("id"))meter.preview=null
                        }
                    }}}.onFocusChanged {if(it.isFocused)meter.preview=m else if(meter.preview?.str("id")==m.str("id"))meter.preview=null} else Modifier)
                    .then(if(ok && m.str("id")==lit)Modifier.focusRequester(first) else Modifier)
                    .press(ok,"power-${m.str("id")}") {meter.buy(m)}
                    .background(if(on)ME else if(ok)Color(0xf53a2832) else Color(0xf0181416),RoundedCornerShape(27.dp)).padding(3.dp,3.dp,12.dp,3.dp),
                    Arrangement.spacedBy(9.dp),Alignment.CenterVertically) {
                    Box(Modifier.size(46.dp),Alignment.Center) {MoveIcon(m.str("id"),if(ok)Modifier.fillMaxSize() else Modifier.size(36.dp).grey().alpha(.8f))}
                    Column(Modifier.weight(1f)) {
                        Text(tx(m.str("name")),fontFamily=Head,fontSize=21.sp,lineHeight=21.5.sp,color=text)
                        Text(does(m,tx),fontFamily=Body,fontSize=13.sp,lineHeight=15.6.sp,color=if(on)POWER_INK else Color(0xffeadfc6))
                    }
                    Column(Modifier.widthIn(max=88.dp),horizontalAlignment=Alignment.End) {
                        Text("$cost",fontFamily=Head,fontSize=23.sp,lineHeight=23.5.sp,color=if(on)POWER_INK else if(ok)Color(0xffffd23f) else POWER_PAPER)
                        Text(if(ok)tx("leaves {0}",have-cost) else if(m.optBoolean("ok"))tx("On your own throw") else if(cost>have)tx("{0} more",cost-have)
                            else whyWords(m.str("why"),m.str("id"),tx),fontFamily=Body,fontSize=13.sp,lineHeight=15.6.sp,
                            textAlign=androidx.compose.ui.text.style.TextAlign.End,color=if(on)POWER_INK else Color(0xffeadfc6))
                    }
                }
            }
            if(low && pair.size==1)Spacer(Modifier.weight(1f))
        }}
    }
}
/** Drawn without its colours: a move that cannot be bought now. */
private fun Modifier.grey()=drawWithContent {
    val pen=Paint().apply {colorFilter=ColorFilter.colorMatrix(ColorMatrix().apply {setToSaturation(0f)})}
    drawIntoCanvas {it.saveLayer(Rect(Offset.Zero,size),pen);drawContent();it.restore()}
}
