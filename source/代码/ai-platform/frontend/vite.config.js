import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'

// 部署根路径：线上 nginx 以子路径 /ai-platform/ 挂载（http://host:port/ai-platform/）；本地开发同一前缀
const BASE = '/ai-platform/'

// 兼容本地旧书签，保留工作台的 agent 参数和本体页的 focus 参数。
const legacyLinks = {
  name: 'legacy-platform-links',
  configureServer(server) {
    server.middlewares.use((req, res, next) => {
      const url = req.url || ''
      if (req.method !== 'GET' || !/^\/(login|overview|ontology|knowledge|agent|tool|workflow|observe|eval|prompt|system)(?:\/|\?|$)/.test(url)) {
        return next()
      }
      res.writeHead(302, { Location: BASE + url.slice(1) })
      res.end()
    })
  },
}

export default defineConfig({
  base: BASE,
  plugins: [vue(), legacyLinks],
  server: {
    port: 5173,
    proxy: {
      '/ai-platform/api': {
        target: 'http://localhost:8080',
        changeOrigin: true,
        rewrite: (path) => path.replace(/^\/ai-platform/, ''),
      },
    },
  },
})
