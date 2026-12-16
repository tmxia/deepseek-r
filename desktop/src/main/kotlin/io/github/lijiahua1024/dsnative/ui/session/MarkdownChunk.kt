package io.github.lijiahua1024.dsnative.ui.session

private const val CHUNK_TARGET_CHARS = 4000

private fun singleOpenFenceChunk(text: String): String? {
    if (text.isEmpty()) return null
    val nl = text.indexOf('\n')
    val first = if (nl < 0) text else text.substring(0, nl)
    val trimmed = first.trimStart()
    if (!trimmed.startsWith("```") && !trimmed.startsWith("~~~")) return null
    if (nl < 0) return text
    if (hasAnotherFenceLine(text, nl + 1)) return null
    return text
}

// 从 from（某行行首）起扫描，是否还存在行首围栏标记行；字符级跳过前导空格/tab 后判三连字符。
private fun hasAnotherFenceLine(text: String, from: Int): Boolean {
    var i = from
    val n = text.length
    while (i < n) {
        var j = i
        while (j < n && (text[j] == ' ' || text[j] == '\t')) j++
        if (j + 2 < n &&
            ((text[j] == '`' && text[j + 1] == '`' && text[j + 2] == '`') ||
                (text[j] == '~' && text[j + 1] == '~' && text[j + 2] == '~'))
        ) return true
        while (i < n && text[i] != '\n') i++
        if (i < n) i++
    }
    return false
}

internal fun chunkMarkdownText(text: String, maxChars: Int = CHUNK_TARGET_CHARS): List<String> {
    if (text.length <= maxChars) return listOf(text)
    // 整片就是一道未闭合围栏（首行围栏、其余行无第二道围栏标记）：代码整体保留在同一段，
    // 不在围栏内部下刀。流式开放代码尾片走此快路径，跳过逐行 trimStart / 表格状态扫描与
    // StringBuilder 逐行搬运；识别不到单一开放围栏时回退下方逐行切段，边界与口径不变。
    singleOpenFenceChunk(text)?.let { return listOf(it.trim('\n')) }
    val out = ArrayList<String>()
    val sb = StringBuilder()
    // 当前开启围栏的标记字符（` 或 ~）；null 表示不在围栏内。
    // 代码围栏是不可分割单元：整体保留在同一段内，不在围栏内部下刀切成多张代码卡片，
    // 也不设超长兜底放开——超长代码由代码块自身折叠 / 展开处理。
    var openFenceCh: Char? = null
    // 表格连续行整体视为不可切分单元：若在表格中部切断，后一块缺表头/分隔行，
    // 单独解析不会被识别为表格，整段退化成裸露 | 竖线的普通段落。
    var inTable = false
    // 用 lineSequence 惰性逐行，避免长正文每帧 split('\n') 一次性建成整份行列表数组。
    for (line in text.lineSequence()) {
        val trimmed = line.trimStart()
        val fenceCh = when {
            trimmed.startsWith("```") -> '`'
            trimmed.startsWith("~~~") -> '~'
            else -> null
        }
        if (fenceCh != null) {
            openFenceCh = if (openFenceCh == null) fenceCh else null
        }
        val isTableLine = trimmed.startsWith("|")
        if (isTableLine) inTable = true
        else if (line.isNotBlank()) inTable = false
        sb.append(line).append('\n')
        // 表格仅在膨胀到阈值 3 倍这种极端情况才兜底放开；代码围栏任何情况下都不在内部下刀。
        val tableOverflow = inTable && sb.length >= maxChars * 3
        if (sb.length >= maxChars && fenceCh == null &&
            openFenceCh == null &&
            (!inTable || tableOverflow)) {
            val piece = sb.toString().trim('\n')
            if (piece.isNotEmpty()) out.add(piece)
            sb.setLength(0)
            inTable = false
        }
    }
    val rest = sb.toString().trim('\n')
    if (rest.isNotEmpty()) out.add(rest)
    return out.ifEmpty { listOf(text) }
}
