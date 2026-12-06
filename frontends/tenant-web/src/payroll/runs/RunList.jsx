
import { useEffect, useState } from 'react'
import { Link, useNavigate } from 'react-router'
import { payrollApi } from '../api'
import { Badge, Button, Dialog, ErrorNotice, Field, inputClass, PageHeading } from '../components/Controls'
import { Grid } from '../components/Grid'
import { currentMonth, number, steps } from '../format'

const money = (field, headerName) => ({
  field, headerName, minWidth: 117, type: 'numericColumn', valueFormatter: ({ value }) => number(value),
})
const columns = [
  { field: 'payMonth', headerName: '귀속월', width: 92 },
  { field: 'name', headerName: '정산명', flex: 1, minWidth: 175,
    cellRenderer: ({ value, data }) => <Link className="font-medium text-brand hover:underline" to={'/payroll/runs/' + data.runId}>{value}</Link> },
  { field: 'payDate', headerName: '지급일', width: 112 },
  { field: 'headcount', headerName: '인원', width: 73, type: 'numericColumn' },
  money('totalPayment', '지급 총액'), money('totalDeduction', '공제 총액'), money('totalNet', '실지급 총액'),
  { field: 'status', headerName: '상태', minWidth: 154, width: 154, cellRenderer: ({ value }) => <Badge status={value} /> },
  { field: 'confirmedAt', headerName: '확정일', width: 110, valueFormatter: ({ value }) => value?.slice(0, 10) ?? '—' },
]

/** [정산 만들기] 체계 목록을 읽고 입력한 일자만 5-2로 전송한다. 성공한 정산 ID는 목록 화면으로 보낸다. */
function CreateRun({ onClose, onCreated }) {
  const [structures, setStructures] = useState([])
  const [error, setError] = useState(null)
  const [structureError, setStructureError] = useState(null)
  const [busy, setBusy] = useState(false)
  useEffect(() => {
    const controller = new AbortController()
    payrollApi.structures(controller.signal).then((result) => setStructures(result.content)).catch((failure) => {
      if (!controller.signal.aborted) setStructureError(failure)
    })
    return () => controller.abort()
  }, [])

  async function create(form) {
    setBusy(true)
    setError(null)
    try {
      const fields = Object.fromEntries([...form].filter(([, value]) => value))
      if (fields.structureId) fields.structureId = Number(fields.structureId)
      const run = await payrollApi.createRun({ ...fields, runType: 'REGULAR' })
      onCreated(run.runId)
    } catch (failure) {
      setError(failure)
    } finally {
      setBusy(false)
    }
  }

  return <Dialog title="정산 만들기" onClose={onClose} onSubmit={create} busy={busy} submit="만들기">
    <ErrorNotice error={error} />
    <Field label="귀속월 *"><input name="payMonth" type="month" className={inputClass} defaultValue={currentMonth()} required /></Field>
    <Field label="급여 체계"><select name="structureId" className={inputClass}>
      <option value="">직원 배정 기준</option>
      {structures.map(({ id, name }) => <option value={id} key={id}>{name}</option>)}
    </select></Field>
    <ErrorNotice error={structureError} />
    <Field label="지급일"><input name="payDate" type="date" className={inputClass} /></Field>
    <Field label="기간 시작"><input name="periodFrom" type="date" className={inputClass} /></Field>
    <Field label="기간 종료"><input name="periodTo" type="date" className={inputClass} /></Field>
    <p className="text-xs text-tool">급여 체계의 규칙을 사용할 때 날짜를 비울 수 있어요.</p>
  </Dialog>
}

/** [급여 정산 목록] /payroll/runs. 조회 조건 → 5-1 페이지 → 그리드, 정산 선택·생성 → 상세. */
export default function RunList() {
  const navigate = useNavigate()
  const [query, setQuery] = useState({ year: currentMonth().slice(0, 4), status: '', page: 0 })
  const [response, setResponse] = useState(null)
  const loading = response?.query !== query
  const result = loading ? null : response.value
  const error = loading ? null : response.error
  const [creating, setCreating] = useState(false)
  useEffect(() => {
    const controller = new AbortController()
    payrollApi.runs({ ...query, runType: 'REGULAR', size: 20 }, controller.signal)
      .then((value) => { if (!controller.signal.aborted) setResponse({ query, value }) })
      .catch((error) => { if (!controller.signal.aborted) setResponse({ query, error }) })
    return () => controller.abort()
  }, [query])

  /** [조회] Enter 또는 조회 → 입력 조건으로 첫 페이지를 다시 요청한다. */
  function search(event) {
    event.preventDefault()
    const fields = new FormData(event.currentTarget)
    setQuery({ year: fields.get('year'), status: fields.get('status'), page: 0 })
  }
  const go = (id) => navigate('/payroll/runs/' + id)
  return <>
    <PageHeading path="급여 > 급여 정산" title="급여 정산" actions={<>
      <Button onClick={() => setCreating(true)}>정산 만들기</Button>
      <Button primary type="submit" form="payroll-run-search" disabled={loading}>조회</Button>
    </>} />
    <form id="payroll-run-search" onSubmit={search} className="grid max-w-2xl gap-2 sm:grid-cols-2">
      <Field label="귀속 연도"><input name="year" type="number" min={1} max={9999} required defaultValue={query.year} className={inputClass} /></Field>
      <Field label="상태"><select name="status" className={inputClass} defaultValue={query.status}>
        <option value="">전체</option>
        {steps.map(([id, label]) => <option value={id} key={id}>{label}</option>)}
      </select></Field>
    </form>
    <ErrorNotice error={error} />
    <div role="status" className="text-xs text-tool">{loading ? '조회 중…' : '총 ' + number(result?.totalElements ?? 0) + '건'}</div>
    <Grid label="정산 목록" rows={result?.content ?? []} columns={columns} loading={loading}
      onRowClicked={({ data, event }) => { if (data && !event.target.closest('a')) go(data.runId) }} />
    {result?.totalPages > 1 && <div className="flex items-center justify-end gap-2">
      <Button disabled={loading || query.page === 0} onClick={() => setQuery({ ...query, page: query.page - 1 })}>이전</Button>
      <span>{result.page + 1} / {result.totalPages}</span>
      <Button disabled={loading || query.page + 1 >= result.totalPages} onClick={() => setQuery({ ...query, page: query.page + 1 })}>다음</Button>
    </div>}
    {creating && <CreateRun onClose={() => setCreating(false)} onCreated={go} />}
  </>
}
