package io.github.lijiahua1024.dsnative.data

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import io.github.lijiahua1024.dsnative.api.ApiBase
import io.github.lijiahua1024.dsnative.api.MODEL
import io.github.lijiahua1024.dsnative.api.ProviderId

enum class ThemePreference { LIGHT, DARK, SYSTEM }
enum class LocalePreference { SYSTEM, ZH_CN, EN_US }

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

/**
 * App settings backed by SharedPreferences "settings".
 * Keys mirror src/services/settings.ts of the WebView reference.
 */
class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val apiKeyStore = ApiKeyStore(context)

    private val _apiKey = MutableStateFlow(apiKeyStore.read())
    val apiKey: StateFlow<String?> = _apiKey

    private val _themePreference = MutableStateFlow(
        when (prefs.getString("theme-preference", null)) {
            "light" -> ThemePreference.LIGHT
            "dark" -> ThemePreference.DARK
            else -> ThemePreference.SYSTEM
        }
    )
    val themePreference: StateFlow<ThemePreference> = _themePreference

    private val _localePreference = MutableStateFlow(
        when (prefs.getString("locale", null)) {
            "zh-CN" -> LocalePreference.ZH_CN
            "en-US" -> LocalePreference.EN_US
            else -> LocalePreference.SYSTEM
        }
    )
    val localePreference: StateFlow<LocalePreference> = _localePreference

    private val _thinking = MutableStateFlow(prefs.getBoolean("thinking", false))
    val thinking: StateFlow<Boolean> = _thinking

    /** Android 默认开（参照物 android 分支默认 'true'） */
    private val _search = MutableStateFlow(prefs.getBoolean("search", true))
    val search: StateFlow<Boolean> = _search

    private val _autoRead = MutableStateFlow(prefs.getBoolean("auto-read", false))
    val autoRead: StateFlow<Boolean> = _autoRead

    /** null = 跟随系统 */
    private val _fontSize = MutableStateFlow(readFontSize())
    val fontSize: StateFlow<Int?> = _fontSize

    private val _foldThinking = MutableStateFlow(prefs.getBoolean("fold-thinking", true))
    val foldThinking: StateFlow<Boolean> = _foldThinking

    private val _pinnedSessions = MutableStateFlow(readPinned())
    val pinnedSessions: StateFlow<List<String>> = _pinnedSessions

    private val _ttsVoice = MutableStateFlow(prefs.getString("tts-voice", "stella") ?: "stella")
    val ttsVoice: StateFlow<String> = _ttsVoice

    private val _siderCollapsed = MutableStateFlow(prefs.getBoolean("sider-collapsed", false))
    val siderCollapsed: StateFlow<Boolean> = _siderCollapsed

    private val _accountProfile = MutableStateFlow(readAccountProfile())
    val accountProfile: StateFlow<AccountProfile> = _accountProfile

    /** 调试模式：默认关闭，长按版本信息唤起；开启后核心模块函数日志进入调试缓冲。 */
    private val _debugMode = MutableStateFlow(prefs.getBoolean("debug-mode", false))
    val debugMode: StateFlow<Boolean> = _debugMode

    /** SSE 空闲超时（秒）：长时间 reasoning 不会被总时长硬切；阈值可配，默认 300s，范围 30–600s。 */
    private val _idleTimeoutSec = MutableStateFlow(readIdleTimeoutSec())
    val idleTimeoutSec: StateFlow<Int> = _idleTimeoutSec

    /** 模型 ID；空串回落内置默认 [MODEL]。仅在自定义服务商下手动填写。 */
    private val _modelName = MutableStateFlow(prefs.getString("model-name", "") ?: "")
    val modelName: StateFlow<String> = _modelName

    /** 自定义接口地址（scheme://host[:port]）；空串走官方默认。仅自定义服务商生效。 */
    private val _customOrigin = MutableStateFlow(prefs.getString("custom-origin", "") ?: "")
    val customOrigin: StateFlow<String> = _customOrigin

    /**
     * 当前服务商。旧版本无该标记时做迁移：已填自定义端点视为自定义，否则官方默认。
     */
    private val _providerId = MutableStateFlow(readProvider())
    val providerId: StateFlow<ProviderId> = _providerId

    /** 当前生效模型：自定义服务商用手填模型（空回落默认），官方服务商固定默认模型。 */
    val currentModel: String
        get() = if (_providerId.value == ProviderId.CUSTOM) _modelName.value.ifBlank { MODEL } else MODEL

    init {
        // 启动时按服务商注入 API 层；官方预设回落 ApiOrigin，自定义用已存端点。
        ApiBase.setCustomOrigin(if (_providerId.value == ProviderId.CUSTOM) _customOrigin.value else null)
    }

    private fun readAccountProfile(): AccountProfile = try {
        val raw = prefs.getString("account-profile", null) ?: return AccountProfile()
        val obj = org.json.JSONObject(raw)
        normalizeAccountProfile(
            AccountProfile(
                username = obj.optString("username", ""),
                avatarDataUrl = obj.optString("avatar", "").takeIf { it.isNotEmpty() },
            )
        )
    } catch (_: Exception) {
        AccountProfile()
    }

    private fun readPinned(): List<String> = try {
        val array = JSONArray(prefs.getString("pinned-sessions", "[]") ?: "[]")
        (0 until array.length()).mapNotNull { array.optString(it).takeIf(String::isNotEmpty) }
    } catch (e: Exception) {
        emptyList()
    }

    private fun readFontSize(): Int? {
        if (!prefs.contains("font-size")) return null
        return try {
            val s = prefs.getString("font-size", null) ?: return null
            if (s == "system") null else s.toIntOrNull()?.coerceIn(0, 6)
        } catch (_: ClassCastException) {
            prefs.getInt("font-size", -1).takeIf { it >= 0 }?.coerceIn(0, 6)
        }
    }

    private fun readIdleTimeoutSec(): Int =
        prefs.getInt("idle-timeout-sec", 300).coerceIn(30, 600)

    /** 旧版本迁移：无 provider 标记时，已填自定义端点归为自定义，否则官方预设。 */
    private fun readProvider(): ProviderId {
        return when (prefs.getString("provider-id", null)) {
            "custom" -> ProviderId.CUSTOM
            "deepseek" -> ProviderId.DEEPSEEK
            else -> if (!(prefs.getString("custom-origin", "") ?: "").isBlank())
                ProviderId.CUSTOM else ProviderId.DEEPSEEK
        }
    }

    fun setApiKey(value: String?): Boolean {
        if (!apiKeyStore.write(value)) return false
        _apiKey.value = value
        return true
    }

    fun setThemePreference(value: ThemePreference) {
        prefs.edit {
            putString(
                "theme-preference",
                when (value) {
                    ThemePreference.LIGHT -> "light"
                    ThemePreference.DARK -> "dark"
                    ThemePreference.SYSTEM -> null
                }
            )
        }
        _themePreference.value = value
    }

    fun setLocalePreference(value: LocalePreference) {
        prefs.edit {
            putString(
                "locale",
                when (value) {
                    LocalePreference.ZH_CN -> "zh-CN"
                    LocalePreference.EN_US -> "en-US"
                    LocalePreference.SYSTEM -> null
                }
            )
        }
        _localePreference.value = value
    }

    fun setThinking(value: Boolean) {
        prefs.edit { putBoolean("thinking", value) }
        _thinking.value = value
    }

    fun setSearch(value: Boolean) {
        prefs.edit { putBoolean("search", value) }
        _search.value = value
    }

    fun setAutoRead(value: Boolean) {
        prefs.edit { putBoolean("auto-read", value) }
        _autoRead.value = value
    }

    fun setFontSize(value: Int?) {
        prefs.edit {
            if (value == null) putString("font-size", "system") else putInt("font-size", value)
        }
        _fontSize.value = value
    }

    fun setFoldThinking(value: Boolean) {
        prefs.edit { putBoolean("fold-thinking", value) }
        _foldThinking.value = value
    }

    fun setTtsVoice(value: String) {
        prefs.edit { putString("tts-voice", value) }
        _ttsVoice.value = value
    }

    fun setPinnedSessions(value: List<String>) {
        prefs.edit { putString("pinned-sessions", JSONArray(value).toString()) }
        _pinnedSessions.value = value
    }

    fun setSiderCollapsed(value: Boolean) {
        prefs.edit { putBoolean("sider-collapsed", value) }
        _siderCollapsed.value = value
    }

    fun setDebugMode(value: Boolean) {
        prefs.edit { putBoolean("debug-mode", value) }
        _debugMode.value = value
    }

    fun setIdleTimeoutSec(value: Int) {
        val clamped = value.coerceIn(30, 600)
        prefs.edit { putInt("idle-timeout-sec", clamped) }
        _idleTimeoutSec.value = clamped
    }

    fun setModelName(value: String) {
        val cleaned = value.trim()
        prefs.edit { putString("model-name", cleaned) }
        _modelName.value = cleaned
    }

    fun setCustomOrigin(value: String) {
        val cleaned = value.trim()
        prefs.edit { putString("custom-origin", cleaned) }
        _customOrigin.value = cleaned
        ApiBase.setCustomOrigin(cleaned)
    }

    /**
     * 切换服务商。切回官方预设时清空手填端点与模型，回落内置默认；
     * 切到自定义仅切换标记，保留已存端点/模型供继续编辑。
     */
    fun setProvider(id: ProviderId) {
        prefs.edit { putString("provider-id", id.name.lowercase()) }
        _providerId.value = id
        if (id == ProviderId.DEEPSEEK) {
            prefs.edit {
                remove("model-name")
                remove("custom-origin")
            }
            _modelName.value = ""
            _customOrigin.value = ""
            ApiBase.setCustomOrigin(null)
        } else {
            ApiBase.setCustomOrigin(_customOrigin.value)
        }
    }

    fun setAccountProfile(profile: AccountProfile): Boolean {
        val clean = normalizeAccountProfile(profile)
        val encoded = if (clean.username.isEmpty() && clean.avatarDataUrl == null) {
            null
        } else {
            org.json.JSONObject().apply {
                put("username", clean.username)
                if (clean.avatarDataUrl != null) put("avatar", clean.avatarDataUrl)
            }.toString()
        }
        val ok = prefs.edit().apply {
            if (encoded == null) remove("account-profile") else putString("account-profile", encoded)
        }.commit()
        if (ok) _accountProfile.value = clean
        return ok
    }
}
