package io.github.lijiahua1024.dsnative.data

/**
 * 会话内任务约束留存：从近期用户消息中抽取明确的指令/限制句，拼进系统提示。
 *
 * 仅作用于当前会话、不持久化。早期轮次的约束仍交由历史摘要保留，这里只取近期轮次，
 * 避免与摘要「目标与约束」形成双份。
 */

const val DIRECTIVE_SCAN_ROUNDS = 8
const val DIRECTIVE_MAX_ITEMS = 6
const val DIRECTIVE_MAX_TOTAL_CHARS = 400
private const val DIRECTIVE_MAX_LINE_CHARS = 120

private val DIRECTIVE = Regex(
    "只(?:允许|能|读|审查|检查|改|准)|仅|不要|不得|禁止|必须|务必|不许|先别|先不|无需|未经|" +
        "以.+为准|验收|限定|要求|改为|更正|取消|别用|不要用|" +
        "\\b(?:only|never|must|do not|don't|required|instead)\\b",
    RegexOption.IGNORE_CASE,
)

private val GREETING = Regex(
    "^(?:你好|您好|嗨|在吗|好的?|收到|谢谢|hi|hello|hey|thanks)[。！!？?\\s]*$",
    RegexOption.IGNORE_CASE,
)

private val SENTENCE_SPLIT = Regex("[。！？!?\\n；;]+")
private val LIST_PREFIX = Regex("^\\d+[.、)]\\s*")

private fun cleanLine(raw: String): String {
    var line = raw.trim().trimStart('-', '·', '•').trim()
    line = LIST_PREFIX.replace(line, "")
    return line.trim()
}

private fun fitsDirective(line: String): Boolean {
    if (line.length < 2 || line.length > DIRECTIVE_MAX_LINE_CHARS * 2) return false
    if (GREETING.matches(line)) return false
    return DIRECTIVE.containsMatchIn(line)
}

private fun truncateLine(line: String): String {
    if (line.length <= DIRECTIVE_MAX_LINE_CHARS) return line
    return line.substring(0, DIRECTIVE_MAX_LINE_CHARS - 1) + "…"
}

/** 从历史消息的近期轮次抽取约束句；重复或被更正的表述以最近一次为准。 */
fun extractDirectives(
    history: List<Message>,
    scanRounds: Int = DIRECTIVE_SCAN_ROUNDS,
    limit: Int = DIRECTIVE_MAX_ITEMS,
): List<String> {
    val recent = history.filterIsInstance<Message.User>().takeLast(scanRounds)
    // 从近到远收集；去重时保留最近一次表述。
    val seen = LinkedHashSet<String>()
    val collected = ArrayList<String>()
    for (message in recent.asReversed()) {
        for (raw in SENTENCE_SPLIT.split(message.content)) {
            val line = cleanLine(raw)
            if (!fitsDirective(line)) continue
            if (!seen.add(line)) continue
            collected.add(line)
        }
    }
    // collected 为近→远，反转为远→近展示，再取最近 limit 条。
    return collected.asReversed().takeLast(limit).map(::truncateLine)
}

/** 把约束句拼成系统提示片段；无可用约束时返回空串。 */
fun buildDirectivePrompt(directives: List<String>): String {
    if (directives.isEmpty()) return ""
    val lines = buildList {
        var total = 0
        for (item in directives) {
            val line = "- $item"
            if (total + line.length > DIRECTIVE_MAX_TOTAL_CHARS) break
            add(line)
            total += line.length
        }
    }
    if (lines.isEmpty()) return ""
    return "【本轮任务约束】以下是本次对话中用户明确提出的要求，回答时持续遵守：\n" +
        lines.joinToString("\n")
}
