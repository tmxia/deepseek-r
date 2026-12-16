package io.github.lijiahua1024.dsnative.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

object UpdateChecker {
    private const val LATEST_URL = "https://api.github.com/repos/$UPDATE_REPOSITORY/releases/latest"

    private val client by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    fun compareSemanticVersions(candidate: String, current: String): Int? =
        semverCompare(candidate, current)

    fun parseLatestReleaseJson(body: String, installedVersion: String): UpdateCheckResult =
        parseReleaseJson(body, installedVersion)

    suspend fun checkLatestRelease(installedVersion: String): UpdateCheckResult = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url(LATEST_URL)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "deepseek-app-replica-native")
            .build()
        client.newCall(req).execute().use { resp ->
            if (resp.code == 404) return@withContext UpdateCheckResult.UpToDate
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
            val body = resp.body?.string() ?: throw IOException("Empty response")
            parseLatestReleaseJson(body, installedVersion)
        }
    }
}
