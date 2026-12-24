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
import android.graphics.drawable.Drawable
import android.widget.ImageView
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.testTag
import androidx.vectordrawable.graphics.drawable.Animatable2Compat
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.viewinterop.AndroidView
import com.github.penfeizhou.animation.apng.APNGDrawable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.throwingwood.pitch.PitchSocial
import kotlinx.coroutines.*
import java.io.File


@Composable fun ChipIcon()=Chip(66.dp)

/** The web's chip pictures by their own pixels across (scripts/vendor.py), smallest first. */
private val chips=listOf(72 to "chip.png",144 to "chip-144.png",288 to "chip-288.png")
/** The smallest chip picture that covers [px] pixels, so none is drawn enlarged. */
internal fun chipFile(px:Float)=(chips.firstOrNull { it.first>=px } ?: chips.last()).second
/** The wood chip, [size] across. */
@Composable internal fun Chip(size:Dp,desc:String?=null)=
    Art(chipFile(with(LocalDensity.current) { size.toPx() }),Modifier.size(size),desc)

internal fun picture(bytes:ByteArray)=BitmapFactory.decodeByteArray(bytes,0,bytes.size)?.asImageBitmap()
/** The badge's carried picture, or the king's where the app has none. */
@Composable internal fun CarriedBadge(id:String,level:String,mod:Modifier,desc:String?)=Art("Art/badges/$id-$level-256.png",mod,desc)
@Composable internal fun carriesBadge(id:String,level:String):Boolean {
    val assets=LocalContext.current.assets
    return remember(id,level) { runCatching { assets.open("Art/badges/$id-$level-256.png").close() }.isSuccess }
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
/** An emote played once with no sound, its still before and after; only its still when
 *  animations are off, here or on the device ([LocalStill]). */
@Composable internal fun PlayedOnce(g:Game,e:JSONObject) {
    val id=e.str("id")
    val off=LocalStill.current
    var played by rememberSaveable(id) {mutableStateOf(false)}
    val file by produceState<File?>(null,id,off) {
        value=if(off || played)null else
            runCatching {g.api.file(g.art,"art/emotes/"+e.str("asset"),e.str("sha256"),e.optLong("byteLength"))}.getOrNull()
    }
    val art=file
    if(art==null || off || played)Still(g,e.str("still"),null)
    else key(art) {
        AndroidView({context->ImageView(context).apply {
            val apng=APNGDrawable.fromFile(art.path)
            apng.setLoopLimit(1)
            apng.registerAnimationCallback(object:Animatable2Compat.AnimationCallback() {
                override fun onAnimationEnd(drawable:Drawable) {played=true}
            })
            setImageDrawable(apng);apng.start()
        }},Modifier.fillMaxSize().testTag("gift-playing"),
            onRelease={(it.drawable as? APNGDrawable)?.run {clearAnimationCallbacks();stop()};it.setImageDrawable(null)})
    }
}
@Composable fun Emote(g:Game,e:JSONObject,role:String,play:Boolean,mod:Modifier,mirror:Boolean=false) {
    val tx=LocalPhrases.current
    val id=e.str("id")
    val shell=g.catalog.child("bubbleShellsByTier").child(e.str("tier","flags")).str(role,g.catalog.child("bubbleShells").str(role))
    val animate=play && !g.reduced
    Box(mod.aspectRatio(164/124f)) {
        // a left-hand crowd bubble: its tail to the left edge; the art moves with the shell, never mirrored
        Box(Modifier.fillMaxSize().graphicsLayer { if(mirror) scaleX=-1f }) { Still(g,shell,null) }
        Box(Modifier.fillMaxSize().graphicsLayer { if(mirror) translationX=size.width*52f/164f }) {
        val file by produceState<File?>(null,id,animate){
            if(animate)value=runCatching {g.api.file(g.art,"art/emotes/"+e.str("asset"),e.str("sha256"),e.optLong("byteLength"))}.getOrNull()
        }
        if(file==null)Still(g,e.str("still"),tx(e.str("name")))
        else key(file) {
            AndroidView({context->ImageView(context).apply {
                contentDescription=tx(e.str("name"))
                val apng=APNGDrawable.fromFile(file!!.path)
                setImageDrawable(apng);apng.start()
            }},Modifier.fillMaxSize(),onRelease={(it.drawable as? APNGDrawable)?.stop();it.setImageDrawable(null)})
            val sound=g.soundIndex.child("emotes").child(id)
            if(g.sound && sound.str("animationRevision")==e.str("revision") &&
                g.soundIndex.str("catalogRevision")==g.catalog.str("catalogRevision")) {
                LaunchedEffect(file) {
                    val audio=MediaPlayer()
                    try {
                        val source=g.api.file(g.art,"art/emotes/"+sound.str("asset"),sound.str("sha256"),sound.optLong("byteLength"))
                        val v=if(role=="spectator").5f else 1f
                        audio.setVolume(v,v);audio.setDataSource(source.path)
                        audio.setOnPreparedListener{it.start()};audio.prepareAsync()
                        awaitCancellation()
                    } catch(e:CancellationException) {throw e} catch(_:Exception) {} finally {audio.release()}
                }
            }
        }
        }
    }
}
