import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import javax.imageio.ImageIO

/** A square PNG scaled to each size an OS's icon holds: ICNS and ICO hold PNGs. */
fun writeIcon(art: File, out: File) {
    val source = ImageIO.read(art)
    fun png(size: Int): ByteArray {
        var image = source
        while (image.width > size) {
            val next = maxOf(size, image.width / 2)
            val scaled = BufferedImage(next, next, BufferedImage.TYPE_INT_ARGB)
            scaled.createGraphics().apply {
                setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
                drawImage(image, 0, 0, next, next, null)
                dispose()
            }
            image = scaled
        }
        return ByteArrayOutputStream().also { ImageIO.write(image, "png", it) }.toByteArray()
    }
    out.parentFile.mkdirs()
    val data = DataOutputStream(out.outputStream().buffered())
    data.use { d ->
        when (out.extension) {
            "icns" -> {
                val entries = listOf("icp4" to 16, "icp5" to 32, "ic07" to 128, "ic08" to 256, "ic09" to 512,
                    "ic10" to 1024, "ic11" to 32, "ic12" to 64, "ic13" to 256, "ic14" to 512).map { it.first to png(it.second) }
                d.writeBytes("icns")
                d.writeInt(8 + entries.sumOf { e -> 8 + e.second.size })
                for ((type, bytes) in entries) { d.writeBytes(type); d.writeInt(8 + bytes.size); d.write(bytes) }
            }
            "ico" -> {
                val images = listOf(16, 24, 32, 48, 64, 128, 256).map { s -> s to png(s) }
                fun le16(v: Int) { d.write(v and 0xff); d.write(v shr 8 and 0xff) }
                fun le32(v: Int) { le16(v and 0xffff); le16(v ushr 16) }
                le16(0); le16(1); le16(images.size)
                var offset = 6 + 16 * images.size
                for ((size, bytes) in images) {
                    d.write(size and 0xff); d.write(size and 0xff); d.write(0); d.write(0)
                    le16(1); le16(32); le32(bytes.size); le32(offset)
                    offset += bytes.size
                }
                for ((_, bytes) in images) d.write(bytes)
            }
            else -> d.write(png(512))
        }
    }
}
