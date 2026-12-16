package io.github.lijiahua1024.dsnative.api

import com.drew.imaging.ImageMetadataReader
import com.drew.metadata.exif.ExifIFD0Directory
import java.awt.geom.AffineTransform
import java.awt.image.BufferedImage
import java.awt.RenderingHints
import java.io.File

/**
 * Exif 方向校正公共件：metadata-extractor 读取 orientation（1..8），AffineTransform 校正，
 * 口径对齐 Android ExifInterface.TAG_ORIENTATION / Matrix 分支。附件预览与上传预处理共用。
 *
 * 编号：1 NORMAL / 2 FLIP_HORIZONTAL / 3 ROTATE_180 / 4 FLIP_VERTICAL /
 * 5 TRANSPOSE / 6 ROTATE_90 / 7 TRANSVERSE / 8 ROTATE_270。
 */

/** 读取 Exif Orientation；缺失/异常归一 1（NORMAL）。 */
fun readExifOrientation(file: File): Int = runCatching {
    val dir = ImageMetadataReader.readMetadata(file)
        .getFirstDirectoryOfType(ExifIFD0Directory::class.java)
    val v = dir?.getInt(ExifIFD0Directory.TAG_ORIENTATION) ?: 1
    if (v in 1..8) v else 1
}.getOrDefault(1)

/** 90/270/transpose/transverse 方向需交换原始宽高（自然宽高 = 交换后的尺寸）。 */
fun isExifSwapped(orientation: Int): Boolean =
    orientation == 6 || orientation == 8 || orientation == 5 || orientation == 7

/** 顺时针旋转 [q] 次 90°；宽高随奇偶互换，ARGB 重绘，BILINEAR。 */
private fun rotCw(src: BufferedImage, q: Int): BufferedImage {
    val n = ((q % 4) + 4) % 4
    if (n == 0) return src
    val w = src.width
    val h = src.height
    val (tw, th) = if (n % 2 == 1) h to w else w to h
    val out = BufferedImage(tw, th, BufferedImage.TYPE_INT_ARGB)
    val g = out.createGraphics()
    g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
    val at = AffineTransform()
    when (n) {
        1 -> { at.translate(0.0, w.toDouble()); at.rotate(-Math.PI / 2) }
        2 -> { at.translate(w.toDouble(), h.toDouble()); at.rotate(Math.PI) }
        3 -> { at.translate(h.toDouble(), 0.0); at.rotate(Math.PI / 2) }
    }
    g.drawImage(src, at, null)
    g.dispose()
    return out
}

/** 水平镜像：先平移再 scale(-1, 1)，宽度不变。 */
private fun flipHorizontal(src: BufferedImage): BufferedImage {
    val w = src.width
    val h = src.height
    val out = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
    val g = out.createGraphics()
    val at = AffineTransform()
    at.translate(w.toDouble(), 0.0)
    at.scale(-1.0, 1.0)
    g.drawImage(src, at, null)
    g.dispose()
    return out
}

/** 按 Exif 1..8 方向校正图像；方向为 1（或异常）时原样返回。 */
fun applyExifOrientation(src: BufferedImage, orientation: Int): BufferedImage {
    var cur = src
    when (orientation) {
        2 -> cur = flipHorizontal(cur)
        3 -> cur = rotCw(cur, 2)
        4 -> cur = flipHorizontal(rotCw(cur, 2))
        5 -> cur = flipHorizontal(rotCw(cur, 1))
        6 -> cur = rotCw(cur, 1)
        7 -> cur = flipHorizontal(rotCw(cur, 3))
        8 -> cur = rotCw(cur, 3)
        else -> Unit
    }
    return cur
}
