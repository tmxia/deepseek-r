package io.github.lijiahua1024.dsnative.ui.session

import androidx.compose.runtime.compositionLocalOf

/**
 * 折叠锚点存取与还原请求。
 *
 * 锚点表与还原协程都挂在会话级常驻作用域：消息条目在长会话窗口化下可能被回收、
 * 子树也可能重建，若把锚点/还原协程放在条目内部，收起后等待还原的两帧内条目一旦
 * 滚出屏幕被回收，协程即被取消、锚点随之丢失，视口回不到展开前位置。这里只暴露
 * 存取与请求回调，真正的状态与协程由 SessionView 顶层持有。
 */
class FoldAnchorController(
    val save: (key: String, anchor: Pair<Int, Int>) -> Unit,
    val peek: (key: String) -> Pair<Int, Int>?,
    val requestRestore: (key: String) -> Unit,
)

val LocalFoldAnchor = compositionLocalOf<FoldAnchorController?> { null }

/** 代码块锚点作用域：前缀（消息 id）+ 块内取号器，保证同一条回复内多个代码块 key 互不相同。 */
class FoldScope(
    val prefix: String,
    val codeSeq: IntArray,
)

val LocalFoldScope = compositionLocalOf<FoldScope?> { null }
