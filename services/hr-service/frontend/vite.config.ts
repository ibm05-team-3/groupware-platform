import tailwindcss from '@tailwindcss/vite'
import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'

// 개발 서버(5173)에서 /hr-service 요청을 백엔드(8083)로 넘긴다.
// → 브라우저 입장에서는 같은 주소라 CORS 설정이 필요 없다. (배포 시에는 Gateway 가 같은 역할)
// 게이트웨이처럼 앞 /hr-service 를 떼고 넘긴다 (StripPrefix=1): /hr-service/hr/employees → 백엔드 /hr/employees
export default defineConfig({
  plugins: [react(), tailwindcss()],
  server: {
    port: 5173,
    proxy: {
      // localhost 는 IPv6(::1)로 먼저 풀릴 수 있는데 백엔드는 127.0.0.1 에만 열려 있으므로 주소를 직접 쓴다
      // 키가 ^ 로 시작하면 정규식: /hr-service/ 로 시작하는 것만 (/hr-services 같은 다른 주소는 넘기지 않음)
      '^/hr-service/': {
        target: 'http://127.0.0.1:8083',
        rewrite: (path) => path.replace(/^\/hr-service(?=\/)/, ''),
      },
    },
  },
})
