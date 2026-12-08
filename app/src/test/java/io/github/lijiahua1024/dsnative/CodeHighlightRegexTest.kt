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

    @Test
    fun realOpenWrtShellScriptNotGrey() {
        // 真机截图（OpenWrt shell）：参数展开 \${VAR%/*}、命令替换 $(...)、
        // glob thermal_zone*/temp、单引号 awk 程序都不能被误判成注释灰，
        // 否则中段命令/变量/字符串会被块注释一路吞到末尾的 */。
        val code = ". /etc/openwrt_release 2>/dev/null\n" +
            "OS_VER=\"\${DISTRIB_RELEASE:-unknown}\"\n" +
            "HOST=\$(uname -n 2>/dev/null)\n" +
            "KVER=\$(uname -r)\n" +
            "LAN_IP=\"\"\n" +
            "command -v uci >/dev/null 2>&1 && LAN_IP=\$(uci -q get network.lan.ipaddr 2>/dev/null)\n" +
            "[ -n \"\$LAN_IP\" ] && LAN_IP=\${LAN_IP%/*}\n" +
            "[ -z \"\$LAN_IP\" ] && LAN_IP=\$(ip -4 addr show br-lan 2>/dev/null | awk '/inet/{print \$2; exit}' | cut -d/ -f1)\n" +
            "[ -z \"\$LAN_IP\" ] && LAN_IP=\"192.168.3.3\"\n" +
            "DOCKER_PATH=\"/opt/docker\"\n" +
            "command -v uci >/dev/null 2>&1 && {\n" +
            "  DR=\$(uci -q get dockerd.globals.data_root 2>/dev/null)\n" +
            "  [ -n \"\$DR\" ] && DOCKER_PATH=\"\$DR\"\n" +
            "}\n" +
            "if [ -r /proc/uptime ]; then\n" +
            "  US=\$(awk '{print int(\$1)}' /proc/uptime)\n" +
            "  D=\$((US/86400)); H=\$((US%86400/3600)); M=\$((US%3600/60))\n" +
            "  for z in /sys/class/thermal/thermal_zone*/temp; do\n" +
            "    [ -r \"\$z\" ] || continue"
        val matches = CODE_TOKEN_RE.findAll(code).toList()
        assertFalse(matches.any { it.value.startsWith("/*") })
        assertFalse(matches.any { it.value.startsWith("//") })
        assertFalse(matches.any { it.value.startsWith("#") })
        // 命令、变量、字符串、数字、关键字不能被注释吞掉。
        assertTrue(matches.any { it.value == "command" })
        assertTrue(matches.any { it.value == "DOCKER_PATH" })
        assertTrue(matches.any { it.value == "awk" })
        assertTrue(matches.any { it.value == "86400" })
        assertTrue(matches.any { it.value == "if" })
        assertTrue(matches.any { it.value == "for" })
        assertTrue(matches.any { it.value.startsWith("\"") })
    }

    @Test
    fun globStarSlashStarIsNotBlockComment() {
        // 真机截图（容器管理 shell）：[[ "$image_name" == */* || "$image_name" == *:* ]]
        // 里 glob `*/*` 的 /* 前衔接的是星号 `*`，旧守卫未排除 `*`，会被误判成块注释起点，
        // 非贪婪一路吞到脚本后续，中段命令/变量/字符串全成注释灰。
        val code = "local image_name=\$(echo \"\$command\" | awk '{print \$NF}')\n" +
            "if [ -n \"\$image_name\" ] && [[ \"\$image_name\" == */* ||\n" +
            "\"\$image_name\" == *:* ]]; then\n" +
            "auto_import_image \"\$image_name\"\n" +
            "fi\n" +
            "if docker ps -a --format \"{{.Names}}\" | grep -q\n" +
            "\"^\$container_name$\"); then\n" +
            "echo \"启动容器: \$container_name\""
        val matches = CODE_TOKEN_RE.findAll(code).toList()
        assertFalse(matches.any { it.value.startsWith("/*") })
        assertFalse(matches.any { it.value.startsWith("//") })
        assertFalse(matches.any { it.value.startsWith("#") })
        assertTrue(matches.any { it.value == "if" })
        assertTrue(matches.any { it.value == "auto_import_image" })
        assertTrue(matches.any { it.value == "docker" })
        assertTrue(matches.any { it.value == "grep" })
        assertTrue(matches.any { it.value.startsWith("\"") })
    }
}
