import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'
import tailwindcss from '@tailwindcss/vite'

const gateway = {
  target: 'http://localhost:8081',
  changeOrigin: true,
  configure(proxy) {
    proxy.on('proxyReq', (proxyReq) => {
      proxyReq.removeHeader('origin')
    })
  },
}

/** 루프백 호스트 요청을 로컬 등록 도메인으로 돌려 세션 쿠키 Domain 과 맞춘다. */
function localDomainRedirect() {
  return {
    name: 'local-domain-redirect',
    configureServer(server) {
      server.middlewares.use((req, res, next) => {
        const hostHeader = req.headers.host ?? ''
        const hostname = hostHeader.split(':')[0].toLowerCase().replace(/\.$/, '')
        const port = hostHeader.includes(':') ? hostHeader.slice(hostHeader.indexOf(':')) : ''
        let target = ''
        if (hostname === 'localhost') target = 'lvh.me'
        else if (hostname.endsWith('.localhost')) target = `${hostname.slice(0, -'.localhost'.length)}.lvh.me`
        if (!target) {
          next()
          return
        }
        res.writeHead(302, { Location: `http://${target}${port}${req.url ?? '/'}` })
        res.end()
      })
    },
  }
}

// https://vite.dev/config/
export default defineConfig({
  plugins: [
    react(),
    tailwindcss(),
    localDomainRedirect(),
  ],
  server: {
    host: true,
    port: 3000,
    allowedHosts: ['.lvh.me'],
    proxy: {
      '/user-service': gateway,
      '/hr-service': gateway,
      '/ai-service': gateway,
      '/approval-service': gateway,
      '/payroll-service': gateway,
      '/attendance-service': gateway,
    },
  },
})