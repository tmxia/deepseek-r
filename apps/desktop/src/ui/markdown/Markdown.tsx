import { isValidElement, type ReactNode } from 'react'
import ReactMarkdown, { type Components } from 'react-markdown'
import remarkGfm from 'remark-gfm'
import remarkMath from 'remark-math'
import rehypeHighlight from 'rehype-highlight'
import rehypeKatex from 'rehype-katex'
import { CodeBlock } from './CodeBlock'
import { MermaidBlock } from './MermaidBlock'

function textOf(node: ReactNode): string {
  if (node == null || typeof node === 'boolean') return ''
  if (typeof node === 'string' || typeof node === 'number') return String(node)
  if (Array.isArray(node)) return node.map(textOf).join('')
  if (typeof node === 'object' && 'props' in (node as { props?: { children?: ReactNode } })) {
    return textOf((node as { props: { children?: ReactNode } }).props.children)
  }
  return ''
}

function langOf(child: ReactNode): string | undefined {
  if (!isValidElement(child)) return undefined
  const className = (child.props as { className?: string }).className || ''
  return /language-(\w+)/.exec(className)?.[1]
}

const components: Components = {
  pre({ children }) {
    const lang = langOf(children)
    const code = textOf(children)
    if (lang === 'mermaid') return <MermaidBlock code={code} />
    return <CodeBlock lang={lang}>{children}</CodeBlock>
  },
}

export function Markdown({ text }: { text: string }) {
  return (
    <div className="markdown-body">
      <ReactMarkdown
        remarkPlugins={[remarkGfm, remarkMath]}
        rehypePlugins={[rehypeKatex, rehypeHighlight]}
        components={components}
      >
        {text}
      </ReactMarkdown>
    </div>
  )
}
