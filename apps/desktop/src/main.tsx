import { createRoot } from 'react-dom/client'
import App from './App'
import 'katex/dist/katex.min.css'
import 'highlight.js/styles/github.css'
import './theme/theme.css'

const container = document.getElementById('root')
if (!container) throw new Error('root element not found')

createRoot(container).render(<App />)
