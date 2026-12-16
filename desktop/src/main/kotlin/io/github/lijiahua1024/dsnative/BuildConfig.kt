package io.github.lijiahua1024.dsnative

/**
 * 桌面端构建常量。对应安卓 AGP 生成的 BuildConfig；DEBUG 固定关闭，
 * 无 debug 原点覆盖入口，版本/构建时间以占位值提供。
 */
object BuildConfig {
    const val API_ORIGIN: String = "https://api.deepseek.com"
    const val DEBUG: Boolean = false
    const val VERSION_NAME: String = "0.1.0"
    const val BUILD_GIT_HASH: String = "desktop"
    const val BUILD_TIME: String = ""
}
