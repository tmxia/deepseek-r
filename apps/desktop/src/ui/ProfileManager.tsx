// 角色与长期记忆管理界面：内置角色只读，自定义角色/记忆可增删。
import { useState } from 'react'
import {
  BUILTIN_ROLES,
  MEMORY_MAX_TEXT_LENGTH,
  ROLE_MAX_DIRECTIVE_LENGTH,
  ROLE_MAX_NAME_LENGTH,
  type CustomRole,
} from '../models/profile'
import {
  addMemory,
  addRole,
  clearMemories,
  countBoundToRole,
  loadMemories,
  loadMemoryEnabled,
  loadRoles,
  removeMemory,
  removeRole,
  saveMemoryEnabled,
} from '../store/profileStore'

export function ProfileManager() {
  const [roles, setRoles] = useState<CustomRole[]>(loadRoles)
  const [memories, setMemories] = useState(loadMemories)
  const [memoryEnabled, setMemoryEnabled] = useState(loadMemoryEnabled)
  const [name, setName] = useState('')
  const [directive, setDirective] = useState('')
  const [memText, setMemText] = useState('')
  const [notice, setNotice] = useState('')

  const refresh = () => {
    setRoles(loadRoles())
    setMemories(loadMemories())
  }

  const toggleMemory = () => {
    const next = !memoryEnabled
    saveMemoryEnabled(next)
    setMemoryEnabled(next)
  }

  const submitRole = () => {
    const role = addRole(name, directive)
    if (!role) {
      setNotice('请填写角色名称')
      return
    }
    setName('')
    setDirective('')
    refresh()
    setNotice('角色已添加')
  }

  const deleteRole = (id: string) => {
    const bound = countBoundToRole(id)
    if (bound > 0) {
      setNotice(`该角色绑定了 ${bound} 条记忆，请先删除对应记忆`)
      return
    }
    removeRole(id)
    refresh()
    setNotice('角色已删除')
  }

  const submitMemory = () => {
    const item = addMemory(memText, [], [])
    if (!item) {
      setNotice('请填写记忆内容')
      return
    }
    setMemText('')
    refresh()
    setNotice('记忆已添加')
  }

  const deleteMemory = (id: string) => {
    removeMemory(id)
    refresh()
  }

  return (
    <>
      <div className="settings-group">
        <label className="settings-label">长期记忆</label>
        <div className="settings-row">
          <button
            className={`action-btn${memoryEnabled ? ' active' : ''}`}
            onClick={toggleMemory}
          >
            {memoryEnabled ? '已开启' : '已关闭'}
          </button>
          <span className="balance-sub">召回偏好与事实，拼入系统提示</span>
        </div>
      </div>

      <div className="settings-group">
        <label className="settings-label">自定义角色</label>
        <div className="role-list">
          {BUILTIN_ROLES.map((r) => (
            <div className="profile-item" key={r.id}>
              <div className="sidebar-item-main">
                <div className="sidebar-item-title">{r.labelZh}</div>
                {r.directive && <div className="balance-sub">{r.directive}</div>}
              </div>
            </div>
          ))}
          {roles.map((r) => (
            <div className="profile-item" key={r.id}>
              <div className="sidebar-item-main">
                <div className="sidebar-item-title">{r.name}</div>
                {r.directive && <div className="balance-sub">{r.directive}</div>}
              </div>
              <button className="sidebar-item-del" onClick={() => deleteRole(r.id)}>
                ×
              </button>
            </div>
          ))}
        </div>
        <div className="settings-row">
          <input
            value={name}
            placeholder={`角色名称（≤${ROLE_MAX_NAME_LENGTH}）`}
            maxLength={ROLE_MAX_NAME_LENGTH}
            onChange={(e) => setName(e.target.value)}
          />
        </div>
        <textarea
          className="profile-textarea"
          value={directive}
          placeholder={`角色指令（≤${ROLE_MAX_DIRECTIVE_LENGTH}）`}
          maxLength={ROLE_MAX_DIRECTIVE_LENGTH}
          onChange={(e) => setDirective(e.target.value)}
        />
        <div className="settings-row">
          <button className="action-btn" onClick={submitRole}>
            添加角色
          </button>
        </div>
      </div>

      <div className="settings-group">
        <label className="settings-label">记忆条目（{memories.length}）</label>
        <div className="role-list">
          {memories.map((m) => (
            <div className="profile-item" key={m.id}>
              <div className="sidebar-item-main">
                <div className="sidebar-item-title">{m.text}</div>
                {m.tags.length > 0 && <div className="balance-sub">{m.tags.join('、')}</div>}
              </div>
              <button className="sidebar-item-del" onClick={() => deleteMemory(m.id)}>
                ×
              </button>
            </div>
          ))}
          {memories.length === 0 && <div className="balance-sub">暂无记忆条目</div>}
        </div>
        <textarea
          className="profile-textarea"
          value={memText}
          placeholder={`记住的偏好或事实（≤${MEMORY_MAX_TEXT_LENGTH}）`}
          maxLength={MEMORY_MAX_TEXT_LENGTH}
          onChange={(e) => setMemText(e.target.value)}
        />
        <div className="settings-row">
          <button className="action-btn" onClick={submitMemory}>
            添加记忆
          </button>
          {memories.length > 0 && (
            <button
              className="action-btn"
              onClick={() => {
                clearMemories()
                refresh()
                setNotice('已清空全部记忆')
              }}
            >
              清空全部
            </button>
          )}
        </div>
      </div>

      {notice && <div className="settings-saved">{notice}</div>}
    </>
  )
}
