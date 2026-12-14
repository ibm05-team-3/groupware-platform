
import { useState } from 'react'
import { Link, Navigate, NavLink, Outlet, Route, Routes } from 'react-router'
import { firstVisiblePath, sectionByKey, visibleGroups } from '../menuAccess'
import { useSessionPermissions } from '../sessionPermissions'
import { PageHeading } from './components/Controls'
import Dashboard from './dashboard/Dashboard'
import Reports from './reports/Reports'
import RunDetail from './runs/RunDetail'
import RunList from './runs/RunList'
import Structures from './settings/Structures'
import Assignments from './settings/Assignments'
import Elements from './settings/Elements'
import Withholding from './settings/Withholding'
import AdminPayslips from './payslips/AdminPayslips'
import MyPayslips from './payslips/MyPayslips'

const menuClass = ({ isActive }) => (isActive ? 'menu-item active' : 'menu-item')

/** [급여 메뉴] 현재 급여 하위 경로를 표시하고 각 화면으로 이동한다. */
function MenuLink({ item }) {
  return <NavLink end={item.to === '/payroll'} to={item.to} className={menuClass}>{item.label}</NavLink>
}

/** [급여 공통 틀] 팀 헤더 아래 고정 목록과 하위 화면을 연결한다. 왼쪽 메뉴는 index.css 의 side-menu 를 쓴다. 변경 중 링크 이동을 확인한다. */
function PayrollLayout() {
  const { permissions } = useSessionPermissions()
  const groups = visibleGroups(permissions, sectionByKey('payroll').groups)
  const [dirty, setDirty] = useState(false)
  function checkNavigation(event) {
    const link = event.target.closest('a[href]')
    if (dirty && link && !window.confirm('저장하지 않은 변경이 있어요. 이동할까요?')) event.preventDefault()
  }
  return <div onClickCapture={checkNavigation} className="flex min-h-0 flex-1 text-ink">
    <aside className="side-menu no-print">
      <nav aria-label="급여 메뉴">
        {groups.map((group) => (
          <div key={group.label || group.items[0].to} className="menu-section">
            {group.label ? <div className="menu-group">{group.label}</div> : null}
            {group.items.map((item) => <MenuLink key={item.to} item={item} />)}
          </div>
        ))}
      </nav>
    </aside>
    <section aria-label="급여 업무" className="min-w-0 flex-1 overflow-auto bg-white px-5 pb-6">
      <Outlet context={setDirty} />
    </section>
  </div>
}

/** [준비 중] 다음 급여 화면 경로에서 메뉴와 화면 이름을 보여 준다. */
function PendingPage({ title }) {
  return <>
    <PageHeading path={'급여 > ' + title} title={title} />
    <p className="mt-3 border border-line p-4 text-tool">준비 중</p>
    <Link to="/payroll/runs" className="mt-3 block text-brand">급여 정산</Link>
  </>
}

/** 급여 홈. 대시보드 권한이 없으면 볼 수 있는 첫 급여 메뉴로 보낸다. */
function PayrollIndex() {
  const { ready, permissions } = useSessionPermissions()
  if (!ready) return <p role="status" className="p-4">메뉴를 불러오는 중…</p>
  const to = firstVisiblePath(permissions, 'payroll')
  if (to === '/payroll') return <Dashboard />
  if (to) return <Navigate to={to} replace />
  return <p className="p-4">이 메뉴를 볼 권한이 없습니다.</p>
}

/** [라우트] 회사 화면의 /payroll 하위 경로를 급여 전용 레이아웃으로 연결한다. */
export default function PayrollRoutes() {
  return <Routes>
    <Route element={<PayrollLayout />}>
      <Route index element={<PayrollIndex />} />
      <Route path="runs" element={<RunList key="REGULAR" />} />
      <Route path="runs/:runId" element={<RunDetail />} />
      <Route path="extra-runs" element={<RunList key="EXTRA" runType="EXTRA" />} />
      <Route path="extra-runs/:runId" element={<RunDetail runType="EXTRA" />} />
      <Route path="payslips" element={<AdminPayslips />} />
      <Route path="reports" element={<Reports />} />
      <Route path="structures" element={<Structures />} />
      <Route path="assignments" element={<Assignments />} />
      <Route path="elements" element={<Elements />} />
      <Route path="withholding" element={<Withholding />} />
      <Route path="settings/withholding" element={<Withholding />} />
      <Route path="my-payslips" element={<MyPayslips />} />
      <Route path="my-payslips/:payslipId" element={<MyPayslips />} />
      <Route path="*" element={<PendingPage title="급여" />} />
    </Route>
  </Routes>
}
