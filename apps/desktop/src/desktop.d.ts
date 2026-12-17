// preload contextBridge 暴露的受控桌面桥类型（electron/preload.js）。

export interface DesktopBridge {
  /** 操作系统平台：win32 / darwin / linux。 */
  platform: string
  /** 读取主进程用户数据目录 chat/<name> 下的 JSON；不存在返回 null。 */
  readJson: <T = unknown>(name: string) => Promise<T | null>
  /** 写入主进程用户数据目录 chat/<name> 下的 JSON。 */
  writeJson: (name: string, data: unknown) => Promise<boolean>
  /** 删除主进程用户数据目录 chat/<name> 下的 JSON。 */
  deleteJson: (name: string) => Promise<boolean>
  /** 列举主进程用户数据目录 chat/ 下全部会话 JSON。 */
  listSessions: <T = unknown>() => Promise<T[]>
  /** 应用版本号（来自 package.json / electron-builder）。 */
  getVersion: () => Promise<string>
}

declare global {
  interface Window {
    /** 仅在 Electron 壳内可用；浏览器/dev 直连时为 undefined。 */
    desktop?: DesktopBridge
  }
}
