package io.github.lijiahua1024.dsnative.data

import io.github.lijiahua1024.dsnative.shared.platform.Platform
import kotlin.math.min

/** 按文件头魔法字节判定图片 MIME；未收录返回空串。纯字节逻辑，跨端复用。 */
fun detectImageMimeType(bytes: ByteArray): String {
    if (bytes.size >= 3 &&
        bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() && bytes[2] == 0xFF.toByte()
    ) return "image/jpeg"
    if (bytes.size >= 8 &&
        bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() && bytes[2] == 0x4E.toByte() &&
        bytes[3] == 0x47.toByte() && bytes[4] == 0x0D.toByte() && bytes[5] == 0x0A.toByte() &&
        bytes[6] == 0x1A.toByte() && bytes[7] == 0x0A.toByte()
    ) return "image/png"
    val ascii12 = String(bytes, 0, minOf(12, bytes.size), Charsets.US_ASCII)
    if (ascii12.startsWith("GIF87a") || ascii12.startsWith("GIF89a")) return "image/gif"
    if (ascii12.length >= 12 && ascii12.startsWith("RIFF") && ascii12.substring(8, 12) == "WEBP") {
        return "image/webp"
    }
    if (bytes.size >= 2 && bytes[0] == 0x42.toByte() && bytes[1] == 0x4D.toByte()) return "image/bmp"
    if (bytes.size >= 4 && (
            (bytes[0] == 0x49.toByte() && bytes[1] == 0x49.toByte() && bytes[2] == 0x2A.toByte() && bytes[3] == 0x00.toByte()) ||
            (bytes[0] == 0x4D.toByte() && bytes[1] == 0x4D.toByte() && bytes[2] == 0x00.toByte() && bytes[3] == 0x2A.toByte())
        )
    ) return "image/tiff"
    if (ascii12.length >= 12 && ascii12.substring(4, 8) == "ftyp" &&
        (ascii12.substring(8, 12) == "avif" || ascii12.substring(8, 12) == "avis")
    ) return "image/avif"
    return ""
}

/** 归档路径段清洗：分隔符替换为下划线，空/`.`/`..` 归一为 unnamed，避免路径穿越。 */
fun safePathSegment(name: String): String {
    val result = name.replace('/', '_').replace('\\', '_')
    return if (result.isEmpty() || result == "." || result == "..") "unnamed" else result
}

/** 纯字符串判定 http/https 外链；不依赖 java.net.URI，便于 commonMain 复用。 */
fun isHttpUrl(url: String?): Boolean {
    if (url.isNullOrBlank()) return false
    val schemeEnd = url.indexOf("://")
    if (schemeEnd <= 0) return false
    val scheme = url.substring(0, schemeEnd).lowercase()
    return scheme == "http" || scheme == "https"
}

fun sessionJsonPath(sessionId: String): String = "chat_sessions/$sessionId.json"

fun sessionFilesPrefix(sessionId: String): String = "chat_sessions/${sessionId}_files/"

/** 归档内图片条目路径，做 NFC 归一化（归一化走平台抽象）。 */
fun imageArchivePath(sessionId: String, fileId: String, fileName: String): String =
    Platform.normalizeNfc(
        "${sessionFilesPrefix(sessionId)}${safePathSegment(fileId)}_${safePathSegment(fileName)}",
    )
