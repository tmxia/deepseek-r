package io.github.lijiahua1024.dsnative.ui.session

import com.codewaves.codehighlight.core.Highlighter
import com.codewaves.codehighlight.core.StyleRenderer
import com.codewaves.codehighlight.core.StyleRendererFactory
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.graphics.Color

// 引擎产出的一段着色区间：token 类名 + 原文片段。
private data class EngineSeg(val cls: String, val text: String)

// 栈式 Renderer：引擎进入某 token 类 push、退出 pop；当前栈顶类名标记随后回调的代码片段。
private class SegmentRenderer : StyleRenderer<List<EngineSeg>> {
    private val stack = ArrayDeque<String>()
    private val segments = ArrayList<EngineSeg>()

    override fun onStart() {}
    override fun onFinish() {}

    override fun onPushStyle(style: String?) {
        if (!style.isNullOrEmpty()) stack.addLast(style)
    }

    override fun onPopStyle() {
        if (stack.isNotEmpty()) stack.removeLast()
    }

    override fun onPushCodeBlock(codeLexeme: CharSequence?) {
        val text = codeLexeme?.toString() ?: return
        if (text.isEmpty()) return
        segments.add(EngineSeg(if (stack.isEmpty()) "" else stack.last(), text))
    }

    override fun onPushSubLanguage(name: String?, code: List<EngineSeg>?) {
        code?.forEach { segments.add(it) }
    }

    override fun onPushOriginalSubLanguage(name: String?, code: CharSequence?) {
        val text = code?.toString() ?: return
        if (text.isNotEmpty()) segments.add(EngineSeg("", text))
    }

    override fun onAbort(code: CharSequence?, e: Exception?) {
        val text = code?.toString() ?: return
        if (text.isNotEmpty()) segments.add(EngineSeg("", text))
    }

    override fun getResult(): List<EngineSeg> = segments
}

private class SegmentFactory : StyleRendererFactory<List<EngineSeg>> {
    override fun create(languageName: String?): StyleRenderer<List<EngineSeg>> = SegmentRenderer()
}

private val engine: Highlighter<List<EngineSeg>> by lazy { Highlighter(SegmentFactory()) }

// 引擎注册表未自带、但围栏常见的等价别名归一化；命中不了的名字原样透传给引擎，由其判 null 回退。
private val ALIAS_MAP: Map<String, String> = mapOf(
    "html" to "xml",
    "xhtml" to "xml",
    "shell" to "bash",
    "shellscript" to "bash",
    "bashscript" to "bash",
    "sh" to "bash",
    "zsh" to "bash",
    "js" to "javascript",
    "jsx" to "javascript",
    "objective-c" to "objectivec",
    "objc" to "objectivec",
    "c#" to "cs",
    "csharp" to "cs",
    "golang" to "go",
    "toml" to "ini",
)

// 尾部版本号后缀：python3/python2、php7/php8 等归一到不带版本的主名。
private val VERSION_SUFFIX_RE = Regex("\\d+$")

private fun normalizeLang(lang: String): String {
    val key = lang.trim().lowercase()
    ALIAS_MAP[key]?.let { return it }
    val stripped = VERSION_SUFFIX_RE.replace(key, "")
    if (stripped.isNotEmpty() && stripped != key) {
        ALIAS_MAP[stripped]?.let { return it }
        return stripped
    }
    return key
}

// hljs token 类名 → 现有 Atom One 九色色板；未收录类别回落正文色。
private fun segColor(cls: String, colors: CodeColors): Color = when (cls) {
    "keyword" -> colors.keyword
    "string", "regexp" -> colors.string
    "comment", "doctag", "meta" -> colors.comment
    "number", "symbol" -> colors.number
    "literal", "built_in" -> if (cls == "literal") colors.boolean else colors.function
    "attr", "property", "attribute" -> colors.property
    "title", "class", "title.class_", "type", "name" -> colors.className
    "tag" -> colors.keyword
    "function", "title.function_" -> colors.function
    else -> colors.plain
}

/**
 * 用内置语法引擎着色。语言未注册 / 无围栏标签时返回 null，由调用方回退现有通用正则高亮。
 * 引擎只产出着色区间，不改写原文。
 */
internal fun highlightByEngine(
    code: String,
    lang: String,
    colors: CodeColors,
): AnnotatedString? {
    val primary = normalizeLang(lang)
    val result = try {
        engine.highlight(primary, code)
    } catch (e: Throwable) {
        return null
    }
    // 未命中语言：引擎以 language=null 回推整段原文，这里交回调用方兜底。
    if (result.language == null) return null

    val segments = result.result ?: return null
    if (segments.isEmpty()) return null

    return buildAnnotatedString {
        for (seg in segments) {
            val style = SpanStyle(color = segColor(seg.cls, colors))
            withStyle(style) { append(seg.text) }
        }
    }
}
