package io.github.tmxia.deepseekr.ui

sealed class NavState {
    object Chat : NavState()
    object Settings : NavState()
}
