// 聊天状态与流式链路：会话持久化、发送/重生成/停止、事件归约、反馈。
import { useCallback, useEffect, useRef, useState } from 'react'
import type { AssistantMsg, FileAttachment, Message, Session, UserMsg } from '../models/types'
import { GENERAL_ROLE_ID, resolveRole } from '../models/profile'
import { buildMemoryPrompt, loadMemories, loadMemoryEnabled, loadRoles, recallMemory } from './profileStore'
import { buildCreateMessageRequest } from '../api/protocol'
import { ApiError, streamMessage, uploadFile } from '../api/client'
import { API_ORIGIN } from '../api/config'
import { prepareImage } from '../api/imagePrep'
import { applyEvent } from './replyReducer'
import {
  deleteSession,
  loadApiKey,
  loadDraft,
  loadOrigin,
  loadSessions,
  loadThinking,
  saveDraft,
  saveThinking,
  upsertSession,
} from './sessionStore'
import { bootstrapPersist, bootstrapConfig } from './persist'
import { canContinueReply } from './sessionLogic'

function now(): number {
  return Date.now()
}

function uid(): string {
  return crypto.randomUUID()
}

function emptyAssistant(thinking: boolean): AssistantMsg {
  return {
    role: 'assistant',
    id: uid(),
    createdAt: now(),
    model: null,
    thinking,
    search: false,
    latestReminder: null,
    prefix: true,
    status: 'STREAMING',
    blocks: [],
    stopReason: null,
    error: null,
    reaction: null,
    usage: null,
    parentId: null,
    selectedChildId: null,
  }
}

export function useChat() {
  const [sessions, setSessions] = useState<Session[]>(() => loadSessions())

  // 启动时从 Electron 主进程目录回填会话与角色/记忆配置（磁盘权威）；浏览器/dev 下回缓存。
  useEffect(() => {
    let cancelled = false
    void bootstrapPersist().then((next) => {
      if (!cancelled) setSessions(next)
    })
    void bootstrapConfig('customRoles', [])
    void bootstrapConfig('memories', [])
    void bootstrapConfig('memoryEnabled', true)
    void bootstrapConfig('apiKey', '')
    void bootstrapConfig('origin', '')
    void bootstrapConfig('theme', 'system')
    void bootstrapConfig('thinking', true)
    return () => {
      cancelled = true
    }
  }, [])

  const [activeId, setActiveId] = useState<string | null>(null)
  const [input, setInputState] = useState(() => loadDraft())
  const setInput = useCallback((v: string) => {
    setInputState(v)
    saveDraft(v)
  }, [])
  const [thinking, setThinking] = useState<boolean>(() => loadThinking())
  const [streaming, setStreaming] = useState(false)
  const [attachments, setAttachments] = useState<FileAttachment[]>([])
  const [uploading, setUploading] = useState(false)
  const [pendingRoleId, setPendingRoleId] = useState<string | null>(null)
  const abortRef = useRef<AbortController | null>(null)
  const indexMapRef = useRef<Map<number, number>>(new Map())

  const active = sessions.find((s) => s.id === activeId) ?? null
  const activeRoleId = active?.roleId ?? pendingRoleId

  const persist = useCallback((next: Session[]) => {
    setSessions(next)
    next.forEach(upsertSession)
  }, [])

  /** 组装本轮系统提示附加片段：角色指令 + 长期记忆召回。 */
  const composeExtras = useCallback((roleId: string | null, query: string) => {
    const roles = loadRoles()
    const role = resolveRole(roleId, roles)
    const memories = loadMemoryEnabled() ? recallMemory(loadMemories(), query, roleId) : []
    return { roleDirective: role.directive, memoryPrompt: buildMemoryPrompt(memories) }
  }, [])

  const newSession = useCallback(() => {
    setActiveId(null)
  }, [])

  const selectSession = useCallback((id: string) => {
    setActiveId(id)
  }, [])

  const setRole = useCallback(
    (roleId: string) => {
      const id = roleId === GENERAL_ROLE_ID ? null : roleId
      setPendingRoleId(id)
      if (active) {
        setSessions((prev) => {
          const next = prev.map((s) => (s.id === active.id ? { ...s, roleId: id } : s))
          next.forEach(upsertSession)
          return next
        })
      }
    },
    [active],
  )

  const removeSession = useCallback(
    (id: string) => {
      const next = sessions.filter((s) => s.id !== id)
      persist(next)
      deleteSession(id)
      if (activeId === id) setActiveId(next[0]?.id ?? null)
    },
    [sessions, activeId, persist],
  )

  const addFiles = useCallback(
    async (files: FileList | File[]) => {
      const apiKey = loadApiKey()
      if (!apiKey) return
      const origin = loadOrigin() || API_ORIGIN
      setUploading(true)
      for (const file of Array.from(files)) {
        const isImage = file.type.startsWith('image/')
        try {
          const prepared = await prepareImage(file)
          const serverId = await uploadFile(apiKey, origin, prepared.blob, file.name)
          const att: FileAttachment = {
            id: uid(),
            serverId,
            name: file.name,
            size: prepared.blob.size,
            isImage,
            mimeType: prepared.mimeType,
            localPath: URL.createObjectURL(prepared.blob),
            serverImageMaxEdge: Math.max(prepared.width, prepared.height) || null,
            serverImageConverted: prepared.width !== 0,
          }
          setAttachments((prev) => [...prev, att])
        } catch {
          /* 单个附件失败跳过，后续可在消息区提示 */
        }
      }
      setUploading(false)
    },
    [],
  )

  const removeAttachment = useCallback((id: string) => {
    setAttachments((prev) => {
      const target = prev.find((a) => a.id === id)
      if (target?.localPath) URL.revokeObjectURL(target.localPath)
      return prev.filter((a) => a.id !== id)
    })
  }, [])

  /** 执行一轮流式：在 base 会话末尾追加占位助手并归约事件。续写场景复用原回复占位。 */
  const runStream = useCallback(
    async (
      base: Session,
      history: Message[],
      question: UserMsg,
      useThinking: boolean,
      extras?: { roleDirective?: string; memoryPrompt?: string },
      reuse?: { prefix: AssistantMsg },
    ) => {
      const apiKey = loadApiKey()
      if (!apiKey) return
      const origin = loadOrigin() || API_ORIGIN

      const assistant: AssistantMsg = reuse
        ? reuse.prefix
        : emptyAssistant(useThinking)
      const started: Session = reuse
        ? base
        : { ...base, messages: [...base.messages, assistant], updatedAt: now() }
      persist([...sessions.filter((s) => s.id !== started.id), started])
      setActiveId(started.id)
      setStreaming(true)
      indexMapRef.current = new Map()

      const body = buildCreateMessageRequest(history, question, {
        thinking: useThinking,
        roleDirective: extras?.roleDirective,
        memoryPrompt: extras?.memoryPrompt,
        prefix: reuse?.prefix ?? null,
      })
      const controller = new AbortController()
      abortRef.current = controller

      const patchAssistant = (patch: Partial<AssistantMsg>) => {
        setSessions((prev) => {
          const next = prev.map((s) => {
            if (s.id !== started.id) return s
            const msgs = s.messages.map((m) =>
              m.id === assistant.id && m.role === 'assistant' ? ({ ...m, ...patch } as AssistantMsg) : m,
            )
            return { ...s, messages: msgs, updatedAt: now() }
          })
          next.forEach(upsertSession)
          return next
        })
      }

      try {
        await streamMessage(
          apiKey,
          origin,
          body,
          (ev) => {
            if (ev.type === 'message_stop') {
              patchAssistant({ status: 'DONE' })
              return
            }
            setSessions((prev) => {
              const next = prev.map((s) => {
                if (s.id !== started.id) return s
                const msgs = s.messages.map((m) => {
                  if (m.id !== assistant.id || m.role !== 'assistant') return m
                  return applyEvent(m, ev, indexMapRef.current)
                })
                return { ...s, messages: msgs, updatedAt: now() }
              })
              next.forEach(upsertSession)
              return next
            })
          },
          controller.signal,
        )
      } catch (e) {
        const err = e instanceof ApiError ? e : new ApiError('protocol', String(e))
        patchAssistant({
          status: 'ERROR',
          error: { kind: err.kind, message: err.message, status: err.status, retryable: false },
        })
      } finally {
        setStreaming(false)
        abortRef.current = null
      }
    },
    [sessions, persist],
  )

  const send = useCallback(
    async (text: string) => {
      const content = text.trim()
      if (streaming || uploading) return
      if (!content && attachments.length === 0) return
      const history = active?.messages ?? []
      const userMsg: UserMsg = {
        role: 'user',
        id: uid(),
        content,
        files: attachments,
        createdAt: now(),
        parentId: null,
        selectedChildId: null,
      }

      let base: Session
      if (active) {
        base = { ...active, messages: [...active.messages, userMsg], updatedAt: now() }
      } else {
        base = {
          id: uid(),
          title: (content || attachments[0]?.name || '新对话').slice(0, 24),
          createdAt: now(),
          updatedAt: now(),
          messages: [userMsg],
          rootMessageId: userMsg.id,
          contextCheckpoints: [],
          roleId: pendingRoleId,
        }
      }
      setInput('')
      setAttachments([])
      const extras = composeExtras(activeRoleId, content)
      await runStream(base, history, userMsg, thinking, extras)
    },
    [active, activeRoleId, pendingRoleId, streaming, uploading, attachments, thinking, runStream, composeExtras],
  )

  const regenerate = useCallback(async () => {
    if (!active || streaming) return
    let lastUserIdx = -1
    for (let i = active.messages.length - 1; i >= 0; i--) {
      if (active.messages[i].role === 'user') {
        lastUserIdx = i
        break
      }
    }
    if (lastUserIdx < 0) return
    const question = active.messages[lastUserIdx]
    if (question.role !== 'user') return
    const history = active.messages.slice(0, lastUserIdx)
    const base: Session = {
      ...active,
      messages: active.messages.slice(0, lastUserIdx + 1),
      updatedAt: now(),
    }
    const extras = composeExtras(active.roleId, question.content)
    await runStream(base, history, question, thinking, extras)
  }, [active, streaming, thinking, runStream, composeExtras])

  const continueReply = useCallback(
    async (messageId: string) => {
      if (!active || streaming) return
      const msgs = active.messages
      let lastUserIdx = -1
      let lastAsstIdx = -1
      for (let i = msgs.length - 1; i >= 0; i--) {
        if (lastAsstIdx < 0 && msgs[i].role === 'assistant') lastAsstIdx = i
        if (lastUserIdx < 0 && msgs[i].role === 'user') lastUserIdx = i
      }
      if (lastAsstIdx < 0 || lastUserIdx < 0) return
      const previous = msgs[lastAsstIdx]
      if (previous.role !== 'assistant' || previous.id !== messageId) return
      if (!canContinueReply(previous)) return
      const question = msgs[lastUserIdx]
      if (question.role !== 'user') return
      // 续写复用原回复 id：重置为 PENDING、清错误与停止原因，新流追加在原块之后。
      const reset: AssistantMsg = { ...previous, status: 'PENDING', stopReason: null, error: null }
      const base: Session = {
        ...active,
        messages: msgs.map((m) => (m.id === messageId ? reset : m)),
        updatedAt: now(),
      }
      const history = msgs.slice(0, lastUserIdx)
      const extras = composeExtras(active.roleId, question.content)
      await runStream(base, history, question, thinking, extras, { prefix: reset })
    },
    [active, streaming, thinking, runStream, composeExtras],
  )

  const setReaction = useCallback(
    (messageId: string, reaction: string | null) => {
      setSessions((prev) => {
        const next = prev.map((s) => {
          if (s.id !== active?.id) return s
          const msgs = s.messages.map((m) =>
            m.id === messageId && m.role === 'assistant' ? { ...m, reaction } : m,
          )
          return { ...s, messages: msgs, updatedAt: now() }
        })
        next.forEach(upsertSession)
        return next
      })
    },
    [active],
  )

  const stop = useCallback(() => {
    abortRef.current?.abort()
  }, [])

  const toggleThinking = useCallback(() => {
    setThinking((v) => {
      saveThinking(!v)
      return !v
    })
  }, [])

  return {
    sessions,
    active,
    activeId,
    activeRoleId,
    setRole,
    input,
    setInput,
    thinking,
    toggleThinking,
    streaming,
    attachments,
    uploading,
    addFiles,
    removeAttachment,
    newSession,
    selectSession,
    removeSession,
    send,
    regenerate,
    continueReply,
    setReaction,
    stop,
  }
}
