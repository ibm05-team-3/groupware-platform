/**
 * @author 김정호
 * 작성일: 2026-12-08
 */

import { AllCommunityModule, ModuleRegistry } from 'ag-grid-community'
import { Navigate, Outlet, Route, Routes, useLocation } from 'react-router'
import { firstVisiblePath, sectionByKey, visibleGroups } from '../menuAccess'
import { useSessionPermissions } from '../sessionPermissions'
import SectionIndex from '../menuRedirect'
import { SideMenu } from './components/AppLayout'
import AppointmentPage from './pages/AppointmentPage'
import CommonCodePage from './pages/CommonCodePage'
import DepartmentCodePage from './pages/DepartmentCodePage'
import EmployeeInfoPage from './pages/EmployeeInfoPage'
import GradeCodePage from './pages/GradeCodePage'
import JobCodePage from './pages/JobCodePage'
import MyInfoPage from './pages/MyInfoPage'
import OrgChartPage from './pages/OrgChartPage'
import PositionCodePage from './pages/PositionCodePage'

// 인사관리 그리드는 AG Grid 커뮤니티 기능 전체를 쓴다 (hr-service/frontend/src/main.tsx 와 같음)
ModuleRegistry.registerModules([AllCommunityModule])

/** [인사관리 공통 틀] 팀 헤더 아래 인사관리 왼쪽 메뉴와 화면. 화면 소스는 hr-service/frontend/src 를 복사한 것 */
function HrLayout() {
  const { ready, permissions } = useSessionPermissions()
  const { pathname } = useLocation()
  const allowed = visibleGroups(permissions, sectionByKey('hr').groups).flatMap((group) => group.items.map((item) => item.to))
  if (ready && pathname !== '/hr' && !allowed.includes(pathname)) {
    return <Navigate to={firstVisiblePath(permissions, 'hr') || '/'} replace />
  }

  return (
    <div className="flex min-h-0 flex-1">
      <SideMenu />
      <section aria-label="인사관리 업무" className="min-w-0 flex-1 overflow-auto px-5 pb-6">
        <Outlet />
      </section>
    </div>
  )
}

/** [라우트] 회사 화면의 /hr 하위 경로. 화면 안 링크·즐겨찾기가 /hr/... 주소를 쓰므로 단독 실행과 같은 주소로 둔다 */
export default function HrRoutes() {
  return (
    <Routes>
      <Route element={<HrLayout />}>
        <Route index element={<SectionIndex section="hr" />} />
        <Route path="grades" element={<GradeCodePage />} />
        <Route path="positions" element={<PositionCodePage />} />
        <Route path="jobs" element={<JobCodePage />} />
        <Route path="departments" element={<DepartmentCodePage />} />
        <Route path="common-codes" element={<CommonCodePage />} />
        <Route path="org-charts" element={<OrgChartPage />} />
        <Route path="employees" element={<EmployeeInfoPage />} />
        <Route path="my-info" element={<MyInfoPage />} />
        <Route path="appointments" element={<AppointmentPage />} />
        <Route path="*" element={<SectionIndex section="hr" />} />
      </Route>
    </Routes>
  )
}
