
import { useEffect, useState } from 'react'
import { Link, useNavigate } from 'react-router'
import { payrollApi } from '../api'
import { Badge, Button, Dialog, ErrorNotice, Field, HeaderButton, inputClass, PageHeading, SearchField, SearchPanel, searchInputClass } from '../components/Controls'
import Icon from '../../hr/components/Icon'
import { Grid } from '../components/Grid'
import { currentMonth, number } from '../format'
import CreateExtraRun from './CreateExtraRun'
import { runTypeConfig } from './runTypeConfig'

const pageSize = 20
const sectionButton = 'inline-flex h-6 shrink-0 items-center gap-1 whitespace-nowrap rounded-[3px] bg-tool px-2 text-[12px] text-white hover:bg-slate-600 disabled:cursor-not-allowed disabled:bg-slate-300'

const money = (field, headerName) => ({
  field, headerName, minWidth: 117, type: 'numericColumn', valueFormatter: ({ value }) => number(value),
})
const listColumns = (config) => [
  { field: 'payMonth', headerName: '귀속월', width: 92 },
  ...(config.kinds ? [{ field: 'extraKind', headerName: '종류', width: 91,
    cellRenderer: ({ value }) => <Badge tone="neutral">{config.kinds[value]}</Badge> }] : []),
  { field: 'name', headerName: '정산명', flex: 1, minWidth: 175,
    cellRenderer: ({ value, data }) => <Link className="font-medium text-brand hover:underline" to={config.path + '/' + data.runId}>{value}</Link> },
  { field: 'payDate', headerName: '지급일', width: 112 },
  { field: 'headcount', headerName: '인원', width: 73, type: 'numericColumn' },
  money('totalPayment', '지급 총액'), money('totalDeduction', '공제 총액'), money('totalNet', '실지급 총액'),
  { field: 'status', headerName: '상태', minWidth: 154, width: 154, cellRenderer: ({ value }) =>
    <Badge status={value}>{value === 'SENT' ? undefined : config.steps.find(([key]) => key === value)?.[1]}</Badge> },
  { field: 'confirmedAt', headerName: '확정일', width: 110, valueFormatter: ({ value }) => value?.slice(0, 10) ?? '—' },
]

/** 5-1에서 제공하는 필터를 보내고, 추가 급여의 세부 종류는 전체 서버 페이지에 적용한다. */
async function fetchRuns(type, { extraKind, ...query }, signal) {
  if (!extraKind) return payrollApi.runs({ ...query, runType: type, size: pageSize }, signal)
  const matches = []
  for (let page = 0; ; page++) {
    const result = await payrollApi.runs({ ...query, runType: type, page, size: 100 }, signal)
    matches.push(...result.content.filter((row) => row.extraKind === extraKind))
    if (page + 1 >= result.totalPages) break
  }
  return { content: matches, totalElements: matches.length, totalPages: Math.ceil(matches.length / pageSize) }
}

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
export default function RunList({ runType = 'REGULAR' }) {
  const navigate = useNavigate()
  const config = runTypeConfig(runType)
  const Create = config.kinds ? CreateExtraRun : CreateRun
  const [query, setQuery] = useState({ year: currentMonth().slice(0, 4), status: '', extraKind: '', page: 0 })
  const [localPage, setLocalPage] = useState(0)
  const [response, setResponse] = useState(null)
  const loading = response?.query !== query
  const result = loading ? null : response.value
  const error = loading ? null : response.error
  const page = query.extraKind ? localPage : query.page
  const rows = query.extraKind ? result?.content.slice(page * pageSize, (page + 1) * pageSize) : result?.content
  const [creating, setCreating] = useState(false)
  useEffect(() => {
    const controller = new AbortController()
    fetchRuns(runType, query, controller.signal)
      .then((value) => { if (!controller.signal.aborted) setResponse({ query, value }) })
      .catch((error) => { if (!controller.signal.aborted) setResponse({ query, error }) })
    return () => controller.abort()
  }, [query, runType])

  /** [조회] Enter 또는 조회 → 입력 조건으로 첫 페이지를 다시 요청한다. */
  function search(event) {
    event.preventDefault()
    const fields = new FormData(event.currentTarget)
    setLocalPage(0)
    setQuery({ year: fields.get('year'), status: fields.get('status'), extraKind: fields.get('extraKind'), page: 0 })
  }
  function selectPage(next) {
    if (query.extraKind) setLocalPage(next)
    else setQuery({ ...query, page: next })
  }
  const go = (id) => navigate(config.path + '/' + id)
  return <>
    <PageHeading path={'급여 > ' + config.title} title={config.title} actions={
      <HeaderButton icon="search" type="submit" form="payroll-run-search" disabled={loading}>조회</HeaderButton>
    } />
    <form id="payroll-run-search" onSubmit={search}>
      <SearchPanel>
        <SearchField label="귀속 연도"><input name="year" type="number" min={1} max={9999} required defaultValue={query.year} className={searchInputClass} /></SearchField>
        {config.kinds && <SearchField label="종류"><select name="extraKind" className={searchInputClass}>
          <option value="">전체</option>
          {Object.entries(config.kinds).map(([value, label]) => <option value={value} key={value}>{label}</option>)}
        </select></SearchField>}
        <SearchField label="상태"><select name="status" className={searchInputClass} defaultValue={query.status}>
          <option value="">전체</option>
          {config.steps.map(([id, label]) => <option value={id} key={id}>{label}</option>)}
        </select></SearchField>
      </SearchPanel>
    </form>
    <ErrorNotice error={error} className="mt-3" />
    <div className="mt-4 mb-1.5 flex items-end">
      <h2 className="whitespace-nowrap text-[16px] font-extrabold">{config.listTitle}</h2>
      <span className="ml-2 whitespace-nowrap rounded-full bg-orange-50 px-2 py-0.5 text-[12px] font-bold text-orange-500">{number(loading ? 0 : result?.totalElements ?? 0)}건</span>
      <div className="no-print ml-auto flex gap-1">
        <button type="button" onClick={() => setCreating(true)} className={sectionButton}><Icon name="plus" size={12} />{config.createLabel}</button>
      </div>
    </div>
    <Grid label={config.listTitle} rows={rows ?? []} columns={listColumns(config)} loading={loading}
      onRowClicked={({ data, event }) => { if (data && !event.target.closest('a')) go(data.runId) }} />
    {result?.totalPages > 1 && <div className="mt-3 flex items-center justify-end gap-2">
      <Button disabled={loading || page === 0} onClick={() => selectPage(page - 1)}>이전</Button>
      <span>{page + 1} / {result.totalPages}</span>
      <Button disabled={loading || page + 1 >= result.totalPages} onClick={() => selectPage(page + 1)}>다음</Button>
    </div>}
    {creating && <Create config={config} onClose={() => setCreating(false)} onCreated={go} />}
  </>
}
