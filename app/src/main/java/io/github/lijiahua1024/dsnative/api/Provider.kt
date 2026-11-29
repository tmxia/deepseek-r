package io.github.lijiahua1024.dsnative.api

/**
 * 对话服务商。
 *
 * [DEEPSEEK]：内置官方预设，端点/模型回落构建期默认；
 * [CUSTOM]：用户在设置里手填接口地址与模型名的通道。
 */
enum class ProviderId { DEEPSEEK, CUSTOM }

/**
 * 一个可选服务商的静态描述。
 *
 * @property baseUrl 内置服务地址；null 表示跟随 [ApiOrigin] 官方默认。
 * @property defaultModel 该服务商的默认模型 ID。
 * @property labelKey 展示文案 key，经 Strings.get 取。
 */
data class ProviderDef(
    val id: ProviderId,
    val labelKey: String,
    val baseUrl: String?,
    val defaultModel: String,
)

/**
 * 内置可选服务商表。本期仅 [ProviderId.DEEPSEEK] 为内置厂商，
 * [ProviderId.CUSTOM] 为手填通道；表结构预留后续接入其它官方兼容端点。
 */
val BUILTIN_PROVIDERS: List<ProviderDef> = listOf(
    ProviderDef(ProviderId.DEEPSEEK, "settingsProviderDeepseek", null, MODEL),
    ProviderDef(ProviderId.CUSTOM, "settingsProviderCustom", "", MODEL),
)

fun providerDef(id: ProviderId): ProviderDef =
    BUILTIN_PROVIDERS.first { it.id == id }
