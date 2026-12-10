
import { useEffect, useMemo, useState } from 'react'
import { Link, useSearchParams } from 'react-router'
import { payrollApi } from '../api'
import { Badge, Button, Dialog, ErrorNotice, HeaderButton, PageHeading, SearchField, SearchPanel, searchInputClass } from '../components/Controls'
import Icon from '../../hr/components/Icon'
import { Grid } from '../components/Grid'
import Toast from '../components/Toast'
import { currentMonth, number } from '../format'
import { runTypeConfig } from '../runs/runTypeConfig'
import PayslipDocument from './PayslipDocument'
import { isSendable, localTime, slipStatuses } from './payslipFormat'

const empty = []
const sectionButton = 'inline-flex h-6 shrink-0 items-center gap-1 whitespace-nowrap rounded-[3px] bg-tool px-2 text-[12px] text-white hover:bg-slate-600 disabled:cursor-not-allowed disabled:bg-slate-300'
const monthPattern = /^\d{4}-(0[1-9]|1[0-2])$/
const previewRowClass = { 'row-current': ({ data }) => data?.previewing === true }
const dateColumn = (field, headerName) => ({
  field, headerName, width: 102, valueFormatter: ({ value }) => value ? localTime(value).slice(0, 10) : '—',
})

/** 빈 월에 발급 가능한 확정 정산이 있는지 5-1의 서버 페이지에서 찾는다. */
async function findConfirmedRun(query, signal) {
  const { payMonth, runType, status, q } = query
  if (status || q) {
    const unfiltered = await payrollApi.payslips({ payMonth, runType, size: 1 }, signal)
    if (unfiltered.totalElements > 0) return null
  }
  let page = 0
  while (true) {
    const result = await payrollApi.runs({ year: payMonth.slice(0, 4), runType, status: 'CONFIRMED', page, size: 100 }, signal)
    const found = result.content.find((row) => row.payMonth === payMonth)
    if (found || ++page >= result.totalPages) return found ?? null
  }
}

/** [상태] 명세서 공개·열람·실패를 공통 배지로 표시한다. */
function StatusBadge({ status }) {
  const { label, tone } = slipStatuses[status] ?? {}
  return <Badge status={status} tone={tone}>{label}</Badge>
}

/** [발송 기록] 6-3의 시도와 결과를 작은 미리보기 표로 표시한다. */
function DeliveryHistory({ deliveries }) {
  return <section className="space-y-2 border border-line p-3">
    <h2 className="font-bold">발송 기록</h2>
    {deliveries.length ? <div className="overflow-x-auto">
      <table aria-label="발송 기록" className="w-full border-collapse text-xs">
        <thead className="bg-label"><tr>{['채널', '상태', '시도', '발송 시각', '오류'].map((label) =>
          <th scope="col" key={label} className="border border-line px-2 py-1.5 text-left">{label}</th>)}</tr></thead>
        <tbody>{deliveries.map((entry, index) => <tr key={index}>
          {[entry.channel === 'APP' ? '앱 공개' : entry.channel, <StatusBadge key="status" status={entry.status} />,
            entry.attemptNo, localTime(entry.sentAt), entry.errorMessage || '—'].map((value, cell) =>
            <td key={cell} className="border border-line px-2 py-1.5">{value}</td>)}
        </tr>)}</tbody>
      </table>
    </div> : <p className="text-tool">발송 기록이 없습니다.</p>}
  </section>
}

/** [발송 결과] 서버가 반환한 성공·실패 건수와 실패한 대상의 사번·사유를 안내한다. */
function SendOutcome({ outcome, onClose }) {
  if (!outcome) return null
  const { sent, failed, failures } = outcome
  return <Toast persistent={failed > 0} onClose={onClose}>
    <p>발송 {number(sent)}건 · 실패 {number(failed)}건</p>
    {!!failures.length && <ul className="list-disc pl-5">
      {failures.map(({ empNo, reason }, index) => <li key={index}>{empNo || '사번 미확인'} · {reason || '사유 미확인'}</li>)}
    </ul>}
  </Toast>
}

/** [급여 명세서] 정산 화면에서 받은 귀속월을 관리자 목록의 첫 조회 조건으로 쓴다. */
export default function AdminPayslips() {
  const [params] = useSearchParams()
  const value = params.get('payMonth') ?? ''
  const month = monthPattern.test(value) ? value : currentMonth()
  const type = params.get('runType')
  const initialRunType = ['EXTRA', 'REGULAR'].includes(type) ? type : ''
  return <AdminPayslipList key={month + ':' + initialRunType} initialMonth={month} initialRunType={initialRunType} />
}

/** [관리자 명세서] 6-2 페이지 → 행 미리보기 6-3, 체크한 발송 대상 → 확인 → 6-4. */
function AdminPayslipList({ initialMonth, initialRunType }) {
  const [query, setQuery] = useState({ payMonth: initialMonth, runType: initialRunType, status: '', q: '', page: 0, size: 20 })
  const [response, setResponse] = useState(null)
  const [emptyRun, setEmptyRun] = useState(null)
  const [detail, setDetail] = useState(null)
  const [current, setCurrent] = useState(null)
  const [checked, setChecked] = useState(() => new Set())
  const [confirming, setConfirming] = useState(null)
  const [sendError, setSendError] = useState(null)
  const [outcome, setOutcome] = useState(null)
  const [sending, setSending] = useState(false)
  const loading = response?.query !== query
  const result = loading ? null : response.value
  const rows = result?.content ?? empty
  const activeId = rows.find((row) => row.payslipId === current)?.payslipId ?? rows[0]?.payslipId
  const gridRows = useMemo(() => rows.map((row) => ({ ...row, previewing: row.payslipId === activeId })), [rows, activeId])
  const receipt = detail?.id === activeId && detail?.query === query ? detail : null
  const eligible = rows.filter((row) => checked.has(row.payslipId) && isSendable(row))
  const excluded = rows.filter((row) => checked.has(row.payslipId) && !isSendable(row)).length

  useEffect(() => {
    const controller = new AbortController()
    payrollApi.payslips(query, controller.signal).then(async (value) => {
      if (controller.signal.aborted) return
      if (query.page > 0 && query.page >= value.totalPages) {
        setQuery((latest) => latest === query ? { ...query, page: Math.max(0, value.totalPages - 1) } : latest)
        return
      }
      setResponse({ query, value })
      if (value.totalElements === 0) {
        const run = await findConfirmedRun(query, controller.signal).catch(() => null)
        if (!controller.signal.aborted) setEmptyRun({ query, run })
      }
    }).catch((error) => { if (!controller.signal.aborted) setResponse({ query, error }) })
    return () => controller.abort()
  }, [query])

  useEffect(() => {
    if (activeId == null) return undefined
    const controller = new AbortController()
    payrollApi.payslip(activeId, controller.signal)
      .then((value) => { if (!controller.signal.aborted) setDetail({ query, id: activeId, value }) })
      .catch((error) => { if (!controller.signal.aborted) setDetail({ query, id: activeId, error }) })
    return () => controller.abort()
  }, [activeId, query])

  function selectPage(page) {
    setChecked(new Set())
    setCurrent(null)
    setQuery({ ...query, page })
  }

  /** [조회] 귀속월·종류·상태·이름/사번으로 첫 페이지를 다시 요청한다. */
  function search(event) {
    event.preventDefault()
    const form = new FormData(event.currentTarget)
    setChecked(new Set())
    setCurrent(null)
    setOutcome((previous) => previous?.failed ? previous : null)
    setQuery({ ...query, ...Object.fromEntries(form), q: String(form.get('q')).trim(), page: 0 })
  }

  /** [발송] 확인 당시의 미발송·실패 ID만 APP 공개로 보내고 목록과 미리보기를 다시 읽는다. */
  async function send() {
    if (sending || !confirming?.length) return
    setSending(true)
    setSendError(null)
    try {
      const result = await payrollApi.sendPayslips(confirming.map((row) => row.payslipId))
      setOutcome({ ...result, failures: (result.failures ?? []).map((failure) => ({
        empNo: failure.empNo ?? confirming.find((row) => row.payslipId === failure.payslipId)?.empNo,
        reason: failure.reason ?? failure.errorMessage ?? failure.code,
      })) })
      setConfirming(null)
      setChecked(new Set())
      setQuery((latest) => ({ ...latest }))
    } catch (error) {
      setSendError(error)
    } finally {
      setSending(false)
    }
  }

  const columns = useMemo(() => [
    { colId: 'check', width: 42, minWidth: 42, maxWidth: 42, resizable: false,
      cellStyle: { paddingInline: 0, textAlign: 'center' },
      headerComponent: () => <input type="checkbox" aria-label="이 페이지 전체 선택" className="accent-check"
        checked={rows.length > 0 && rows.every((row) => checked.has(row.payslipId))} disabled={rows.length === 0 || sending}
        onChange={(event) => setChecked(new Set(event.target.checked ? rows.map((row) => row.payslipId) : []))} />,
      cellRenderer: ({ data }) => <input type="checkbox" aria-label={data.slipNo + ' 선택'} className="accent-check"
        checked={checked.has(data.payslipId)} disabled={sending} onChange={(event) => {
          const selected = event.target.checked
          setChecked((previous) => {
            const next = new Set(previous)
            if (selected) next.add(data.payslipId)
            else next.delete(data.payslipId)
            return next
          })
        }} /> },
    { field: 'slipNo', headerName: '발급번호', width: 144, cellRenderer: ({ data, value }) =>
      <button type="button" className="font-medium hover:underline" onClick={() => setCurrent(data.payslipId)}>{value}</button> },
    { field: 'empNo', headerName: '사번', width: 78 },
    { field: 'employeeName', headerName: '이름', width: 90 },
    { field: 'departmentName', headerName: '부서', width: 83 },
    { field: 'totalNet', headerName: '실지급', width: 108, type: 'numericColumn', valueFormatter: ({ value }) => number(value) },
    { field: 'status', headerName: '상태', width: 98, minWidth: 98, cellRenderer: ({ value }) => <StatusBadge status={value} /> },
    dateColumn('sentAt', '발송일'), dateColumn('readAt', '열람일'),
    { field: 'lastError', headerName: '실패 사유', width: 164, cellRenderer: ({ value }) =>
      <span className="block truncate" title={value || undefined}>{value || '—'}</span> },
  ], [rows, checked, sending, setChecked, setCurrent])

  return <>
    <PageHeading path="급여 > 급여 명세서" title="급여 명세서" actions={
      <HeaderButton icon="search" type="submit" form="admin-payslip-search" disabled={loading || sending}>조회</HeaderButton>
    } />
    <form id="admin-payslip-search" onSubmit={search}>
      <SearchPanel>
        <SearchField label="귀속월"><input type="month" name="payMonth" className={searchInputClass} defaultValue={initialMonth} required /></SearchField>
        <SearchField label="정산 종류"><select name="runType" defaultValue={initialRunType} className={searchInputClass}>
          <option value="">전체 (정기·추가)</option><option value="REGULAR">정기</option><option value="EXTRA">추가</option>
        </select></SearchField>
        <SearchField label="상태"><select name="status" className={searchInputClass}><option value="">전체</option>
          {Object.entries(slipStatuses).map(([value, { label }]) => <option key={value} value={value}>{label}</option>)}
        </select></SearchField>
        <SearchField label="이름·사번"><input name="q" className={searchInputClass} /></SearchField>
      </SearchPanel>
    </form>
    {!loading && <ErrorNotice error={response.error} className="mt-3" />}
    <SendOutcome outcome={outcome} onClose={() => setOutcome(null)} />
    <div className="grid items-start gap-3 xl:grid-cols-[minmax(0,3fr)_minmax(0,2fr)]">
      <div className="min-w-0">
        <div className="mt-4 mb-1.5 flex min-h-6 flex-wrap items-end">
          <h2 className="whitespace-nowrap text-[16px] font-extrabold">급여 명세서 목록</h2>
          <span className="ml-2 whitespace-nowrap rounded-full bg-orange-50 px-2 py-0.5 text-[12px] font-bold text-orange-500">{number(loading ? 0 : result?.totalElements ?? 0)}건</span>
          {(result?.totalPages > 1 || !!rows.length) && <div role="status" className="ml-2 flex flex-wrap items-center gap-2">
            {result?.totalPages > 1 && <span className="text-xs text-tool">현재 페이지</span>}
            {!!rows.length && Object.entries(slipStatuses).map(([status, { label, tone }]) => {
              const count = rows.filter((row) => row.status === status).length
              return count > 0 && <Badge key={status} tone={tone}>{label} {number(count)}</Badge>
            })}
          </div>}
          <div className="no-print ml-auto flex gap-1">
            <button type="button" disabled={loading || sending || !eligible.length} onClick={() => { setSendError(null); setConfirming(eligible) }} className={sectionButton}><Icon name="mail" size={12} />발송</button>
          </div>
        </div>
        <section className="payslip-admin-list min-w-0 space-y-2">
          {emptyRun?.query === query && emptyRun.run && <p className="flex flex-wrap gap-2 border border-line bg-label p-3">
            아직 발급된 명세서가 없어요.
            <Link to={runTypeConfig(emptyRun.run.runType ?? query.runType).path + '/' + emptyRun.run.runId} className="font-semibold text-brand underline">정산 화면으로</Link>
          </p>}
          <Grid label="급여 명세서 목록" rows={gridRows} columns={columns} loading={loading}
            rowClassRules={previewRowClass}
            onRowClicked={({ data, event }) => { if (data && !event.target.closest('input, button')) setCurrent(data.payslipId) }} />
          {result?.totalPages > 1 && <div className="flex items-center justify-end gap-2">
            <Button onClick={() => selectPage(query.page - 1)} disabled={sending || query.page === 0}>이전</Button>
            <span>{result.page + 1} / {result.totalPages}</span>
            <Button onClick={() => selectPage(query.page + 1)} disabled={sending || query.page + 1 >= result.totalPages}>다음</Button>
          </div>}
        </section>
      </div>
      <div className="min-w-0">
        <h2 className="mt-4 mb-1.5 flex h-6 items-end text-[16px] font-extrabold">급여 명세서 상세</h2>
        <section aria-label="급여 명세서 상세" className="min-w-0 space-y-2">
          <ErrorNotice error={receipt?.error} />
          {!!rows.length && !receipt && <p role="status" className="border border-line p-3 text-tool">미리보기를 불러오는 중…</p>}
          {receipt?.value && <>
            <PayslipDocument document={receipt.value} compact />
            <DeliveryHistory deliveries={receipt.value.deliveries ?? []} />
          </>}
        </section>
      </div>
    </div>
    {confirming && <Dialog title="명세서 발송" submit="공개" busy={sending}
      onClose={() => setConfirming(null)} onSubmit={send}>
      <p>{number(new Set(confirming.map((row) => row.employeeId ?? row.empNo)).size)}명에게 명세서를 공개해요. 공개 후에는 직원이 바로 볼 수 있어요.</p>
      {excluded > 0 && <p className="text-tool">발송·열람된 {number(excluded)}건은 제외돼요.</p>}
      {sendError?.status === 403 ? <p role="alert" className="border border-check bg-check/10 p-3">발송 권한이 없어요.</p> : <ErrorNotice error={sendError} />}
    </Dialog>}
  </>
}
