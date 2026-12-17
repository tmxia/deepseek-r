import { useState, type ReactNode } from 'react'

function textOf(node: ReactNode): string {
  if (node == null || typeof node === 'boolean') return ''
  if (typeof node === 'string' || typeof node === 'number') return String(node)
  if (Array.isArray(node)) return node.map(textOf).join('')
  if (typeof node === 'object' && 'props' in (node as { props?: { children?: ReactNode } })) {
    return textOf((node as { props: { children?: ReactNode } }).props.children)
  }
  return ''
}

interface CodeBlockProps {
  lang?: string
  children: ReactNode
}

export function CodeBlock({ lang, children }: CodeBlockProps) {
  const [copied, setCopied] = useState(false)
  const codeText = textOf(children)

  const copy = async () => {
    try {
      await navigator.clipboard.writeText(codeText)
      setCopied(true)
      setTimeout(() => setCopied(false), 1600)
    } catch {
      /* 剪贴板不可用时静默 */
    }
  }

  return (
    <div className="code-block">
      <div className="code-block-head">
        <span className="code-block-lang">{lang || 'code'}</span>
        <button className="code-block-copy" onClick={() => void copy()}>
          {copied ? '已复制' : '复制'}
        </button>
      </div>
      <pre className="code-block-body">{children}</pre>
    </div>
  )
}
