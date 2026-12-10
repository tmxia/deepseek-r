package io.github.lijiahua1024.dsnative.ui.session

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.zIndex
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.lijiahua1024.dsnative.R
import io.github.lijiahua1024.dsnative.data.ReplyBlock
import io.github.lijiahua1024.dsnative.data.ReplyStatus
import io.github.lijiahua1024.dsnative.data.Source
import io.github.lijiahua1024.dsnative.theme.DsTheme
import io.github.lijiahua1024.dsnative.theme.Strings
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit


val LocalSources = compositionLocalOf<List<Source>> { emptyList() }
val LocalOpenSources = compositionLocalOf<(List<Source>) -> Unit> { {} }

private fun siteName(url: String): String = try {
    java.net.URL(url).host.removePrefix("www.")
} catch (_: Exception) { "" }

private fun JsonObject.str(key: String): String? {
    val prim = get(key) as? JsonPrimitive ?: return null
    if (prim is JsonNull) return null
    return prim.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
}

private fun JsonObject.obj(key: String): JsonObject? = get(key) as? JsonObject

private fun JsonObject.arr(key: String): JsonArray? = get(key) as? JsonArray

private val SEARCH_TOOL_NAMES = setOf("search", "deep_search", "image_search", "deep_image_search")

private fun isDeepSearchKind(kind: String): Boolean =
    kind == "deep_search" || kind == "deep_image_search"

private fun isImageSearchKind(kind: String): Boolean =
    kind == "image_search" || kind == "deep_image_search"


private class Registry {
    val list = ArrayList<Source>()
    private val byUrl = HashMap<String, Source>()

    fun add(url: String?, title: String?, publishedAt: String?, item: JsonObject?): Source {
        val u = url ?: ""
        val existing = byUrl[u]
        if (existing != null) {
            var updated = existing
            var changed = false
            if (updated.siteName == siteName(u) && item != null) {
                val sn = item.str("site_name")
                if (sn != null) {
                    updated = updated.copy(siteName = sn)
                    changed = true
                }
            }
            if (updated.siteIcon == null && item != null) {
                val icon = item.str("site_icon")
                if (icon != null) {
                    updated = updated.copy(siteIcon = icon)
                    changed = true
                }
            }
            if (updated.snippet == null && item != null) {
                val snippet = item.str("snippet")
                if (snippet != null) {
                    updated = updated.copy(snippet = snippet)
                    changed = true
                }
            }
            if ((updated.title.isNullOrEmpty() || updated.title == u) && !title.isNullOrBlank()) {
                updated = updated.copy(title = title.trim())
                changed = true
            }
            if (updated.publishedAt == null && !publishedAt.isNullOrEmpty()) {
                updated = updated.copy(publishedAt = publishedAt)
                changed = true
            }
            if (changed) {
                val idx = list.indexOf(existing)
                if (idx >= 0) list[idx] = updated
                byUrl[u] = updated
            }
            return updated
        }
        val sn = item?.str("site_name") ?: siteName(u)
        val s = Source(
            index = list.size + 1,
            url = u,
            title = title?.trim()?.takeIf { it.isNotEmpty() } ?: title,
            siteName = sn,
            publishedAt = publishedAt?.takeIf { it.isNotEmpty() },
            snippet = item?.str("snippet"),
            siteIcon = item?.str("site_icon"),
        )
        list.add(s)
        byUrl[u] = s
        return s
    }
}


fun searchSources(blocks: List<ReplyBlock>): List<Source> {
    val registry = Registry()
    val results = HashMap<String, JsonObject>()
    for (b in blocks) {
        if (b is ReplyBlock.Tool) {
            val p = b.payload
            val t = p.str("type")
            if (t == "web_search_tool_result" || t == "web_fetch_tool_result") {
                p.str("tool_use_id")?.let { results[it] = p }
            }
        }
    }
    for (b in blocks) {
        when (b) {
            is ReplyBlock.Tool -> {
                val p = b.payload
                if (p.str("type") != "server_tool_use") continue
                val r = p.str("id")?.let { results[it] } ?: continue
                when (r.str("type")) {
                    "web_search_tool_result" -> {
                        val content = r.arr("content") ?: continue
                        for (el in content) {
                            val item = el as? JsonObject ?: continue
                            if (item.str("type") != "web_search_result") continue
                            registry.add(
                                item.str("url") ?: "",
                                item.str("title"),
                                item.str("page_age"),
                                item,
                            )
                        }
                    }
                    "web_fetch_tool_result" -> {
                        val content = r.obj("content") ?: continue
                        val kind = p.str("kind")
                        val action = p.obj("input")?.str("action")
                        if (content.str("type") == "web_fetch_result" &&
                            (kind == "deep_search" || action == "open_page")
                        ) {
                            registry.add(
                                content.str("url"),
                                content.obj("content")?.str("title"),
                                content.str("published_at"),
                                null,
                            )
                        }
                    }
                }
            }
            is ReplyBlock.Text -> for (cit in b.citations) {
                registry.add(cit.url, cit.title, null, null)
            }
            else -> {}
        }
    }
    return registry.list
}


// 相邻同类正文折叠进 out：非模板 Text 与上一块非模板 Text 合并文本与引用，其余原样追加。
private fun foldAdjacentText(blocks: List<ReplyBlock>, out: ArrayList<ReplyBlock>): ArrayList<ReplyBlock> {
    for (b in blocks) {
        val last = out.lastOrNull()
        if (b is ReplyBlock.Text && last is ReplyBlock.Text &&
            !last.isTemplate && !b.isTemplate
        ) {
            out[out.size - 1] = last.copy(
                text = last.text + b.text,
                citations = last.citations + b.citations,
            )
        } else {
            out.add(b)
        }
    }
    return out
}

private fun markCitationBlock(b: ReplyBlock, indexOf: Map<String, Int>): ReplyBlock {
    if (b is ReplyBlock.Text && b.citations.isNotEmpty()) {
        val marks = b.citations.mapNotNull { indexOf[it.url] }.distinct().sorted()
            .joinToString("") { "[citation:$it]" }
        if (marks.isEmpty()) return b
        return b.copy(text = b.text.trimEnd() + marks)
    }
    return b
}

fun withCitationMarkers(blocks: List<ReplyBlock>, sources: List<Source>): List<ReplyBlock> {
    if (sources.isEmpty()) return blocks
    val indexOf = HashMap<String, Int>()
    for (s in sources) indexOf[s.url] = s.index
    return blocks.map { markCitationBlock(it, indexOf) }
}

/**
 * 增量版角标标记：仅当 [blocks] 以 [prevBlocks] 为等值前缀时，复用上一轮带标记的
 * [prevOut] 前缀块，只对新增尾部补标记；前缀被改写 / 缩短 / 重排时回退全量标记。
 * 源编号为追加式、已有 url 序号稳定（见 StreamShellPrefixTest），故前缀块沿用上次标记。
 */
internal fun withCitationMarkersIncremental(
    prevOut: List<ReplyBlock>,
    prevBlocks: List<ReplyBlock>,
    blocks: List<ReplyBlock>,
    sources: List<Source>,
): List<ReplyBlock> {
    val canReuse = prevBlocks.isNotEmpty() &&
        blocks.size >= prevBlocks.size &&
        prevOut.size >= prevBlocks.size &&
        blocks.subList(0, prevBlocks.size).zip(prevBlocks).all { (a, b) -> a == b }
    if (!canReuse) return withCitationMarkers(blocks, sources)
    val indexOf = HashMap<String, Int>()
    for (s in sources) indexOf[s.url] = s.index
    val out = ArrayList(prevOut.subList(0, prevBlocks.size))
    for (b in blocks.subList(prevBlocks.size, blocks.size)) {
        out.add(markCitationBlock(b, indexOf))
    }
    return out
}

// 相邻同类正文块合并：服务端流式可能把一段回复（含跨块的表格 / 列表）拆成多个
// text content_block；渲染时若逐块独立解析，表格后段失去表头 / 分隔行会退化成裸露
// | 竖线段落。与历史归档把相邻 RESPONSE 合并成单段的口径保持一致，渲染前先把相邻
// 非模板 Text 块拼回一块；Thinking / Tool / 模板块作为分界不参与合并。
fun mergeAdjacentText(blocks: List<ReplyBlock>): List<ReplyBlock> =
    foldAdjacentText(blocks, ArrayList())

/**
 * 增量版相邻正文合并：仅当 [blocks] 以 [prevBlocks] 为等值前缀时，复用上一轮折叠结果
 * [prevOut]，只对新增尾部继续折叠；前缀被改写 / 缩短 / 重排时回退全量合并，保证输出与
 * [mergeAdjacentText] 逐块相等。不触碰围栏状态与来源注册表。
 */
internal fun mergeAdjacentTextIncremental(
    prevOut: List<ReplyBlock>,
    prevBlocks: List<ReplyBlock>,
    blocks: List<ReplyBlock>,
): List<ReplyBlock> {
    val isPrefix = prevBlocks.isNotEmpty() &&
        blocks.size >= prevBlocks.size &&
        blocks.subList(0, prevBlocks.size).zip(prevBlocks).all { (a, b) -> a == b }
    if (!isPrefix) return mergeAdjacentText(blocks)
    val out = ArrayList(prevOut)
    foldAdjacentText(blocks.subList(prevBlocks.size, blocks.size), out)
    return out
}


sealed class ToolStep {
    data class Search(
        val sources: List<Source>,
        val status: ToolStatus,
        val kind: String = "search",
        val queries: List<String> = emptyList(),
    ) : ToolStep()
    data class Open(val sources: List<Source>, val status: ToolStatus) : ToolStep()
    data class Find(val pattern: String, val status: ToolStatus) : ToolStep()
    data class ReadLink(val url: String, val title: String, val status: ToolStatus) : ToolStep()
}

enum class ToolStatus { WIP, DONE, FAILED }

private fun toolStatus(status: String?): ToolStatus = when (status) {
    null -> ToolStatus.WIP
    "completed", "success" -> ToolStatus.DONE
    else -> ToolStatus.FAILED
}


internal fun toolByIdMap(blocks: List<ReplyBlock>): Map<String, JsonObject> =
    blocks.filterIsInstance<ReplyBlock.Tool>()
        .mapNotNull { t -> t.payload.str("tool_use_id")?.let { it to t.payload } }
        .toMap()

fun toolStep(
    block: ReplyBlock.Tool,
    byId: Map<String, JsonObject>,
    registry: List<Source>,
    streaming: Boolean = true,
): ToolStep? {
    val p = block.payload
    if (p.str("type") != "server_tool_use") return null
    val input = p.obj("input") ?: return null
    val action = input.str("action") ?: ""
    val kind = p.str("kind") ?: action.ifEmpty { "search" }
    val r = p.str("id")?.let { byId[it] }
    val isSearch = action in SEARCH_TOOL_NAMES || (action.isEmpty() && kind in SEARCH_TOOL_NAMES)
    if (isSearch) {
        val queries = buildList {
            input.arr("queries")?.forEach { el ->
                (el as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull?.trim()
                    ?.takeIf { it.isNotEmpty() }?.let(::add)
            }
            if (isEmpty()) input.str("query")?.let(::add)
        }
        val found = ArrayList<Source>()
        val status = when {
            r == null -> if (streaming) ToolStatus.WIP else ToolStatus.FAILED
            r.str("status") == "error" -> ToolStatus.FAILED
            else -> {
                val content = r.arr("content") ?: JsonArray(emptyList())
                val hasError = content.any { el ->
                    (el as? JsonObject)?.str("type") == "web_search_tool_result_error"
                }
                if (hasError) {
                    ToolStatus.FAILED
                } else {
                    for (el in content) {
                        val item = el as? JsonObject ?: continue
                        if (item.str("type") != "web_search_result") continue
                        item.str("url")?.let { url ->
                            registry.find { it.url == url }?.let { s ->
                                if (s !in found) found.add(s)
                            }
                        }
                    }
                    ToolStatus.DONE
                }
            }
        }
        return ToolStep.Search(found, status, kind = kind, queries = queries)
    }
    return when (action) {
        "open_page" -> {
            val found = ArrayList<Source>()
            val status = when {
                r == null -> if (streaming) ToolStatus.WIP else ToolStatus.FAILED
                r.str("status") == "error" -> ToolStatus.FAILED
                r.obj("content")?.str("type") == "web_fetch_result" -> {
                    r.obj("content")?.str("url")?.let { url ->
                        registry.find { it.url == url }?.let(found::add)
                    }
                    ToolStatus.DONE
                }
                else -> ToolStatus.FAILED
            }
            ToolStep.Open(found, status)
        }
        "read_link" -> {
            val fetched = r?.obj("content")
            val fetchedUrl = if (fetched?.str("type") == "web_fetch_result") fetched.str("url") else null
            val url = input.str("url") ?: fetchedUrl ?: return null
            val status = when {
                r == null -> if (streaming) ToolStatus.WIP else ToolStatus.FAILED
                r.str("status") == "error" -> ToolStatus.FAILED
                fetched?.str("type") == "web_fetch_result" -> ToolStatus.DONE
                else -> ToolStatus.FAILED
            }
            val title = fetched?.obj("content")?.str("title") ?: url
            ToolStep.ReadLink(url = url, title = title, status = status)
        }
        "find_in_page", "find_pattern", "find" -> {
            val pattern = input.str("pattern") ?: input.str("query") ?: ""
            val status = when {
                r == null -> if (streaming) ToolStatus.WIP else ToolStatus.FAILED
                r.str("status") == "error" -> ToolStatus.FAILED
                r.str("type") == "web_fetch_tool_result" ->
                    if (r.obj("content")?.str("type") == "web_fetch_result") ToolStatus.DONE else ToolStatus.FAILED
                else -> toolStatus(r.str("status"))
            }
            ToolStep.Find(pattern = pattern, status = status)
        }
        else -> null
    }
}

fun formatSourceDate(iso: String?): String {
    if (iso.isNullOrEmpty()) return ""
    return try {
        val fmt = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", java.util.Locale.US)
        fmt.timeZone = java.util.TimeZone.getTimeZone("UTC")
        val d = fmt.parse(iso.substringBefore('.').substringBefore('+'))
        java.text.SimpleDateFormat("yyyy/MM/dd", java.util.Locale.US).format(d!!)
    } catch (_: Exception) { iso }
}

private object SiteIconCache {
    private val client = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .build()
    private val cache = object : android.util.LruCache<String, ImageBitmap>(64) {}
    private val failed: MutableSet<String> = Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())

    fun cached(url: String): ImageBitmap? = synchronized(cache) { cache.get(url) }

    suspend fun load(url: String): ImageBitmap? {
        cached(url)?.let { return it }
        if (url in failed) return null
        if (!url.startsWith("http://") && !url.startsWith("https://")) return null
        return withContext(Dispatchers.IO) {
            cached(url)?.let { return@withContext it }
            try {
                val req = Request.Builder().url(url).build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        failed.add(url)
                        return@withContext null
                    }
                    val bytes = resp.body?.bytes() ?: return@withContext null
                    val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                    var sample = 1
                    while (bounds.outWidth / sample > 128 || bounds.outHeight / sample > 128) sample *= 2
                    val opts = android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }
                    val bmp = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
                    if (bmp == null) {
                        failed.add(url)
                        return@withContext null
                    }
                    val img = bmp.asImageBitmap()
                    synchronized(cache) { cache.put(url, img) }
                    img
                }
            } catch (_: Exception) {
                failed.add(url)
                null
            }
        }
    }
}


@Composable
fun SiteLogo(
    size: androidx.compose.ui.unit.Dp,
    modifier: Modifier = Modifier,
    url: String? = null,
    // 消息流簇为双层（外白环 hq3.c + 内灰盘 hq3.a）；搜索面板条目官方为单层灰盘 hq3.a 铺满，无外白环。
    singleLayer: Boolean = false,
) {
    val c = DsTheme.colors
    val iconUrl = url?.trim()?.takeIf { it.isNotEmpty() }
    var loaded by remember(iconUrl) { mutableStateOf(iconUrl?.let { SiteIconCache.cached(it) }) }
    LaunchedEffect(iconUrl) {
        if (iconUrl != null && loaded == null) {
            loaded = SiteIconCache.load(iconUrl)
        }
    }
    val inner = size - 2.dp
    if (singleLayer) {
        Box(
            modifier
                .size(size)
                .clip(CircleShape)
                .background(c.avatarBg),
            contentAlignment = Alignment.Center,
        ) {
            SiteLogoContent(c, loaded)
        }
        return
    }
    // 官方 SiteIcon 双层：外层 18dp 白环底盘（hq3.c=#FFF），内层 16dp 浅灰底盘（hq3.a=#F5F5F5），
    // logo 居中压在内层浅灰底盘上；外层白环与内层浅灰形成可见圈差，避免图标贴到轮廓。
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .background(c.bgBase),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(inner).clip(CircleShape).background(c.avatarBg),
            contentAlignment = Alignment.Center,
        ) {
            SiteLogoContent(c, loaded)
        }
    }
}

@Composable
private fun SiteLogoContent(
    c: io.github.lijiahua1024.dsnative.theme.DsColors,
    loaded: ImageBitmap?,
) {
    if (loaded != null) {
        Image(
            bitmap = loaded!!,
            contentDescription = null,
            // Image 必须先撑满底盘再等比缩放；否则按位图原始像素尺寸渲染，logo 会被底盘衬得偏小。
            modifier = Modifier.fillMaxSize(),
            // 官方头像走 Coil 默认缩放（Fit 居中），logo 按比例缩在底盘上；
            // 不用 Crop 拉伸铺满，避免把底盘环挤成细线。
            contentScale = ContentScale.Fit,
        )
    } else {
        // 官方占位图标 tint = kq3.a.e = iq3.e = l38.l = #8E9094（深浅主题同色）；
        // 消息流簇、面板条目、步骤行小簇复用同一 SiteIcon，占位色一致。
        Icon(painterResource(R.drawable.ic_link), null,
            tint = c.searchResultSnippet, modifier = Modifier.size(12.dp))
    }
}


@Composable
private fun SiteThumbnails(
    sources: List<Source>,
    size: androidx.compose.ui.unit.Dp = 14.dp,
    overlap: androidx.compose.ui.unit.Dp = 4.dp,
) {
    val list = sources.take(4)
    // 相邻圆心步距 = 直径 - 重叠量；簇按此定宽，避免依赖 Row 负间距的摆放语义。
    val step = size - overlap
    val clusterWidth = size + step * (list.size - 1).toFloat()
    Box(
        Modifier.width(clusterWidth),
        contentAlignment = Alignment.CenterStart,
    ) {
        list.forEachIndexed { index, source ->
            SiteLogo(
                size = size,
                url = source.siteIcon,
                modifier = Modifier
                    // Row/Box 默认后绘制在上层；让先出现（左侧）的头像层级更高，压住右侧邻圆。
                    .zIndex((list.size - index).toFloat())
                    .offset(x = step * index.toFloat()),
            )
        }
    }
}


@Composable
fun SourcesSummary(sources: List<Source>, onClick: () -> Unit) {
    val c = DsTheme.colors
    // 官方 alphaIndicationClickable：按压以整体透明度反馈（summary 档位 0.45），不挂 ripple 灰波纹。
    val src = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    Row(
        Modifier
            .padding(top = 16.dp)
            .clip(RoundedCornerShape(100.dp))
            .background(c.bgBase)
            // 真机剖面：官方与我方描边最深处灰度均≈212（#D4D4D4）；1.dp 在真机密度下会被放大成连续 4px
            // 粗实线而显得突兀，故线宽收窄到 0.5.dp 贴近真机 1px 轮廓；颜色再压淡一档（浅色黑 α0x1A / 深色白 α0x12）。
            .border(0.5.dp, c.searchSummaryBorder, RoundedCornerShape(100.dp))
            .alpha(DsTheme.pressAlpha(pressed, 0.45f))
            .clickable(interactionSource = src, indication = null, onClick = onClick)
            .padding(start = 14.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 头像簇按半叠压摆放：外圆 16dp、内层 14dp（环宽 1dp/边），圆心步距 8dp。
        SiteThumbnails(sources, size = 16.dp, overlap = 8.dp)
        Spacer(Modifier.width(6.dp))
        Text(
            Strings.get(if (sources.size == 1) "messageSearchSummary" else "messageSearchSummaries")
                .replace("{count}", sources.size.toString()),
            fontSize = 14.sp,
            lineHeight = 22.sp,
            color = c.searchSummaryText,
        )
    }
}


@Composable
fun SearchStepRow(
    step: ToolStep.Search,
    onOpen: (List<Source>) -> Unit,
    stopped: Boolean = false,
) {
    val c = DsTheme.colors
    val clickable = step.status == ToolStatus.DONE && step.sources.isNotEmpty()
    var tick by remember(step.queries) { mutableIntStateOf(0) }
    LaunchedEffect(step.status, step.queries.size) {
        if (step.status == ToolStatus.WIP && step.queries.size > 1) {
            while (isActive) {
                delay(2000)
                tick++
            }
        }
    }
    val isDeep = isDeepSearchKind(step.kind)
    val label = when (step.status) {
        ToolStatus.WIP -> when {
            step.queries.isNotEmpty() ->
                "${Strings.get("toolSearchIntro")} ${step.queries[tick % step.queries.size]}"
            isImageSearchKind(step.kind) -> Strings.get("imageSearching")
            else -> Strings.get("messageSearching")
        }
        ToolStatus.FAILED -> Strings.get(if (stopped) "searchStopped" else "toolSearchFail")
        ToolStatus.DONE -> when {
            step.sources.isEmpty() ->
                Strings.get(if (isDeep) "toolSearchNoResult" else "messageSearchNoResult")
            step.sources.size == 1 ->
                Strings.get(if (isDeep) "toolSearch1Result" else "messageSearchResult")
            else -> Strings.get(
                if (isDeep) "toolSearchResults" else "messageSearchResults",
                "count" to step.sources.size,
            )
        }
    }
    Row(
        Modifier
            .height(34.dp)
            .then(if (clickable) Modifier.clickable { onOpen(step.sources) } else Modifier),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(R.drawable.ic_search), null, tint = c.labelSecondary,
            modifier = Modifier.padding(1.dp).size(14.dp))
        Spacer(Modifier.width(6.dp))
        Text(
            label,
            fontSize = 14.sp, lineHeight = 24.sp, color = c.labelSecondary,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        if (clickable) SiteThumbnails(step.sources)
    }
}

@Composable
fun ReadLinkStepRow(step: ToolStep.ReadLink) {
    val c = DsTheme.colors
    Row(Modifier.height(34.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(R.drawable.ic_link), null, tint = c.labelSecondary,
            modifier = Modifier.padding(1.dp).size(14.dp))
        Spacer(Modifier.width(6.dp))
        Text(
            "${Strings.get("readingLink")} ${step.title}",
            fontSize = 14.sp, lineHeight = 24.sp, color = c.labelSecondary,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun OpenStepRow(step: ToolStep.Open, onOpen: (List<Source>) -> Unit) {
    val c = DsTheme.colors
    val clickable = step.status == ToolStatus.DONE && step.sources.isNotEmpty()
    Row(
        Modifier
            .height(34.dp)
            .then(if (clickable) Modifier.clickable { onOpen(step.sources) } else Modifier),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(R.drawable.ic_link), null, tint = c.labelSecondary,
            modifier = Modifier.padding(1.dp).size(14.dp))
        Spacer(Modifier.width(6.dp))
        val label = when {
            step.status == ToolStatus.WIP -> Strings.get("androidToolOpening")
            step.status == ToolStatus.FAILED || step.sources.isEmpty() -> Strings.get("toolOpenFail")
            step.sources.size == 1 -> Strings.get("androidToolOpenOne")
            else -> Strings.get("androidToolOpenMany").replace("{count}", step.sources.size.toString())
        }
        Text(label, fontSize = 14.sp, lineHeight = 24.sp, color = c.labelSecondary)
        if (clickable) SiteThumbnails(step.sources)
    }
}

@Composable
fun FindStepRow(step: ToolStep.Find) {
    val c = DsTheme.colors
    Row(Modifier.height(34.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(R.drawable.ic_search), null, tint = c.labelSecondary,
            modifier = Modifier.padding(1.dp).size(14.dp))
        Spacer(Modifier.width(6.dp))
        val label = when (step.status) {
            ToolStatus.WIP -> Strings.get("messageToolFindWip")
            ToolStatus.DONE -> Strings.get("messageToolFindFinished")
                .replace("{query}", step.pattern)
            ToolStatus.FAILED -> Strings.get("messageToolFindNoResult")
                .replace("{query}", step.pattern)
        }
        Text(label, fontSize = 14.sp, lineHeight = 24.sp, color = c.labelSecondary)
    }
}

/** ref AndroidSearchPanel：底部来源面板（scrim + 圆角 sheet） */
@Composable
fun SearchSourcesPanel(sources: List<Source>, numbered: Boolean, onClose: () -> Unit) {
    val c = DsTheme.colors
    val panelEase = androidx.compose.animation.core.CubicBezierEasing(0.2f, 0f, 0f, 1f)
    val prog = remember { androidx.compose.animation.core.Animatable(0f) }
    val panelScope = androidx.compose.runtime.rememberCoroutineScope()
    var closing by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    var sheetH by androidx.compose.runtime.remember { androidx.compose.runtime.mutableIntStateOf(1) }
    var dragOffsetY by remember { mutableStateOf(0f) }
    // 预测返回手势跟手进度：手势推进时驱动遮罩/面板回落，取消时回弹归零。
    var dragBack by remember { mutableStateOf(0f) }
    LaunchedEffect(Unit) {
        prog.animateTo(1f, androidx.compose.animation.core.tween(240, easing = panelEase))
    }
    val requestClose = {
        if (!closing) {
            closing = true
            panelScope.launch {
                prog.animateTo(0f, androidx.compose.animation.core.tween(240, easing = panelEase))
                onClose()
            }
        }
        Unit
    }
    // 系统返回键 / 预测返回手势：走和关闭按钮同一条收起动画。Popup 平行树内普通 BackHandler
    // 注册不上预测手势，改用 PredictiveBackHandler（与反馈/分享/选项弹窗同款），跟手回落、取消回弹。
    androidx.activity.compose.PredictiveBackHandler(enabled = !closing) { flow ->
        try {
            flow.collect { ev -> dragBack = ev.progress.coerceIn(0f, 1f) }
            requestClose()
        } catch (e: kotlinx.coroutines.CancellationException) {
            val start = dragBack
            panelScope.launch {
                androidx.compose.animation.core.animate(start, 0f,
                    animationSpec = androidx.compose.animation.core.tween(150)) { v, _ -> dragBack = v }
            }
            throw e
        }
    }
    val popupPositionProvider = androidx.compose.runtime.remember {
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
        popupPositionProvider = popupPositionProvider,
        properties = androidx.compose.ui.window.PopupProperties(
            focusable = true, dismissOnBackPress = true, dismissOnClickOutside = true),
        onDismissRequest = requestClose,
    ) {
    BoxWithConstraints(Modifier.fillMaxSize().navigationBarsPadding().padding(bottom = 6.5.dp)) {
        val dragFrac = if (sheetH > 1) (dragOffsetY / sheetH).coerceIn(0f, 1f) else 0f
        Box(
            Modifier
                .fillMaxSize()
                .background(androidx.compose.ui.graphics.Color(0x52000000).copy(alpha = 0x52 / 255f * prog.value * (1f - dragFrac) * (1f - dragBack * 0.65f)))
                .clickable(interactionSource = rememberMutableInteraction(),
                    indication = null) { requestClose() }
        )
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .heightIn(max = this.maxHeight - 44.dp)
                .onSizeChanged { sheetH = it.height }
                .offset { androidx.compose.ui.unit.IntOffset(0, ((1f - prog.value) * sheetH + dragOffsetY + dragBack * sheetH).toInt()) }
                .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                .background(if (c.dark) androidx.compose.ui.graphics.Color(0xFF292929) else c.bgBase)
        ) {
            // ref .header: 56px, 16.75px/600 居中标题 + 右侧 30px 圆形关闭
            // 下滑关闭拖拽只绑标题栏把手：列表区交给 LazyColumn 滚动，避免滚动时面板被误拽跳动。
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .pointerInput(sheetH) {
                        detectVerticalDragGestures(
                            onDragEnd = {
                                if (dragOffsetY > sheetH * 0.25f || dragOffsetY > 120.dp.toPx()) requestClose()
                                else {
                                    val start = dragOffsetY
                                    panelScope.launch {
                                        androidx.compose.animation.core.animate(start, 0f,
                                            animationSpec = androidx.compose.animation.core.tween(160)) { v, _ -> dragOffsetY = v }
                                    }
                                }
                            },
                            onDragCancel = { dragOffsetY = 0f },
                            onVerticalDrag = { _, dy ->
                                dragOffsetY = (dragOffsetY + dy).coerceAtLeast(0f)
                            },
                        )
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(Strings.get("searchResult"), fontSize = 15.75.sp, lineHeight = 22.sp,
                    fontWeight = FontWeight.SemiBold, color = c.labelPrimary)
                Box(
                    Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = 12.dp)
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(c.interactiveBgHover)
                        .clickable(onClick = requestClose),
                    contentAlignment = Alignment.Center,
                ) {
                    // ref 内联 svg：两条 1.8px 描边对角线（20px viewBox）
                    androidx.compose.foundation.Canvas(Modifier.size(18.dp)) {
                        val stroke = 1.8.dp.toPx()
                        val s = size.width
                        drawLine(c.labelPrimary, androidx.compose.ui.geometry.Offset(5.2f/20f*s, 5.2f/20f*s),
                            androidx.compose.ui.geometry.Offset(14.8f/20f*s, 14.8f/20f*s), strokeWidth = stroke,
                            cap = androidx.compose.ui.graphics.StrokeCap.Round)
                        drawLine(c.labelPrimary, androidx.compose.ui.geometry.Offset(14.8f/20f*s, 5.2f/20f*s),
                            androidx.compose.ui.geometry.Offset(5.2f/20f*s, 14.8f/20f*s), strokeWidth = stroke,
                            cap = androidx.compose.ui.graphics.StrokeCap.Round)
                    }
                }
            }
            LazyColumn(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp)) {
                // measured: first card ink ~6px early vs ref at spec 16px pad
                item { Spacer(Modifier.height(15.3.dp)) }
                itemsIndexed(sources) { i, source ->
                    // ref spec 31px; measured pitch is ~7.5px (2.7dp) short per card
                    if (i > 0) Spacer(Modifier.height(33.7.dp))
                    SourceItem(source, numbered = numbered,
                        single = sources.size == 1)
                }
                // ref spec is 32px; trimmed 5dp to match measured sheet height
                item { Spacer(Modifier.height(27.dp)) }
            }
        }
    }
    }
}

@Composable
private fun rememberMutableInteraction(): androidx.compose.foundation.interaction.MutableInteractionSource =
    androidx.compose.runtime.remember { androidx.compose.foundation.interaction.MutableInteractionSource() }

/** ref .result：meta(logo+站名+日期+序号) + 标题 + 摘要 */
@Composable
private fun SourceItem(source: Source, numbered: Boolean, single: Boolean) {
    val c = DsTheme.colors
    val ctx = androidx.compose.ui.platform.LocalContext.current
    // ref AndroidSearchPanel .item:active -> opacity .65
    val src = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    Column(Modifier.fillMaxWidth().alpha(DsTheme.pressAlpha(pressed, 0.65f)).clickable(src, null) {
        try {
            io.github.lijiahua1024.dsnative.SourceBrowserActivity.open(ctx, source.url, c.dark)
        } catch (_: Exception) {}
    }) {
        Row(Modifier.fillMaxWidth().height(20.dp), verticalAlignment = Alignment.CenterVertically) {
            SiteLogo(18.dp, url = source.siteIcon, singleLayer = true)
            Spacer(Modifier.width(10.36.dp))
            // ref .meta: siteName/date flex-shrink, .number { margin-left: auto }
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                Text(source.siteName, fontSize = 13.sp, lineHeight = 18.sp,
                    fontWeight = FontWeight.Medium,
                    letterSpacing = 0.10.sp,
                    color = c.labelPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false))
                val date = formatSourceDate(source.publishedAt)
                if (date.isNotEmpty()) {
                    Spacer(Modifier.width(10.36.dp))
                    Text(date, fontSize = 13.sp, lineHeight = 18.sp, letterSpacing = 0.10.sp, color = c.searchResultDate,
                        maxLines = 1)
                }
            }
            Spacer(Modifier.width(10.36.dp))
            if (numbered) {
                Box(
                    Modifier
                        .size(18.dp)
                        .border(0.5.dp, c.borderL2, CircleShape)
                        .background(c.interactiveBgHover, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(source.index.toString(), fontSize = 11.sp, lineHeight = 16.sp,
                        color = c.searchResultNumber, fontFamily = FontFamily.Monospace)
                }
            }
        }
        source.title?.let {
            Text(it, fontSize = 16.sp, lineHeight = 23.sp, fontWeight = FontWeight.Medium,
                letterSpacing = 0.10.sp, color = c.labelPrimary,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 12.dp))
        }
        source.snippet?.let {
            Text(it, fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.10.sp, color = c.searchResultSnippet,
                maxLines = if (single) 4 else 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 5.dp))
        }
    }
}
