package io.github.lijiahua1024.dsnative.ui.input

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import io.github.lijiahua1024.dsnative.api.guessMimeByName
import io.github.lijiahua1024.dsnative.data.DraftAttachment
import io.github.lijiahua1024.dsnative.shared.platform.Platform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.awt.image.BufferedImage
import java.awt.RenderingHints
import java.io.File
import java.util.UUID
import javax.imageio.ImageIO

/**
 * 最近图库照片条目：Android 端 uri 为 content Uri；桌面用本地路径字符串等价。
 * 图库扫描枚举用户 Pictures/Downloads/Desktop 顶层图片（[queryRecentPhotos]）；
 * 相机拍摄、微信文件入口与附件面板 UI 网格随 #619 落地。
 */
data class RecentPhoto(
    val id: String,
    val path: String,
    val name: String,
    val mimeType: String,
)

/** 附件持久化目录：与 Android `context.filesDir/attaches` 等价，取 Platform.filesDir。 */
fun attachDir(): File =
    File(Platform.paths.filesDir, "attaches").apply { mkdirs() }

/**
 * 裁剪归一化坐标（相对原图 0..1）：纯几何数据模型，与平台解码/渲染无关，先于裁剪编辑器落地。
 * 坐标系与 app NormalizedCrop 同口径；裁剪编辑器（#619）落地时直接复用本模型。
 */
internal data class NormalizedCrop(
    val turns: Int = 0,
    val left: Float = 0f,
    val top: Float = 0f,
    val right: Float = 1f,
    val bottom: Float = 1f,
) {
    fun isFull(): Boolean =
        turns % 4 == 0 && left <= 0.001f && top <= 0.001f && right >= 0.999f && bottom >= 0.999f

    fun rotated90Ccw(): NormalizedCrop = NormalizedCrop(
        turns = (turns + 1) % 4,
        left = top.coerceIn(0f, 1f),
        top = (1f - right).coerceIn(0f, 1f),
        right = bottom.coerceIn(0f, 1f),
        bottom = (1f - left).coerceIn(0f, 1f),
    )

    fun resizeOrMove(
        handleX: Int,
        handleY: Int,
        dxFrac: Float,
        dyFrac: Float,
        minSize: Float = 0.1f,
    ): NormalizedCrop {
        if (handleX == 0 && handleY == 0) {
            val w = right - left
            val h = bottom - top
            val nl = (left + dxFrac).coerceIn(0f, (1f - w).coerceAtLeast(0f))
            val nt = (top + dyFrac).coerceIn(0f, (1f - h).coerceAtLeast(0f))
            return copy(left = nl, top = nt, right = nl + w, bottom = nt + h)
        }
        val minW = minOf(minSize, right - left)
        val minH = minOf(minSize, bottom - top)
        val nl = if (handleX < 0) (left + dxFrac).coerceIn(0f, right - minW) else left
        val nr = if (handleX > 0) (right + dxFrac).coerceIn(left + minW, 1f) else right
        val nt = if (handleY < 0) (top + dyFrac).coerceIn(0f, bottom - minH) else top
        val nb = if (handleY > 0) (bottom + dyFrac).coerceIn(top + minH, 1f) else bottom
        return copy(left = nl, top = nt, right = nr, bottom = nb)
    }
}

/** 缩略图 LRU 缓存：容量 64，键 `path|sizePx`，与 app thumbBitmapCache 口径一致。 */
private val thumbCache = object : LinkedHashMap<String, ImageBitmap>(64, 0.75f, true) {
    override fun removeEldestEntry(
        eldest: MutableMap.MutableEntry<String, ImageBitmap>?,
    ): Boolean = size > 64
}

/**
 * ImageIO 读入并按长边重采样到 [reqSize]（BILINEAR，ARGB）。
 * 与 app `decodeScaled` 同口径（长边压到请求尺寸）；ImageIO 内置不识别 webp/heic，
 * 解码失败返回 null，由 UI 回退文件名/图标兜底。
 */
private fun decodeScaledBitmap(path: String, reqSize: Int): ImageBitmap? {
    val src = runCatching { ImageIO.read(File(path)) }.getOrNull() ?: return null
    val w = src.width
    val h = src.height
    if (w <= 0 || h <= 0) return null
    val longEdge = maxOf(w, h)
    val target = if (longEdge > reqSize) reqSize else longEdge
    val scale = target.toFloat() / longEdge
    val tw = maxOf(1, (w * scale).toInt())
    val th = maxOf(1, (h * scale).toInt())
    val img = BufferedImage(tw, th, BufferedImage.TYPE_INT_ARGB)
    val g = img.createGraphics()
    g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
    g.drawImage(src, 0, 0, tw, th, null)
    g.dispose()
    return img.toComposeImageBitmap()
}

/** 缩略图：缓存命中直接返回；未命中同步解码（调用方为 Composable，大图降采样后体量可控）。 */
internal fun thumbFor(path: String, sizePx: Int): ImageBitmap? {
    val key = "$path|$sizePx"
    synchronized(thumbCache) { thumbCache[key]?.let { return it } }
    val bmp = decodeScaledBitmap(path, sizePx) ?: return null
    synchronized(thumbCache) { thumbCache[key] = bmp }
    return bmp
}

/** 带方向缩略图：Exif 方向旋转依赖 metadata-extractor（未入仓，#619）；当前同 [thumbFor]。 */
internal fun orientedThumbFor(path: String, sizePx: Int): ImageBitmap? = thumbFor(path, sizePx)

private val IMAGE_EXTS = setOf("png", "jpg", "jpeg", "gif", "webp", "heic", "bmp")

private fun isImageName(name: String): Boolean =
    name.substringAfterLast('.', "").lowercase() in IMAGE_EXTS

/**
 * 最近照片扫描：桌面无 MediaStore，枚举用户主目录下 Pictures / Downloads / Desktop 顶层图片，
 * 按修改时间倒序取 [limit]。非递归、顶层扫描，避免遍历整盘；webp/heic 条目仍列出（缩略图解码失败回退图标）。
 */
suspend fun queryRecentPhotos(limit: Int = 40): List<RecentPhoto> = withContext(Dispatchers.IO) {
    val home = File(System.getProperty("user.home"))
    val dirs = listOf("Pictures", "Downloads", "Desktop")
        .map { File(home, it) }
        .filter { it.isDirectory }
    val imgs = ArrayList<File>()
    dirs.forEach { dir ->
        dir.listFiles()?.forEach { f -> if (f.isFile && isImageName(f.name)) imgs.add(f) }
    }
    imgs.sortedByDescending { it.lastModified() }
        .take(limit)
        .map { f ->
            RecentPhoto(
                id = f.absolutePath,
                path = f.absolutePath,
                name = f.name,
                mimeType = guessMimeByName(f.name).ifEmpty { "image/*" },
            )
        }
}

/** 导入草稿附件：本地 File 原样拷贝到 [attachDir] 并组装 DraftAttachment。
 *  与 app importToDraft 同口径（UUID 落盘名、guessMimeByName 判型、isImage = image/ 前缀）；
 *  桌面无 ContentResolver/Uri，入参为本地路径。缩略图解码/Exif 方向随 #619。 */
suspend fun importToDraft(path: String, photoId: String? = null): DraftAttachment? =
    withContext(Dispatchers.IO) {
        try {
            val src = File(path)
            if (!src.isFile || !src.canRead()) return@withContext null
            val name = src.name.ifBlank { "file-${UUID.randomUUID()}" }
            val mime = guessMimeByName(name)
            val dir = attachDir()
            val file = File(dir, "${UUID.randomUUID()}-$name")
            src.inputStream().use { input ->
                file.outputStream().use { input.copyTo(it) }
            }
            DraftAttachment(
                id = UUID.randomUUID().toString(),
                name = name,
                mimeType = mime,
                isImage = mime.startsWith("image/"),
                localPath = file.absolutePath,
                recentPhotoId = photoId,
            )
        } catch (_: Exception) {
            null
        }
    }

/**
 * 保存图片到导出目录：app 写入 MediaStore Pictures；桌面等价拷贝到用户 Downloads
 * （[Platform.paths.downloadDir] 不存在时回退 filesDir/Downloads）。成功返回 true。
 */
internal fun saveImageToGallery(localPath: String?, name: String, mime: String): Boolean {
    if (localPath == null) return false
    val src = File(localPath)
    if (!src.isFile || !src.canRead()) return false
    val dir = Platform.paths.downloadDir?.let { File(it) }
        ?.takeIf { it.exists() && it.isDirectory }
        ?: File(Platform.paths.filesDir, "Downloads").apply { mkdirs() }
    return runCatching {
        val target = File(dir, name.ifBlank { "image-${UUID.randomUUID()}" })
        src.copyTo(target, overwrite = true)
        true
    }.getOrDefault(false)
}

/** 附件预览请求：携带条目与裁剪/确认裁剪/下载/替换/移除回调，跨层传给预览浮层。 */
data class PreviewRequest(
    val item: DraftAttachment,
    val onCrop: () -> Unit = {},
    val onConfirmCrop: ((DraftAttachment) -> Unit)? = null,
    val onDownload: (() -> Unit)? = null,
    val onReplace: (() -> Unit)? = null,
    val onRemove: (() -> Unit)? = null,
)

/** 附件选择面板占位：相机/图库/文件/微信文件入口与照片网格随 #619 落地。 */
@Composable
fun AttachmentsPanel(
    open: Boolean,
    photos: List<RecentPhoto>,
    selectedPhotoIds: Set<String>,
    onPhoto: (RecentPhoto) -> Unit,
    onCamera: () -> Unit,
    onGallery: () -> Unit,
    onFiles: () -> Unit,
    onWeChatFiles: () -> Unit = onFiles,
) {
    Box(Modifier)
}

/** 草稿附件行占位：缩略图/移除/预览/建议词入口随 #619 附件 UI 落地。 */
@Composable
fun DraftAttachmentsRow(
    items: List<DraftAttachment>,
    showSuggestions: Boolean,
    canSend: Boolean,
    onRemove: (DraftAttachment) -> Unit,
    onPreview: (DraftAttachment) -> Unit,
    onSuggestion: (String) -> Unit,
) {
    Box(Modifier)
}

/** 图片预览浮层占位：大图预览/裁剪编辑器随 #619 落地。 */
@Composable
fun ImagePreviewOverlay(
    request: PreviewRequest,
    onDismiss: () -> Unit,
) {
    Box(Modifier)
}
