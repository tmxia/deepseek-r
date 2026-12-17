import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'

// Electron 渲染层构建：base 用相对路径，便于 file:// 加载打包产物。
export default defineConfig({
  base: './',
  plugins: [react()],
  build: {
    outDir: 'dist',
    emptyOutDir: true,
  },
  server: {
    port: 5173,
    strictPort: true,
  },
})
