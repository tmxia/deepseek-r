package io.github.tmxia.deepseekr.data

import io.github.tmxia.deepseekr.api.ApiOrigin
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.DataLine
import javax.sound.sampled.SourceDataLine

/**
 * PCM 分片奇偶对齐：TTS 流按字节到达，16bit 采样须成对写入；奇数字节残留到下一批拼齐。
 * 纯 JVM 逻辑，与 Android 端 [PcmChunkAligner] 口径一致。
 */
internal class PcmChunkAligner {
    private var hasCarry = false
    private var carry: Byte = 0
    private var aligned = ByteArray(0)

    fun align(src: ByteArray, len: Int, emit: (ByteArray, Int) -> Unit) {
        if (len <= 0) return
        val total = len + if (hasCarry) 1 else 0
        val even = total and 1.inv()
        if (even > 0) {
            if (hasCarry) {
                if (aligned.size < even) aligned = ByteArray(even)
                aligned[0] = carry
                System.arraycopy(src, 0, aligned, 1, even - 1)
                emit(aligned, even)
            } else {
                emit(src, even)
            }
        }
        if ((total and 1) != 0) {
            carry = src[len - 1]
            hasCarry = true
        } else {
            hasCarry = false
        }
    }
}

/**
 * 桌面朗读服务：TTS 接口返回 24kHz / mono / 16bit signed PCM 流，经 Java Sound
 * [SourceDataLine] 流式播放。Android 端 AudioTrack + AudioFocus + 前台播放服务在桌面无
 * 对应物：音频焦点争用、MediaPlaybackService 托盘服务整段摘除；播放轨道生命周期由本对象
 * 在 stop/finishIfActive 内释放。
 */
object ReadAloud {
    const val SAMPLE_RATE = 24000

    enum class Status { IDLE, LOADING, PLAYING }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + CrashLog.exceptionHandler)

    private val _messageId = MutableStateFlow<String?>(null)
    val messageId: StateFlow<String?> = _messageId
    private val _status = MutableStateFlow(Status.IDLE)
    val status: StateFlow<Status> = _status

    private var job: Job? = null
    private var activeCall: Call? = null
    private var line: SourceDataLine? = null
    private var sessionToken: Long = 0L
    private val client = OkHttpClient.Builder()
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()

    private fun releaseLine() {
        try { line?.stop() } catch (_: Exception) {}
        try { line?.drain() } catch (_: Exception) {}
        try { line?.close() } catch (_: Exception) {}
        line = null
    }

    fun stop() {
        sessionToken++
        job?.cancel()
        job = null
        activeCall?.cancel()
        activeCall = null
        releaseLine()
        _messageId.value = null
        _status.value = Status.IDLE
    }

    private fun finishIfActive(token: Long) {
        if (sessionToken != token) return
        activeCall = null
        releaseLine()
        job = null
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
        val reading = _messageId.value
        stop()
        if (reading == messageId) return
        val token = ++sessionToken
        _messageId.value = messageId
        _status.value = Status.LOADING
        job = scope.launch {
            try {
                val body = (
                    """{"text":${JSONObject.quote(text)},""" +
                        """"voice_id":${JSONObject.quote(voice)},""" +
                        """"format":"pcm","filter_markdown":true}"""
                    ).toRequestBody("application/json".toMediaType())
                val call = client.newCall(
                    Request.Builder()
                        .url("${ApiOrigin.get()}/v1/tools/tts")
                        .header("Authorization", "Bearer $apiKey")
                        .post(body)
                        .build(),
                )
                activeCall = call
                call.execute().use { resp ->
                    if (!resp.isSuccessful) {
                        finishIfActive(token)
                        onError(
                            when (resp.code) {
                                400 -> "ttsUnavailable"
                                401 -> "apiKeyInvalidRetry"
                                402 -> "insufficientBalance"
                                429 -> "rateLimited"
                                else -> "ttsFailed"
                            },
                        )
                        return@launch
                    }
                    // 24kHz / 16bit / mono / signed / little-endian，对齐 Android PCM_16BIT。
                    val format = AudioFormat(SAMPLE_RATE.toFloat(), 16, 1, true, false)
                    val info = DataLine.Info(SourceDataLine::class.java, format)
                    val audio = AudioSystem.getLine(info) as SourceDataLine
                    val bufferBytes = maxOf(SAMPLE_RATE * 2 / 10, SAMPLE_RATE * 2)
                    audio.open(format, bufferBytes)
                    if (!isActive || sessionToken != token) {
                        try { audio.close() } catch (_: Exception) {}
                        return@launch
                    }
                    line = audio
                    audio.start()
                    val aligner = PcmChunkAligner()
                    resp.body!!.byteStream().use { input ->
                        val chunk = ByteArray(8192)
                        while (isActive && sessionToken == token) {
                            val n = input.read(chunk)
                            if (n < 0) break
                            if (n == 0) continue
                            aligner.align(chunk, n) { outBuf, outLen ->
                                var offset = 0
                                while (offset < outLen && isActive && sessionToken == token) {
                                    val written = audio.write(outBuf, offset, outLen - offset)
                                    if (written <= 0) break
                                    offset += written
                                }
                                if (_status.value == Status.LOADING && sessionToken == token) {
                                    _status.value = Status.PLAYING
                                    onFirstFrame()
                                }
                            }
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                if (sessionToken == token && _messageId.value == messageId) {
                    finishIfActive(token)
                    onError("readAloudNetworkError")
                }
                return@launch
            } catch (e: Exception) {
                if (sessionToken == token && _messageId.value == messageId) {
                    finishIfActive(token)
                    onError("ttsFailed")
                }
                return@launch
            }
            finishIfActive(token)
        }
    }
}
