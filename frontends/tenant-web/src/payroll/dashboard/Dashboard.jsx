
import { useEffect, useState } from 'react'
import { Link } from 'react-router'
import { payrollApi } from '../api'
import { Badge, ErrorNotice, HeaderButton, Metric, PageHeading, SearchField, SearchPanel, searchInputClass, StepBar } from '../components/Controls'
import { currentMonth, number, percent, quantity, won } from '../format'
import { runTypeConfig } from '../runs/runTypeConfig'

const linkClass = 'font-semibold text-brand hover:underline'
const panelClass = 'min-w-0 space-y-3 border border-line bg-white p-4'
const assignmentPath = '/payroll/assignments'
const runDetails = (runId, type) => runTypeConfig(type).path + '/' + runId

/** [정산 진행] 조회월 정기 정산의 단계를 상세 링크로 표시하고, 정산이 없으면 목록으로 안내한다. */
function RunProgress({ run }) {
  return <section aria-label="귀속월 정산 진행" className="mt-3">
    {run ? <StepBar actual={run.status} view={run.status} runPath={runDetails(run.runId)} /> :
      <div className="flex flex-wrap items-center justify-between gap-2 border border-line p-4">
        <p>이번 달 정산이 아직 없어요.</p>
        <Link to="/payroll/runs" className={linkClass}>정산 만들기</Link>
      </div>}
  </section>
}

/** [인건비 추이] 서버가 채운 12개월을 유지하고, 최댓값을 높이 기준으로 삼아 각 월의 금액을 표시한다. */
function LaborTrend({ trend }) {
  const peak = Math.max(0, ...trend.map(({ totalLaborCost }) => totalLaborCost ?? 0))
  return <section className={panelClass}>
    <h2 className="font-bold">최근 12개월 인건비</h2>
    <div className="overflow-x-auto pb-1">
      <ul aria-label="월별 인건비" className="grid min-w-[23rem] grid-cols-12 gap-1.5">
        {trend.map(({ month, totalLaborCost }) => {
          const [year, monthNo] = month.split('-')
          const label = year + '년 ' + monthNo + '월 인건비 ' + won(totalLaborCost)
          return <li key={month} className="min-w-0 text-center">
            <div className="flex h-44 items-end justify-center border-b border-line">
              <span role="img" aria-label={label} title={label}
                className={totalLaborCost == null ? 'text-tool' : 'w-4/5 bg-brand'}
                style={totalLaborCost == null ? undefined : {
                  height: (peak > 0 ? totalLaborCost / peak * 100 : 0) + '%', minHeight: 1,
                }}>
                {totalLaborCost == null ? '—' : null}
              </span>
            </div>
            <span className="mt-1.5 block whitespace-nowrap text-xs text-tool">{monthNo}월</span>
          </li>
        })}
      </ul>
    </div>
  </section>
}

/** [부서별 비중] 서버 순서와 ratio를 그대로 사용하고 금액과 비중을 함께 표시한다. */
function DepartmentCosts({ departments }) {
  return <section className={panelClass}>
    <h2 className="font-bold">부서별 비중</h2>
    {!departments.length && <p className="text-tool">확정된 인건비가 없습니다.</p>}
    <ul className="space-y-3">
      {departments.map(({ departmentName, totalLaborCost, ratio }, index) => {
        const name = departmentName ?? '(부서 없음)'
        const share = ratio == null ? '—' : quantity(ratio) + '%'
        const label = name + ' 인건비 ' + won(totalLaborCost) + ' · 비중 ' + share
        return <li key={index} className="space-y-1.5">
          <div className="flex flex-wrap justify-between gap-x-2 text-xs">
            <span className="font-semibold">{name}</span><span>{won(totalLaborCost)} · {share}</span>
          </div>
          <div role="img" aria-label={label} title={label} className="h-2 rounded bg-label">
            {ratio != null && <div className="h-full rounded bg-brand" style={{ width: ratio + '%' }} />}
          </div>
        </li>
      })}
    </ul>
  </section>
}

/** [할 일 건수] 남은 건에는 강조 토큰을 쓰고 0이나 누락 수치는 보조색으로 표시한다. */
function TodoCount({ value, unit }) {
  return <strong className={value > 0 ? 'text-check' : 'text-tool'}>{number(value)}{value == null ? '' : unit}</strong>
}

/** [할 일] HR 실패 시 배정 구역만 경고로 바꾸고 정산과 명세서 링크를 유지한다. */
function DashboardTodo({ todo }) {
  return <section className={panelClass}>
    <h2 className="font-bold">할 일</h2>
    {todo.warnings.includes('HR_UNAVAILABLE') ?
      <p role="status" className="border border-check bg-check/10 p-2">인사 정보를 불러오지 못했어요.</p> :
      <ul className="divide-y divide-line border-y border-line">
        {[['미배정', todo.unassigned], ['정보 누락', todo.missingInfo]].map(([label, value]) => <li key={label}>
          <Link to={assignmentPath} className="flex justify-between gap-2 py-2 hover:text-brand">
            <span>{label}</span><TodoCount value={value} unit="명" />
          </Link>
        </li>)}
      </ul>}
    <h3 className="font-semibold">진행 중인 정산</h3>
    {!todo.openRuns.length && <p className="text-tool">진행 중인 정산이 없습니다.</p>}
    <ul className="divide-y divide-line">
      {todo.openRuns.map((run) => <li key={run.runId} className="space-y-1.5 py-2">
        <div className="flex flex-wrap items-center gap-2">
          <Link className={linkClass} to={runDetails(run.runId, run.runType)}>{run.payMonth} {run.name}</Link>
          <Badge status={run.status} />
        </div>
        <div className="flex flex-wrap gap-x-3 text-xs">
          <Link className="hover:underline" to={'/payroll/payslips?payMonth=' + run.payMonth}>
            명세서 미발송 <TodoCount value={run.payslipNotSent} unit="건" />
          </Link>
          <span>미열람 <TodoCount value={run.payslipUnread} unit="건" /></span>
        </div>
      </li>)}
    </ul>
  </section>
}

/** [급여 대시보드] 귀속월 제출 → 8-1 조회 → 정산 진행, 확정 집계, 현재 할 일을 표시한다. */
export default function Dashboard() {
  const [query, setQuery] = useState(() => ({ month: currentMonth() }))
  const [response, setResponse] = useState(null)
  const loading = response?.query !== query
  const data = loading ? null : response.data
  const error = loading ? null : response.error

  useEffect(() => {
    const controller = new AbortController()
    payrollApi.dashboard(query.month, controller.signal).then((data) => {
      if (!controller.signal.aborted) setResponse({ query, data })
    }).catch((error) => { if (!controller.signal.aborted) setResponse({ query, error }) })
    return () => controller.abort()
  }, [query])

  /** [조회] 입력한 귀속월을 제출할 때 새 요청을 보낸다. */
  function search(event) {
    event.preventDefault()
    setQuery({ month: new FormData(event.currentTarget).get('month') })
  }

  return <>
    <PageHeading path="급여 > 급여 대시보드" title="급여 대시보드" actions={error?.status !== 403 &&
      <HeaderButton icon="search" type="submit" form="dashboard-search">조회</HeaderButton>} />
    {error?.status !== 403 && <form id="dashboard-search" onSubmit={search}>
      <SearchPanel>
        <SearchField label="귀속월"><input type="month" name="month" defaultValue={query.month} className={searchInputClass} required /></SearchField>
      </SearchPanel>
    </form>}
    <ErrorNotice error={error} className="mt-3" />
    {error?.status === 403 && <Link to="/payroll/my-payslips" className={'mt-3 block ' + linkClass}>내 급여명세서로</Link>}
    {loading && <p role="status" className="mt-3 text-tool">조회 중…</p>}
    {data && <>
      <RunProgress run={data.currentRun} />
      <div className="mt-3 grid gap-2 sm:grid-cols-2 xl:grid-cols-4">
        <Metric label="총 인건비" value={data.kpi.totalLaborCost == null ? '확정 전' : won(data.kpi.totalLaborCost)} emphasis />
        <Metric label="인원" value={data.kpi.headcount == null ? '확정 전' : number(data.kpi.headcount) + '명'} />
        <Metric label="1인 평균" value={data.kpi.averagePay == null ? '확정 전' : won(data.kpi.averagePay)} />
        <Metric label="전월 대비" value={data.kpi.changeRate == null ? '확정 전' : percent(data.kpi.changeRate)} />
      </div>
      <div className="mt-3 grid items-start gap-3 lg:grid-cols-2 2xl:grid-cols-[minmax(0,1.4fr)_minmax(0,1fr)_minmax(0,1fr)]">
        <LaborTrend trend={data.trend} />
        <DepartmentCosts departments={data.byDepartment} />
        <DashboardTodo todo={data.todo} />
      </div>
    </>}
  </>
}
