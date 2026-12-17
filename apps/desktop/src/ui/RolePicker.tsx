import { BUILTIN_ROLES, GENERAL_ROLE_ID } from '../models/profile'
import { loadRoles } from '../store/profileStore'

interface RolePickerProps {
  value: string | null
  onChange: (id: string) => void
}

export function RolePicker({ value, onChange }: RolePickerProps) {
  const custom = loadRoles()
  const current = value ?? GENERAL_ROLE_ID
  return (
    <select className="role-picker" value={current} onChange={(e) => onChange(e.target.value)} title="选择角色">
      {BUILTIN_ROLES.map((r) => (
        <option key={r.id} value={r.id}>
          {r.labelZh}
        </option>
      ))}
      {custom.map((r) => (
        <option key={r.id} value={r.id}>
          {r.name}
        </option>
      ))}
    </select>
  )
}
