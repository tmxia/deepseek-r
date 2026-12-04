package io.github.lijiahua1024.dsnative.ui.input

import android.annotation.SuppressLint
import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Size
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.activity.compose.BackHandler
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import io.github.lijiahua1024.dsnative.R
import io.github.lijiahua1024.dsnative.data.DraftAttachment
import io.github.lijiahua1024.dsnative.theme.DsTheme
import io.github.lijiahua1024.dsnative.theme.DsColors
import io.github.lijiahua1024.dsnative.theme.LocalDsColors
import io.github.lijiahua1024.dsnative.theme.LocalDsFontFamily
import io.github.lijiahua1024.dsnative.theme.Strings
import io.github.lijiahua1024.dsnative.theme.softShadow
import io.github.lijiahua1024.dsnative.ui.excludeFromDrawerGesture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.math.hypot


data class RecentPhoto(val id: String, val uri: Uri, val name: String, val mimeType: String)


suspend fun queryRecentPhotos(context: Context, limit: Int = 40): List<RecentPhoto> =
    withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val projection = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.MIME_TYPE,
        )
        
        val sortOrder = "${MediaStore.Images.Media.DATE_ADDED} DESC, ${MediaStore.Images.Media._ID} DESC"
        val out = mutableListOf<RecentPhoto>()
        try {
            resolver.query(collection, projection, null, null, sortOrder)?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
                val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.MIME_TYPE)
                while (cursor.moveToNext() && out.size < limit) {
                    val id = cursor.getLong(idCol)
                    out += RecentPhoto(
                        id = id.toString(),
                        uri = ContentUris.withAppendedId(collection, id),
                        name = cursor.getString(nameCol) ?: "photo-$id",
                        mimeType = cursor.getString(mimeCol) ?: "image/*",
                    )
                }
            }
        } catch (_: Exception) {
        }
        out
    }


fun attachDir(context: Context): File = File(context.filesDir, "attaches").apply { mkdirs() }


suspend fun importToDraft(context: Context, uri: Uri, photoId: String? = null): DraftAttachment? =
    withContext(Dispatchers.IO) {
        try {
            val resolver = context.contentResolver
            var name = "file-${UUID.randomUUID()}"
            var mime = resolver.getType(uri) ?: ""
            resolver.query(uri, null, null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val ni = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (ni >= 0) c.getString(ni)?.let { name = it }
                }
            }
            if (mime.isEmpty()) mime = guessMime(name)
            val dir = attachDir(context)
            val file = File(dir, "${UUID.randomUUID()}-$name")
            resolver.openInputStream(uri)?.use { input ->
                file.outputStream().use { input.copyTo(it) }
            } ?: return@withContext null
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

private fun guessMime(name: String): String {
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

@SuppressLint("ProduceStateDoesNotAssignValue")
@Composable
private fun rememberThumb(producer: suspend () -> Bitmap?): ImageBitmap? {
    val bmp by produceState<ImageBitmap?>(initialValue = null, producer) {
        value = withContext(Dispatchers.IO) {
            try {
                producer()?.asImageBitmap()
            } catch (_: Exception) {
                null
            }
        }
    }
    return bmp
}

private fun decodeScaled(path: String, reqSize: Int): Bitmap? {
    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, opts)
    if (opts.outWidth <= 0) return null
    var sample = 1
    while (opts.outWidth / (sample * 2) >= reqSize) sample *= 2
    return BitmapFactory.decodeFile(
        path, BitmapFactory.Options().apply { inSampleSize = sample })
}

@SuppressLint("ProduceStateDoesNotAssignValue")
@Composable
internal fun thumbFor(path: String, sizePx: Int): ImageBitmap? {
    val bmp by produceState<ImageBitmap?>(initialValue = null, path) {
        value = withContext(Dispatchers.IO) {
            try {
                decodeScaled(path, sizePx)?.asImageBitmap()
            } catch (_: Exception) {
                null
            }
        }
    }
    return bmp
}



private val thumbBitmapCache = object : android.util.LruCache<String, ImageBitmap>(64) {
    override fun sizeOf(key: String, value: ImageBitmap): Int = 1
}


@SuppressLint("ProduceStateDoesNotAssignValue")
@Composable
internal fun orientedThumbFor(path: String, sizePx: Int): ImageBitmap? {
    val cacheKey = "$path|$sizePx"
    synchronized(thumbBitmapCache) { thumbBitmapCache.get(cacheKey)?.let { return it } }
    val bmp by produceState<ImageBitmap?>(initialValue = null, path, sizePx) {
        value = withContext(Dispatchers.IO) {
            try {
                decodeOrientedBitmap(path, sizePx)?.asImageBitmap()?.also { b ->
                    synchronized(thumbBitmapCache) { thumbBitmapCache.put(cacheKey, b) }
                }
            } catch (_: Exception) {
                null
            }
        }
    }
    return bmp
}

@SuppressLint("ProduceStateDoesNotAssignValue")
@Composable
private fun photoThumb(resolver: ContentResolver, uri: Uri, sizePx: Int): ImageBitmap? {
    val bmp by produceState<ImageBitmap?>(initialValue = null, uri) {
        value = withContext(Dispatchers.IO) {
            try {
                val b = if (Build.VERSION.SDK_INT >= 29) {
                    resolver.loadThumbnail(uri, Size(sizePx, sizePx), null)
                } else {
                    @Suppress("DEPRECATION")
                    MediaStore.Images.Thumbnails.getThumbnail(
                        resolver, ContentUris.parseId(uri),
                        MediaStore.Images.Thumbnails.MINI_KIND, null)
                }
                b?.asImageBitmap()
            } catch (_: Exception) {
                null
            }
        }
    }
    return bmp
}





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
    io.github.lijiahua1024.dsnative.ui.DrawerGestureBlocker(open && showFileSources)
    val c = DsTheme.colors
    androidx.compose.animation.AnimatedVisibility(visible = open,
        enter = androidx.compose.animation.expandVertically(
            androidx.compose.animation.core.tween(260, easing = ease))
            + androidx.compose.animation.fadeIn(
                androidx.compose.animation.core.tween(160)),
        exit = androidx.compose.animation.shrinkVertically(
            androidx.compose.animation.core.tween(260, easing = ease))
            + androidx.compose.animation.fadeOut(
                androidx.compose.animation.core.tween(160))) {
    val resolver = LocalContext.current.contentResolver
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
                        photoThumb(resolver, photo.uri, 320)?.let {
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
private fun FileSourceRow(icon: Int, label: String, onClick: () -> Unit) {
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
private fun AttachmentAction(modifier: Modifier, icon: Int, label: String, onClick: () -> Unit) {
    val c = DsTheme.colors
    
    val src = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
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





@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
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
    
    
    androidx.compose.animation.AnimatedVisibility(
        visible = items.isNotEmpty(),
        enter = androidx.compose.animation.expandVertically(
            androidx.compose.animation.core.tween(300,
                easing = androidx.compose.animation.core.CubicBezierEasing(0.2f, 0f, 0f, 1f)))
            + androidx.compose.animation.fadeIn(
                androidx.compose.animation.core.tween(240)),
        exit = androidx.compose.animation.shrinkVertically(
            androidx.compose.animation.core.tween(300,
                easing = androidx.compose.animation.core.CubicBezierEasing(0.2f, 0f, 0f, 1f)))
            + androidx.compose.animation.fadeOut(
                androidx.compose.animation.core.tween(240)),
    ) {
    Column {
        
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                .padding(start = 9.dp, end = 9.dp, top = 9.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            items.forEach { item ->
                
                
                val chipEnter = remember(item.id) { androidx.compose.animation.core.Animatable(0f) }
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
                        Modifier.align(Alignment.TopEnd).padding(top = 5.dp, end = 5.dp)
                            .size(20.dp).clip(CircleShape).background(Color(0xFF606164))
                            .clickable { onRemove(item) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(painterResource(R.drawable.ic_close), Strings.get("remove") ,
                            tint = Color.White, modifier = Modifier.size(12.dp))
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








internal fun saveImageToGallery(context: Context, localPath: String?, name: String, mime: String): Boolean {
    if (localPath.isNullOrEmpty()) return false
    if (Build.VERSION.SDK_INT <= 28 &&
        androidx.core.content.ContextCompat.checkSelfPermission(
            context, android.Manifest.permission.WRITE_EXTERNAL_STORAGE
        ) != android.content.pm.PackageManager.PERMISSION_GRANTED
    ) return false
    return try {
        val values = android.content.ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, mime.ifEmpty { "image/*" })
            if (Build.VERSION.SDK_INT >= 29) {
                put(MediaStore.Images.Media.RELATIVE_PATH, android.os.Environment.DIRECTORY_PICTURES)
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }
        val collection = if (Build.VERSION.SDK_INT >= 29)
            MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val resolver = context.contentResolver
        val uri = resolver.insert(collection, values) ?: return false
        val ok = resolver.openOutputStream(uri)?.use { out ->
            java.io.File(localPath).inputStream().use { it.copyTo(out) }
            true
        } ?: false
        if (!ok) { resolver.delete(uri, null, null); return false }
        if (Build.VERSION.SDK_INT >= 29) {
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        }
        true
    } catch (_: Exception) {
        false
    }
}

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

private fun decodeOrientedBitmap(path: String, maxEdge: Int): Bitmap? {
    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, opts)
    if (opts.outWidth <= 0 || opts.outHeight <= 0) return null
    var sample = 1
    while (opts.outWidth / sample > maxEdge * 2 || opts.outHeight / sample > maxEdge * 2) sample *= 2
    val raw = BitmapFactory.decodeFile(
        path,
        BitmapFactory.Options().apply { inSampleSize = sample },
    ) ?: return null
    val matrix = Matrix()
    try {
        when (ExifInterface(path).getAttributeInt(
            ExifInterface.TAG_ORIENTATION,
            ExifInterface.ORIENTATION_NORMAL,
        )) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { matrix.postRotate(90f); matrix.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_TRANSVERSE -> { matrix.postRotate(270f); matrix.postScale(-1f, 1f) }
        }
    } catch (_: Exception) {
    }
    val oriented = if (!matrix.isIdentity) {
        val r = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
        if (r != raw) raw.recycle()
        r
    } else raw
    val maxDim = maxOf(oriented.width, oriented.height)
    if (maxDim > maxEdge) {
        val scale = maxEdge.toFloat() / maxDim
        val scaled = Bitmap.createScaledBitmap(
            oriented,
            maxOf(1, (oriented.width * scale).toInt()),
            maxOf(1, (oriented.height * scale).toInt()),
            true,
        )
        if (scaled != oriented) oriented.recycle()
        return scaled
    }
    return oriented
}

private sealed interface PreviewDecode {
    data object Loading : PreviewDecode
    data class Ready(val bitmap: ImageBitmap) : PreviewDecode
    data object Error : PreviewDecode
}






@SuppressLint("ProduceStateDoesNotAssignValue")
@Composable
private fun rememberPreviewDecode(path: String, maxEdge: Int): PreviewDecode {
    val state by produceState<PreviewDecode>(PreviewDecode.Loading, path) {
        value = withContext(Dispatchers.IO) {
            try {
                decodeOrientedBitmap(path, maxEdge)?.asImageBitmap()
                    ?.let { PreviewDecode.Ready(it) } ?: PreviewDecode.Error
            } catch (_: Exception) {
                PreviewDecode.Error
            }
        }
    }
    return state
}

private fun rotateBitmapCcw(src: Bitmap, turns: Int): Bitmap {
    val normTurns = ((turns % 4) + 4) % 4
    if (normTurns == 0) return src
    val matrix = Matrix().apply { postRotate(-normTurns * 90f) }
    return Bitmap.createBitmap(src, 0, 0, src.width, src.height, matrix, true)
}

private suspend fun exportCroppedAttachment(
    context: Context,
    item: DraftAttachment,
    crop: NormalizedCrop,
): DraftAttachment? = withContext(Dispatchers.IO) {
    var base: Bitmap? = null
    var rotated: Bitmap? = null
    var cropped: Bitmap? = null
    try {
        base = decodeOrientedBitmap(item.localPath, 4096) ?: return@withContext null
        rotated = rotateBitmapCcw(base, crop.turns)
        val cx = (crop.left * rotated.width).toInt().coerceIn(0, rotated.width - 1)
        val cy = (crop.top * rotated.height).toInt().coerceIn(0, rotated.height - 1)
        val cw = ((crop.right - crop.left) * rotated.width).toInt().coerceIn(1, rotated.width - cx)
        val ch = ((crop.bottom - crop.top) * rotated.height).toInt().coerceIn(1, rotated.height - cy)
        cropped = Bitmap.createBitmap(rotated, cx, cy, cw, ch)
        val dir = attachDir(context)
        val stem = item.name.substringBeforeLast('.').ifEmpty { "image" }
        val outFile = File(dir, "${UUID.randomUUID()}-$stem.webp")
        val format = if (Build.VERSION.SDK_INT >= 30) {
            Bitmap.CompressFormat.WEBP_LOSSY
        } else {
            @Suppress("DEPRECATION")
            Bitmap.CompressFormat.WEBP
        }
        FileOutputStream(outFile).use { out ->
            if (!cropped.compress(format, 85, out)) return@withContext null
        }
        DraftAttachment(
            id = UUID.randomUUID().toString(),
            name = "$stem.webp",
            mimeType = "image/webp",
            isImage = true,
            localPath = outFile.absolutePath,
        )
    } catch (_: Exception) {
        null
    } finally {
        if (cropped != null && cropped !== rotated && cropped !== base) cropped.recycle()
        if (rotated != null && rotated !== base) rotated.recycle()
        base?.recycle()
    }
}





data class PreviewRequest(
    val item: DraftAttachment,
    val onCrop: () -> Unit = {},
    val onConfirmCrop: ((DraftAttachment) -> Unit)? = null,
    val onDownload: (() -> Unit)? = null,
    val onReplace: (() -> Unit)? = null,
    val onRemove: (() -> Unit)? = null,
)

@Composable
fun ImagePreviewOverlay(
    request: PreviewRequest,
    onDismiss: () -> Unit,
) {
    
    
    
    
    val previewColors = DsTheme.colors
    val previewFontFamily = DsTheme.fontFamily
    val enterEase = io.github.lijiahua1024.dsnative.ui.TwoPhaseSpec.FadeInEase
    val exitEase = io.github.lijiahua1024.dsnative.ui.TwoPhaseSpec.FadeOutEase
    val prog = remember { androidx.compose.animation.core.Animatable(0f) }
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
    Box(
        Modifier.fillMaxSize()
            .background(previewColors.bgBase.copy(alpha = eff)),
    ) {
        Box(
            Modifier.fillMaxSize()
                .graphicsLayer {
                    // 仅保留内容淡入，不再做缩放/上托浮起，与代码/表格全屏覆盖层直铺一致。
                    alpha = ((eff - 0.12f) / 0.88f).coerceIn(0f, 1f)
                },
        ) {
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
    fontFamily: androidx.compose.ui.text.font.FontFamily,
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
    val dlgCtx = LocalContext.current
    val dlgScope = rememberCoroutineScope()
    var downloadStatus by remember { mutableStateOf<String?>(null) }
    var downloading by remember { mutableStateOf(false) }
    var cropState by remember(item.id, item.localPath) { mutableStateOf<NormalizedCrop?>(null) }
    var cropError by remember { mutableStateOf<String?>(null) }
    var cropSaving by remember { mutableStateOf(false) }
    
    var zoom by remember(item.id, item.localPath) { mutableStateOf(1f) }
    var pan by remember(item.id, item.localPath) { mutableStateOf(Offset.Zero) }
    
    BackHandler(enabled = cropState != null) { cropState = null; cropError = null }
    BackHandler(enabled = cropState == null) { onClose() }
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
                            val result = exportCroppedAttachment(dlgCtx, item, activeCrop)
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
                    
                    
                    val appear = remember(bmp) {
                        androidx.compose.animation.core.Animatable(0f)
                    }
                    LaunchedEffect(bmp) {
                        appear.animateTo(
                            1f,
                            androidx.compose.animation.core.tween(
                                120,
                                easing = io.github.lijiahua1024.dsnative.ui.TwoPhaseSpec.FadeInEase,
                            ),
                        )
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
                        Image(
                            bmp, item.name,
                            Modifier.fillMaxSize()
                                .graphicsLayer { alpha = appearAlpha },
                            contentScale = ContentScale.Fit,
                        )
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
                    .navigationBarsPadding()
                    .padding(end = 16.dp, bottom = 16.dp),
                horizontalAlignment = Alignment.End,
            ) {
                downloadStatus?.let { key ->
                    
                    Box(
                        Modifier.padding(bottom = 8.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(colors.menu)
                            .border(1.dp, colors.borderL2, RoundedCornerShape(8.dp))
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text(Strings.get(key), color = colors.labelPrimary, fontSize = 14.sp)
                    }
                }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (decoded is PreviewDecode.Ready) {
                    Row(
                        Modifier.height(36.dp).clip(RoundedCornerShape(10.dp))
                            .background(colors.menu)
                            .border(1.dp, colors.borderL2, RoundedCornerShape(10.dp))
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
                            tint = colors.labelPrimary, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(Strings.get("androidCropImage"),
                            color = colors.labelPrimary, fontSize = 13.sp)
                    }
                }
                if (onReplace != null) {
                    Row(
                        Modifier.height(36.dp).clip(RoundedCornerShape(10.dp))
                            .background(colors.menu)
                            .border(1.dp, colors.borderL2, RoundedCornerShape(10.dp))
                            .clickable { onReplace?.invoke(); onClose() }
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(painterResource(R.drawable.ic_image_outline), null,
                            tint = colors.labelPrimary, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(Strings.get("androidReplaceImage"),
                            color = colors.labelPrimary, fontSize = 13.sp)
                    }
                }
                if (onRemove != null) {
                    Row(
                        Modifier.height(36.dp).clip(RoundedCornerShape(10.dp))
                            .background(colors.menu)
                            .border(1.dp, colors.borderL2, RoundedCornerShape(10.dp))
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
                            .background(colors.menu)
                            .border(1.dp, colors.borderL2, RoundedCornerShape(10.dp))
                            .clickable(enabled = !downloading) {
                                downloading = true
                                downloadStatus = null
                                dlgScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                                    val ok = saveImageToGallery(
                                        dlgCtx, item.localPath, item.name, item.mimeType)
                                    withContext(kotlinx.coroutines.Dispatchers.Main) {
                                        downloadStatus = if (ok) "androidImageSaved"
                                            else "androidImageSaveFailed"
                                        downloading = false
                                    }
                                }
                                onDownload()
                            }
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(painterResource(R.drawable.ic_download), null,
                            tint = colors.labelPrimary, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(Strings.get("androidSaveImage"),
                            color = colors.labelPrimary, fontSize = 13.sp)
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
            val base = decodeOrientedBitmap(item.localPath, 1600) ?: return@withContext null
            val rotated = rotateBitmapCcw(base, crop.turns)
            if (rotated !== base) base.recycle()
            rotated.asImageBitmap()
        }
    }
    Column(
        Modifier.fillMaxSize()
            .navigationBarsPadding()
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
                val boxW = with(density) { maxWidth.toPx() }
                val boxH = with(density) { maxHeight.toPx() }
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
                                        val hitR = 28.dp.toPx()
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
                        val scrim = Color(0x99000000)
                        
                        if (ct > imgTop) drawRect(scrim, Offset(imgLeft, imgTop), androidx.compose.ui.geometry.Size(imgW, ct - imgTop))
                        if (cb < imgTop + imgH) drawRect(scrim, Offset(imgLeft, cb), androidx.compose.ui.geometry.Size(imgW, imgTop + imgH - cb))
                        if (cl > imgLeft) drawRect(scrim, Offset(imgLeft, ct), androidx.compose.ui.geometry.Size(cl - imgLeft, ch))
                        if (cr < imgLeft + imgW) drawRect(scrim, Offset(cr, ct), androidx.compose.ui.geometry.Size(imgLeft + imgW - cr, ch))
                        
                        val thirdW = cw / 3f
                        val thirdH = ch / 3f
                        val gridColor = Color.White.copy(alpha = 0.42f)
                        val gridStroke = 0.75.dp.toPx()
                        drawLine(gridColor, Offset(cl + thirdW, ct), Offset(cl + thirdW, cb), gridStroke)
                        drawLine(gridColor, Offset(cl + 2 * thirdW, ct), Offset(cl + 2 * thirdW, cb), gridStroke)
                        drawLine(gridColor, Offset(cl, ct + thirdH), Offset(cr, ct + thirdH), gridStroke)
                        drawLine(gridColor, Offset(cl, ct + 2 * thirdH), Offset(cr, ct + 2 * thirdH), gridStroke)
                        drawRect(Color.White, Offset(cl, ct), androidx.compose.ui.geometry.Size(cw, ch), style = Stroke(1.5.dp.toPx()))
                        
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
