package io.github.tmxia.deepseekr.data

import android.view.Choreographer

/**
 * 主线程帧间隔监控：debug 模式下记录明显超帧的帧间隔，辅助定位输入/滚动时的掉帧。
 * 打点走 [DebugLog.logDebug]，未开调试直接 return，零额外开销；回调自续注册，
 * 仅在主 Activity 生命周期内挂载。
 */
object FrameMonitor {
    /** 超过该间隔（ms）记为慢帧；60Hz 单帧约 16.6ms，留 1.5 倍余量避免误报。 */
    private const val SLOW_FRAME_MS = 24L

    private var attached = false
    private var lastFrameNs = 0L

    private val callback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            val now = System.nanoTime()
            if (lastFrameNs != 0L) {
                val gapMs = (now - lastFrameNs) / 1_000_000
                if (gapMs > SLOW_FRAME_MS) {
                    DebugLog.logDebug("frame", "slow gap=${gapMs}ms")
                }
            }
            lastFrameNs = now
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    fun attach() {
        if (attached) return
        attached = true
        Choreographer.getInstance().postFrameCallback(callback)
    }
}
