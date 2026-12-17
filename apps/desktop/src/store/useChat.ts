// 聊天状态与流式链路：会话持久化、发送/停止、事件归约。
import { useCallback, useRef, useState } from 'react'
import type { AssistantMsg, Session, UserMsg } from '../models/types'
import { buildCreateMessageRequest } from '../api/protocol'
import { ApiError, streamMessage } from '../api/client'
import { API_ORIGIN } from '../api/config'
import { applyEvent } from './replyReducer'
import {
  deleteSession,
  loadApiKey,
  loadOrigin,
  loadSessions,
  loadThinking,
  saveThinking,
  upsertSession,
} from './sessionStore'

function now(): number {
  return Date.now()
}

function uid(): string {
  return crypto.randomUUID()
}

export function useChat() {
  const [sessions, setSessions] = useState<Session[]>(() => loadSessions())
  const [activeId, setActiveId] = useState<string | null>(null)
  const [input, setInput] = useState('')
  const [thinking, setThinking] = useState<boolean>(() => loadThinking())
  const [streaming, setStreaming] = useState(false)
  const abortRef = useRef<AbortController | null>(null)
  const indexMapRef = useRef<Map<number, number>>(new Map())

  const active = sessions.find((s) => s.id === activeId) ?? null

  const persist = useCallback((next: Session[]) => {
    setSessions(next)
    next.forEach(upsertSession)
  }, [])

  const newSession = useCallback(() => {
    setActiveId(null)
    setInput('')
  }, [])

  const selectSession = useCallback((id: string) => {
    setActiveId(id)
    setInput('')
  }, [])

  const removeSession = useCallback(
    (id: string) => {
      const next = sessions.filter((s) => s.id !== id)
      persist(next)
      deleteSession(id)
      if (activeId === id) setActiveId(next[0]?.id ?? null)
    },
    [sessions, activeId, persist],
  )

  const send = useCallback(
    async (text: string) => {
      const content = text.trim()
      if (!content || streaming) return
      const apiKey = loadApiKey()
      if (!apiKey) return
      const origin = loadOrigin() || API_ORIGIN

      const history = active?.messages ?? []
      const userMsg: UserMsg = {
        role: 'user',
        id: uid(),
        content,
        files: [],
        createdAt: now(),
        parentId: null,
        selectedChildId: null,
      }
      const assistantId = uid()
      const assistant: AssistantMsg = {
        role: 'assistant',
        id: assistantId,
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

      let base: Session
      if (active) {
        base = { ...active, messages: [...active.messages, userMsg, assistant], updatedAt: now() }
      } else {
        base = {
          id: uid(),
          title: content.slice(0, 24),
          createdAt: now(),
          updatedAt: now(),
          messages: [userMsg, assistant],
          rootMessageId: userMsg.id,
          contextCheckpoints: [],
          roleId: null,
        }
      }
      persist([...sessions.filter((s) => s.id !== base.id), base])
      setActiveId(base.id)
      setInput('')
      setStreaming(true)
      indexMapRef.current = new Map()

      const body = buildCreateMessageRequest(history, userMsg, { thinking })
      const controller = new AbortController()
      abortRef.current = controller

      const patchAssistant = (patch: Partial<AssistantMsg>) => {
        setSessions((prev) => {
          const next = prev.map((s) => {
            if (s.id !== base.id) return s
            const msgs = s.messages.map((m) =>
              m.id === assistantId && m.role === 'assistant' ? ({ ...m, ...patch } as AssistantMsg) : m,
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
                if (s.id !== base.id) return s
                const msgs = s.messages.map((m) => {
                  if (m.id !== assistantId || m.role !== 'assistant') return m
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
    [active, sessions, thinking, streaming, persist],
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
    input,
    setInput,
    thinking,
    toggleThinking,
    streaming,
    newSession,
    selectSession,
    removeSession,
    send,
    stop,
  }
}
