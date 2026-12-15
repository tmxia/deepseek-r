package io.github.lijiahua1024.dsnative.api







enum class ProviderId { DEEPSEEK, CUSTOM }








data class BuiltinModel(
    val id: String,
    val labelKey: String,
    val modelId: String,
)










val BUILTIN_MODELS: List<BuiltinModel> = listOf(
    BuiltinModel("flash", "modelFlash", MODEL),
    BuiltinModel("pro", "modelPro", "deepseek-v4-pro"),
)

fun builtinModel(id: String): BuiltinModel? = BUILTIN_MODELS.firstOrNull { it.id == id }


fun builtinModelByModelId(modelId: String): BuiltinModel? =
    BUILTIN_MODELS.firstOrNull { it.modelId == modelId }
