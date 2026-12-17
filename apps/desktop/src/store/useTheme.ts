import { useEffect, useState } from 'react'
import { loadTheme, saveTheme, type ThemeMode } from './sessionStore'

/** 应用主题：light/dark/system；system 跟随系统配色并监听变化。 */
export function useTheme() {
  const [mode, setMode] = useState<ThemeMode>(() => loadTheme())

  useEffect(() => {
    const apply = () => {
      const dark =
        mode === 'dark' ||
        (mode === 'system' && window.matchMedia('(prefers-color-scheme: dark)').matches)
      document.documentElement.dataset.theme = dark ? 'dark' : 'light'
    }
    apply()
    const mq = window.matchMedia('(prefers-color-scheme: dark)')
    mq.addEventListener('change', apply)
    return () => mq.removeEventListener('change', apply)
  }, [mode])

  const setTheme = (v: ThemeMode) => {
    saveTheme(v)
    setMode(v)
  }

  return { mode, setTheme }
}
