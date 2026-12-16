package io.github.lijiahua1024.dsnative.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * 桌面朗读服务占位：Android 端由 AudioManager + 播放服务 + AudioTrack PCM 轨道实现；
 * JVM 等价走 SourceDataLine，随朗读专项（#619）落地。这里先补齐状态流与 toggle/stop 出口，
 * 保证 SessionView 状态链编译贯通；占位不产生出声、不启动后台服务，状态保持 IDLE。
 */
object ReadAloud {
    enum class Status { IDLE, LOADING, PLAYING }

    private val _messageId = MutableStateFlow<String?>(null)
    val messageId: StateFlow<String?> = _messageId

    private val _status = MutableStateFlow(Status.IDLE)
    val status: StateFlow<Status> = _status

    fun stop() {
        _messageId.value = null
        _status.value = Status.IDLE
    }

    fun toggle(
        messageId: String,
        text: String,
        apiKey: String,
        voice: String,
        onError: (String) -> Unit,
        onFirstFrame: () -> Unit = {},
    ) {
        // 占位：SourceDataLine 播放链路落地后补位；当前直接停止，不进入 LOADING/PLAYING。
        stop()
    }
}
