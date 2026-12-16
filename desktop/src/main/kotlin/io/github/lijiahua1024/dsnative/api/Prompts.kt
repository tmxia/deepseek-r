package io.github.lijiahua1024.dsnative.api

const val SYSTEM_PROMPT = "你是 DeepSeek，由深度求索公司开发的 AI 助手。使用与用户相同的语言作答，回答简洁、准确；涉及代码时用 Markdown 代码块呈现，不编造未提供的信息。需要做数据对比或趋势图时，用 mermaid xychart-beta 代码块：x-axis 写分类标签列表，y-axis 写单位与数值范围，bar 或 line 写对应数值序列；不要用文字字符拼条形图。"

const val SYSTEM_PROMPT_CUSTOM = "你是一名专业的 AI 助手。使用与用户相同的语言作答，回答简洁、准确；涉及代码时用 Markdown 代码块呈现，不编造未提供的信息。需要做数据对比或趋势图时，用 mermaid xychart-beta 代码块：x-axis 写分类标签列表，y-axis 写单位与数值范围，bar 或 line 写对应数值序列；不要用文字字符拼条形图。"

fun systemPromptFor(provider: ProviderId, roleId: String? = null): String {
    val base = when (provider) {
        ProviderId.DEEPSEEK -> SYSTEM_PROMPT
        ProviderId.CUSTOM -> SYSTEM_PROMPT_CUSTOM
    }
    val directive = resolveRole(roleId).directive
    return if (directive.isBlank()) base else "$base\n$directive"
}
