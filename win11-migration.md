
### 按压动画下沉（已推送 c1346ce）

- common `theme/PressMotion.kt`：pressTint/pressAlpha 顶层 Composable；shared commonMain 补 `compose.animation` 依赖。
- 包路径：animateColorAsState 在 androidx.compose.animation，animateFloatAsState/tween 在 androidx.compose.animation.core，勿混。
- app DsTheme.pressTint/pressAlpha 全限定委托 common 顶层，31 处调用方签名不变。双端编译 + 单测绿。

### Web 重写路线已废弃（提交 8ae6639）

- 决策：Electron 44 + React19 + Vite + TS 的 Web 桌面端与旧端观感差异过大，全面放弃；Win 端回退到旧 JVM Compose Desktop（desktop-release.yml）。
- 已删除：apps/desktop 源码、desktop-web-release.yml、.gitignore 中 Node/Electron 段。
- 保留链路：旧 JVM 桌面端 desktop-release.yml（jpackage+NSIS，deepseek-r-windows.exe）、安卓 APK release.yml。
- 旧端遗留待办：#681/#682 历史会话消息不显示，待真机验收修复。
