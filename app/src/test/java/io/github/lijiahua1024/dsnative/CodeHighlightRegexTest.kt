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
    fun paramSuffixGlobStarIsNotBlockComment() {
        // shell 参数展开 ${VAR%/*}（去后缀通配）里的 /* 不应被当成块注释起点；
        // 否则会一路吃到后面 thermal_zone*/temp 的 */，把中段命令/变量/字符串全吞成注释灰。
        val code = "LAN_IP=\${LAN_IP%/*}\n" +
            "LAN_IP=\"192.168.3.3\"\n" +
            "for z in thermal_zone*/temp; do"
        val matches = CODE_TOKEN_RE.findAll(code).toList()
        assertFalse(matches.any { it.value.startsWith("/*") })
        assertTrue(matches.any { it.value == "for" })
    }

    @Test
    fun paramPrefixGlobStarIsNotBlockComment() {
        // ${VAR#*/} / ${VAR##*/}（去前缀通配）里的 /* 同样不能被识别为块注释起点。
        val code = "D=\${D#*/}\nDR=\${DR##*/}\ncommand -v uci"
        val matches = CODE_TOKEN_RE.findAll(code).toList()
        assertFalse(matches.any { it.value.startsWith("/*") })
        assertTrue(matches.any { it.value == "command" })
    }

    @Test
    fun paramPrefixHashNotLineComment() {
        // ${VAR#...} / ${VAR##...} 去前缀展开里的 # 紧跟变量名（或上一个 #），不是行注释；
        // 旧 #[^\n]* 无守卫会把 # 之后整段吞成注释灰。
        val code = "D=\${D#*/}\nDR=\${DR##*/}\ncommand -v uci"
        val matches = CODE_TOKEN_RE.findAll(code).toList()
        assertFalse(matches.any { it.value.startsWith("#") })
        assertTrue(matches.any { it.value == "command" })
    }

    @Test
    fun hashLineCommentStillMatched() {
        // 行首/空白后的真正 # 注释仍要命中，守卫不能把合法注释一并排除。
        val code = "x = 1  # trailing comment"
        val matches = CODE_TOKEN_RE.findAll(code).toList()
        assertTrue(matches.any { it.value.startsWith("#") })
    }

    @Test
    fun braceOrParenJoinedBlockCommentStillMatched() {
        // 大括号 / 圆括号衔接处的真实块注释仍要命中，守卫不能把 } ( 等衔接符一并排除。
        val code = "}\n/* after brace */\nfoo(/*inline*/) bar"
        val matches = CODE_TOKEN_RE.findAll(code).toList()
        assertTrue(matches.any { it.value == "/* after brace */" })
        assertTrue(matches.any { it.value == "/*inline*/" })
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
