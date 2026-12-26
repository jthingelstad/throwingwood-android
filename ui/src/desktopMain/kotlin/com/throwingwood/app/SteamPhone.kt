package com.throwingwood.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.throwingwood.pitch.*
import kotlinx.coroutines.*

/** Encoded locally, including the four-module white border. */
fun steamQr(pair:SteamPair):Array<BooleanArray> {
    val bits=QRCodeWriter().encode(pair.url,BarcodeFormat.QR_CODE,0,0,
        mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M))
    return Array(bits.height) { y -> BooleanArray(bits.width) { x -> bits[x,y] } }
}

@Composable private fun PhoneCode(pair:SteamPair) {
    val tx=LocalPhrases.current
    val rows=remember(pair) { steamQr(pair) }
    Box(Modifier.fillMaxWidth(),contentAlignment=Alignment.Center) {
        Canvas(Modifier.size(186.dp).semantics { contentDescription=tx("Scan to open Link Steam") }) {
            drawRect(Color.White)
            val module=(size.minDimension/rows.size).toInt().toFloat()
            val margin=((size.minDimension-module*rows.size)/2).toInt().toFloat()
            for((y,row) in rows.withIndex()) for(x in row.indices) if(row[x]) {
                drawRect(Color.Black,Offset(margin+module*x,margin+module*y),Size(module,module))
            }
        }
    }
}

/** No network work from a composition or a timer after leaving the account screen. */
@Composable internal fun ColumnScope.SteamPhone(pair:SteamPair, user:String, busy:Boolean,
    close:(String)->Unit, cancel:()->Unit, finish:(String)->Unit) {
    val tx=LocalPhrases.current
    var approved by remember(pair) { mutableStateOf<SteamPair.Player?>(null) }
    var status by remember(pair) { mutableStateOf("") }
    var remaining by remember(pair) { mutableLongStateOf(0L) }
    val working by rememberUpdatedState(busy)
    LaunchedEffect(pair) {
        while(true) {
            remaining=((pair.expires-System.currentTimeMillis()+999)/1000).coerceAtLeast(0)
            if(remaining==0L && !working) {
                close(tx("This code expired. Start again on Steam."))
                return@LaunchedEffect
            }
            delay(1000)
        }
    }
    LaunchedEffect(pair) {
        var wait=pair.interval
        try {
            while(true) {
                delay(wait)
                if(working)continue
                try {
                    val player=pair.poll()
                    if(working)continue
                    approved=player
                    wait=pair.interval
                    status=""
                } catch(e:CancellationException) { throw e }
                catch(e:Exception) {
                    if(working)continue
                    val refusal=e as? Refusal
                    if(refusal!=null && refusal.status in 400..499 && refusal.status!=429) {
                        close(tx("This request is no longer available. Check Steam or start again."))
                        break
                    }
                    wait=(wait*2).coerceAtMost(60000)
                    status=tx("Waiting to reconnect…")
                }
            }
        } finally {
            // Back and window changes also drop consent. Never use a poll as a login.
            withContext(NonCancellable) { runCatching { pair.cancel() } }
        }
    }
    CardTitle(tx("Link Steam"))
    Note(tx("Steam user · ")+user.take(40))
    val candidate=approved
    val time=if(busy)tx("Checking…") else if(status.isNotEmpty())status else
        tx("Expires in {0}:{1}",remaining/60,(remaining%60).toString().padStart(2,'0'))
    if(candidate==null) {
        Box(Modifier.padding(vertical=12.dp)) {PhoneCode(pair)}
        Heading(pair.code,26,Modifier.align(Alignment.CenterHorizontally))
        Copy(tx("Scan with your phone, or enter the code at play.throwingwood.com/steam/ or in Sign-in methods in the app."),Modifier.padding(top=10.dp),size=16)
        Note(time,Modifier.padding(top=8.dp))
    } else {
        Copy(tx("Your phone approved this Throwing Wood player."),Modifier.padding(top=12.dp),size=16)
        Heading(candidate.name,26,Modifier.padding(top=6.dp))
        Note(candidate.tag)
        Copy(tx("Check that the code matches your phone. This Steam user will be able to sign in as this player again."),Modifier.padding(top=12.dp),size=16)
        Strong(pair.code,Modifier.padding(top=6.dp))
        Note(time,Modifier.padding(top=8.dp))
    }
    CardFoot(tx("Cancel"),"steam-pair-cancel",{ if(!working)cancel() }) {
        if(candidate!=null) FootButton(tx("Link Steam"),"steam-pair-link",enabled=!busy) {
            if(!working && candidate===approved)finish(candidate.tag)
        }
    }
}
