package io.github.lijiahua1024.dsnative.ui.session

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 锁定代码高亮的语言感知分类：YAML/JSON 键名、字符串、布尔、数字、通用关键字各自着色。
 * 颜色字段用可区分占位色，只校验「归到哪一类」，不绑定具体 hex。
 */
class CodeHighlightColorTest {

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

    private fun colorAt(ann: AnnotatedString, text: String, occurrence: Int = 0): Color? {
        var from = 0
        repeat(occurrence + 1) {
            val idx = ann.text.indexOf(text, from)
            check(idx >= 0) { "token not found: $text" }
            from = idx + text.length
        }
        val idx = from - text.length
        return ann.spanStyles.firstOrNull { idx in it.start until it.end }?.item?.color
    }

    @Test
    fun yamlKeyIsProperty_BooleanIsBoolean_ScalarIsString_NumberIsNumber() {
        val code = """
            name: Build R5S
            on:
              types: started
              required: false
              default: 'true'
              count: 42
        """.trimIndent()
        val ann = highlightYaml(code, testColors())
        assertEquals(Color(0xFF888888), colorAt(ann, "name"))
        assertEquals(Color(0xFF555555), colorAt(ann, "Build"))
        assertEquals(Color(0xFF888888), colorAt(ann, "types"))
        assertEquals(Color(0xFF555555), colorAt(ann, "started"))
        assertEquals(Color(0xFF777777), colorAt(ann, "false"))
        assertEquals(Color(0xFF555555), colorAt(ann, "'true'"))
        assertEquals(Color(0xFF666666), colorAt(ann, "42"))
    }

    @Test
    fun jsonQuotedKeyIsProperty_ValueString_Boolean_Number() {
        val code = """
            {
              "name": "R5S",
              "ok": false,
              "port": 8080
            }
        """.trimIndent()
        val ann = highlightJson(code, testColors())
        assertEquals(Color(0xFF888888), colorAt(ann, "\"name\""))
        assertEquals(Color(0xFF555555), colorAt(ann, "\"R5S\""))
        assertEquals(Color(0xFF777777), colorAt(ann, "false"))
        assertEquals(Color(0xFF666666), colorAt(ann, "8080"))
    }

    @Test
    fun genericKeywordStringNumberClassified() {
        val code = "for i in 1; do echo \"hi\"; done"
        val ann = highlightGeneric(code, testColors())
        assertEquals(Color(0xFF333333), colorAt(ann, "for"))
        assertEquals(Color(0xFF555555), colorAt(ann, "\"hi\""))
        assertEquals(Color(0xFF666666), colorAt(ann, "1"))
    }

    @Test
    fun yamlIndentationPreserved() {
        val code = "on:\n  watch:\n    types: started\n"
        val ann = highlightYaml(code, testColors())
        // 前导空格必须原样保留，不能被高亮阶段折叠
        assertEquals(code, ann.text)
    }
}
