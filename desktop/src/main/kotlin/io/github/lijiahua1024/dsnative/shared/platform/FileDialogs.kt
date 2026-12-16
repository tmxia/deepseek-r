package io.github.lijiahua1024.dsnative.shared.platform

import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.io.FilenameFilter

/**
 * 桌面系统文件选择对话框（AWT FileDialog 原生模态）。
 *
 * 对齐 app SAF `CreateDocument` / `OpenDocument` / `PickVisualMedia` 的「选文件 / 选保存位置」出口：
 * 本工具只负责弹出原生对话框并返回用户选定的本地 [File]；字节读取、解码、编码、压缩等仍由
 * 调用方在 IO 线程完成。用户取消或未选文件时返回 null。
 *
 * 说明：AWT FileDialog 阻塞调用线程直至对话框关闭，因此须在协程 `Dispatchers.IO` 中调用，
 * 避免卡死 Compose UI 线程。父 Frame 取当前进程首个可用窗口，无窗口时以顶层对话框兜底。
 */
object FileDialogs {

    private fun parentFrame(): Frame? = Frame.getFrames().firstOrNull()

    private fun normalizeExt(ext: String): String =
        ext.trim().lowercase().let { if (it.startsWith(".")) it else ".$it" }

    private fun matches(name: String, extensions: List<String>): Boolean {
        if (extensions.isEmpty()) return true
        val lower = name.lowercase()
        return extensions.any { lower.endsWith(it) }
    }

    private fun makeFilter(exts: List<String>): FilenameFilter = object : FilenameFilter {
        override fun accept(dir: File?, name: String?): Boolean =
            name != null && matches(name, exts)
    }

    /**
     * 打开单选文件。[extensions] 为小写扩展名（如 `"json"`、`"zip"`、`"png"`），
     * 空列表表示不过滤；用户取消返回 null。
     */
    fun open(title: String, vararg extensions: String): File? {
        val exts = extensions.map { normalizeExt(it) }
        val dlg = FileDialog(parentFrame(), title, FileDialog.LOAD).apply {
            filenameFilter = makeFilter(exts)
            isVisible = true
        }
        val dir = dlg.directory ?: return null
        val name = dlg.file ?: return null
        return File(dir, name)
    }

    /**
     * 打开多选文件。[extensions] 为小写扩展名，空列表不过滤；用户取消返回空列表。
     * 返回仅含常规文件的路径列表（目录项剔除）。
     */
    fun openMultiple(title: String, vararg extensions: String): List<File> {
        val exts = extensions.map { normalizeExt(it) }
        val dlg = FileDialog(parentFrame(), title, FileDialog.LOAD).apply {
            filenameFilter = makeFilter(exts)
            isMultipleMode = true
            isVisible = true
        }
        return dlg.files?.filter { it.isFile } ?: emptyList()
    }

    /**
     * 保存文件。[suggestedName] 为默认文件名；用户选定名未命中 [extensions] 时追加首选扩展名。
     * 用户取消返回 null。
     */
    fun save(title: String, suggestedName: String, vararg extensions: String): File? {
        val exts = extensions.map { normalizeExt(it) }
        val dlg = FileDialog(parentFrame(), title, FileDialog.SAVE).apply {
            file = suggestedName
            filenameFilter = makeFilter(exts)
            isVisible = true
        }
        val dir = dlg.directory ?: return null
        var name = dlg.file ?: return null
        if (exts.isNotEmpty() && !matches(name, exts)) name = name + exts.first()
        return File(dir, name)
    }
}
