const { contextBridge, ipcRenderer } = require('electron')

// 预加载桥：渲染层仅通过 window.desktop 访问受限的桌面能力，
// 保持 contextIsolation，不暴露 Node 能力。落盘读写与版本查询走主进程 IPC。
contextBridge.exposeInMainWorld('desktop', {
  platform: process.platform,
  getVersion: () => ipcRenderer.invoke('desktop:getVersion'),
  readJson: (name) => ipcRenderer.invoke('desktop:readJson', name),
  writeJson: (name, data) => ipcRenderer.invoke('desktop:writeJson', name, data),
  deleteJson: (name) => ipcRenderer.invoke('desktop:deleteJson', name),
  listSessions: () => ipcRenderer.invoke('desktop:listSessions'),
})
