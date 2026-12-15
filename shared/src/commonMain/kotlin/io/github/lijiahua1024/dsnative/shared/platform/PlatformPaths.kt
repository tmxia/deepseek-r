package io.github.lijiahua1024.dsnative.shared.platform

/**
 * 各端私有目录路径。[filesDir] 放持久化会话/附件/日志，[cacheDir] 放临时文件，
 * [downloadDir] 为可导出下载目录（桌面可能为空，回退 filesDir）。
 */
data class PlatformPaths(
    val filesDir: String,
    val cacheDir: String,
    val downloadDir: String?,
)
