package io.github.lijiahua1024.dsnative.ui.session

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Test

/**
 * 内置语法引擎接入校验：已注册语言按 grammar 出 token 且原文不丢，未注册语言返回 null
 * 交回通用正则兜底；常见围栏别名归一到引擎主名。颜色字段用可区分占位色，只校验归类。
 */
class CodeHighlightEngineTest {

    private fun testColors() = CodeColors(
        plain = Color(0xFF111111),
        comment = Color(0xFF222222),
        keyword = Color(0xFF333333),
        function = Color(0xFF444444),
        string = Color(0xFF555555),
        number = Color(0xFF666666),
        boolean = Color(0xFF777777),
        property = Color(0xFF888888),
        className = Color(0xFF999999),
    )

    private fun colorAt(ann: AnnotatedString, text: String): Color? {
        val idx = ann.text.indexOf(text)
        check(idx >= 0) { "token not found: $text" }
        return ann.spanStyles.firstOrNull { idx in it.start until it.end }?.item?.color
    }

    @Test
    fun kotlinKeywordFunctionClassAndNumberColored() {
        val code = "fun main() {\n    val x = 42\n}"
        val ann = highlightByEngine(code, "kotlin", testColors())!!
        assertEquals(code, ann.text)
        assertEquals(Color(0xFF333333), colorAt(ann, "fun"))
        assertEquals(Color(0xFF999999), colorAt(ann, "main"))
        assertEquals(Color(0xFF333333), colorAt(ann, "val"))
        assertEquals(Color(0xFF666666), colorAt(ann, "42"))
    }

    @Test
    fun kotlinLiteralBooleanColored() {
        val ann = highlightByEngine("val ok = true\nval n = null", "kt", testColors())!!
        assertEquals(Color(0xFF777777), colorAt(ann, "true"))
        assertEquals(Color(0xFF777777), colorAt(ann, "null"))
    }

    @Test
    fun enginePreservesOriginalTextForRegisteredLanguage() {
        val code = "def f(n):\n    return n + 1  # note\n"
        val ann = highlightByEngine(code, "python", testColors())!!
        assertEquals(code, ann.text)
        assertEquals(Color(0xFF222222), colorAt(ann, "# note"))
    }

    @Test
    fun unknownAndEmptyLanguageReturnNull() {
        assertNull(highlightByEngine("def f(): pass", "zzzunknown", testColors()))
        assertNull(highlightByEngine("plain text 123", "", testColors()))
    }

    @Test
    fun htmlAliasNormalizesToXml() {
        val ann = highlightByEngine("<div>hello</div>", "html", testColors())
        assertNotNull(ann)
        assertEquals("<div>hello</div>", ann!!.text)
    }

    @Test
    fun shellAliasNormalizesToBash() {
        val ann = highlightByEngine("echo \$x", "shell", testColors())
        assertNotNull(ann)
        assertEquals("echo \$x", ann!!.text)
        assertEquals(Color(0xFF444444), colorAt(ann, "echo"))
    }

    @Test
    fun versionSuffixAndCommonAliasesResolveToEngine() {
        val cases = mapOf(
            "python3" to "def f(n):\n    return n\n",
            "php8" to "<?php echo 1;\n",
            "js" to "var x = 1\n",
            "sh" to "echo hi\n",
            "zsh" to "ls -la\n",
            "jsx" to "const a = 1\n",
        )
        for ((tag, code) in cases) {
            val ann = highlightByEngine(code, tag, testColors())
            assertNotNull("engine miss for $tag", ann)
            assertEquals(code, ann!!.text)
        }
    }
}
