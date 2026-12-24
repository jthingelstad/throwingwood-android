package com.throwingwood.app

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import android.widget.ImageView
import com.github.penfeizhou.animation.apng.APNGDrawable
import kotlin.math.pow
import com.throwingwood.pitch.Crumbs

@Composable internal fun VersionLine(g:Game)=Copy("Throwing Wood ${AndroidBuild.VERSION_NAME} (${g.engine.version})",color=Muted,size=14)
@Composable fun Version(g:Game) {
    val tx=LocalPhrases.current
    Column {
        Copy("Throwing Wood "+AndroidBuild.VERSION_NAME,color=Muted,size=14)
        Copy(tx("build")+" "+AndroidBuild.VERSION_CODE,color=Muted,size=14)
        Copy(tx("Engine ")+g.engine.version,color=Muted,size=14)
    }
}
@Composable internal fun Opening(dismiss:()->Unit) {
    val tx=LocalPhrases.current
    var time by remember {mutableDoubleStateOf(0.0)}
    LaunchedEffect(Unit) {
        val start=withFrameNanos {it}
        while(time<2.95) time=(withFrameNanos {it}-start)*1e-9
        dismiss()
    }
    BoxWithConstraints(Modifier.fillMaxSize().graphicsLayer {alpha=((2.95-time)/.30).coerceIn(0.0,1.0).toFloat()}
        .clickable(onClickLabel=tx("Skip opening"),onClick=dismiss).background(Sky),contentAlignment=Alignment.Center) {
        PitchPreview(Modifier.matchParentSize()){time}
        val wide=maxWidth>maxHeight*.9f
        val width=minOf(maxWidth*.94f,maxHeight*if(wide).86f else .83f)
        val offset=maxHeight*if(wide)-.002f else -.008f
        AndroidView({ctx->ImageView(ctx).apply {
            val art=APNGDrawable.fromAsset(ctx,"Opening.png")
            setImageDrawable(art);art.start()
        }},Modifier.size(width,width*.5f).offset(y=offset-width*.215f).graphicsLayer {
            val s=when {
                time<.224 -> 1.024-.134*(1-time/.224).pow(2)
                time<.4 -> 1+.024*((.4-time)/.176).pow(2)
                else->1.0
            }
            scaleX=s.toFloat();scaleY=s.toFloat()
        },onRelease={ (it.drawable as? APNGDrawable)?.stop();it.setImageDrawable(null) })
        Strong(tx("Setting out the pitch..."),Modifier.offset(y=maxHeight*.04f),size=(maxHeight.value*.02).toInt().coerceIn(14,24))
    }
}
