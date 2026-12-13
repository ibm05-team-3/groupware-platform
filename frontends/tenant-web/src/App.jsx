import { Routes, Route } from 'react-router'
import { lazy, Suspense } from 'react'

import UserLayout from './components/UserLayout'
import SubdomainHeader from './components/SubdomainHeader'
import AiDock from './ai/AiDock'
import MessengerProvider from './messenger/MessengerProvider'
import MessengerLauncher from './messenger/MessengerLauncher'

import HomePage from './pages/user/HomePage'
import SubdomainPage from './pages/SubdomainPage'
import MembershipLayout from './pages/membership/MembershipLayout'
import InvitePage from './pages/membership/InvitePage'
import PermissionAssignPage from './pages/membership/PermissionAssignPage'
import OrganizationSettingsPage from './pages/membership/OrganizationSettingsPage'
import { tenantSlug } from './tenantHost'
import SectionIndex from './menuRedirect'
import { SessionPermissionsProvider } from './sessionPermissions'
import LoginPage from './pages/user/LoginPage'
import SignupPage from './pages/user/SignupPage'
import SignupCheckEmailPage from './pages/user/SignupCheckEmailPage'
import SignupConfirmPage from './pages/user/SignupConfirmPage'
import PasswordResetPage from './pages/user/PasswordResetPage'
import InvitationAcceptPage from './pages/user/InvitationAcceptPage'
import TenantSelectPage from './pages/user/TenantSelectPage'
import TenantCreatePage from './pages/user/TenantCreatePage'
import LogoutPage from './pages/user/LogoutPage'

import ApprovalLayout from './pages/approval/ApprovalLayout'
import ApprovalInboxPage from './pages/approval/ApprovalInboxPage'
import ApprovalComposePage from './pages/approval/ApprovalComposePage'
import ApprovalDocumentDetailPage from './pages/approval/ApprovalDocumentDetailPage'
import ApprovalLineManagePage from './pages/approval/ApprovalLineManagePage'
import ApprovalFormManagePage from './pages/approval/ApprovalFormManagePage'

import AttendanceLayout from './pages/attendance/AttendanceLayout'
import MyCalendarPage from './pages/attendance/MyCalendarPage'
import LeavePage from './pages/attendance/LeavePage'
import AdminCalendarPage from './pages/attendance/AdminCalendarPage'
import HolidayPage from './pages/attendance/HolidayPage'
import DashboardPage from './pages/dashboard/DashboardPage'

import PrivacyPolicyPage from './pages/user/PrivacyPolicyPage'
import TermsPage from './pages/user/TermsPage'
import AccountSettingsPage from './pages/user/AccountSettingsPage'

const PayrollRoutes = lazy(() => import('./payroll/PayrollRoutes'))
const HrRoutes = lazy(() => import('./hr/HrRoutes'))
const MessengerPage = lazy(() => import('./messenger/MessengerPage'))

/** 테넌트 호스트로 들어온 화면. 헤더와 본문만 둔다. */
function SubdomainApp() {
  return (
    <SessionPermissionsProvider>
    <div className="flex min-h-dvh flex-col bg-white text-ink">
      <SubdomainHeader />
      <AiDock floating={(dock) => <MessengerLauncher {...dock} />}>
      <main className="flex min-h-full flex-col">
        <Routes>
          <Route path="/dashboard" element={<DashboardPage />} />
          <Route path="/hr/*" element={<Suspense fallback={<p role="status" className="p-4">인사 화면을 불러오는 중…</p>}><HrRoutes /></Suspense>} />
          <Route path="/payroll/*" element={<Suspense fallback={<p role="status" className="p-4">급여 화면을 불러오는 중…</p>}><PayrollRoutes /></Suspense>} />
          <Route path="/attendance" element={<AttendanceLayout />}>
            <Route index element={<SectionIndex section="attendance" />} />
            <Route path="dashboard" element={<DashboardPage />} />
            <Route path="me" element={<MyCalendarPage />} />
            <Route path="leaves" element={<LeavePage />} />
            <Route path="calendar" element={<AdminCalendarPage />} />
            <Route path="holidays" element={<HolidayPage />} />
          </Route>
          <Route path="/approvals" element={<ApprovalLayout />}>
            <Route index element={<SectionIndex section="approvals" />} />
            <Route path="inbox" element={<ApprovalInboxPage />} />
            <Route path="new" element={<ApprovalComposePage />} />
            <Route path="documents/:documentId" element={<ApprovalDocumentDetailPage />} />
            <Route path="documents/:documentId/edit" element={<ApprovalComposePage />} />
            <Route path="lines" element={<ApprovalLineManagePage />} />
            <Route path="forms" element={<ApprovalFormManagePage />} />
          </Route>
          <Route path="/messenger/:roomId?" element={<Suspense fallback={<p role="status" className="p-4">메신저를 불러오는 중…</p>}><MessengerPage /></Suspense>} />
          <Route path="/iam" element={<MembershipLayout />}>
            <Route index element={<InvitePage />} />
            <Route path="permissions" element={<PermissionAssignPage />} />
            <Route path="organization" element={<OrganizationSettingsPage />} />
          </Route>
          <Route path="/" element={<SubdomainPage />} />
          <Route path="*" element={null} />
        </Routes>
      </main>
      </AiDock>
    </div>
    </SessionPermissionsProvider>
  )
}

/** 회원 웹 라우트. 로그인·가입·메일 확인·비밀번호 재설정은 헤더와 푸터 밖에 둔다. */
function App() {
  if (tenantSlug(window.location.hostname)) {
    // 메신저는 헤더의 안 읽은 수 배지와 새 메시지 수신 때문에 테넌트 화면 전체를 감싼다.
    return (
      <MessengerProvider>
        <SubdomainApp />
      </MessengerProvider>
    )
  }

  return (
    // BrowserRouter 는 main.jsx 에 존재합니다.
    // 로그인(/login), 회원가입(/signup), 이메일 확인(/signup/check-email),
    // 비밀번호 또는 소셜 가입(/signup/confirm), 비밀번호 재설정(/password-reset),
    // 테넌트 선택(/tenants), 테넌트 생성(/tenants/new), 로그아웃(/logout)은
    // 이 레이아웃 밖에 두어 헤더와 풋터를 노출하지 않습니다.
    <Routes>
      {/**
       * @author 조휘재
       * 작성일: 2026-11-24
       */}
      <Route path="/login" element={<LoginPage />} />
      {/**
       * @author 조휘재
       * 작성일: 2026-11-24
       */}
      <Route path="/signup" element={<SignupPage />} />
      {/**
       * @author 조휘재
       * 작성일: 2026-11-24
       */}
      <Route path="/signup/check-email" element={<SignupCheckEmailPage />} />
      {/**
       * @author 조휘재
       * 작성일: 2026-11-24
       */}
      <Route path="/signup/confirm" element={<SignupConfirmPage />} />
      {/**
       * @author 조휘재
       * 작성일: 2026-11-24
       */}
      <Route path="/password-reset" element={<PasswordResetPage />} />
      {/**
       * @author 조휘재
       * 작성일: 2026-12-03
       */}
      <Route path="/invitations/accept" element={<InvitationAcceptPage />} />
      {/**
       * @author 조휘재
       * 작성일: 2026-11-24
       */}
      <Route path="/tenants" element={<TenantSelectPage />} />
      {/**
       * @author 조휘재
       * 작성일: 2026-11-24
       */}
      <Route path="/tenants/new" element={<TenantCreatePage />} />
      {/**
       * @author 조휘재
       * 작성일: 2026-11-24
       */}
      <Route path="/logout" element={<LogoutPage />} />

      {/**
       * @author 조휘재
       * 작성일: 2026-11-24
       */}
      <Route element={<UserLayout />}>

        {/**
         * @author 조휘재
         * 작성일: 2026-11-24
         */}
        <Route path="/" element={<HomePage />} />
        {/**
         * @author 조휘재
         * 작성일: 2026-11-24
         */}
        <Route path="/privacy" element={<PrivacyPolicyPage />} />
        {/**
         * @author 조휘재
         * 작성일: 2026-12-07
         */}
        <Route path="/terms" element={<TermsPage />} />
        {/**
         * @author 조휘재
         * 작성일: 2026-12-04
         */}
        <Route path="/my/settings" element={<AccountSettingsPage />} />

      </Route>
    </Routes>
  )
}

export default App
