package io.github.lijiahua1024.dsnative.api

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

const val MAX_IMAGE_EDGE = 8192
const val MANY_IMAGES_MAX_EDGE = 4096
const val MANY_IMAGES_COUNT = 15

const val APP_DOWNSAMPLE_PIXELS = (30L * 1024L * 1024L) / 4L

data class ImageTargetSpec(
    val width: Int,
    val height: Int,
    val sampleFactor: Int,
    val decodeInSampleSize: Int,
    val needsTransform: Boolean,
)

private val PNG_MAGIC = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)

fun isStandardJpegOrPng(header: ByteArray): Boolean {
    val isJpeg = header.size >= 3 &&
        header[0] == 0xFF.toByte() && header[1] == 0xD8.toByte() && header[2] == 0xFF.toByte()
    val isPng = header.size >= 8 && PNG_MAGIC.indices.all { i -> header[i] == PNG_MAGIC[i] }
    return isJpeg || isPng
}

fun webpFilename(originalName: String): String {
    val dot = originalName.lastIndexOf('.')
    val stem = if (dot > 0) originalName.substring(0, dot) else originalName
    return "$stem.webp"
}

/** 按文件名扩展名猜测 MIME；未收录返回空串。纯字符串逻辑，跨端复用。 */
fun guessMimeByName(name: String): String {
    val ext = name.substringAfterLast('.', "").lowercase()
    return when (ext) {
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "gif" -> "image/gif"
        "webp" -> "image/webp"
        "heic" -> "image/heic"
        "pdf" -> "application/pdf"
        else -> ""
    }
}

fun computeImageTargetSpec(
    naturalWidth: Int,
    naturalHeight: Int,
    standardFormat: Boolean,
    maxEdge: Int = MAX_IMAGE_EDGE,
    forceConversion: Boolean = false,
): ImageTargetSpec {
    val w0 = max(1, naturalWidth)
    val h0 = max(1, naturalHeight)
    val sample = if (standardFormat && w0.toLong() * h0.toLong() > APP_DOWNSAMPLE_PIXELS) 2 else 1
    val sampledW = max(1, w0 / sample)
    val sampledH = max(1, h0 / sample)
    val longest = max(sampledW, sampledH)
    val scale = min(1.0, maxEdge.toDouble() / longest.toDouble())
    val outW = max(1, (sampledW * scale).roundToInt())
    val outH = max(1, (sampledH * scale).roundToInt())
    val needsTransform = standardFormat || scale < 1.0 || forceConversion

    var inSample = 1
    while ((w0 / (inSample * 2)) >= outW && (h0 / (inSample * 2)) >= outH) {
        inSample *= 2
    }
    return ImageTargetSpec(
        width = outW,
        height = outH,
        sampleFactor = sample,
        decodeInSampleSize = inSample,
        needsTransform = needsTransform,
    )
}
