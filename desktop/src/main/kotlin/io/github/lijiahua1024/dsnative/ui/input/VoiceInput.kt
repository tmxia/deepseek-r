package io.github.lijiahua1024.dsnative.ui.input

import androidx.compose.runtime.Composable
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

/**
 * PCM/WAV 纯逻辑（与平台录音 API 解耦）：WAV 头拼装、写盘、RMS 电平、PCM16LE 编码、ASR 错误码。
 * 该段全部为 JDK 类，双端一致平移；录音采集（AudioRecord / SourceDataLine）与 ASR 上传为 C 层，
 * 随 #619 语音专项在桌面接入 TargetDataLine。
 */
internal object WavAudio {
    const val SAMPLE_RATE = 16000
    const val MAX_RECORD_SECONDS = 120
    const val MAX_PCM_BYTES = SAMPLE_RATE * 2 * MAX_RECORD_SECONDS

    fun wavHeader(pcmLength: Int, sampleRate: Int = SAMPLE_RATE): ByteArray {
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray(Charsets.US_ASCII))
        header.putInt(36 + pcmLength)
        header.put("WAVEfmt ".toByteArray(Charsets.US_ASCII))
        header.putInt(16)
        header.putShort(1)
        header.putShort(1)
        header.putInt(sampleRate)
        header.putInt(sampleRate * 2)
        header.putShort(2)
        header.putShort(16)
        header.put("data".toByteArray(Charsets.US_ASCII))
        header.putInt(pcmLength)
        return header.array()
    }

    fun writeWav(file: File, pcm: ByteArray, sampleRate: Int = SAMPLE_RATE) {
        FileOutputStream(file).use { out ->
            out.write(wavHeader(pcm.size, sampleRate))
            out.write(pcm)
        }
    }

    fun pcmRmsLevel(samples: ShortArray, count: Int): Float {
        if (count <= 0) return 0f
        var sumSquares = 0.0
        for (i in 0 until count) {
            val s = samples[i].toDouble()
            sumSquares += s * s
        }
        return (sqrt(sumSquares / count) / 4000.0).toFloat().coerceIn(0f, 1f)
    }

    fun encodePcm16Le(samples: ShortArray, count: Int, out: ByteArray) {
        for (i in 0 until count) {
            val v = samples[i].toInt()
            out[i * 2] = (v and 0xFF).toByte()
            out[i * 2 + 1] = ((v ushr 8) and 0xFF).toByte()
        }
    }

    fun asrErrorKey(httpCode: Int?): String = when (httpCode) {
        401 -> "apiKeyInvalidRetry"
        402 -> "insufficientBalance"
        429 -> "rateLimited"
        else -> "voiceInputFailed"
    }
}

/**
 * 语音输入状态出口占位：保留与 Android 端一致的状态流、回调与枚举，供 ChatInput/SessionView 订阅装配。
 * 录音采集（AudioRecord / 桌面 SourceDataLine）、ASR 分片上传、电平浮层随 #619 专项落地；
 * 当前 start/cancel/finish 为空实现，不发起录音与网络请求。
 */
object VoiceInput {
    enum class Status { IDLE, RECORDING, TRANSCRIBING }

    val enabled = MutableStateFlow(false)
    val status = MutableStateFlow(Status.IDLE)
    val canceling = MutableStateFlow(false)
    val seconds = MutableStateFlow(0)

    var apiKey: () -> String? = { null }
    var onText: ((String) -> Unit)? = null
    var onError: ((String) -> Unit)? = null

    var debugOverlayMode = 0

    fun start() {
        // 桌面录音链路待 #619：TargetDataLine 采集 + WavAudio 写盘 + ASR 上传。
    }

    fun cancel() {
        enabled.value = false
        status.value = Status.IDLE
        canceling.value = false
        seconds.value = 0
    }

    fun finish() {
        // 结束录音并转写；待 #619 接入。
    }

    fun level(): Float = 0f
}

/**
 * 语音按压浮层占位：保留 (canceling, level) 签名；桌面电平动画浮层随 #619 语音专项落地。
 */
@Composable
fun VoiceOverlay(canceling: Boolean, level: () -> Float) {
    // no-op：桌面语音浮层待 #619。
}
