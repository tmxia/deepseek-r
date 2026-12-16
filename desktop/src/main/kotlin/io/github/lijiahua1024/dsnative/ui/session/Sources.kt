package io.github.lijiahua1024.dsnative.ui.session

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import io.github.lijiahua1024.dsnative.data.ReplyBlock
import io.github.lijiahua1024.dsnative.data.Source
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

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

// 来源摘要与来源列表面板占位：真实 SiteLogo/StepRow/SourceItem 等 Composable 件随 #619 平移
// app Sources.kt 后半段；当前空 Box 保证 SessionView 状态链编译贯通。
@Composable
fun SourcesSummary(sources: List<Source>, onClick: () -> Unit) {
    Box(Modifier)
}

@Composable
fun SearchSourcesPanel(sources: List<Source>, numbered: Boolean, onClose: () -> Unit) {
    Box(Modifier)
}
