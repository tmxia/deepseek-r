package io.github.lijiahua1024.dsnative.api

import java.awt.Color
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import java.util.UUID
import javax.imageio.ImageIO
import javax.imageio.ImageReader
import kotlin.math.max


data class PreparedImageUpload(
    val file: File,
    val uploadName: String,
    val mimeType: String,
    val maxEdge: Int,
    val converted: Boolean,
    val tempFile: File? = null,
)

private fun imageReaderFor(source: File): ImageReader? {
    val input = ImageIO.createImageInputStream(source) ?: return null
    val readers = ImageIO.getImageReaders(input)
    return if (readers.hasNext()) {
        readers.next().also { it.input = input }
    } else {
        input.close()
        null
    }
}

/** 仅取边界宽高，不分配像素；不支持的格式返回 null。 */
private fun readBounds(source: File): Pair<Int, Int>? {
    val reader = imageReaderFor(source) ?: return null
    return try {
        val w = reader.getWidth(0)
        val h = reader.getHeight(0)
        if (w > 0 && h > 0) w to h else null
    } catch (_: Exception) {
        null
    } finally {
        reader.dispose()
        (reader.input as? java.io.Closeable)?.close()
    }
}

private fun decodeImage(source: File): BufferedImage? = try {
    ImageIO.read(source)
} catch (_: Throwable) {
    null
}

private fun scaledCopy(src: BufferedImage, width: Int, height: Int): BufferedImage {
    val out = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
    val g = out.createGraphics()
    try {
        g.color = Color.WHITE
        g.fillRect(0, 0, width, height)
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
        g.drawImage(src, 0, 0, width, height, null)
    } finally {
        g.dispose()
    }
    return out
}

private fun pngName(originalName: String): String {
    val dot = originalName.lastIndexOf('.')
    val stem = if (dot > 0) originalName.substring(0, dot) else originalName
    return "$stem.png"
}

/**
 * 桌面图片预处理等价实现：JDK ImageIO 解码 + Graphics2D 双线性缩放，PNG 兜底编码。
 * Exif 方向经 [readExifOrientation] 校正、90/270/transpose/transverse 方向交换自然宽高；
 * webp writer 未提供，转换出口仍写 PNG；读不出的格式回退原始文件，与 Android 解码失败兜底一致。
 */
fun prepareImageForUpload(
    source: File,
    cacheDir: File,
    originalName: String,
    originalMime: String,
    maxEdge: Int = MAX_IMAGE_EDGE,
    forceConversion: Boolean = false,
): PreparedImageUpload {
    val header = ByteArray(12)
    val readCount = try {
        source.inputStream().use { it.read(header) }.coerceAtLeast(0)
    } catch (_: Exception) {
        0
    }
    val standardFormat = isStandardJpegOrPng(header.copyOf(readCount))

    val bounds = readBounds(source)
    val rawW = bounds?.first ?: -1
    val rawH = bounds?.second ?: -1
    if (rawW <= 0 || rawH <= 0) {
        return PreparedImageUpload(
            file = source,
            uploadName = originalName,
            mimeType = originalMime,
            maxEdge = 0,
            converted = false,
        )
    }

    val orientation = readExifOrientation(source)
    val swapped = isExifSwapped(orientation)
    val naturalW = if (swapped) rawH else rawW
    val naturalH = if (swapped) rawW else rawH

    val spec = computeImageTargetSpec(
        naturalWidth = naturalW,
        naturalHeight = naturalH,
        standardFormat = standardFormat,
        maxEdge = maxEdge,
        forceConversion = forceConversion,
    )
    if (!spec.needsTransform) {
        return PreparedImageUpload(
            file = source,
            uploadName = originalName,
            mimeType = originalMime,
            maxEdge = max(naturalW, naturalH),
            converted = false,
        )
    }

    val decoded = decodeImage(source)
        ?: return PreparedImageUpload(
            file = source,
            uploadName = originalName,
            mimeType = originalMime,
            maxEdge = max(naturalW, naturalH),
            converted = false,
        )

    var current = applyExifOrientation(decoded, orientation)
    try {
        if (current.width != spec.width || current.height != spec.height) {
            current = scaledCopy(current, spec.width, spec.height)
        }
        cacheDir.mkdirs()
        val tmp = File(cacheDir, "upload_${UUID.randomUUID()}.png")
        val wrote = try {
            ImageIO.write(current, "png", tmp)
        } catch (_: Exception) {
            false
        }
        if (!wrote || !tmp.exists() || tmp.length() == 0L) {
            tmp.delete()
            return PreparedImageUpload(
                file = source,
                uploadName = originalName,
                mimeType = originalMime,
                maxEdge = max(naturalW, naturalH),
                converted = false,
            )
        }
        return PreparedImageUpload(
            file = tmp,
            uploadName = pngName(originalName),
            mimeType = "image/png",
            maxEdge = max(current.width, current.height),
            converted = true,
            tempFile = tmp,
        )
    } finally {
        // BufferedImage 由 GC 回收，无需显式 recycle。
    }
}
