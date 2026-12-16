package io.github.lijiahua1024.dsnative.ui.input

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.foundation.Canvas
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.lijiahua1024.dsnative.R
import io.github.lijiahua1024.dsnative.api.guessMimeByName
import io.github.lijiahua1024.dsnative.data.DraftAttachment
import io.github.lijiahua1024.dsnative.shared.platform.Platform
import io.github.lijiahua1024.dsnative.theme.DsColors
import io.github.lijiahua1024.dsnative.theme.DsTheme
import io.github.lijiahua1024.dsnative.theme.LocalDsColors
import io.github.lijiahua1024.dsnative.theme.LocalDsFontFamily
import io.github.lijiahua1024.dsnative.theme.Strings
import io.github.lijiahua1024.dsnative.theme.dsPainterResource as painterResource
import io.github.lijiahua1024.dsnative.theme.softShadow
import io.github.lijiahua1024.dsnative.ui.DrawerGestureBlocker
import io.github.lijiahua1024.dsnative.ui.TwoPhaseSpec
import io.github.lijiahua1024.dsnative.ui.excludeFromDrawerGesture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.drew.imaging.ImageMetadataReader
import com.drew.metadata.exif.ExifIFD0Directory
import kotlin.math.hypot
import java.awt.geom.AffineTransform
import java.awt.image.BufferedImage
import java.awt.RenderingHints
import java.io.File
import java.util.UUID
import javax.imageio.ImageIO

/** 首次解码前扫描 ImageIO 服务注册表，发现 TwelveMonkeys webp reader/writer。 */
private val imageioPluginsRegistered: Boolean =
    runCatching { ImageIO.scanForPlugins() }.isSuccess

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
 * ImageIO 读入（含 Exif 方向校正、webp 经 TwelveMonkeys 插件）并按长边重采样到 [reqSize]
 * （BILINEAR，ARGB）。与 app `decodeScaled` 同口径；解码失败返回 null，由 UI 回退文件名/图标兜底。
 */
private fun decodeScaledBitmap(path: String, reqSize: Int): ImageBitmap? {
    val src = decodeBufferedImage(path) ?: return null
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

/** 读入原始 BufferedImage（不解码方向、不重采样）；webp 经 TwelveMonkeys 插件解码，其余格式失败返回 null。 */
private fun decodeBufferedImage(path: String): BufferedImage? {
    val raw = runCatching { ImageIO.read(File(path)) }.getOrNull() ?: return null
    imageioPluginsRegistered
    return applyExifOrientation(raw, readExifOrientation(path))
}

/** 读取 Exif Orientation（1..8）；缺失/异常归一为 1（NORMAL），口径对齐 app ExifInterface.TAG_ORIENTATION。 */
private fun readExifOrientation(path: String): Int = runCatching {
    val dir = ImageMetadataReader.readMetadata(File(path))
        .getFirstDirectoryOfType(ExifIFD0Directory::class.java)
    val v = dir?.getInt(ExifIFD0Directory.TAG_ORIENTATION) ?: 1
    if (v in 1..8) v else 1
}.getOrDefault(1)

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

/**
 * 按 Exif 1..8 方向校正（对齐 app Matrix 分支）：
 * 1 NORMAL / 2 FLIP_HORIZONTAL / 3 ROTATE_180 / 4 FLIP_VERTICAL /
 * 5 TRANSPOSE / 6 ROTATE_90 / 7 TRANSVERSE / 8 ROTATE_270。
 */
private fun applyExifOrientation(src: BufferedImage, o: Int): BufferedImage {
    var cur = src
    when (o) {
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

/**
 * 逆时针旋转 [turns] 次 90°（对齐 app `rotateBitmapCcw`：Matrix.postRotate(-turns*90)）。
 * n 次 90°：1=CCW90、2=180、3=CCW270(=CW90)；宽高随奇偶互换，ARGB 重绘。
 */
private fun rotateBiccw(src: BufferedImage, turns: Int): BufferedImage {
    val n = ((turns % 4) + 4) % 4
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

/** 编辑器预览：先按 [turns] 旋转，再长边重采样到 [maxEdge] 转 Compose 位图。 */
private fun decodeRotatedScaled(path: String, turns: Int, maxEdge: Int): ImageBitmap? {
    val base = decodeBufferedImage(path) ?: return null
    val rotated = rotateBiccw(base, turns)
    val src = if (rotated === base) base else rotated
    val w = src.width
    val h = src.height
    if (w <= 0 || h <= 0) return null
    val longEdge = maxOf(w, h)
    val target = if (longEdge > maxEdge) maxEdge else longEdge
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

/**
 * 裁剪导出：解码原图 → 旋转 [crop.turns] → 归一化框 getSubimage → 写 PNG 到 attachDir。
 * webp 编码依赖 TwelveMonkeys（未入仓），桌面统一输出 PNG、mime image/png；失败返回 null。
 */
private suspend fun exportCroppedAttachment(
    item: DraftAttachment,
    crop: NormalizedCrop,
): DraftAttachment? = withContext(Dispatchers.IO) {
    var base: BufferedImage? = null
    var rotated: BufferedImage? = null
    try {
        base = decodeBufferedImage(item.localPath) ?: return@withContext null
        rotated = rotateBiccw(base, crop.turns)
        val rx = if (rotated === base) base else rotated
        val cx = (crop.left * rx.width).toInt().coerceIn(0, rx.width - 1)
        val cy = (crop.top * rx.height).toInt().coerceIn(0, rx.height - 1)
        val cw = ((crop.right - crop.left) * rx.width).toInt().coerceIn(1, rx.width - cx)
        val ch = ((crop.bottom - crop.top) * rx.height).toInt().coerceIn(1, rx.height - cy)
        val cropped = rx.getSubimage(cx, cy, cw, ch)
        val dir = attachDir()
        val stem = item.name.substringBeforeLast('.').ifEmpty { "image" }
        val outFile = File(dir, "${UUID.randomUUID()}-$stem.png")
        val ok = runCatching { ImageIO.write(cropped, "png", outFile) }.getOrDefault(false)
        if (!ok || !outFile.exists() || outFile.length() == 0L) return@withContext null
        DraftAttachment(
            id = UUID.randomUUID().toString(),
            name = "$stem.png",
            mimeType = "image/png",
            isImage = true,
            localPath = outFile.absolutePath,
        )
    } catch (_: Exception) {
        null
    }
}

/** 缩略图：缓存命中直接返回；未命中同步解码（调用方为 Composable，大图降采样后体量可控）。 */
internal fun thumbFor(path: String, sizePx: Int): ImageBitmap? {    val key = "$path|$sizePx"
    synchronized(thumbCache) { thumbCache[key]?.let { return it } }
    val bmp = decodeScaledBitmap(path, sizePx) ?: return null
    synchronized(thumbCache) { thumbCache[key] = bmp }
    return bmp
}

/** 带方向缩略图：解码链已应用 Exif 校正（[decodeBufferedImage]），与 [thumbFor] 同口径。 */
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

/** 附件选择面板：最近照片横向网格（选中态+勾选徽章）与拍照/相册/文件入口；文件来源弹层区分本地/微信。 */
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
    val ease = androidx.compose.animation.core.CubicBezierEasing(0.2f, 0.8f, 0.2f, 1f)
    var showFileSources by remember { mutableStateOf(false) }
    LaunchedEffect(open) {
        if (!open) showFileSources = false
    }
    DrawerGestureBlocker(open && showFileSources)
    val c = DsTheme.colors
    AnimatedVisibility(visible = open,
        enter = androidx.compose.animation.expandVertically(
            androidx.compose.animation.core.tween(260, easing = ease))
            + androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(160)),
        exit = androidx.compose.animation.shrinkVertically(
            androidx.compose.animation.core.tween(260, easing = ease))
            + androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(160))) {
        Column(Modifier.fillMaxWidth()) {
            if (photos.isNotEmpty()) {
                LazyRow(
                    Modifier.fillMaxWidth().padding(top = 12.dp).excludeFromDrawerGesture(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    itemsIndexed(photos, key = { _, p -> p.id }) { i, photo ->
                        val selected = photo.id in selectedPhotoIds
                        Box(
                            Modifier.padding(
                                start = if (i == 0) 20.dp else 0.dp,
                                end = if (i == photos.lastIndex) 20.dp else 0.dp)
                                .size(80.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(c.bgSkeleton)
                                .border(1.dp, c.borderL2, RoundedCornerShape(16.dp))
                                .clickable { onPhoto(photo) },
                        ) {
                            thumbFor(photo.path, 320)?.let {
                                Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            }
                            if (selected) {
                                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.25f)))
                            }
                            Box(
                                Modifier.align(Alignment.TopEnd).padding(top = 5.dp, end = 5.dp)
                                    .size(17.dp)
                                    .shadow(2.dp, CircleShape, clip = false)
                                    .clip(CircleShape)
                                    .background(if (selected) Color.White else Color(0x52000000))
                                    .border(1.5.dp, Color.White, CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (selected) {
                                    Icon(painterResource(R.drawable.ic_check_badge), null,
                                        tint = Color.Unspecified, modifier = Modifier.fillMaxSize())
                                }
                            }
                        }
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 50.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AttachmentAction(Modifier.weight(1f), R.drawable.ic_camera,
                    Strings.get("androidCamera"), onCamera)
                AttachmentAction(Modifier.weight(1f), R.drawable.ic_image_outline,
                    Strings.get("androidGallery"), onGallery)
                AttachmentAction(Modifier.weight(1f), R.drawable.ic_files_clip,
                    Strings.get("androidFiles")) { showFileSources = true }
            }
        }
    }
    if (open && showFileSources) {
        val atWindowOrigin = remember {
            object : androidx.compose.ui.window.PopupPositionProvider {
                override fun calculatePosition(
                    anchorBounds: androidx.compose.ui.unit.IntRect,
                    windowSize: androidx.compose.ui.unit.IntSize,
                    layoutDirection: androidx.compose.ui.unit.LayoutDirection,
                    popupContentSize: androidx.compose.ui.unit.IntSize,
                ) = androidx.compose.ui.unit.IntOffset(-anchorBounds.left, -anchorBounds.top)
            }
        }
        androidx.compose.ui.window.Popup(
            popupPositionProvider = atWindowOrigin,
            onDismissRequest = { showFileSources = false },
            properties = androidx.compose.ui.window.PopupProperties(
                focusable = true,
                dismissOnBackPress = true,
                dismissOnClickOutside = true,
            ),
        ) {
            Box(
                Modifier.fillMaxSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) { showFileSources = false }
            ) {
                Box(
                    Modifier.align(Alignment.BottomEnd)
                        .padding(end = 32.dp, bottom = 215.dp)
                        .width(208.dp)
                        .softShadow(16.dp, 14.dp, 4.dp, color = Color.Black.copy(alpha = 0.12f))
                        .clip(RoundedCornerShape(16.dp))
                        .background(c.menu)
                        .clickable(enabled = false) {},
                ) {
                    Column {
                        FileSourceRow(
                            icon = R.drawable.ic_folder,
                            label = Strings.get("androidLocalFiles"),
                        ) { showFileSources = false; onFiles() }
                        Box(Modifier.fillMaxWidth().height(0.7.dp).background(c.borderL1))
                        FileSourceRow(
                            icon = R.drawable.ic_wechat,
                            label = Strings.get("androidWeChatFiles"),
                        ) { showFileSources = false; onWeChatFiles() }
                    }
                }
            }
        }
    }
}

@Composable
private fun FileSourceRow(icon: String, label: String, onClick: () -> Unit) {
    val c = DsTheme.colors
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    Row(
        Modifier.fillMaxWidth().height(52.dp).clickable(src, null, onClick = onClick)
            .background(DsTheme.pressTint(pressed, c.interactiveBgHover))
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(painterResource(icon), null, tint = c.labelPrimary, modifier = Modifier.size(20.dp))
        Text(label, fontSize = 16.sp, lineHeight = 22.sp, color = c.labelPrimary)
    }
}

@Composable
private fun AttachmentAction(modifier: Modifier, icon: String, label: String, onClick: () -> Unit) {
    val c = DsTheme.colors
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val tileBg = if (c.dark) {
        if (pressed) Color(0xFF4A4A4C) else Color(0xFF3C3C3D)
    } else {
        c.labelPrimary.copy(alpha = DsTheme.pressAlpha(pressed, 0.10f, 0.05f))
    }
    Column(
        modifier.height(84.dp).clip(RoundedCornerShape(18.dp))
            .background(tileBg)
            .clickable(src, null, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(painterResource(icon), null, tint = c.labelPrimary, modifier = Modifier.size(22.dp))
        Spacer(Modifier.height(6.dp))
        Text(label, fontSize = 15.sp, color = c.labelPrimary)
    }
}

/** 草稿附件行：图片缩略图/文件图标块、移除钮、点击/长按预览，下方建议词胶囊横向行。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DraftAttachmentsRow(
    items: List<DraftAttachment>,
    showSuggestions: Boolean,
    canSend: Boolean,
    onRemove: (DraftAttachment) -> Unit,
    onPreview: (DraftAttachment) -> Unit,
    onSuggestion: (String) -> Unit,
) {
    val c = DsTheme.colors
    AnimatedVisibility(
        visible = items.isNotEmpty(),
        enter = androidx.compose.animation.expandVertically(
            androidx.compose.animation.core.tween(300,
                easing = androidx.compose.animation.core.CubicBezierEasing(0.2f, 0f, 0f, 1f)))
            + androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(240)),
        exit = androidx.compose.animation.shrinkVertically(
            androidx.compose.animation.core.tween(300,
                easing = androidx.compose.animation.core.CubicBezierEasing(0.2f, 0f, 0f, 1f)))
            + androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(240)),
    ) {
        Column {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                    .padding(start = 9.dp, end = 9.dp, top = 9.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                items.forEach { item ->
                    val chipEnter = remember(item.id) { Animatable(0f) }
                    LaunchedEffect(item.id) {
                        chipEnter.animateTo(1f, androidx.compose.animation.core.tween(210, delayMillis = 90))
                    }
                    Box(
                        Modifier.size(80.dp)
                            .graphicsLayer {
                                alpha = chipEnter.value
                                translationY = 12.dp.toPx() * (1f - chipEnter.value)
                                val s = 0.98f + 0.02f * chipEnter.value
                                scaleX = s; scaleY = s
                            }
                            .clip(RoundedCornerShape(16.dp))
                            .background(c.bgSkeleton)
                            .border(1.dp, c.borderL2, RoundedCornerShape(16.dp))
                            .combinedClickable(
                                indication = null,
                                interactionSource = remember { MutableInteractionSource() },
                                onClick = { onPreview(item) },
                                onLongClick = { onPreview(item) },
                            ),
                    ) {
                        if (item.isImage) {
                            orientedThumbFor(item.localPath, 320)?.let {
                                Image(it, item.name, Modifier.fillMaxSize(),
                                    contentScale = ContentScale.Crop)
                            }
                        } else {
                            Column(
                                Modifier.align(Alignment.Center).padding(6.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Icon(painterResource(R.drawable.ic_files_clip), item.name,
                                    tint = c.labelSecondary, modifier = Modifier.size(20.dp))
                                Text(
                                    item.name.substringAfterLast('/'),
                                    fontSize = 9.sp, color = c.labelSecondary, maxLines = 2,
                                )
                            }
                        }
                        Box(
                            Modifier.align(Alignment.TopEnd).padding(top = 4.dp, end = 4.dp)
                                .size(16.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f))
                                .clickable { onRemove(item) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(painterResource(R.drawable.ic_close), Strings.get("remove"),
                                tint = Color.White, modifier = Modifier.size(10.dp))
                        }
                    }
                }
            }
            if (showSuggestions) {
                val keys = listOf(
                    "androidPhotoWhat", "androidPhotoAnalyze",
                    "androidPhotoAdvice", "androidPhotoExplain",
                )
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                        .padding(start = 9.dp, end = 9.dp, top = 14.dp, bottom = 3.6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    keys.forEach { key ->
                        Row(
                            Modifier.height(32.dp)
                                .border(1.dp, c.borderL2, RoundedCornerShape(10.dp))
                                .clickable(enabled = canSend) { onSuggestion(Strings.get(key)) }
                                .padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(Strings.get(key), fontSize = 14.sp, color = c.labelSecondary)
                            Spacer(Modifier.width(6.dp))
                            Icon(painterResource(R.drawable.ic_arrow_right_16), null,
                                tint = c.labelSecondary, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
        }
    }
}

/** 预览大图解码状态：Loading / Ready(ImageBitmap) / Error。 */
private sealed interface PreviewDecode {
    data object Loading : PreviewDecode
    data class Ready(val bitmap: ImageBitmap) : PreviewDecode
    data object Error : PreviewDecode
}

@Composable
private fun rememberPreviewDecode(path: String, maxEdge: Int): PreviewDecode {
    val state by produceState<PreviewDecode>(PreviewDecode.Loading, path) {
        value = withContext(Dispatchers.IO) {
            try {
                decodeScaledBitmap(path, maxEdge)?.let { PreviewDecode.Ready(it) } ?: PreviewDecode.Error
            } catch (_: Exception) {
                PreviewDecode.Error
            }
        }
    }
    return state
}

/** 图片预览浮层：全屏蒙层淡入，大图 Fit 居中、双击/双指缩放平移，底部替换/移除/保存操作。裁剪编辑器随 #619 后续接入。 */
@Composable
fun ImagePreviewOverlay(
    request: PreviewRequest,
    onDismiss: () -> Unit,
) {
    val previewColors = DsTheme.colors
    val previewFontFamily = DsTheme.fontFamily
    val enterEase = TwoPhaseSpec.FadeInEase
    val exitEase = TwoPhaseSpec.FadeOutEase
    val prog = remember { Animatable(0f) }
    var closing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) {
        prog.animateTo(1f, androidx.compose.animation.core.tween(320, easing = enterEase))
    }
    val requestClose = {
        if (!closing) {
            closing = true
            scope.launch {
                prog.animateTo(0f, androidx.compose.animation.core.tween(260, easing = exitEase))
                onDismiss()
            }
        }
    }
    val eff = prog.value.coerceIn(0f, 1f)
    Box(Modifier.fillMaxSize().background(previewColors.bgBase.copy(alpha = eff))) {
        Box(Modifier.fillMaxSize().graphicsLayer {
            alpha = ((eff - 0.12f) / 0.88f).coerceIn(0f, 1f)
        }) {
            PreviewContent(
                item = request.item,
                colors = previewColors,
                fontFamily = previewFontFamily,
                onClose = requestClose,
                onCrop = request.onCrop,
                onConfirmCrop = request.onConfirmCrop,
                onDownload = request.onDownload,
                onReplace = request.onReplace,
                onRemove = request.onRemove,
            )
        }
    }
}

@Composable
private fun PreviewContent(
    item: DraftAttachment,
    colors: DsColors,
    fontFamily: FontFamily,
    onClose: () -> Unit,
    onCrop: () -> Unit,
    onConfirmCrop: ((DraftAttachment) -> Unit)?,
    onDownload: (() -> Unit)?,
    onReplace: (() -> Unit)?,
    onRemove: (() -> Unit)?,
) {
    CompositionLocalProvider(
        LocalDsColors provides colors,
        LocalDsFontFamily provides fontFamily,
    ) {
        val dlgScope = rememberCoroutineScope()
        var downloadStatus by remember { mutableStateOf<String?>(null) }
        var downloading by remember { mutableStateOf(false) }
        var cropState by remember(item.id, item.localPath) { mutableStateOf<NormalizedCrop?>(null) }
        var cropError by remember { mutableStateOf<String?>(null) }
        var cropSaving by remember { mutableStateOf(false) }

        var zoom by remember(item.id, item.localPath) { mutableStateOf(1f) }
        var pan by remember(item.id, item.localPath) { mutableStateOf(Offset.Zero) }

        LaunchedEffect(downloadStatus) {
            if (downloadStatus != null) {
                kotlinx.coroutines.delay(2500)
                downloadStatus = null
            }
        }
        LaunchedEffect(cropError) {
            if (cropError != null) {
                kotlinx.coroutines.delay(2500)
                cropError = null
            }
        }

        Box(Modifier.fillMaxSize().background(colors.bgBase)) {
            val activeCrop = cropState
            if (activeCrop != null) {
                CropEditorOverlay(
                    item = item,
                    crop = activeCrop,
                    saving = cropSaving,
                    errorKey = cropError,
                    onCropChange = { cropState = it; cropError = null },
                    onCancel = { cropState = null; cropError = null },
                    onConfirm = {
                        if (cropSaving) return@CropEditorOverlay
                        cropSaving = true
                        cropError = null
                        dlgScope.launch {
                            val result = exportCroppedAttachment(item, activeCrop)
                            cropSaving = false
                            if (result != null) {
                                onConfirmCrop?.invoke(result)
                                cropState = null
                                onClose()
                            } else {
                                cropError = "androidCropFailed"
                            }
                        }
                    },
                )
            } else {
            val decoded = rememberPreviewDecode(item.localPath, 2048)
            when (decoded) {
                PreviewDecode.Loading -> Box(
                    Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(
                        color = colors.labelSecondary,
                        modifier = Modifier.size(24.dp),
                        strokeWidth = 2.dp,
                    )
                }
                is PreviewDecode.Ready -> {
                    val bmp = decoded.bitmap
                    val appear = remember(bmp) { Animatable(0f) }
                    LaunchedEffect(bmp) {
                        appear.animateTo(1f, androidx.compose.animation.core.tween(120, easing = TwoPhaseSpec.FadeInEase))
                    }
                    val appearAlpha = (0.35f + 0.65f * appear.value).coerceIn(0f, 1f)
                    Box(
                        Modifier.fillMaxSize()
                            .graphicsLayer {
                                scaleX = zoom; scaleY = zoom
                                translationX = pan.x; translationY = pan.y
                            }
                            .pointerInput(item.id) {
                                detectTapGestures(
                                    onTap = { if (zoom <= 1.01f) onClose() },
                                    onDoubleTap = {
                                        if (zoom > 1.15f) { zoom = 1f; pan = Offset.Zero }
                                        else zoom = 2.4f
                                    },
                                )
                            }
                            .pointerInput(item.id) {
                                detectTransformGestures { _, panDelta, zoomDelta, _ ->
                                    zoom = (zoom * zoomDelta).coerceIn(1f, 5f)
                                    if (zoom > 1.01f) pan += panDelta else pan = Offset.Zero
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Image(bmp, item.name, Modifier.fillMaxSize().graphicsLayer { alpha = appearAlpha },
                            contentScale = ContentScale.Fit)
                    }
                }
                PreviewDecode.Error -> Column(
                    Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(painterResource(R.drawable.ic_photo_error), null,
                        tint = colors.labelSecondary, modifier = Modifier.size(20.dp))
                    Text(Strings.get("androidDraftImageLoadFailed"),
                        color = colors.labelPrimary, fontSize = 14.sp)
                }
            }

            Column(
                Modifier.align(Alignment.BottomEnd)
                    .padding(end = 16.dp, bottom = 16.dp),
                horizontalAlignment = Alignment.End,
            ) {
                downloadStatus?.let { key ->
                    Box(
                        Modifier.padding(bottom = 8.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFF20242B))
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text(Strings.get(key), color = Color(0xFFF7F9FC), fontSize = 14.sp)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (decoded is PreviewDecode.Ready) {
                        Row(
                            Modifier.height(36.dp).clip(RoundedCornerShape(10.dp))
                                .background(Color(0xFF20242B))
                                .clickable {
                                    if (onConfirmCrop != null) {
                                        cropState = NormalizedCrop()
                                    } else {
                                        onCrop()
                                    }
                                }
                                .padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(painterResource(R.drawable.ic_crop), null,
                                tint = Color(0xFFF7F9FC), modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(Strings.get("androidCropImage"),
                                color = Color(0xFFF7F9FC), fontSize = 13.sp)
                        }
                    }
                    if (onReplace != null) {
                        Row(
                            Modifier.height(36.dp).clip(RoundedCornerShape(10.dp))
                                .background(Color(0xFF20242B))
                                .clickable { onReplace?.invoke(); onClose() }
                                .padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(painterResource(R.drawable.ic_image_outline), null,
                                tint = Color(0xFFF7F9FC), modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(Strings.get("androidReplaceImage"),
                                color = Color(0xFFF7F9FC), fontSize = 13.sp)
                        }
                    }
                    if (onRemove != null) {
                        Row(
                            Modifier.height(36.dp).clip(RoundedCornerShape(10.dp))
                                .background(Color(0xFF20242B))
                                .clickable { onRemove?.invoke(); onClose() }
                                .padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(painterResource(R.drawable.ic_trash), null,
                                tint = Color(0xFFFF7A7A), modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(Strings.get("remove"),
                                color = Color(0xFFFF7A7A), fontSize = 13.sp)
                        }
                    }
                    if (onDownload != null) {
                        Row(
                            Modifier.height(36.dp).clip(RoundedCornerShape(10.dp))
                                .background(Color(0xFF20242B))
                                .clickable(enabled = !downloading) {
                                    downloading = true
                                    downloadStatus = null
                                    dlgScope.launch(Dispatchers.IO) {
                                        val ok = saveImageToGallery(item.localPath, item.name, item.mimeType)
                                        withContext(Dispatchers.Main) {
                                            downloadStatus = if (ok) "androidImageSaved" else "androidImageSaveFailed"
                                            downloading = false
                                        }
                                    }
                                    onDownload?.invoke()
                                }
                                .padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(painterResource(R.drawable.ic_download), null,
                                tint = Color(0xFFF7F9FC), modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(Strings.get("androidSaveImage"),
                                color = Color(0xFFF7F9FC), fontSize = 13.sp)
                        }
                    }
                }
            }
            }
        }
    }
}

@Composable
private fun CropEditorOverlay(
    item: DraftAttachment,
    crop: NormalizedCrop,
    saving: Boolean,
    errorKey: String?,
    onCropChange: (NormalizedCrop) -> Unit,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
) {
    val c = DsTheme.colors
    var previewBmp by remember(item.localPath, crop.turns) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(item.localPath, crop.turns) {
        previewBmp = withContext(Dispatchers.IO) {
            decodeRotatedScaled(item.localPath, crop.turns, 1600)
        }
    }
    Column(
        Modifier.fillMaxSize()
            .background(Color.Black)
            .padding(top = 36.dp, bottom = 16.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.End,
        ) {
            if (!crop.isFull()) {
                Row(
                    Modifier.height(36.dp).clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFF20242B))
                        .clickable(enabled = !saving) { onCropChange(NormalizedCrop()) }
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(Strings.get("androidCropReset"), color = Color(0xFFF7F9FC), fontSize = 14.sp)
                }
                Spacer(Modifier.width(10.dp))
            }
            Row(
                Modifier.height(36.dp).clip(RoundedCornerShape(10.dp))
                    .background(Color(0xFF20242B))
                    .clickable(enabled = !saving) { onCropChange(crop.rotated90Ccw()) }
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(painterResource(R.drawable.ic_refresh), null,
                    tint = Color(0xFFF7F9FC), modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(Strings.get("androidCropRotate"), color = Color(0xFFF7F9FC), fontSize = 14.sp)
            }
        }

        BoxWithConstraints(
            Modifier.weight(1f).fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
            contentAlignment = Alignment.Center,
        ) {
            val bmp = previewBmp
            if (bmp != null) {
                val density = LocalDensity.current
                val boxW = constraints.maxWidth.toFloat()
                val boxH = constraints.maxHeight.toFloat()
                val scale = minOf(boxW / bmp.width.toFloat(), boxH / bmp.height.toFloat())
                val imgW = bmp.width * scale
                val imgH = bmp.height * scale
                val imgLeft = (boxW - imgW) / 2f
                val imgTop = (boxH - imgH) / 2f
                val latestCrop by rememberUpdatedState(crop)
                var dragTarget by remember { mutableStateOf<Pair<Int, Int>?>(null) }

                Box(Modifier.fillMaxSize()) {
                    Image(
                        bmp, item.name,
                        Modifier.fillMaxSize(),
                        contentScale = ContentScale.Fit,
                    )
                    Canvas(
                        Modifier.fillMaxSize()
                            .pointerInput(imgW, imgH, crop.turns) {
                                detectDragGestures(
                                    onDragStart = { offset ->
                                        val r = latestCrop
                                        val cl = imgLeft + r.left * imgW
                                        val ct = imgTop + r.top * imgH
                                        val cr = imgLeft + r.right * imgW
                                        val cb = imgTop + r.bottom * imgH
                                        val cx = (cl + cr) / 2f
                                        val cy = (ct + cb) / 2f
                                        val hitR = with(density) { 28.dp.toPx() }
                                        val handles = listOf(
                                            Triple(-1, -1, Offset(cl, ct)),
                                            Triple(0, -1, Offset(cx, ct)),
                                            Triple(1, -1, Offset(cr, ct)),
                                            Triple(-1, 0, Offset(cl, cy)),
                                            Triple(1, 0, Offset(cr, cy)),
                                            Triple(-1, 1, Offset(cl, cb)),
                                            Triple(0, 1, Offset(cx, cb)),
                                            Triple(1, 1, Offset(cr, cb)),
                                        )
                                        var best: Pair<Int, Int>? = null
                                        var bestDist = hitR
                                        for ((hx, hy, pt) in handles) {
                                            val d = hypot(offset.x - pt.x, offset.y - pt.y)
                                            if (d <= bestDist) {
                                                bestDist = d
                                                best = hx to hy
                                            }
                                        }
                                        if (best == null && offset.x in cl..cr && offset.y in ct..cb) {
                                            best = 0 to 0
                                        }
                                        dragTarget = best
                                    },
                                    onDragEnd = { dragTarget = null },
                                    onDragCancel = { dragTarget = null },
                                    onDrag = { change, dragAmount ->
                                        val target = dragTarget ?: return@detectDragGestures
                                        change.consume()
                                        if (imgW > 1f && imgH > 1f) {
                                            onCropChange(
                                                latestCrop.resizeOrMove(
                                                    target.first, target.second,
                                                    dragAmount.x / imgW, dragAmount.y / imgH,
                                                ),
                                            )
                                        }
                                    },
                                )
                            },
                    ) {
                        val cl = imgLeft + crop.left * imgW
                        val ct = imgTop + crop.top * imgH
                        val cr = imgLeft + crop.right * imgW
                        val cb = imgTop + crop.bottom * imgH
                        val cw = (cr - cl).coerceAtLeast(1f)
                        val ch = (cb - ct).coerceAtLeast(1f)
                        val scrim = Color(0xB3000000)

                        if (ct > imgTop) drawRect(scrim, Offset(imgLeft, imgTop), Size(imgW, ct - imgTop))
                        if (cb < imgTop + imgH) drawRect(scrim, Offset(imgLeft, cb), Size(imgW, imgTop + imgH - cb))
                        if (cl > imgLeft) drawRect(scrim, Offset(imgLeft, ct), Size(cl - imgLeft, ch))
                        if (cr < imgLeft + imgW) drawRect(scrim, Offset(cr, ct), Size(imgLeft + imgW - cr, ch))

                        val thirdW = cw / 3f
                        val thirdH = ch / 3f
                        val gridColor = Color.White.copy(alpha = 0.55f)
                        val gridStroke = 0.75.dp.toPx()
                        drawLine(gridColor, Offset(cl + thirdW, ct), Offset(cl + thirdW, cb), gridStroke)
                        drawLine(gridColor, Offset(cl + 2 * thirdW, ct), Offset(cl + 2 * thirdW, cb), gridStroke)
                        drawLine(gridColor, Offset(cl, ct + thirdH), Offset(cr, ct + thirdH), gridStroke)
                        drawLine(gridColor, Offset(cl, ct + 2 * thirdH), Offset(cr, ct + 2 * thirdH), gridStroke)
                        drawRect(Color.White, Offset(cl, ct), Size(cw, ch), style = Stroke(1.5.dp.toPx()))

                        val arm = minOf(18.dp.toPx(), cw / 3f, ch / 3f)
                        val handleW = 3.dp.toPx()
                        drawLine(Color.White, Offset(cl, ct), Offset(cl + arm, ct), handleW)
                        drawLine(Color.White, Offset(cl, ct), Offset(cl, ct + arm), handleW)
                        drawLine(Color.White, Offset(cr, ct), Offset(cr - arm, ct), handleW)
                        drawLine(Color.White, Offset(cr, ct), Offset(cr, ct + arm), handleW)
                        drawLine(Color.White, Offset(cl, cb), Offset(cl + arm, cb), handleW)
                        drawLine(Color.White, Offset(cl, cb), Offset(cl, cb - arm), handleW)
                        drawLine(Color.White, Offset(cr, cb), Offset(cr - arm, cb), handleW)
                        drawLine(Color.White, Offset(cr, cb), Offset(cr, cb - arm), handleW)
                    }
                }
            } else {
                CircularProgressIndicator(color = Color.White, modifier = Modifier.size(28.dp))
            }
        }

        if (errorKey != null) {
            Box(
                Modifier.align(Alignment.CenterHorizontally)
                    .padding(bottom = 10.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xFF20242B))
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Text(Strings.get(errorKey), color = Color(0xFFFF7A7A), fontSize = 13.sp)
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(44.dp).clip(CircleShape)
                    .background(Color(0xFF20242B))
                    .clickable(enabled = !saving, onClick = onCancel),
                contentAlignment = Alignment.Center,
            ) {
                Icon(painterResource(R.drawable.ic_close), Strings.get("cancel"),
                    tint = Color(0xFFF7F9FC), modifier = Modifier.size(18.dp))
            }
            Button(
                onClick = onConfirm,
                enabled = !saving && previewBmp != null,
                colors = ButtonDefaults.buttonColors(
                    containerColor = c.brandPrimary,
                    contentColor = Color.White,
                ),
                shape = RoundedCornerShape(100.dp),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
            ) {
                if (saving) {
                    CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                } else {
                    Text(Strings.get("androidCropAsk"), fontSize = 15.sp)
                }
            }
        }
    }
}
