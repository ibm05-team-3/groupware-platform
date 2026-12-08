/**
 * @author 조휘재
 * 작성일: 2026-12-07
 */

import { Navigate, Outlet, Route, Routes } from 'react-router'

import LoginPage from './pages/LoginPage'
import ScreenPage from './pages/ScreenPage'
import { usePlatformSession } from './session'

import { navigation, notFoundScreen, screens } from './navigation'

/** 본사 세션이 아니면 로그인으로 보낸다. 다른 로그인 세션이면 권한 안내를 같이 넘긴다. */
function RequirePlatform() {
  const session = usePlatformSession()

  if (session.status === 'loading') {
    return <p className="px-4 py-8 text-sm text-tool">확인 중</p>
  }
  if (session.platform) return <Outlet />
  return (
    <Navigate
      to="/login"
      replace
      state={session.authenticated ? { adminRequired: true } : null}
    />
  )
}

/** 관리자 웹 라우트. 로그인은 메뉴 화면과 따로 연다. */
function App() {
  return (
    // BrowserRouter는 main.jsx에 존재합니다.
    <Routes>

      {/* ==========================================
          1. 로그인 페이지
      ========================================== */}
      <Route
        path="/login"
        element={<LoginPage />}
      />

      {/* ==========================================
          2. 관리자 메뉴 화면 자동 연결

          navigation.js에 등록된 화면을
          자동으로 라우팅합니다.
          본사 세션이 없으면 로그인으로 보낸다.
      ========================================== */}
      <Route element={<RequirePlatform />}>
        <Route path="/" element={<Navigate to="/monitoring" replace />} />
        {screens.map((screen) => {
          const Page = screen.page

          return (
            <Route
              key={screen.to}
              path={screen.to}
              element={
                <Page title={screen.label} sections={navigation} />
              }
            />
          )
        })}

        {/* ==========================================
            3. 존재하지 않는 페이지
        ========================================== */}
        <Route
          path={notFoundScreen.to}
          element={
            <ScreenPage title={notFoundScreen.label} sections={navigation} />
          }
        />
      </Route>

    </Routes>
  )
}

export default App
