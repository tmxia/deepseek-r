package io.github.lijiahua1024.dsnative.ui.input

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import io.github.lijiahua1024.dsnative.api.guessMimeByName
import io.github.lijiahua1024.dsnative.data.DraftAttachment
import io.github.lijiahua1024.dsnative.shared.platform.Platform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/**
 * 最近图库照片条目：Android 端 uri 为 content Uri；桌面用本地路径字符串等价。
 * 图库扫描（MediaStore / 文件选择器）随 #619 附件专项落地，当前列表恒空。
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

/** 缩略图占位：真实 ImageIO 解码 + Exif 方向随 #619；当前返回 null（UI 回退文件名/图标兜底）。 */
internal fun thumbFor(path: String, sizePx: Int): ImageBitmap? = null

/** 带方向缩略图占位：同 [thumbFor]，Exif 旋转后置 #619。 */
internal fun orientedThumbFor(path: String, sizePx: Int): ImageBitmap? = null

/** 最近照片查询占位：桌面图库扫描随 #619，当前返回空列表。 */
suspend fun queryRecentPhotos(limit: Int = 40): List<RecentPhoto> = emptyList()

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

/** 保存图片到系统图库占位：桌面导出目录随 #619，当前返回 false。 */
internal fun saveImageToGallery(localPath: String?, name: String, mime: String): Boolean = false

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
