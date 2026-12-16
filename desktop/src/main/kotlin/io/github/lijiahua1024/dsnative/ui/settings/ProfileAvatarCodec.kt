package io.github.lijiahua1024.dsnative.ui.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import java.awt.image.BufferedImage
import java.awt.RenderingHints
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Base64
import javax.imageio.ImageIO
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 头像方形裁剪后允许的最大边长，与 app MAX_AVATAR_EDGE 对齐。 */
private const val MAX_AVATAR_EDGE = 256

/**
 * 桌面头像编解码等价实现：与 app ProfileAvatarCodec 同口径。
 * - 解码：data-url base64 → JDK ImageIO 读 BufferedImage → toComposeImageBitmap，LRU 容量 8。
 * - 编码：选图后 ImageIO 读入 → 中心方形裁剪 → 长边压到 [MAX_AVATAR_EDGE] → PNG base64 data-url；
 *   ImageIO 内置编码器不支持 webp，暂输出 PNG（decode 端 ImageIO 可读），webp 编解码随 TwelveMonkeys(#619)接入。
 * - ImageIO 默认不识别 webp 输入（需 TwelveMonkeys 插件，未入仓）；webp data-url / webp 文件解码失败时
 *   回退人像剪影默认头像，与旧灰圆占位行为一致，不降级入口。
 */
private val avatarBitmapCache = object : LinkedHashMap<String, ImageBitmap>(8, 0.75f, true) {
    override fun removeEldestEntry(
        eldest: MutableMap.MutableEntry<String, ImageBitmap>?,
    ): Boolean = size > 8
}

/**
 * 选图后编码为 data-url：ImageIO 读入 → 中心方形裁剪 → 长边压到 [MAX_AVATAR_EDGE] → PNG base64。
 * 与 app `encodeProfileAvatarFromUri` 同口径（中心方裁、256 上限）。读取/解码失败返回 null，
 * 由调用方提示头像不可用。
 */
suspend fun encodeProfileAvatarFromFile(file: File): String? = withContext(Dispatchers.IO) {
    val src = runCatching { ImageIO.read(file) }.getOrNull() ?: return@withContext null
    val w = src.width
    val h = src.height
    if (w <= 0 || h <= 0) return@withContext null
    val cropEdge = minOf(w, h)
    val cropped = src.getSubimage((w - cropEdge) / 2, (h - cropEdge) / 2, cropEdge, cropEdge)
    val targetEdge = minOf(cropEdge, MAX_AVATAR_EDGE)
    val scaled = if (cropEdge > targetEdge) {
        val img = BufferedImage(targetEdge, targetEdge, BufferedImage.TYPE_INT_ARGB)
        val g = img.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
        g.drawImage(cropped, 0, 0, targetEdge, targetEdge, null)
        g.dispose()
        img
    } else {
        cropped
    }
    val out = ByteArrayOutputStream()
    val ok = runCatching { ImageIO.write(scaled, "png", out) }.getOrDefault(false)
    if (!ok) return@withContext null
    val b64 = Base64.getEncoder().encodeToString(out.toByteArray())
    "data:image/png;base64,$b64"
}

internal fun decodeAvatarBitmap(dataUrl: String?): ImageBitmap? {
    if (dataUrl.isNullOrBlank()) return null
    synchronized(avatarBitmapCache) {
        avatarBitmapCache[dataUrl]?.let { return it }
    }
    val marker = ";base64,"
    val idx = dataUrl.indexOf(marker)
    if (!dataUrl.startsWith("data:image/") || idx < 0) return null
    val bytes = runCatching {
        java.util.Base64.getDecoder().decode(dataUrl.substring(idx + marker.length))
    }.getOrNull() ?: return null
    val buffered = runCatching { ImageIO.read(ByteArrayInputStream(bytes)) }.getOrNull() ?: return null
    val img = buffered.toComposeImageBitmap()
    synchronized(avatarBitmapCache) {
        avatarBitmapCache[dataUrl] = img
    }
    return img
}

@Composable
fun ProfileAvatarView(avatarDataUrl: String?, modifier: Modifier = Modifier) {
    val bmp = remember(avatarDataUrl) { decodeAvatarBitmap(avatarDataUrl) }
    if (bmp != null) {
        Image(
            bitmap = bmp,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier.clip(CircleShape),
        )
    } else {
        OfficialDefaultAvatar(modifier)
    }
}

@Composable
fun OfficialDefaultAvatar(modifier: Modifier = Modifier) {
    Canvas(modifier.clip(CircleShape)) {
        drawCircle(Color(0xFFE5E5E5))
        val w = size.width
        val h = size.height
        val innerR = w * (10f / 24f)
        val clip = Path().apply {
            addOval(Rect(w / 2f - innerR, h / 2f - innerR, w / 2f + innerR, h / 2f + innerR))
        }
        drawContext.canvas.save()
        drawContext.canvas.clipPath(clip)
        val sil = Color(0xFFA2A4A6)
        drawCircle(
            color = sil,
            radius = w * (3.75f / 24f),
            center = Offset(w / 2f, h * (9.0f / 24f)),
        )
        drawOval(
            color = sil,
            topLeft = Offset(w * (4.0f / 24f), h * (14.5f / 24f)),
            size = Size(w * (16.0f / 24f), h * (12.0f / 24f)),
        )
        drawContext.canvas.restore()
    }
}
