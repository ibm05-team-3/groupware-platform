import { AllCommunityModule, ModuleRegistry } from 'ag-grid-community'
import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import { BrowserRouter } from 'react-router'
import App from './App.tsx'
// 글꼴을 앱에 포함: PC 에 Pretendard 가 없으면 맑은 고딕으로 그려지는데, 16px 굵게에서 일부 글자(예: '주')만 얇게 보인다
import 'pretendard/dist/web/variable/pretendardvariable-dynamic-subset.css'
import './index.css'

// AG Grid 커뮤니티(무료) 기능 전체 등록. 엔터프라이즈 기능(트리 데이터, 엑셀 내보내기 등)은 쓰지 않는다.
ModuleRegistry.registerModules([AllCommunityModule])

createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <BrowserRouter>
      <App />
    </BrowserRouter>
  </StrictMode>,
)
