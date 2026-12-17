const { app, BrowserWindow, Menu } = require('electron')
const path = require('path')

// Electron 主进程（本轮占位骨架）：窗口尺寸/最小尺寸对齐现有桌面端，
// 加载 Vite dev server（开发）或打包后的 dist/index.html（生产）。
// 托盘、原生菜单、文件对话框、本地存储 IPC 桥后续按官方桌面形态补齐。

const isDev = !app.isPackaged && Boolean(process.env.VITE_DEV_SERVER_URL)

function createWindow() {
  const win = new BrowserWindow({
    width: 1280,
    height: 800,
    minWidth: 960,
    minHeight: 600,
    title: 'DeepSeek-R',
    backgroundColor: '#ffffff',
    webPreferences: {
      preload: path.join(__dirname, 'preload.js'),
      contextIsolation: true,
      nodeIntegration: false,
      sandbox: true,
    },
  })

  // 本轮先不挂原生菜单栏，后续补「应用 / 编辑」菜单与快捷键。
  Menu.setApplicationMenu(null)

  if (isDev) {
    win.loadURL(process.env.VITE_DEV_SERVER_URL)
  } else {
    win.loadFile(path.join(__dirname, '..', 'dist', 'index.html'))
  }
}

app.whenReady().then(() => {
  createWindow()
  app.on('activate', () => {
    if (BrowserWindow.getAllWindows().length === 0) createWindow()
  })
})

app.on('window-all-closed', () => {
  if (process.platform !== 'darwin') app.quit()
})
