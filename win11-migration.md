
### 按压动画下沉（已推送 c1346ce）

- common `theme/PressMotion.kt`：pressTint/pressAlpha 顶层 Composable；shared commonMain 补 `compose.animation` 依赖。
- 包路径：animateColorAsState 在 androidx.compose.animation，animateFloatAsState/tween 在 androidx.compose.animation.core，勿混。
- app DsTheme.pressTint/pressAlpha 全限定委托 common 顶层，31 处调用方签名不变。双端编译 + 单测绿。
