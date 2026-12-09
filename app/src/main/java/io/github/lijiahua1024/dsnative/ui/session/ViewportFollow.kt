package io.github.lijiahua1024.dsnative.ui.session

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.withFrameNanos
import io.github.lijiahua1024.dsnative.data.DebugLog




















suspend fun LazyListState.restorePreExpandAnchor(anchorIndex: Int, anchorOffset: Int) {
    withFrameNanos { }
    withFrameNanos { }
    DebugLog.logDebug("foldAnchor", "restore target=($anchorIndex,$anchorOffset) " +
        "before=(${firstVisibleItemIndex},${firstVisibleItemScrollOffset})")
    scrollToItem(anchorIndex, anchorOffset)
    withFrameNanos { }
    DebugLog.logDebug("foldAnchor", "restore after=(${firstVisibleItemIndex},${firstVisibleItemScrollOffset})")
}
