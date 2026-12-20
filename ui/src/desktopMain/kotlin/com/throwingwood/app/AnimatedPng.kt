package com.throwingwood.app

import java.awt.AlphaComposite
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.nio.ByteBuffer
import java.util.zip.CRC32
import javax.imageio.ImageIO

/** The served v1 animations are 8-bit RGBA APNG. Decode only one frame at a time.
 * The returned canvas is reused after each yield. Copy or draw it before advancing. */
object AnimatedPng {
    private const val signature=-8552249625308161526L
    private fun DataOutputStream.chunk(name:String,data:ByteArray) {
        val tag=name.encodeToByteArray()
        writeInt(data.size);write(tag);write(data)
        writeInt(CRC32().apply { update(tag);update(data) }.value.toInt())
    }
    fun frames(bytes:ByteArray):Sequence<Pair<BufferedImage,Long>> = sequence {
        val input=ByteBuffer.wrap(bytes)
        require(input.long==signature)
        var canvas:BufferedImage?=null
        var control:ByteBuffer?=null
        var count=0
        val encoded=ByteArrayOutputStream()
        val png=DataOutputStream(encoded)
        while(input.remaining()>=12) {
            val length=input.int
            require(length in 0..input.remaining()-8)
            val name=ByteArray(4).also {input.get(it)}.decodeToString()
            val data=ByteArray(length).also {input.get(it)}
            input.int // The whole file has already passed its catalog digest.
            val fields=ByteBuffer.wrap(data)
            if(name=="IHDR") {
                val w=fields.int;val h=fields.int
                require(canvas==null && w in 1..1024 && h in 1..1024 && fields.get().toInt()==8 && fields.get().toInt()==6)
                canvas=BufferedImage(w,h,BufferedImage.TYPE_INT_ARGB)
                continue
            }
            val board=requireNotNull(canvas)
            if(name=="fcTL" || name=="IEND") {
                val frame=control
                if(frame!=null) {
                    png.chunk("IEND",byteArrayOf())
                    val part=requireNotNull(ImageIO.read(encoded.toByteArray().inputStream()))
                    val x=frame.getInt(12);val y=frame.getInt(16)
                    val numerator=frame.getShort(20).toInt() and 65535
                    val denominator=(frame.getShort(22).toInt() and 65535).let { if(it==0)100 else it }
                    val dispose=frame[24].toInt()
                    val previous=if(dispose==2)board.getRGB(x,y,part.width,part.height,null,0,part.width) else null
                    val draw=board.createGraphics()
                    try {
                        draw.composite=if(frame[25].toInt()==0)AlphaComposite.Src else AlphaComposite.SrcOver
                        draw.drawImage(part,x,y,null)
                    } finally { draw.dispose() }
                    yield(board to (1_000_000_000L*numerator/denominator).coerceIn(1_000_000,2_500_000_000))
                    if(previous!=null)board.setRGB(x,y,part.width,part.height,previous,0,part.width)
                    if(dispose==1)board.createGraphics().apply {
                        composite=AlphaComposite.Clear;fillRect(x,y,part.width,part.height);dispose()
                    }
                }
                if(name=="IEND")break
                val w=fields.getInt(4);val h=fields.getInt(8)
                require(++count<=120 && w in 1..board.width && h in 1..board.height &&
                    fields.getInt(12) in 0..board.width-w && fields.getInt(16) in 0..board.height-h)
                control=fields
                encoded.reset()
                png.writeLong(signature)
                png.chunk("IHDR",ByteBuffer.allocate(13).putInt(w).putInt(h).put(8).put(6).array())
            } else if(name=="IDAT" && control!=null)png.chunk("IDAT",data)
            else if(name=="fdAT")png.chunk("IDAT",data.copyOfRange(4,data.size))
        }
    }
}
