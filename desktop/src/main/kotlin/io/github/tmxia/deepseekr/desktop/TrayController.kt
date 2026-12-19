package io.github.tmxia.deepseekr.desktop

import io.github.tmxia.deepseekr.data.DebugLog
import io.github.tmxia.deepseekr.theme.Strings
import java.awt.Frame
import java.awt.Image
import java.awt.MenuItem
import java.awt.PopupMenu
import java.awt.SystemTray
import java.awt.TrayIcon
import javax.imageio.ImageIO

/**
 * 桌面端系统托盘（当前仅 Windows 启用）：关窗隐藏到托盘、托盘菜单恢复/隐藏/退出，
 * 左键单击托盘图标切换显隐。非 Windows 保持原有"关窗即退出"行为，不装托盘。
 */
object TrayController {
    private var trayIcon: TrayIcon? = null

    /** 仅在支持系统托盘的 Windows 上启用。 */
    val isSupported: Boolean = System.getProperty("os.name", "").startsWith("Windows") &&
        SystemTray.isSupported()

    /** 安装托盘图标。[frameProvider] 提供主窗口句柄，[onExit] 托盘"退出"回调。 */
    fun install(
        frameProvider: () -> Frame?,
        onExit: () -> Unit,
    ) {
        if (!isSupported) return
        runCatching {
            val tray = SystemTray.getSystemTray()
            val image = loadIcon() ?: return
            val popup = PopupMenu()

            val showItem = MenuItem(Strings.get("trayShow"))
            val hideItem = MenuItem(Strings.get("trayHide"))
            val quitItem = MenuItem(Strings.get("trayQuit"))

            showItem.addActionListener { showWindow(frameProvider()) }
            hideItem.addActionListener { hideWindow(frameProvider()) }
            quitItem.addActionListener { onExit() }

            popup.add(showItem)
            popup.add(hideItem)
            popup.addSeparator()
            popup.add(quitItem)

            val trayIcon = TrayIcon(image, Strings.get("appName"), popup)
            trayIcon.isImageAutoSize = true
            // 左键单击托盘图标：可见则隐藏，不可见则恢复。
            trayIcon.addActionListener {
                val frame = frameProvider() ?: return@addActionListener
                if (frame.isVisible) hideWindow(frame) else showWindow(frame)
            }
            tray.add(trayIcon)
            this.trayIcon = trayIcon
            DebugLog.persist("tray", "installed windows tray")
        }.onFailure {
            DebugLog.persist("tray", "install failed: ${it.javaClass.simpleName}: ${it.message}")
        }
    }

    fun uninstall() {
        runCatching {
            trayIcon?.let { SystemTray.getSystemTray().remove(it) }
        }
        trayIcon = null
    }

    /** 托盘被禁用/卸载时，若主窗口仍处于隐藏状态则恢复显示，避免图标消失后窗口不可见。 */
    fun restoreIfHidden(frame: Frame?) {
        if (frame != null && !frame.isVisible) showWindow(frame)
    }

    private fun showWindow(frame: Frame?) {
        frame ?: return
        frame.setState(Frame.NORMAL)
        frame.isVisible = true
        frame.toFront()
        frame.requestFocus()
    }

    private fun hideWindow(frame: Frame?) {
        frame ?: return
        frame.isVisible = false
    }

    private fun loadIcon(): Image? = runCatching {
        ImageIO.read(javaClass.getResource("/app-icon-48.png"))
    }.getOrNull()
}
