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
import io.github.lijiahua1024.dsnative.api.builtinModel
import io.github.lijiahua1024.dsnative.api.GENERAL_ROLE_ID
import io.github.lijiahua1024.dsnative.api.isKnownRoleId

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

    
    private val _search = MutableStateFlow(prefs.getBoolean("search", true))
    val search: StateFlow<Boolean> = _search

    private val _autoRead = MutableStateFlow(prefs.getBoolean("auto-read", false))
    val autoRead: StateFlow<Boolean> = _autoRead

    
    private val _fontSize = MutableStateFlow(readFontSize())
    val fontSize: StateFlow<Int?> = _fontSize

    private val _foldThinking = MutableStateFlow(prefs.getBoolean("fold-thinking", true))
    val foldThinking: StateFlow<Boolean> = _foldThinking

    private val _pinnedSessions = MutableStateFlow(readPinned())
    val pinnedSessions: StateFlow<List<String>> = _pinnedSessions

    private val _sessionOrder = MutableStateFlow(readSessionOrder())
    val sessionOrder: StateFlow<List<String>> = _sessionOrder

    private val _ttsVoice = MutableStateFlow(prefs.getString("tts-voice", "stella") ?: "stella")
    val ttsVoice: StateFlow<String> = _ttsVoice

    private val _siderCollapsed = MutableStateFlow(prefs.getBoolean("sider-collapsed", false))
    val siderCollapsed: StateFlow<Boolean> = _siderCollapsed

    private val _accountProfile = MutableStateFlow(readAccountProfile())
    val accountProfile: StateFlow<AccountProfile> = _accountProfile

    
    private val _debugMode = MutableStateFlow(prefs.getBoolean("debug-mode", false))
    val debugMode: StateFlow<Boolean> = _debugMode

    
    private val _idleTimeoutSec = MutableStateFlow(readIdleTimeoutSec())
    val idleTimeoutSec: StateFlow<Int> = _idleTimeoutSec

    
    private val _modelName = MutableStateFlow(prefs.getString("model-name", "") ?: "")
    val modelName: StateFlow<String> = _modelName

    
    private val _customOrigin = MutableStateFlow(prefs.getString("custom-origin", "") ?: "")
    val customOrigin: StateFlow<String> = _customOrigin

    



    private val _providerId = MutableStateFlow(readProvider())
    val providerId: StateFlow<ProviderId> = _providerId

    
    private val _defaultRoleId = MutableStateFlow(readDefaultRoleId())
    val defaultRoleId: StateFlow<String> = _defaultRoleId

    private val _safetyLevel = MutableStateFlow(
        if (prefs.getString("safety-level", "low") == "high") "high" else "low"
    )
    val safetyLevel: StateFlow<String> = _safetyLevel

    
    val currentModel: String get() = _modelName.value.ifBlank { MODEL }

    init {
        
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

    private fun readSessionOrder(): List<String> = try {
        val array = JSONArray(prefs.getString("session-order", "[]") ?: "[]")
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

    
    private fun readProvider(): ProviderId {
        return when (prefs.getString("provider-id", null)) {
            "custom" -> ProviderId.CUSTOM
            "deepseek" -> ProviderId.DEEPSEEK
            else -> if (!(prefs.getString("custom-origin", "") ?: "").isBlank())
                ProviderId.CUSTOM else ProviderId.DEEPSEEK
        }
    }

    private fun readDefaultRoleId(): String {
        val stored = prefs.getString("default-role-id", GENERAL_ROLE_ID) ?: GENERAL_ROLE_ID
        return if (isKnownRoleId(stored)) stored else GENERAL_ROLE_ID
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

    fun setSessionOrder(value: List<String>) {
        prefs.edit { putString("session-order", JSONArray(value).toString()) }
        _sessionOrder.value = value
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

    
    fun setDefaultRoleId(id: String) {
        val safe = if (isKnownRoleId(id)) id else GENERAL_ROLE_ID
        prefs.edit { putString("default-role-id", safe) }
        _defaultRoleId.value = safe
    }

    fun setSafetyLevel(level: String) {
        val safe = if (level == "high") "high" else "low"
        prefs.edit { putString("safety-level", safe) }
        _safetyLevel.value = safe
    }

    fun setCustomOrigin(value: String) {
        val cleaned = value.trim()
        
        val channel = if (cleaned.isEmpty()) ProviderId.DEEPSEEK else ProviderId.CUSTOM
        prefs.edit {
            putString("custom-origin", cleaned)
            putString("provider-id", channel.name.lowercase())
        }
        _customOrigin.value = cleaned
        _providerId.value = channel
        ApiBase.setCustomOrigin(cleaned)
    }

    
    fun selectBuiltinModel(id: String) {
        val def = builtinModel(id) ?: return
        
        val modelId = if (def.modelId == MODEL) "" else def.modelId
        prefs.edit {
            putString("provider-id", ProviderId.DEEPSEEK.name.lowercase())
            putString("model-name", modelId)
            remove("custom-origin")
        }
        _providerId.value = ProviderId.DEEPSEEK
        _modelName.value = modelId
        _customOrigin.value = ""
        ApiBase.setCustomOrigin(null)
    }

    
    fun selectCustom() {
        prefs.edit { putString("provider-id", ProviderId.CUSTOM.name.lowercase()) }
        _providerId.value = ProviderId.CUSTOM
        ApiBase.setCustomOrigin(_customOrigin.value)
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
