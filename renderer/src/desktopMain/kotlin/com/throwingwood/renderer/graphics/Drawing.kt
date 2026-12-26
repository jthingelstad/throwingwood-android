package com.throwingwood.renderer.graphics

import org.jetbrains.skia.*
import java.nio.ByteBuffer
import java.nio.ByteOrder

typealias Typeface = org.jetbrains.skia.Typeface
typealias Path = org.jetbrains.skia.Path
typealias Style = PaintMode
typealias Join = PaintStrokeJoin
typealias Cap = PaintStrokeCap
typealias TileMode = FilterTileMode
enum class Align { CENTER }
object FillType { val WINDING = PathFillMode.WINDING; val EVEN_ODD = PathFillMode.EVEN_ODD }
var Path.fillType by Path::fillMode
object Direction { val CW = PathDirection.CLOCKWISE }
object Color {
    const val BLACK = -0x1000000
    const val WHITE = -1
    const val TRANSPARENT = 0
    fun argb(a:Int,r:Int,g:Int,b:Int) = (a shl 24) or (r shl 16) or (g shl 8) or b
}
val defaultBold by lazy {
    val bytes = checkNotNull(Paint::class.java.getResourceAsStream("/londrina.ttf")).use { it.readBytes() }
    Data.makeFromBytes(bytes).use { checkNotNull(FontMgr.default.makeFromData(it)) }
}

fun Path.finishContour() = closePath()
fun Path.quadTo(x:Float,y:Float,u:Float,v:Float) = quadTo(Point(x,y),Point(u,v))
fun Path.addRect(l:Float,t:Float,r:Float,b:Float,dir:PathDirection) = addRect(Rect(l,t,r,b),dir)
fun DashPathEffect(intervals:FloatArray, phase:Float) = PathEffect.makeDash(intervals,phase)
fun LinearGradient(x:Float,y:Float,u:Float,v:Float,a:Int,b:Int,mode:TileMode) =
    LinearGradient(x,y,u,v,intArrayOf(a,b),floatArrayOf(0f,1f),mode)
fun LinearGradient(x:Float,y:Float,u:Float,v:Float,colors:IntArray,stops:FloatArray,mode:TileMode) =
    Shader.makeLinearGradient(x,y,u,v,colors,stops,GradientStyle(mode,true,null))
fun RadialGradient(x:Float,y:Float,r:Float,a:Int,b:Int,mode:TileMode) =
    Shader.makeRadialGradient(x,y,r,intArrayOf(a,b),null,GradientStyle(mode,true,null))

fun repeatTile(pixels:IntArray,w:Int,h:Int): (Float) -> Shader {
    val bytes = ByteBuffer.allocate(pixels.size*4).order(ByteOrder.nativeOrder())
    bytes.asIntBuffer().put(pixels)
    val image = Image.makeRaster(ImageInfo.makeN32Premul(w,h),bytes.array(),w*4)
    return { image.makeShader(TileMode.REPEAT,TileMode.REPEAT,Matrix33.makeScale(it)) }
}

fun newPaint() = Paint()
class Paint {
    internal val sk = org.jetbrains.skia.Paint().apply { isAntiAlias = true }
    internal val font = Font(defaultBold, 16f)
    var textAlign: Align? = null
    var typeface: Typeface
        get() = font.typeface!!
        set(value) { font.setTypeface(value) }
    var textSize by font::size
    var color by sk::color
    var alpha by sk::alpha
    var style by sk::mode
    var shader by sk::shader
    var strokeWidth by sk::strokeWidth
    var strokeJoin by sk::strokeJoin
    var strokeCap by sk::strokeCap
    var pathEffect by sk::pathEffect
    fun ascent() = font.metrics.ascent
    fun measureText(text:String) = font.measureTextWidth(text)
    fun descent() = font.metrics.descent
}

class Canvas(private val sk: org.jetbrains.skia.Canvas, val width: Int, val height: Int) {
    fun save() = sk.save()
    fun restore() = sk.restore()
    fun translate(x:Float,y:Float) = sk.translate(x,y)
    fun rotate(deg:Float) = sk.rotate(deg)
    fun scale(x:Float,y:Float) = sk.scale(x,y)
    fun scale(x:Float,y:Float,cx:Float,cy:Float) = sk.translate(cx,cy).scale(x,y).translate(-cx,-cy)
    fun clipRect(l:Float,t:Float,r:Float,b:Float) = sk.clipRect(Rect(l,t,r,b))
    fun clipPath(path:Path) = sk.clipPath(path,ClipMode.INTERSECT,true)
    fun drawColor(color:Int) = sk.clear(color)
    fun drawPaint(p:Paint) = sk.drawPaint(p.sk)
    fun drawCircle(x:Float,y:Float,r:Float,p:Paint) = sk.drawCircle(x,y,r,p.sk)
    fun drawLine(x:Float,y:Float,u:Float,v:Float,p:Paint) = sk.drawLine(x,y,u,v,p.sk)
    fun drawRect(l:Float,t:Float,r:Float,b:Float,p:Paint) = sk.drawRect(Rect(l,t,r,b),p.sk)
    fun drawPath(path:Path,p:Paint) = sk.drawPath(path,p.sk)
    fun drawText(text:String,x:Float,y:Float,p:Paint) {
        val offset = if (p.textAlign == Align.CENTER) p.font.measureTextWidth(text)/2 else 0f
        sk.drawString(text,x-offset,y,p.font,p.sk)
    }
}
