// 网络层：对齐现有 desktop DeepSeekApi 的端点、鉴权头与 SSE 分帧口径。
// 本轮渲染层直连；后续如需主进程代理/限流/重试，再经 IPC 收口。

export class ApiError extends Error {
  kind: 'http' | 'network' | 'protocol' | 'stream'
  status: number | null
  code: string | null

  constructor(kind: ApiError['kind'], message: string, status: number | null = null, code: string | null = null) {
    super(message)
    this.kind = kind
    this.status = status
    this.code = code
  }
}

const LEGACY_HEADERS = {
  Origin: 'https://appassets.androidplatform.net',
  Referer: 'https://appassets.androidplatform.net/',
}

function readErrorDetail(body: string, fallback: string): { message: string; code: string | null } {
  if (!body) return { message: fallback, code: null }
  try {
    const err = JSON.parse(body)?.error
    const message: string = err?.message || body
    const code: string | null = err?.code || err?.type || null
    return { message, code }
  } catch {
    return { message: body, code: null }
  }
}

/** 校验 API Key：GET /models，Bearer 鉴权。 */
export async function verifyApiKey(apiKey: string, origin: string): Promise<void> {
  let resp: Response
  try {
    resp = await fetch(`${origin}/models`, {
      headers: { Authorization: `Bearer ${apiKey}`, ...LEGACY_HEADERS },
    })
  } catch (e) {
    throw new ApiError('network', e instanceof Error ? e.message : String(e))
  }
  if (!resp.ok) {
    const body = await resp.text().catch(() => '')
    const { message, code } = readErrorDetail(body, resp.statusText)
    throw new ApiError('http', message, resp.status, code)
  }
}

export interface StreamEvent {
  type: string
  // eslint-disable-next-line @typescript-eslint/no-explicit-any
  payload: any
}

/** SSE 分帧：对齐 Kotlin SseReader——data 行累积、空行分帧、冒号注释跳过。 */
class SseParser {
  private buf = ''
  private data = ''
  private hasData = false
  private eventType = ''

  feed(text: string): StreamEvent[] {
    this.buf += text
    const events: StreamEvent[] = []
    let nl: number
    while ((nl = this.buf.indexOf('\n')) >= 0) {
      const line = this.buf.slice(0, nl).replace(/\r$/, '')
      this.buf = this.buf.slice(nl + 1)
      const ev = this.line(line)
      if (ev) events.push(ev)
    }
    return events
  }

  flush(): StreamEvent[] {
    if (!this.buf.trim()) return []
    const ev = this.line(this.buf.replace(/\r$/, ''))
    this.buf = ''
    return ev ? [ev] : []
  }

  private line(line: string): StreamEvent | null {
    if (line === '') {
      if (!this.hasData) return null
      const payload = this.parse(this.data)
      const type: string = String((payload?.type ?? this.eventType) || 'message')
      const ev: StreamEvent = { type, payload }
      this.reset()
      return ev
    }
    if (line.startsWith(':')) return null
    const colon = line.indexOf(':')
    const field = colon < 0 ? line : line.slice(0, colon)
    let value = colon < 0 ? '' : line.slice(colon + 1)
    if (value.startsWith(' ')) value = value.slice(1)
    if (field === 'data') {
      if (this.hasData) this.data += '\n'
      this.data += value
      this.hasData = true
    } else if (field === 'event') {
      this.eventType = value
    }
    return null
  }

  private parse(data: string): Record<string, unknown> | null {
    try {
      return JSON.parse(data) as Record<string, unknown>
    } catch {
      return null
    }
  }

  private reset(): void {
    this.data = ''
    this.hasData = false
    this.eventType = ''
  }
}

/** 流式对话：POST /anthropic/v1/messages，x-api-key 鉴权，逐事件回调。 */
export async function streamMessage(
  apiKey: string,
  origin: string,
  body: Record<string, unknown>,
  onEvent: (event: StreamEvent) => void,
  signal?: AbortSignal,
): Promise<void> {
  let resp: Response
  try {
    resp = await fetch(`${origin}/anthropic/v1/messages`, {
      method: 'POST',
      headers: {
        'x-api-key': apiKey,
        'Content-Type': 'application/json',
        Accept: 'text/event-stream',
        ...LEGACY_HEADERS,
      },
      body: JSON.stringify(body),
      signal,
    })
  } catch (e) {
    throw new ApiError('network', e instanceof Error ? e.message : String(e))
  }

  if (!resp.ok) {
    const body = await resp.text().catch(() => '')
    const { message, code } = readErrorDetail(body, resp.statusText)
    throw new ApiError('http', message, resp.status, code)
  }

  const contentType = resp.headers.get('content-type') ?? ''
  if (!contentType.includes('text/event-stream')) {
    throw new ApiError('protocol', 'response is not event-stream')
  }
  if (!resp.body) throw new ApiError('protocol', 'empty response body')

  const parser = new SseParser()
  const reader = resp.body.getReader()
  const decoder = new TextDecoder()
  for (;;) {
    const { done, value } = await reader.read()
    if (done) break
    for (const ev of parser.feed(decoder.decode(value, { stream: true }))) onEvent(ev)
  }
  for (const ev of parser.flush()) onEvent(ev)
}

const FILES_BETA = 'files-api-2025-04-14'

export interface AccountBalance {
  isAvailable: boolean
  currency: string | null
  totalBalance: string
  grantedBalance: string
  toppedUpBalance: string
}

function asAmount(v: string | null | undefined): string {
  return v && v.trim() ? v.trim() : '0.00'
}

/** 查询账户余额：GET /user/balance，Bearer 鉴权。 */
export async function fetchBalance(apiKey: string, origin: string): Promise<AccountBalance> {
  let resp: Response
  try {
    resp = await fetch(`${origin}/user/balance`, {
      headers: { Authorization: `Bearer ${apiKey}`, ...LEGACY_HEADERS },
    })
  } catch (e) {
    throw new ApiError('network', e instanceof Error ? e.message : String(e))
  }
  if (!resp.ok) {
    const body = await resp.text().catch(() => '')
    const { message, code } = readErrorDetail(body, resp.statusText)
    throw new ApiError('http', message, resp.status, code)
  }
  const root = (await resp.json().catch(() => null)) as Record<string, unknown> | null
  const infos = Array.isArray(root?.balance_infos) ? (root!.balance_infos as Record<string, unknown>[]) : []
  const info = infos[0] ?? (root ?? {})
  const text = (k: string): string | null => {
    const v = info[k]
    return typeof v === 'string' && v.trim() ? v : null
  }
  const availEl = root?.is_available
  const isAvailable = availEl == null || availEl === 'null' || availEl !== false
  return {
    isAvailable,
    currency: text('currency'),
    totalBalance: asAmount(text('total_balance')),
    grantedBalance: asAmount(text('granted_balance')),
    toppedUpBalance: asAmount(text('topped_up_balance')),
  }
}

/** 上传附件：multipart/form-data，返回服务端 file_id。 */
export async function uploadFile(
  apiKey: string,
  origin: string,
  blob: Blob,
  name: string,
  purpose?: string,
): Promise<string> {
  const form = new FormData()
  if (purpose) form.append('purpose', purpose)
  form.append('file', blob, name)

  let resp: Response
  try {
    resp = await fetch(`${origin}/anthropic/v1/files`, {
      method: 'POST',
      headers: { 'x-api-key': apiKey, 'anthropic-beta': FILES_BETA, ...LEGACY_HEADERS },
      body: form,
    })
  } catch (e) {
    throw new ApiError('network', e instanceof Error ? e.message : String(e))
  }

  if (!resp.ok) {
    const body = await resp.text().catch(() => '')
    const { message, code } = readErrorDetail(body, resp.statusText)
    throw new ApiError('http', message, resp.status, code)
  }

  const json = (await resp.json().catch(() => null)) as { id?: unknown } | null
  const id = json?.id
  if (typeof id !== 'string') throw new ApiError('protocol', 'missing file id')
  return id
}
