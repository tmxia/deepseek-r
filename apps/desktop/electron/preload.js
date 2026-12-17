const { contextBridge } = require('electron')

// 预加载桥：渲染层通过 window.desktop 访问受限能力。
// 本轮仅暴露平台；后续文件对话框、本地路径、自动更新等经此通道暴露。
contextBridge.exposeInMainWorld('desktop', {
  platform: process.platform,
})
