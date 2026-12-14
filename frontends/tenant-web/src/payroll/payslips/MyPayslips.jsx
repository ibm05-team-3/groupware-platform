
import { useEffect, useState } from 'react'
import { Link, useNavigate, useParams, useSearchParams } from 'react-router'
import { payrollApi } from '../api'
import { Badge, ErrorNotice, HeaderButton, PageHeading, SearchField, SearchPanel, searchInputClass } from '../components/Controls'
import { currentMonth, won } from '../format'
import PayslipDocument from './PayslipDocument'
import { runKind } from './payslipFormat'

const listPath = '/payroll/my-payslips'

/** [내 명세서 목록] 선택 연도의 6-6 응답을 표시한다. 선택 링크가 첫 열람 요청을 시작한다. */
function MySlipList({ year, selected, response, refreshYear }) {
  const missingLink = response?.error?.code === 'MY_EMPLOYEE_NOT_LINKED'
  return <aside className="no-print min-w-0 space-y-3 overflow-hidden border border-line bg-white p-3">
    {missingLink ? <p role="alert" className="border border-check bg-check/10 p-3">
      직원 정보와 연결되지 않은 계정이에요. 인사 담당자에게 문의해 주세요.
    </p> : <>
      <form id="my-payslip-year" onSubmit={refreshYear} className="min-w-0">
        <SearchPanel>
          <SearchField label="연도" fill><input key={year} type="number" name="year" min={1} max={9999} defaultValue={year}
            className={searchInputClass} required /></SearchField>
        </SearchPanel>
      </form>
      <ErrorNotice error={response?.error} />
      {!response && <p role="status" className="text-tool">명세서를 불러오는 중…</p>}
      {response?.rows?.length === 0 && <p className="border border-line p-3 text-tool">공개된 명세서가 없습니다.</p>}
      {!!response?.rows?.length && <ul aria-label="공개된 명세서" className="max-h-[34rem] divide-y divide-line overflow-y-auto border border-line">
        {response.rows.map((slip) => <li key={slip.payslipId}>
          <Link aria-current={String(slip.payslipId) === selected ? 'true' : undefined}
            to={listPath + '/' + slip.payslipId + '?year=' + year}
            className={'grid grid-cols-[minmax(0,1fr)_auto] items-center gap-2 px-3 py-2.5 hover:bg-label '
              + (String(slip.payslipId) === selected ? 'bg-label text-brand' : '')}>
            <span className="font-semibold">{Number(slip.payMonth.slice(5))}월 {runKind(slip)}</span>
            {slip.isNew && <Badge tone="warning">NEW</Badge>}
            <span className="col-span-2 text-xs text-tool">{won(slip.totalNet)}</span>
          </Link>
        </li>)}
      </ul>}
    </>}
  </aside>
}

/** [내 급여명세서] 선택 ID의 6-7 본문을 열고, 열람 성공 뒤 6-6을 다시 읽는다. */
export default function MyPayslips() {
  const { payslipId } = useParams()
  const [params] = useSearchParams()
  const navigate = useNavigate()
  const filter = Number(params.get('year'))
  const year = Number.isInteger(filter) && filter >= 1 && filter <= 9999 ? filter : Number(currentMonth().slice(0, 4))
  const [revision, setRevision] = useState(0)
  const [listing, setListing] = useState(null)
  const [detail, setDetail] = useState(null)
  const response = listing?.year === year ? listing : null
  const active = detail?.id === payslipId ? detail : null

  useEffect(() => {
    const controller = new AbortController()
    payrollApi.myPayslips(year, controller.signal)
      .then(({ content }) => {
        if (!controller.signal.aborted) setListing({ year, rows: [...content].sort((left, right) =>
          right.payMonth.localeCompare(left.payMonth) || Number(right.runType === 'REGULAR') - Number(left.runType === 'REGULAR')) })
      })
      .catch((error) => { if (!controller.signal.aborted) setListing({ year, error }) })
    return () => controller.abort()
  }, [year, revision])

  useEffect(() => {
    if (!payslipId) return undefined
    const controller = new AbortController()
    payrollApi.myPayslip(payslipId, controller.signal).then((value) => {
      if (controller.signal.aborted) return
      setDetail({ id: payslipId, value })
      setRevision((previous) => previous + 1)
    }).catch((error) => { if (!controller.signal.aborted) setDetail({ id: payslipId, error }) })
    return () => controller.abort()
  }, [payslipId])

  /** [연도 조회] 문서 선택을 닫고 고른 연도의 목록을 요청한다. */
  function refreshYear(event) {
    event.preventDefault()
    const form = new FormData(event.currentTarget)
    const selectedYear = Number(form.get('year'))
    if (selectedYear === year) setRevision((previous) => previous + 1)
    navigate(listPath + '?year=' + selectedYear)
  }

  return <>
    <PageHeading path="급여 > 내 급여명세서" title="내 급여명세서" actions={response?.error?.code !== 'MY_EMPLOYEE_NOT_LINKED' &&
      <HeaderButton icon="search" type="submit" form="my-payslip-year">조회</HeaderButton>} />
    <div className="mt-3 grid items-start gap-3 md:grid-cols-[250px_minmax(0,1fr)]">
      <MySlipList year={year} selected={payslipId} response={response} refreshYear={refreshYear} />
      {response?.error?.code !== 'MY_EMPLOYEE_NOT_LINKED' && <section aria-label="내 명세서 상세" className="min-w-0">
        {payslipId && <ErrorNotice error={active?.error} />}
        {payslipId && !active && <p role="status" className="border border-line p-4 text-tool">명세서를 불러오는 중…</p>}
        {!payslipId && !!response?.rows?.length && <p className="border border-line p-4 text-tool">열어 볼 급여명세서를 선택해 주세요.</p>}
        {payslipId && active?.value && <PayslipDocument document={active.value} printable />}
      </section>}
    </div>
  </>
}
