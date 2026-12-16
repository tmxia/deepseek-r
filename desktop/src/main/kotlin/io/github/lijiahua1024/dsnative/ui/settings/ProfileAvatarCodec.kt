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
import java.io.ByteArrayInputStream
import javax.imageio.ImageIO

/**
 * 桌面头像编解码等价实现：与 app ProfileAvatarCodec 同口径。
 * - 解码：data-url base64 → JDK ImageIO 读 BufferedImage → toComposeImageBitmap，LRU 容量 8。
 * - 编码（选图后裁剪/缩放/压 webp）依赖文件选择器与图库扫描，随 #619 FileChooser 落地；
 *   本段不提供 encode 出口，Settings 头像选择入口保留但暂不触发解码回写。
 * - ImageIO 默认不识别 webp（需 TwelveMonkeys 插件，未入仓）；webp data-url 解码失败时回退人像剪影默认头像，
 *   与旧灰圆占位行为一致，不降级入口。
 */
private val avatarBitmapCache = object : LinkedHashMap<String, ImageBitmap>(8, 0.75f, true) {
    override fun removeEldestEntry(
        eldest: MutableMap.MutableEntry<String, ImageBitmap>?,
    ): Boolean = size > 8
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
