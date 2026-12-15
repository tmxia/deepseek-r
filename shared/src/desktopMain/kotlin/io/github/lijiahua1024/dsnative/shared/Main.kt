package io.github.lijiahua1024.dsnative.shared

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState

actual fun platformName(): String = "Desktop"

/** 桌面空壳入口：后续 #617 在此装配 SettingsStore/ChatStore 与共享 App UI。 */
fun main() = application {
    Window(
        onCloseRequest = ::exitApplication,
        title = "dsnative",
        state = rememberWindowState(),
    ) {
        Box(Modifier.fillMaxSize()) {
            Text("dsnative ${platformName()} shell")
        }
    }
}
