package io.github.lijiahua1024.dsnative.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState

/** 桌面独立工程入口骨架：后续在此装配 platform 层、会话存储与共享 App UI。 */
fun main() = application {
    Window(
        onCloseRequest = ::exitApplication,
        title = "dsnative",
        state = rememberWindowState(),
    ) {
        Box(Modifier.fillMaxSize()) {
            Text("dsnative Desktop shell")
        }
    }
}
