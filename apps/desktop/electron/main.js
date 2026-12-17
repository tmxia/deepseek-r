const { app, BrowserWindow, Menu, ipcMain, dialog, shell } = require('electron')
const { join, basename, isAbsolute } = require('node:path')
const fs = require('node:fs/promises')

// Electron 主进程：窗口生命周期、单实例锁、原生菜单/快捷键、IPC 落盘桥。
// 与官方 deepseek-harness 桌面端同源形态（contextIsolation + 受控 preload），
// 仅保留聊天客户端所需子集；官方的 host-process/project-manager/policy 等私有模块不照搬。

const isDev = !app.isPackaged && Boolean(process.env.VITE_DEV_SERVER_URL)

/** 单实例：拒绝重复启动，第二实例唤起已存在的主窗口。 */
const gotSingleInstanceLock = app.requestSingleInstanceLock()
if (!gotSingleInstanceLock) {
  app.quit()
}

let mainWindow = null

function chatDataDir() {
  return join(app.getPath('userData'), 'chat')
}

/** 校验落盘文件名：禁止路径穿越，仅保留安全段。 */
function safeFileName(name) {
  const base = basename(String(name ?? ''))
  if (!base || base === '.' || base === '..' || base.includes('/') || base.includes('\\')) {
    return null
  }
  return base
}

async function readJsonFile(name) {
  const file = safeFileName(name)
  if (!file) throw new Error('invalid file name')
  const dir = chatDataDir()
  const target = join(dir, file)
  if (isAbsolute(target) && !target.startsWith(dir)) throw new Error('path outside data dir')
  try {
    const raw = await fs.readFile(target, 'utf8')
    return JSON.parse(raw)
  } catch (err) {
    if (err && err.code === 'ENOENT') return null
    throw err
  }
}

async function writeJsonFile(name, data) {
  const file = safeFileName(name)
  if (!file) throw new Error('invalid file name')
  const dir = chatDataDir()
  const target = join(dir, file)
  if (isAbsolute(target) && !target.startsWith(dir)) throw new Error('path outside data dir')
  await fs.mkdir(dir, { recursive: true })
  await fs.writeFile(target, JSON.stringify(data), 'utf8')
  return true
}

async function deleteJsonFile(name) {
  const file = safeFileName(name)
  if (!file) throw new Error('invalid file name')
  const dir = chatDataDir()
  const target = join(dir, file)
  if (isAbsolute(target) && !target.startsWith(dir)) throw new Error('path outside data dir')
  await fs.rm(target, { force: true })
  return true
}

async function listSessionFiles() {
  const dir = chatDataDir()
  await fs.mkdir(dir, { recursive: true })
  const entries = await fs.readdir(dir)
  const out = []
  for (const name of entries) {
    if (!name.endsWith('.json')) continue
    const safe = safeFileName(name)
    if (!safe) continue
    try {
      const raw = await fs.readFile(join(dir, safe), 'utf8')
      out.push(JSON.parse(raw))
    } catch {
      /* 跳过损坏文件，不阻断启动 */
    }
  }
  return out
}

/** 标准原生菜单：编辑/视图/帮助，加速器对齐 Windows/macOS 桌面惯例。 */
function buildMenu(win) {
  const edit = {
    label: '编辑',
    submenu: [
      { label: '撤销', accelerator: 'CmdOrCtrl+Z', role: 'undo' },
      { label: '重做', accelerator: 'CmdOrCtrl+Y', role: 'redo' },
      { type: 'separator' },
      { label: '剪切', accelerator: 'CmdOrCtrl+X', role: 'cut' },
      { label: '复制', accelerator: 'CmdOrCtrl+C', role: 'copy' },
      { label: '粘贴', accelerator: 'CmdOrCtrl+V', role: 'paste' },
      { label: '全选', accelerator: 'CmdOrCtrl+A', role: 'selectAll' },
    ],
  }
  const view = {
    label: '视图',
    submenu: [
      { label: '放大', accelerator: 'CmdOrCtrl+=', role: 'zoomIn' },
      { label: '缩小', accelerator: 'CmdOrCtrl+-', role: 'zoomOut' },
      { label: '重置缩放', accelerator: 'CmdOrCtrl+0', role: 'resetZoom' },
      { type: 'separator' },
      { label: '全屏', accelerator: 'F11', role: 'togglefullscreen' },
      { label: '重载', accelerator: 'CmdOrCtrl+R', role: 'reload' },
      { label: '开发者工具', accelerator: 'CmdOrCtrl+Shift+I', role: 'toggleDevTools' },
    ],
  }
  const file = {
    label: '文件',
    submenu: [
      { label: '关闭窗口', accelerator: 'CmdOrCtrl+W', role: 'close' },
    ],
  }
  const help = {
    label: '帮助',
    submenu: [
      {
        label: '关于',
        click: () => {
          dialog.showMessageBox(win, {
            type: 'info',
            title: '关于 DeepSeek-R',
            message: 'DeepSeek-R',
            detail: `版本 ${app.getVersion()}\nElectron ${process.versions.electron} · Node ${process.versions.node}`,
          })
        },
      },
    ],
  }
  const mac = process.platform === 'darwin'
  const template = mac ? [file, edit, view, help] : [file, edit, view, help]
  Menu.setApplicationMenu(Menu.buildFromTemplate(template))
}

function createWindow() {
  mainWindow = new BrowserWindow({
    width: 1280,
    height: 800,
    minWidth: 960,
    minHeight: 600,
    title: 'DeepSeek-R',
    backgroundColor: '#ffffff',
    autoHideMenuBar: false,
    webPreferences: {
      preload: join(__dirname, 'preload.js'),
      contextIsolation: true,
      nodeIntegration: false,
      sandbox: true,
      spellcheck: false,
    },
  })

  buildMenu(mainWindow)

  // 外部链接一律交给系统浏览器，不在应用内导航。
  mainWindow.webContents.setWindowOpenHandler(({ url }) => {
    if (/^https?:\/\//.test(url)) {
      void shell.openExternal(url)
      return { action: 'deny' }
    }
    return { action: 'deny' }
  })

  if (isDev) {
    mainWindow.loadURL(process.env.VITE_DEV_SERVER_URL)
  } else {
    mainWindow.loadFile(join(__dirname, '..', 'dist', 'index.html'))
  }

  mainWindow.on('closed', () => {
    mainWindow = null
  })
}

// ---------- IPC 受控通道 ----------

ipcMain.handle('desktop:getVersion', () => app.getVersion())
ipcMain.handle('desktop:readJson', (_event, name) => readJsonFile(name))
ipcMain.handle('desktop:writeJson', (_event, name, data) => writeJsonFile(name, data))
ipcMain.handle('desktop:deleteJson', (_event, name) => deleteJsonFile(name))
ipcMain.handle('desktop:listSessions', () => listSessionFiles())

app.on('second-instance', () => {
  if (mainWindow) {
    if (mainWindow.isMinimized()) mainWindow.restore()
    mainWindow.focus()
  }
})

app.whenReady().then(() => {
  createWindow()
  app.on('activate', () => {
    if (BrowserWindow.getAllWindows().length === 0) createWindow()
  })
})

app.on('window-all-closed', () => {
  if (process.platform !== 'darwin') app.quit()
})
