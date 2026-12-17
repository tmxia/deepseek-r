// 构建常量：对齐现有 desktop BuildConfig / ApiConstants / Prompts。
export const API_ORIGIN = 'https://api.deepseek.com'
export const MODEL = 'deepseek-flash'
export const MAX_OUTPUT_TOKENS = 393_216
export const MODEL_WINDOW_TOKENS = 1_048_576

export const SYSTEM_PROMPT =
  '你是 DeepSeek，由深度求索公司开发的 AI 助手。使用与用户相同的语言作答，回答简洁、准确；' +
  '涉及代码时用 Markdown 代码块呈现，不编造未提供的信息。需要做数据对比或趋势图时，' +
  '用 mermaid xychart-beta 代码块：x-axis 写分类标签列表，y-axis 写单位与数值范围，' +
  'bar 或 line 写对应数值序列；不要用文字字符拼条形图。'

// 本轮精简：动态 max_tokens 估算、附件上传、缓存控制、上下文摘要、续传 prefix 链路后续迁。
export const FALLBACK_MAX_TOKENS = 4096
