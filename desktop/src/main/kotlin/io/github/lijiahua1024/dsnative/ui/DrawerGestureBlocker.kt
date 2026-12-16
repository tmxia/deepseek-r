package io.github.lijiahua1024.dsnative.ui

import androidx.compose.runtime.Composable

/**
 * 抽屉手势阻断桥：Android 端通过 DrawerGestureBus 在弹窗/菜单打开时屏蔽侧边栏边缘回滑；
 * 桌面端无系统边缘回滑抽屉手势，本组件保留同名出口作空实现，不阻断任何手势。
 */
@Composable
fun DrawerGestureBlocker(active: Boolean) {
    // no-op：桌面手势总线尚未接入。
}
