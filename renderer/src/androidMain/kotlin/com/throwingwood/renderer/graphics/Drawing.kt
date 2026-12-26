package com.throwingwood.renderer.graphics

import android.graphics.*

typealias Canvas = android.graphics.Canvas
typealias Color = android.graphics.Color
typealias Paint = android.graphics.Paint
typealias Style = android.graphics.Paint.Style
typealias Join = android.graphics.Paint.Join
typealias Cap = android.graphics.Paint.Cap
typealias Align = android.graphics.Paint.Align
typealias Path = android.graphics.Path
typealias FillType = android.graphics.Path.FillType
typealias Direction = android.graphics.Path.Direction
typealias TileMode = android.graphics.Shader.TileMode
typealias Typeface = android.graphics.Typeface
typealias DashPathEffect = android.graphics.DashPathEffect
typealias LinearGradient = android.graphics.LinearGradient
typealias RadialGradient = android.graphics.RadialGradient

val defaultBold: Typeface get() = Typeface.DEFAULT_BOLD
fun newPaint() = Paint(Paint.ANTI_ALIAS_FLAG)
fun Path.finishContour() = close()
fun repeatTile(pixels: IntArray, w: Int, h: Int): (Float) -> Shader {
    val tile = Bitmap.createBitmap(pixels,w,h,Bitmap.Config.ARGB_8888)
    val shader = BitmapShader(tile,TileMode.REPEAT,TileMode.REPEAT)
    return { dp -> shader.apply { setLocalMatrix(Matrix().apply { setScale(dp,dp) }) } }
}
