import { useEffect, useRef, useState } from 'react'
import { CodeBlock } from './CodeBlock'

interface MermaidBlockProps {
  code: string
}

export function MermaidBlock({ code }: MermaidBlockProps) {
  const hostRef = useRef<HTMLDivElement>(null)
  const [error, setError] = useState('')
  const [svg, setSvg] = useState('')
  const [theme, setTheme] = useState(() => document.documentElement.dataset.theme ?? 'light')
  const idRef = useRef(`mmd-${Math.random().toString(36).slice(2, 10)}`)

  useEffect(() => {
    const obs = new MutationObserver(() => {
      setTheme(document.documentElement.dataset.theme ?? 'light')
    })
    obs.observe(document.documentElement, { attributes: true, attributeFilter: ['data-theme'] })
    return () => obs.disconnect()
  }, [])

  useEffect(() => {
    let cancelled = false
    setError('')
    setSvg('')
    void (async () => {
      const mod = await import('mermaid')
      if (cancelled) return
      const mermaid = mod.default
      mermaid.initialize({
        startOnLoad: false,
        theme: theme === 'dark' ? 'dark' : 'default',
        securityLevel: 'loose',
        flowchart: { useMaxWidth: true },
      })
      try {
        const { svg: nextSvg } = await mermaid.render(idRef.current, code.trim())
        if (!cancelled) setSvg(nextSvg)
      } catch (e: unknown) {
        if (!cancelled) setError(e instanceof Error ? e.message : String(e))
      }
    })()
    return () => {
      cancelled = true
    }
  }, [code, theme])

  if (error) {
    return <CodeBlock lang="mermaid">{code}</CodeBlock>
  }

  return (
    <div className="mermaid-block" ref={hostRef} dangerouslySetInnerHTML={{ __html: svg }} />
  )
}
