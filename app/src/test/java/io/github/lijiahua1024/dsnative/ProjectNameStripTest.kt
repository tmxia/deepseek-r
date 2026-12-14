package io.github.lijiahua1024.dsnative

import io.github.lijiahua1024.dsnative.data.stripProjectName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProjectNameStripTest {

    @Test
    fun stripsHeadingPrefix() {
        assertEquals("# 全面架构评估与改进报告",
            stripProjectName("# deepseek-r 全面架构评估与改进报告"))
    }

    @Test
    fun stripsInlineMention() {
        assertEquals("本项目 的 Settings.kt",
            stripProjectName("本项目 deepseek-r 的 Settings.kt"))
    }

    @Test
    fun stripsCaseAndSeparatorVariants() {
        assertEquals("报告", stripProjectName("DeepSeek-R 报告"))
        assertEquals("报告", stripProjectName("deepseek_r 报告"))
        assertEquals("报告", stripProjectName("deepseek r 报告"))
        assertEquals("报告", stripProjectName("deepseek‑r 报告"))
    }

    @Test
    fun stripsCodePath() {
        assertEquals("cd ~/", stripProjectName("cd ~/deepseek-r"))
    }

    @Test
    fun stripsLinkAndImageAlt() {
        assertEquals("[](https://x.com)",
            stripProjectName("[deepseek-r](https://x.com)"))
        assertEquals("![](u)", stripProjectName("![deepseek-r](u)"))
    }

    @Test
    fun bareNameBecomesEmpty() {
        assertEquals("", stripProjectName("deepseek-r"))
    }

    @Test
    fun keepsInternalIdentifiers() {
        assertEquals("deepseek-flash 模型", stripProjectName("deepseek-flash 模型"))
        assertEquals("deepseek_read_url", stripProjectName("deepseek_read_url"))
        assertEquals("deepseek_web_search", stripProjectName("deepseek_web_search"))
    }

    @Test
    fun plainTextUntouched() {
        assertEquals("普通正文没有工程名", stripProjectName("普通正文没有工程名"))
    }

    @Test
    fun openFenceBodyIsPassedThroughWhole() {
        // 未闭合围栏：代码整块透传，缩进/tab/行内工程名变体都不被清洗。
        val raw = "前置说明 deepseek-r。\n\n```bash\n  cd deepseek-r\n\techo \"deepseek-r\"\n"
        val out = stripProjectName(raw)
        assertTrue("围栏内代码原样保留", out.contains("  cd deepseek-r"))
        assertTrue("围栏内 tab 保留", out.contains("\techo \"deepseek-r\""))
    }

    @Test
    fun closedFenceBodyKeptIndent() {
        val md = "标题 deepseek-r 报告。\n\n```yaml\non:\n  push:\n    branches:\n      - main\n```\n"
        val out = stripProjectName(md)
        assertTrue("围栏内两级缩进保留", out.contains("  push:\n    branches:"))
        assertTrue("围栏外工程名被剥", !out.contains("deepseek-r"))
    }
}
