package io.github.lijiahua1024.dsnative.api

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.os.Build
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.math.max


data class PreparedImageUpload(
    val file: File,
    val uploadName: String,
    val mimeType: String,
    val maxEdge: Int,
    val converted: Boolean,
    val tempFile: File? = null,
)

private fun exifOrientation(path: String): Int = try {
    ExifInterface(path).getAttributeInt(
        ExifInterface.TAG_ORIENTATION,
        ExifInterface.ORIENTATION_NORMAL,
    )
} catch (_: Exception) {
    ExifInterface.ORIENTATION_NORMAL
}

private fun isExifSwappedDimensions(orientation: Int): Boolean =
    orientation == ExifInterface.ORIENTATION_ROTATE_90 ||
        orientation == ExifInterface.ORIENTATION_ROTATE_270 ||
        orientation == ExifInterface.ORIENTATION_TRANSPOSE ||
        orientation == ExifInterface.ORIENTATION_TRANSVERSE

private fun exifMatrix(orientation: Int): Matrix? {
    val m = Matrix()
    when (orientation) {
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.setScale(-1f, 1f)
        ExifInterface.ORIENTATION_ROTATE_180 -> m.setRotate(180f)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.setScale(1f, -1f)
        ExifInterface.ORIENTATION_TRANSPOSE -> {
            m.setRotate(90f)
            m.postScale(-1f, 1f)
        }
        ExifInterface.ORIENTATION_ROTATE_90 -> m.setRotate(90f)
        ExifInterface.ORIENTATION_TRANSVERSE -> {
            m.setRotate(-90f)
            m.postScale(-1f, 1f)
        }
        ExifInterface.ORIENTATION_ROTATE_270 -> m.setRotate(-90f)
        else -> return null
    }
    return m
}

private fun decodeWithSampleFallback(path: String, initialSample: Int): Bitmap? {
    var sample = max(1, initialSample)
    repeat(3) {
        try {
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            return BitmapFactory.decodeFile(path, opts)
        } catch (_: OutOfMemoryError) {
            sample *= 2
        }
    }
    return null
}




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

    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(source.absolutePath, bounds)
    val rawW = bounds.outWidth
    val rawH = bounds.outHeight
    if (rawW <= 0 || rawH <= 0) {
        return PreparedImageUpload(
            file = source,
            uploadName = originalName,
            mimeType = originalMime,
            maxEdge = 0,
            converted = false,
        )
    }

    val orientation = exifOrientation(source.absolutePath)
    val swapped = isExifSwappedDimensions(orientation)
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

    val decoded = decodeWithSampleFallback(source.absolutePath, spec.decodeInSampleSize)
        ?: return PreparedImageUpload(
            file = source,
            uploadName = originalName,
            mimeType = originalMime,
            maxEdge = max(naturalW, naturalH),
            converted = false,
        )

    var current = decoded
    try {
        exifMatrix(orientation)?.let { matrix ->
            val rotated = Bitmap.createBitmap(current, 0, 0, current.width, current.height, matrix, true)
            if (rotated !== current) {
                current.recycle()
                current = rotated
            }
        }
        if (current.width != spec.width || current.height != spec.height) {
            val scaled = Bitmap.createScaledBitmap(current, spec.width, spec.height, true)
            if (scaled !== current) {
                current.recycle()
                current = scaled
            }
        }
        cacheDir.mkdirs()
        val tmp = File(cacheDir, "upload_${UUID.randomUUID()}.webp")
        val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Bitmap.CompressFormat.WEBP_LOSSY
        } else {
            @Suppress("DEPRECATION")
            Bitmap.CompressFormat.WEBP
        }
        val wrote = try {
            FileOutputStream(tmp).use { out ->
                current.compress(format, 90, out)
            }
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
            uploadName = webpFilename(originalName),
            mimeType = "image/webp",
            maxEdge = max(current.width, current.height),
            converted = true,
            tempFile = tmp,
        )
    } finally {
        if (!current.isRecycled) {
            current.recycle()
        }
    }
}
