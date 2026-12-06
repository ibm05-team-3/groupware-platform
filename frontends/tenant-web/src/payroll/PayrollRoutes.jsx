
import { useEffect, useState } from 'react'
import { Link, NavLink, Outlet, Route, Routes } from 'react-router'
import { payrollApi } from './api'
import { ErrorNotice, PageHeading } from './components/Controls'
import RunDetail from './runs/RunDetail'
import RunList from './runs/RunList'
import AdminPayslips from './payslips/AdminPayslips'
import MyPayslips from './payslips/MyPayslips'

const main = [
  ['', '급여 대시보드'], ['runs', '급여 정산'], ['extra-runs', '추가 급여'], ['payslips', '급여 명세서'],
  ['reports', '급여 조회'], ['assignments', '직원별 급여'],
]
const settings = [['elements', '급여 항목'], ['structures', '급여 체계'], ['withholding', '원천징수·4대보험']]
const personal = ['my-payslips', '내 급여명세서']

/** [급여 메뉴] 현재 급여 하위 경로를 표시하고 각 화면으로 이동한다. */
function MenuLink({ item, nested = false }) {
  const [path, label] = item
  return <NavLink end={!path} to={path ? '/payroll/' + path : '/payroll'} className={({ isActive }) =>
    'block rounded py-2.5 pr-2 ' + (nested ? 'pl-8 ' : 'pl-4 ')
    + (isActive ? 'bg-white font-semibold text-brand' : 'text-ink hover:bg-white/70')}>{label}</NavLink>
}

/** [급여 공통 틀] 팀 헤더 아래 고정 목록과 하위 화면을 연결한다. 변경 중 링크 이동을 확인한다. */
function PayrollLayout() {
  const [dirty, setDirty] = useState(false)
  function checkNavigation(event) {
    const link = event.target.closest('a[href]')
    if (dirty && link && !window.confirm('저장하지 않은 변경이 있어요. 이동할까요?')) event.preventDefault()
  }
  return <div onClickCapture={checkNavigation} className="grid min-h-[calc(100vh-4rem)] grid-cols-1 text-ink lg:grid-cols-[196px_minmax(0,1fr)]">
    <aside className="no-print border-line bg-label p-3 lg:border-r">
      <nav aria-label="급여 메뉴" className="grid gap-x-2 sm:grid-cols-3 lg:block">
        <div className="mb-2 px-4 pt-2 text-base font-bold sm:col-span-3">급여</div>
        {main.map((item) => <MenuLink key={item[0]} item={item} />)}
        <div className="mt-2 px-4 pt-2 font-bold sm:col-span-3">급여 설정</div>
        {settings.map((item) => <MenuLink key={item[0]} item={item} nested />)}
        <MenuLink item={personal} />
      </nav>
    </aside>
    <section aria-label="급여 업무" className="min-w-0 space-y-3 bg-white p-4 lg:p-5">
      <Outlet context={setDirty} />
    </section>
  </div>
}

/** [준비 중] 다음 급여 화면 경로에서 메뉴와 화면 이름을 보여 준다. */
function PendingPage({ title }) {
  return <>
    <PageHeading path={'급여 > ' + title} title={title} />
    <p className="border border-line p-4 text-tool">준비 중</p>
    <Link to="/payroll/runs" className="text-brand">급여 정산</Link>
  </>
}

/** [대시보드 자리] 기존 API 권한 확인 결과로 준비 중 또는 접근 안내를 표시한다. */
function DashboardPending() {
  const [result, setResult] = useState(null)
  useEffect(() => {
    const controller = new AbortController()
    payrollApi.dashboard(controller.signal).then(() => {
      if (!controller.signal.aborted) setResult({})
    }).catch((error) => { if (!controller.signal.aborted) setResult({ error }) })
    return () => controller.abort()
  }, [])
  if (result && !result.error) return <PendingPage title="급여 대시보드" />
  return <>
    <PageHeading path="급여 > 급여 대시보드" title="급여 대시보드" />
    <ErrorNotice error={result?.error} />
    {!result && <p role="status" className="text-tool">조회 중…</p>}
  </>
}

/** [라우트] 회사 화면의 /payroll 하위 경로를 급여 전용 레이아웃으로 연결한다. */
export default function PayrollRoutes() {
  return <Routes>
    <Route element={<PayrollLayout />}>
      <Route index element={<DashboardPending />} />
      <Route path="runs" element={<RunList />} />
      <Route path="runs/:runId" element={<RunDetail />} />
      <Route path="payslips" element={<AdminPayslips />} />
      <Route path="my-payslips" element={<MyPayslips />} />
      <Route path="my-payslips/:payslipId" element={<MyPayslips />} />
      {[...main.slice(2).filter(([path]) => path !== 'payslips'), ...settings].map(([path, title]) =>
        <Route key={path} path={path} element={<PendingPage title={title} />} />)}
      <Route path="*" element={<PendingPage title="급여" />} />
    </Route>
  </Routes>
}
