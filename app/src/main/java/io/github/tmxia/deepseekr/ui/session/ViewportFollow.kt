package io.github.tmxia.deepseekr.ui.session

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.withFrameNanos

suspend fun LazyListState.restorePreExpandAnchor(anchorIndex: Int, anchorOffset: Int) {
    withFrameNanos { }
    withFrameNanos { }
    scrollToItem(anchorIndex, anchorOffset)
    withFrameNanos { }
}
