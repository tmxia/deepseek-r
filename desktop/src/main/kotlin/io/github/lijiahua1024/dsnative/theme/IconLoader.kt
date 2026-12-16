package io.github.lijiahua1024.dsnative.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp
import org.w3c.dom.Document
import org.w3c.dom.Element
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap
import javax.xml.parsers.DocumentBuilderFactory

/**
 * 桌面 vector 图标加载器：把打包在 classpath `/drawable/<name>.xml` 的 Android vector
 * 描述解析为 Compose [ImageVector] 并按文件名缓存。pathData 语法与 Compose vector 通用；
 * 支持 group 的平移/缩放/旋转与 pivot、clip-path、fill/stroke 与 evenOdd 填充。
 */
object IconLoader {
    private val cache = ConcurrentHashMap<String, ImageVector>()
    private val xmlNs = "android"

    /**
     * 启动后台预热的核心矢量图标清单，对齐安卓 `DeepSeekApp.onCreate` 中
     * `preloadVectorIcons` 的批次；命名与 classpath `/drawable/<name>.xml` 同名。
     */
    private val coreIcons = listOf(
        "ic_chevron_right", "ic_data", "ic_usage_outline_20", "ic_globe_lang",
        "ic_light", "ic_moon", "ic_font_size", "ic_wand", "ic_sound", "ic_sound_muted",
        "ic_info_circle", "ic_doc_edit", "ic_copy", "ic_thumb_up", "ic_thumb_up_filled",
        "ic_thumb_down", "ic_thumb_down_filled", "ic_speaker", "ic_refresh", "ic_share",
        "ic_ellipsis", "ic_sidebar_panel", "ic_new_chat", "ic_close", "ic_search",
        "ic_select_chats", "ic_pin", "ic_trash", "ic_chat_item", "ic_warning",
        "ic_think", "ic_globe", "ic_add_circle", "ic_voice_circle", "ic_send",
        "ic_stop", "whale",
    )

    fun imageVector(name: String): ImageVector? =
        cache[name] ?: runCatching { load(name)?.also { cache[name] = it } }.getOrNull()

    /** 后台协程批量解析核心图标并入缓存，避免首屏图标首次显示时在主线程解析；缺图/异常由 [imageVector] 容错吞掉。 */
    fun preloadCoreIcons() = coreIcons.forEach { imageVector(it) }

    private fun load(name: String): ImageVector? {
        val stream: InputStream =
            IconLoader::class.java.getResourceAsStream("/drawable/$name.xml") ?: return null
        val doc: Document = stream.use {
            DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = false
            }.newDocumentBuilder().parse(it)
        }
        val root = doc.documentElement ?: return null
        val viewportWidth = root.floatAttr("viewportWidth", 20f)
        val viewportHeight = root.floatAttr("viewportHeight", 20f)

        val builder = ImageVector.Builder(
            defaultWidth = viewportWidth.dp,
            defaultHeight = viewportHeight.dp,
            viewportWidth = viewportWidth,
            viewportHeight = viewportHeight,
        )
        renderChildren(builder, root)
        return builder.build()
    }

    private fun renderChildren(builder: ImageVector.Builder, parent: Element) {
        val nodes = parent.childNodes
        for (i in 0 until nodes.length) {
            val node = nodes.item(i)
            if (node !is Element) continue
            when (node.tagName) {
                "path" -> addPath(builder, node)
                "group" -> renderGroup(builder, node)
            }
        }
    }

    private fun renderGroup(builder: ImageVector.Builder, group: Element) {
        val rotate = group.floatAttr("rotation", 0f)
        val pivotX = group.floatAttr("pivotX", 0f)
        val pivotY = group.floatAttr("pivotY", 0f)
        val scaleX = group.floatAttr("scaleX", 1f)
        val scaleY = group.floatAttr("scaleY", 1f)
        val translationX = group.floatAttr("translateX", 0f)
        val translationY = group.floatAttr("translateY", 0f)
        val clipPath = group.childNodes.let { seq ->
            for (j in 0 until seq.length) {
                val c = seq.item(j)
                if (c is Element && c.tagName == "clip-path") {
                    return@let c.attr("pathData")?.let { addPathNodes(it) }
                }
            }
            null
        }
        builder.addGroup(
            "",
            rotate,
            pivotX,
            pivotY,
            scaleX,
            scaleY,
            translationX,
            translationY,
            clipPath ?: emptyList(),
        )
        val nodes = group.childNodes
        for (i in 0 until nodes.length) {
            val node = nodes.item(i)
            if (node !is Element) continue
            when (node.tagName) {
                "path" -> addPath(builder, node)
                "group" -> renderGroup(builder, node)
            }
        }
        builder.clearGroup()
    }

    private fun addPath(builder: ImageVector.Builder, path: Element) {
        val data = path.attr("pathData") ?: return
        val fillColor = path.attr("fillColor")?.let { parseColor(it) }
        val strokeColor = path.attr("strokeColor")?.let { parseColor(it) }
        val strokeWidth = path.floatAttr("strokeWidth", 0f)
        val fillType = if (path.attr("fillType") == "evenOdd") PathFillType.EvenOdd else PathFillType.NonZero
        builder.addPath(
            addPathNodes(data),
            fillType,
            "",
            fillColor?.let { SolidColor(it) },
            1f,
            strokeColor?.let { SolidColor(it) },
            1f,
            strokeWidth,
            StrokeCap.Butt,
            StrokeJoin.Miter,
            4f,
            0f,
            1f,
            0f,
        )
    }

    private fun parseColor(hex: String): Color {
        val raw = hex.removePrefix("#")
        return when (raw.length) {
            6 -> Color(0xFF000000.toInt() or raw.toLong(16).toInt())
            8 -> Color(raw.toLong(16).toInt())
            else -> Color.Black
        }
    }

    private fun Element.attr(name: String): String? =
        getAttribute("$xmlNs:$name").takeIf { it.isNotBlank() }

    private fun Element.floatAttr(name: String, default: Float): Float =
        attr(name)?.toFloatOrNull() ?: default
}
