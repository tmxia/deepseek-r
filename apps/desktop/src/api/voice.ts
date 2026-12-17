// 语音接口：对齐 Kotlin ReadAloud / VoiceInput。
// TTS 返回 24kHz/mono/16bit signed PCM 流；ASR 接收 WAV 录音，返回识别文本。
// 音频采集/播放桥接在桌面端真机阶段接入（浏览器 Web Audio / MediaRecorder）。
import { ApiError } from './client'

const LEGACY_HEADERS = {
  Origin: 'https://appassets.androidplatform.net',
  Referer: 'https://appassets.androidplatform.net/',
}

/** 请求 TTS PCM 流；返回原始 Response，由播放桥接逐块消费。 */
export async function fetchTts(
  apiKey: string,
  origin: string,
  text: string,
  voice: string,
): Promise<Response> {
  let resp: Response
  try {
    resp = await fetch(`${origin}/v1/tools/tts`, {
      method: 'POST',
      headers: {
        Authorization: `Bearer ${apiKey}`,
        'Content-Type': 'application/json',
        ...LEGACY_HEADERS,
      },
      body: JSON.stringify({ text, voice_id: voice, format: 'pcm', filter_markdown: true }),
    })
  } catch (e) {
    throw new ApiError('network', e instanceof Error ? e.message : String(e))
  }
  if (!resp.ok) throw new ApiError('http', ttsErrorKey(resp.status), resp.status)
  return resp
}

function ttsErrorKey(status: number): string {
  switch (status) {
    case 400: return 'ttsUnavailable'
    case 401: return 'apiKeyInvalidRetry'
    case 402: return 'insufficientBalance'
    case 429: return 'rateLimited'
    default: return 'ttsFailed'
  }
}

/** 上传 WAV 录音做语音识别，返回识别文本。 */
export async function transcribeAsr(
  apiKey: string,
  origin: string,
  wavBlob: Blob,
): Promise<string> {
  const form = new FormData()
  form.append('file', wavBlob, 'recording.wav')
  let resp: Response
  try {
    resp = await fetch(`${origin}/v1/tools/asr`, {
      method: 'POST',
      headers: { Authorization: `Bearer ${apiKey}`, ...LEGACY_HEADERS },
      body: form,
    })
  } catch (e) {
    throw new ApiError('network', e instanceof Error ? e.message : String(e))
  }
  if (!resp.ok) throw new ApiError('http', asrErrorKey(resp.status), resp.status)
  const obj = (await resp.json()) as { text?: string | null }
  if (!obj.text) throw new ApiError('protocol', 'Missing text field')
  return obj.text
}

function asrErrorKey(status: number | null): string {
  switch (status) {
    case 400: return 'voiceInputBadAudio'
    case 401: return 'apiKeyInvalidRetry'
    case 402: return 'insufficientBalance'
    case 429: return 'voiceInputRateLimited'
    default: return 'voiceInputFailed'
  }
}
