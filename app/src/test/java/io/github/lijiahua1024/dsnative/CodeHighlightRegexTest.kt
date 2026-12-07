package io.github.lijiahua1024.dsnative

import io.github.lijiahua1024.dsnative.ui.session.CODE_TOKEN_RE
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CodeHighlightRegexTest {

    @Test
    fun pathGlobStarIsNotBlockComment() {
        // 路径末尾通配 logs/* 的 /* 不应被当成块注释开头跨吃后续整段。
        val code = "rm -rf /opt/home/pansou/data/logs/*\nmanage_container create pansou"
        val matches = CODE_TOKEN_RE.findAll(code).toList()
        assertFalse(matches.any { it.value.startsWith("/*") })
        assertTrue(matches.any { it.value == "manage_container" })
    }

    @Test
    fun urlDoubleSlashIsNotLineComment() {
        // socks5:// 与 https:// 的 // 属于 URL，不应被行注释吞成灰色。
        val code = "-e PROXY=socks5://192.168.3.3:1080"
        val matches = CODE_TOKEN_RE.findAll(code).toList()
        assertFalse(matches.any { it.value.startsWith("//") })
        assertTrue(matches.any { it.value == "socks5" })
    }

    @Test
    fun realBlockCommentStillMatched() {
        val code = "/* real block comment */\nconst a = 1"
        val matches = CODE_TOKEN_RE.findAll(code).toList()
        assertTrue(matches.any { it.value == "/* real block comment */" })
    }

    @Test
    fun realLineCommentStillMatched() {
        val code = "const a = 1 // trailing comment"
        val matches = CODE_TOKEN_RE.findAll(code).toList()
        assertTrue(matches.any { it.value.startsWith("//") })
    }
}
