import { createRoot } from 'react-dom/client'
import { BrowserRouter } from 'react-router'
// 인사관리와 같은 글꼴(Pretendard)을 앱에 포함
import 'pretendard/dist/web/variable/pretendardvariable-dynamic-subset.css'
import './index.css'
import App from './App.jsx'

createRoot(document.getElementById('root')).render(
  <BrowserRouter>
    <App />
  </BrowserRouter>
)
