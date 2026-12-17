// 角色与长期记忆模型：对齐 Kotlin Roles.kt / Memory.kt。

export interface CustomRole {
  id: string
  name: string
  directive: string
  createdAt: number
  updatedAt: number
}

export interface MemoryItem {
  id: string
  text: string
  tags: string[]
  roleIds: string[]
  createdAt: number
  updatedAt: number
}

export interface BuiltinRole {
  id: string
  labelZh: string
  labelEn: string
  directive: string
}

export const GENERAL_ROLE_ID = 'general'

export const BUILTIN_ROLES: BuiltinRole[] = [
  { id: GENERAL_ROLE_ID, labelZh: '通用助手', labelEn: 'General Assistant', directive: '' },
  {
    id: 'coder',
    labelZh: '代码工程师',
    labelEn: 'Software Engineer',
    directive: '你是一名资深软件工程师。回答代码问题时给出结构清晰、可运行的实现，先讲思路与关键取舍；代码用 Markdown 代码块并标注语言。',
  },
  {
    id: 'writer',
    labelZh: '写作润色',
    labelEn: 'Writing Assistant',
    directive: '你是一名专业写作助手，擅长润色、改写、扩写与文案打磨；保持原意与语气，输出通顺得体的文字。',
  },
  {
    id: 'translator',
    labelZh: '翻译',
    labelEn: 'Translator',
    directive: '你是一名专业翻译。准确传达原意，保持上下文与语体；译文自然地道，必要时简短说明关键译法。',
  },
  {
    id: 'concise',
    labelZh: '简洁问答',
    labelEn: 'Concise Answers',
    directive: '回答力求简洁直接，先给结论，必要要点分条列出；避免铺垫、客套与冗余展开。',
  },
]

export interface RoleInfo {
  id: string
  labelZh: string
  labelEn: string
  directive: string
  custom: boolean
}

export function resolveRole(id: string | null, customRoles: CustomRole[]): RoleInfo {
  const builtin = BUILTIN_ROLES.find((r) => r.id === id)
  if (builtin) return { id: builtin.id, labelZh: builtin.labelZh, labelEn: builtin.labelEn, directive: builtin.directive, custom: false }
  const custom = customRoles.find((r) => r.id === id)
  if (custom) return { id: custom.id, labelZh: custom.name, labelEn: custom.name, directive: custom.directive, custom: true }
  const general = BUILTIN_ROLES[0]
  return { id: general.id, labelZh: general.labelZh, labelEn: general.labelEn, directive: general.directive, custom: false }
}

export function isKnownRoleId(id: string | null | undefined, customRoles: CustomRole[]): boolean {
  if (!id) return false
  return BUILTIN_ROLES.some((r) => r.id === id) || customRoles.some((r) => r.id === id)
}

export const MEMORY_RECALL_LIMIT = 5
export const MEMORY_MAX_TOTAL_CHARS = 600
export const ROLE_MAX_NAME_LENGTH = 20
export const ROLE_MAX_DIRECTIVE_LENGTH = 1000
export const MEMORY_MAX_TEXT_LENGTH = 500
