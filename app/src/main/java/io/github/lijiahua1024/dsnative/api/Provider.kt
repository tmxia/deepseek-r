package io.github.lijiahua1024.dsnative.api

/**
 * 对话通道。
 *
 * [DEEPSEEK]：内置 DeepSeek 官方模型，端点走官方默认；
 * [CUSTOM]：用户在设置里手填接口地址与模型名的通道。
 */
enum class ProviderId { DEEPSEEK, CUSTOM }

/**
 * 一个内置 DeepSeek 官方模型条目。
 *
 * @property id 内部选择 key。
 * @property labelKey 展示文案 key，经 Strings.get 取。
 * @property modelId 请求体 model 参数使用的模型名。
 */
data class BuiltinModel(
    val id: String,
    val labelKey: String,
    val modelId: String,
)

/**
 * 内置 DeepSeek 官方模型清单。模型名以 DeepSeek 开放平台 Anthropic 接口为准：
 * - [MODEL]（deepseek-flash）：V4.1 Flash，原生多模态，默认；
 * - `deepseek-v4-pro`：V4 Pro，深度思考。
 *
 * 旧名 `deepseek-chat` / `deepseek-reasoner` 已弃用，过渡名 `deepseek-v4-flash`
 * 仅兼容路由到 flash，均不单列。其它厂商（Gemini / OpenAI / OpenRouter / 百炼）
 * 本期不内置。
 */
val BUILTIN_MODELS: List<BuiltinModel> = listOf(
    BuiltinModel("flash", "modelFlash", MODEL),
    BuiltinModel("pro", "modelPro", "deepseek-v4-pro"),
)

fun builtinModel(id: String): BuiltinModel? = BUILTIN_MODELS.firstOrNull { it.id == id }

/** 按请求体里的模型名反查内置条目；未命中返回 null（视为自定义模型）。 */
fun builtinModelByModelId(modelId: String): BuiltinModel? =
    BUILTIN_MODELS.firstOrNull { it.modelId == modelId }
