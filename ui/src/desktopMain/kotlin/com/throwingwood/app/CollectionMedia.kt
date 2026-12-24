package com.throwingwood.app

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.throwingwood.engine.*
import kotlinx.coroutines.*
import org.jetbrains.skia.Image as SkImage
import org.json.JSONObject
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.FloatControl

@Composable fun ChipIcon()=Chip(58.dp)
/** The wood chip, [size] across. */
@Composable internal fun Chip(size:Dp) {
    Box(Modifier.size(size).background(Gold,CircleShape),Alignment.Center) { Title("TW",(size.value*.38f).toInt()) }
}
@Composable internal fun Still(g:Game,path:String,desc:String?) {
    remote(g,"art/emotes/$path")?.let { Image(it,desc,Modifier.fillMaxSize()) }
}
/** A gift's emote, which this app's player shows with its sound as in the Locker. */
@Composable internal fun PlayedOnce(g:Game,e:JSONObject)=Emote(g,e,"collection",true,Modifier.fillMaxSize())

@Composable private fun remote(g:Game,path:String):ImageBitmap? {
    val bmp by produceState<ImageBitmap?>(null,path) {
        value=withContext(Dispatchers.IO) {
            runCatching { SkImage.makeFromEncoded(g.api.file(g.art,path).readBytes()).toComposeImageBitmap() }.getOrNull()
        }
    }
    return bmp
}

internal fun picture(bytes:ByteArray)=runCatching { SkImage.makeFromEncoded(bytes).toComposeImageBitmap() }.getOrNull()
/** The badge's carried picture, or its letter where the app has none. */
@Composable internal fun CarriedBadge(id:String,level:String,mod:Modifier,desc:String?) {
    val path="Art/badges/$id-$level-256.png"
    if(remember(path) { Game::class.java.getResource("/$path")!=null })Art(path,mod,desc)
    else Box(mod,Alignment.Center) { Title(id.take(1).uppercase(),22) }
}

private suspend fun playSound(g:Game,sound:JSONObject,crowd:Boolean)=withContext(Dispatchers.IO) {
    try {
        val wav=g.api.file(g.art,"art/emotes/"+sound.str("asset"),sound.str("sha256"),sound.optLong("byteLength"))
        AudioSystem.getClip().use { clip->
            AudioSystem.getAudioInputStream(wav).use { clip.open(it) }
            ensureActive()
            if(crowd && clip.isControlSupported(FloatControl.Type.MASTER_GAIN))
                (clip.getControl(FloatControl.Type.MASTER_GAIN) as FloatControl).value=-6f
            clip.start()
            delay(clip.microsecondLength/1000)
        }
    } catch(e:CancellationException) { throw e }
    catch(_:Exception) { /* No mixer, offline, or sound not available on this device. */ }
}

@Composable fun Emote(g:Game,e:JSONObject,role:String,play:Boolean,mod:Modifier,mirror:Boolean=false) {
    val id=e.str("id")
    val shell=g.catalog.child("bubbleShellsByTier").child(e.str("tier","flags")).str(role,g.catalog.child("bubbleShells").str(role))
    val animate=play && !g.reduced
    val sound=g.soundIndex.child("emotes").child(id).takeIf { g.sound && it.str("animationRevision")==e.str("revision") &&
        g.soundIndex.str("catalogRevision")==g.catalog.str("catalogRevision") }
    var frame by remember(id,animate) { mutableStateOf<ImageBitmap?>(null) }
    if(animate)LaunchedEffect(id,e.str("asset"),g.sound) {
        try {
            val animation=g.api.file(g.art,"art/emotes/"+e.str("asset"),e.str("sha256"),e.optLong("byteLength"))
            withContext(Dispatchers.Default) {
                var end=0L
                for((image,delayNs) in AnimatedPng.frames(animation.readBytes())) {
                    ensureActive()
                    val picture=image.toComposeImageBitmap()
                    if(end==0L) {
                        end=System.nanoTime()
                        if(sound!=null)launch { playSound(g,sound,role=="spectator") }
                    }
                    withContext(Dispatchers.Main) { frame=picture }
                    end+=delayNs
                    delay((end-System.nanoTime())/1_000_000)
                }
            }
        } catch(e:CancellationException) { throw e }
        catch(_:Exception) { frame=null }
    }
    Box(mod.aspectRatio(164/124f)) {
        remote(g,"art/emotes/$shell")?.let { Image(it,null,Modifier.fillMaxSize().graphicsLayer { if(mirror)scaleX=-1f }) }
        val image=frame ?: remote(g,"art/emotes/"+e.str("still"))
        if(image!=null)Image(image,LocalPhrases.current(e.str("name")),Modifier.fillMaxSize().graphicsLayer { if(mirror)translationX=size.width*52/164 })
    }
}
