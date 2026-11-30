package io.github.lijiahua1024.dsnative.api

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject





data class AccountBalance(
    val isAvailable: Boolean,
    
    val currency: String?,
    
    val totalBalance: String,
    
    val grantedBalance: String,
    
    val toppedUpBalance: String,
)

private val balanceJson = Json { ignoreUnknownKeys = true }

private fun JsonObject.text(key: String): String? {
    val el = get(key) ?: return null
    if (el is JsonNull) return null
    val primitive = el as? JsonPrimitive ?: return null
    return primitive.content.takeIf { it.isNotEmpty() }
}

private fun asAmount(value: String?): String =
    if (value != null && value.trim().isNotEmpty()) value.trim() else "0.00"





fun parseAccountBalance(body: String): AccountBalance {
    val root = balanceJson.parseToJsonElement(body).jsonObject
    val infos = root["balance_infos"] as? JsonArray
    val info = (infos?.firstOrNull() as? JsonObject) ?: root
    val availableEl = root["is_available"]
    val isAvailable = availableEl == null || availableEl is JsonNull ||
        (availableEl as? JsonPrimitive)?.content != "false"
    return AccountBalance(
        isAvailable = isAvailable,
        currency = info.text("currency"),
        totalBalance = asAmount(info.text("total_balance")),
        grantedBalance = asAmount(info.text("granted_balance")),
        toppedUpBalance = asAmount(info.text("topped_up_balance")),
    )
}


fun balanceCurrencySymbol(currency: String?): String = when (currency) {
    "CNY" -> "¥"
    "USD" -> "$"
    else -> ""
}





@Volatile
private var cachedKey: String? = null
@Volatile
private var cachedBalance: AccountBalance? = null

internal fun lastCachedBalance(apiKey: String?): AccountBalance? =
    if (!apiKey.isNullOrEmpty() && cachedKey == apiKey) cachedBalance else null

internal fun cacheAccountBalance(apiKey: String?, balance: AccountBalance?) {
    cachedKey = apiKey
    cachedBalance = balance
}
