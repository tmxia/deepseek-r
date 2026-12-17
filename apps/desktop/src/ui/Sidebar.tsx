import type { SessionSummary } from '../models/types'
import { groupSessions } from '../store/grouping'

interface SidebarProps {
  summaries: SessionSummary[]
  activeId: string | null
  onNew: () => void
  onSelect: (id: string) => void
  onRemove: (id: string) => void
}

function formatTime(ts: number): string {
  const d = new Date(ts)
  const mm = String(d.getMonth() + 1).padStart(2, '0')
  const dd = String(d.getDate()).padStart(2, '0')
  const hh = String(d.getHours()).padStart(2, '0')
  const mi = String(d.getMinutes()).padStart(2, '0')
  return `${mm}-${dd} ${hh}:${mi}`
}

export function Sidebar({ summaries, activeId, onNew, onSelect, onRemove }: SidebarProps) {
  const groups = groupSessions(summaries, Date.now())
  return (
    <aside className="sidebar">
      <div className="sidebar-header">
        <button className="sidebar-new" onClick={onNew}>
          + 新对话
        </button>
      </div>
      <div className="sidebar-list">
        {groups.map((g) => (
          <div key={g.label}>
            <div className="sidebar-group-label">{g.label}</div>
            {g.items.map((s) => (
              <div
                key={s.id}
                className={`sidebar-item${s.id === activeId ? ' active' : ''}`}
                onClick={() => onSelect(s.id)}
                onContextMenu={(e) => {
                  e.preventDefault()
                  onRemove(s.id)
                }}
                title="右键删除会话"
              >
                <div className="sidebar-item-main">
                  <div className="sidebar-item-title">{s.title || '新对话'}</div>
                  <div className="sidebar-item-time">{formatTime(s.updatedAt)}</div>
                </div>
                <button
                  className="sidebar-item-del"
                  title="删除会话"
                  onClick={(e) => {
                    e.stopPropagation()
                    onRemove(s.id)
                  }}
                >
                  ×
                </button>
              </div>
            ))}
          </div>
        ))}
        {summaries.length === 0 && <div className="sidebar-item-time">暂无会话</div>}
      </div>
    </aside>
  )
}
