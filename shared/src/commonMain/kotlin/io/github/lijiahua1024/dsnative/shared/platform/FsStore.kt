package io.github.lijiahua1024.dsnative.shared.platform

/**
 * 跨平台文件系统最小抽象。common 数据层只操作路径字符串，不直接触碰 java.io.File；
 * androidMain / desktopMain 各自由 [java.io.File] 落地。方法语义对齐现有存储/归档层实际用法：
 * 目录枚举、存在性、字节读写、原子写文本、删除与临时文件创建。
 */
interface FsStore {
    /** 拼接路径子项；两端 File 均接受 "/" 分隔。 */
    fun join(parent: String, name: String): String

    /** 创建目录及缺失的父目录。 */
    fun mkdirs(path: String)

    fun exists(path: String): Boolean

    fun isFile(path: String): Boolean

    /** 文件字节数；不存在返回 0。 */
    fun length(path: String): Long

    /** 目录下直接子项的完整路径；目录不存在返回空列表。 */
    fun listChildren(dir: String): List<String>

    /** 规范化后的父目录绝对路径；路径位于根、无父级时返回 null。 */
    fun canonicalParent(path: String): String?

    /** 读取全部字节；不存在或失败返回 null。 */
    fun readBytes(path: String): ByteArray?

    fun writeBytes(path: String, bytes: ByteArray)

    /** 原子写文本：先写同目录临时文件再 rename 覆盖，避免进程中断留下半截文件。 */
    fun atomicWriteText(path: String, content: String)

    /** 删除文件或空目录；成功返回 true。 */
    fun delete(path: String): Boolean

    /** 在 [dir] 下创建空临时文件，返回其绝对路径。 */
    fun newTempFile(prefix: String, suffix: String, dir: String): String
}
