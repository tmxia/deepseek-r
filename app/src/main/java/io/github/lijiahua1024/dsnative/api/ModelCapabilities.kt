package io.github.lijiahua1024.dsnative.api

/**
 * 模型能力注册表：按模型名声明是否支持视觉/工具，以及上下文窗口与最大输出。
 *
 * 内置模型名可能带日期后缀（如 deepseek-v4-pro-0813、deepseek-flash-1017），
 * 匹配时按关键词归一化；未识别的自定义模型采用保守默认（不主动关闭能力，避免误拦）。
 */
data class ModelCapabilities(
    val supportsVision: Boolean,
    val supportsTools: Boolean,
    val contextWindowTokens: Int,
    val maxOutputTokens: Int,
)

private val DEFAULT_CAPABILITIES = ModelCapabilities(
    supportsVision = true,
    supportsTools = true,
    contextWindowTokens = MODEL_WINDOW_TOKENS,
    maxOutputTokens = MAX_OUTPUT_TOKENS,
)

private val FLASH_CAPABILITIES = DEFAULT_CAPABILITIES.copy(supportsVision = true)
private val PRO_CAPABILITIES = DEFAULT_CAPABILITIES.copy(supportsVision = false)

private fun normalizeModelId(modelId: String?): String =
    modelId?.trim()?.lowercase()?.replace('_', '-') ?: ""

fun modelCapabilities(modelId: String?): ModelCapabilities {
    val id = normalizeModelId(modelId)
    if (id.isEmpty()) return DEFAULT_CAPABILITIES
    // pro 判定优先：名称同时含 pro/flash 时以 pro 为准。
    return when {
        id.contains("pro") -> PRO_CAPABILITIES
        id.contains("flash") -> FLASH_CAPABILITIES
        else -> DEFAULT_CAPABILITIES
    }
}

fun modelSupportsVision(modelId: String?): Boolean = modelCapabilities(modelId).supportsVision
