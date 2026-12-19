package io.github.tmxia.deepseekr.data

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import io.github.tmxia.deepseekr.api.ApiBase
import io.github.tmxia.deepseekr.api.MODEL
import io.github.tmxia.deepseekr.api.ProviderId
import io.github.tmxia.deepseekr.api.builtinModel
import io.github.tmxia.deepseekr.api.GENERAL_ROLE_ID
import io.github.tmxia.deepseekr.api.isKnownRoleId
import io.github.tmxia.deepseekr.shared.platform.KVStore
import io.github.tmxia.deepseekr.shared.platform.Platform
import io.github.tmxia.deepseekr.shared.platform.SecureStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

private const val MAX_USERNAME_LENGTH = 40
private val AVATAR_DATA_URL_RE = Regex("^data:image/(webp|png|jpeg);base64,[A-Za-z0-9+/=\\s]+$")

@Immutable
data class AccountProfile(
    val username: String = "",
    val avatarDataUrl: String? = null,
)

fun normalizeAccountProfile(profile: AccountProfile): AccountProfile = AccountProfile(
    username = profile.username.trim().take(MAX_USERNAME_LENGTH),
    avatarDataUrl = profile.avatarDataUrl?.trim()?.takeIf { AVATAR_DATA_URL_RE.matches(it) },
)

@Stable
class SettingsStore() {
    private val kv: KVStore = Platform.kvStore("settings")
    private val secure: SecureStore = Platform.secureStore()

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val _apiKey = MutableStateFlow(secure.read())
    val apiKey: StateFlow<String?> = _apiKey

    private val _themePreference = MutableStateFlow(
        when (kv.getString("theme-preference", null)) {
            "light" -> ThemePreference.LIGHT
            "dark" -> ThemePreference.DARK
            else -> ThemePreference.SYSTEM
        }
    )
    val themePreference: StateFlow<ThemePreference> = _themePreference

    private val _localePreference = MutableStateFlow(
        when (kv.getString("locale", null)) {
            "zh-CN" -> LocalePreference.ZH_CN
            "en-US" -> LocalePreference.EN_US
            else -> LocalePreference.SYSTEM
        }
    )
    val localePreference: StateFlow<LocalePreference> = _localePreference

    private val _thinking = MutableStateFlow(kv.getBoolean("thinking", false))
    val thinking: StateFlow<Boolean> = _thinking

    private val _search = MutableStateFlow(kv.getBoolean("search", true))
    val search: StateFlow<Boolean> = _search

    private val _autoRead = MutableStateFlow(kv.getBoolean("auto-read", false))
    val autoRead: StateFlow<Boolean> = _autoRead

    private val _fontSize = MutableStateFlow(readFontSize())
    val fontSize: StateFlow<Int?> = _fontSize

    private val _fontFamily = MutableStateFlow(
        if (kv.getString("font-family", null) == "ios") FontFamilyPreference.IOS
        else FontFamilyPreference.SYSTEM
    )
    val fontFamily: StateFlow<FontFamilyPreference> = _fontFamily

    private val _foldThinking = MutableStateFlow(kv.getBoolean("fold-thinking", true))
    val foldThinking: StateFlow<Boolean> = _foldThinking

    // 会话历史节点树（分支导航面板）。桌面端默认开启，移动端默认关闭；两端在各自 SettingsStore 内取不同默认值。
    private val _historyTree = MutableStateFlow(kv.getBoolean("history-tree", true))
    val historyTree: StateFlow<Boolean> = _historyTree

    // 搜索结果正文的引用编号（灰色上标角标）。默认开启；关闭后正文不注入 [citation:N] 标记。
    private val _showCitations = MutableStateFlow(kv.getBoolean("show-citations", true))
    val showCitations: StateFlow<Boolean> = _showCitations

    private val _pinnedSessions = MutableStateFlow(readStringList("pinned-sessions"))
    val pinnedSessions: StateFlow<List<String>> = _pinnedSessions

    private val _sessionOrder = MutableStateFlow(readStringList("session-order"))
    val sessionOrder: StateFlow<List<String>> = _sessionOrder

    private val _ttsVoice = MutableStateFlow(kv.getString("tts-voice", "stella") ?: "stella")
    val ttsVoice: StateFlow<String> = _ttsVoice

    private val _siderCollapsed = MutableStateFlow(kv.getBoolean("sider-collapsed", false))
    val siderCollapsed: StateFlow<Boolean> = _siderCollapsed

    private val _accountProfile = MutableStateFlow(readAccountProfile())
    val accountProfile: StateFlow<AccountProfile> = _accountProfile

    private val _debugMode = MutableStateFlow(kv.getBoolean("debug-mode", false))
    val debugMode: StateFlow<Boolean> = _debugMode

    // 桌面端托盘常驻：开启后关闭按钮隐藏到托盘；关闭后关窗即退出。仅 Windows 托盘可用。
    private val _trayEnabled = MutableStateFlow(kv.getBoolean("tray-enabled", true))
    val trayEnabled: StateFlow<Boolean> = _trayEnabled

    private val _idleTimeoutSec = MutableStateFlow(readIdleTimeoutSec())
    val idleTimeoutSec: StateFlow<Int> = _idleTimeoutSec

    private val _modelName = MutableStateFlow(kv.getString("model-name", "") ?: "")
    val modelName: StateFlow<String> = _modelName

    private val _customOrigin = MutableStateFlow(kv.getString("custom-origin", "") ?: "")
    val customOrigin: StateFlow<String> = _customOrigin

    private val _providerId = MutableStateFlow(readProvider())
    val providerId: StateFlow<ProviderId> = _providerId

    private val _defaultRoleId = MutableStateFlow(readDefaultRoleId())
    val defaultRoleId: StateFlow<String> = _defaultRoleId

    private val _safetyLevel = MutableStateFlow(
        if (kv.getString("safety-level", "low") == "high") "high" else "low"
    )
    val safetyLevel: StateFlow<String> = _safetyLevel

    val currentModel: String get() = _modelName.value.ifBlank { MODEL }

    init {
        ApiBase.setCustomOrigin(if (_providerId.value == ProviderId.CUSTOM) _customOrigin.value else null)
    }

    private fun readAccountProfile(): AccountProfile = try {
        val raw = kv.getString("account-profile", null) ?: return AccountProfile()
        val obj = json.parseToJsonElement(raw.trim()) as? JsonObject ?: return AccountProfile()
        normalizeAccountProfile(
            AccountProfile(
                username = obj["username"]?.jsonPrimitive?.contentOrNull ?: "",
                avatarDataUrl = obj["avatar"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotEmpty() },
            )
        )
    } catch (_: Exception) {
        AccountProfile()
    }

    private fun readStringList(key: String): List<String> = try {
        val arr = json.parseToJsonElement(kv.getString(key, "[]") ?: "[]") as? JsonArray
        arr?.mapNotNull { it.jsonPrimitive.contentOrNull?.takeIf(String::isNotEmpty) } ?: emptyList()
    } catch (_: Exception) {
        emptyList()
    }

    private fun readFontSize(): Int? {
        val s = kv.getString("font-size", null) ?: return null
        if (s == "system") return null
        return s.toIntOrNull()?.coerceIn(0, 6)
    }

    private fun readIdleTimeoutSec(): Int =
        kv.getInt("idle-timeout-sec", 300).coerceIn(30, 600)

    private fun readProvider(): ProviderId {
        return when (kv.getString("provider-id", null)) {
            "custom" -> ProviderId.CUSTOM
            "deepseek" -> ProviderId.DEEPSEEK
            else -> if (!(kv.getString("custom-origin", "") ?: "").isBlank())
                ProviderId.CUSTOM else ProviderId.DEEPSEEK
        }
    }

    private fun readDefaultRoleId(): String {
        val stored = kv.getString("default-role-id", GENERAL_ROLE_ID) ?: GENERAL_ROLE_ID
        return if (isKnownRoleId(stored)) stored else GENERAL_ROLE_ID
    }

    fun setApiKey(value: String?): Boolean {
        if (!secure.write(value)) return false
        _apiKey.value = value
        return true
    }

    fun setThemePreference(value: ThemePreference) {
        val stored = when (value) {
            ThemePreference.LIGHT -> "light"
            ThemePreference.DARK -> "dark"
            ThemePreference.SYSTEM -> null
        }
        if (stored == null) kv.remove("theme-preference") else kv.putString("theme-preference", stored)
        _themePreference.value = value
    }

    fun setLocalePreference(value: LocalePreference) {
        val stored = when (value) {
            LocalePreference.ZH_CN -> "zh-CN"
            LocalePreference.EN_US -> "en-US"
            LocalePreference.SYSTEM -> null
        }
        if (stored == null) kv.remove("locale") else kv.putString("locale", stored)
        _localePreference.value = value
    }

    fun setThinking(value: Boolean) {
        kv.putBoolean("thinking", value)
        _thinking.value = value
    }

    fun setSearch(value: Boolean) {
        kv.putBoolean("search", value)
        _search.value = value
    }

    fun setAutoRead(value: Boolean) {
        kv.putBoolean("auto-read", value)
        _autoRead.value = value
    }

    fun setFontSize(value: Int?) {
        if (value == null) kv.putString("font-size", "system") else kv.putInt("font-size", value)
        _fontSize.value = value
    }

    fun setFontFamily(value: FontFamilyPreference) {
        kv.putString("font-family", if (value == FontFamilyPreference.IOS) "ios" else "system")
        _fontFamily.value = value
    }

    fun setFoldThinking(value: Boolean) {
        kv.putBoolean("fold-thinking", value)
        _foldThinking.value = value
    }

    fun setHistoryTree(value: Boolean) {
        kv.putBoolean("history-tree", value)
        _historyTree.value = value
    }

    fun setShowCitations(value: Boolean) {
        kv.putBoolean("show-citations", value)
        _showCitations.value = value
    }

    fun setTtsVoice(value: String) {
        kv.putString("tts-voice", value)
        _ttsVoice.value = value
    }

    fun setPinnedSessions(value: List<String>) {
        kv.putString("pinned-sessions", json.encodeToString(JsonArray.serializer(), JsonArray(value.map { JsonPrimitive(it) })))
        _pinnedSessions.value = value
    }

    fun setSessionOrder(value: List<String>) {
        kv.putString("session-order", json.encodeToString(JsonArray.serializer(), JsonArray(value.map { JsonPrimitive(it) })))
        _sessionOrder.value = value
    }

    fun setSiderCollapsed(value: Boolean) {
        kv.putBoolean("sider-collapsed", value)
        _siderCollapsed.value = value
    }

    fun setDebugMode(value: Boolean) {
        kv.putBoolean("debug-mode", value)
        _debugMode.value = value
    }

    fun setTrayEnabled(value: Boolean) {
        kv.putBoolean("tray-enabled", value)
        _trayEnabled.value = value
    }

    fun setIdleTimeoutSec(value: Int) {
        val clamped = value.coerceIn(30, 600)
        kv.putInt("idle-timeout-sec", clamped)
        _idleTimeoutSec.value = clamped
    }

    fun setModelName(value: String) {
        val cleaned = value.trim()
        kv.putString("model-name", cleaned)
        _modelName.value = cleaned
    }

    fun setDefaultRoleId(id: String) {
        val safe = if (isKnownRoleId(id)) id else GENERAL_ROLE_ID
        kv.putString("default-role-id", safe)
        _defaultRoleId.value = safe
    }

    fun setSafetyLevel(level: String) {
        val safe = if (level == "high") "high" else "low"
        kv.putString("safety-level", safe)
        _safetyLevel.value = safe
    }

    fun setCustomOrigin(value: String) {
        val cleaned = value.trim()

        val channel = if (cleaned.isEmpty()) ProviderId.DEEPSEEK else ProviderId.CUSTOM
        kv.putString("custom-origin", cleaned)
        kv.putString("provider-id", channel.name.lowercase())
        _customOrigin.value = cleaned
        _providerId.value = channel
        ApiBase.setCustomOrigin(cleaned)
    }

    fun selectBuiltinModel(id: String) {
        val def = builtinModel(id) ?: return

        val modelId = if (def.modelId == MODEL) "" else def.modelId
        kv.putString("provider-id", ProviderId.DEEPSEEK.name.lowercase())
        kv.putString("model-name", modelId)
        kv.remove("custom-origin")
        _providerId.value = ProviderId.DEEPSEEK
        _modelName.value = modelId
        _customOrigin.value = ""
        ApiBase.setCustomOrigin(null)
    }

    fun selectCustom() {
        kv.putString("provider-id", ProviderId.CUSTOM.name.lowercase())
        _providerId.value = ProviderId.CUSTOM
        ApiBase.setCustomOrigin(_customOrigin.value)
    }

    fun setAccountProfile(profile: AccountProfile): Boolean {
        val clean = normalizeAccountProfile(profile)
        val encoded = if (clean.username.isEmpty() && clean.avatarDataUrl == null) {
            null
        } else {
            buildJsonObject {
                put("username", JsonPrimitive(clean.username))
                if (clean.avatarDataUrl != null) put("avatar", JsonPrimitive(clean.avatarDataUrl))
            }.toString()
        }
        val ok = if (encoded == null) {
            kv.remove("account-profile")
            true
        } else {
            kv.putString("account-profile", encoded)
            true
        }
        if (ok) _accountProfile.value = clean
        return ok
    }
}
