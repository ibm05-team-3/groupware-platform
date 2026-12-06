
import { useEffect, useState } from 'react'
import { downloadBlob, payrollApi } from '../api'
import { Button, ErrorNotice, Field, inputClass, PageHeading } from '../components/Controls'
import { currentMonth } from '../format'
import { AnnualTable, ComparisonTable, LedgerTable } from './ReportTables'

const tabs = [['ledger', '급여대장'], ['compare', '월별 비교'], ['annual', '연간 누계']]
const views = { ledger: LedgerTable, compare: ComparisonTable, annual: AnnualTable }
const initialQueries = {
  ledger: (month) => ({ fromMonth: month.slice(0, 4) + '-01', toMonth: month, runType: '' }),
  compare: (month) => ({ baseMonth: month, compareTo: 'PREV_MONTH' }),
  annual: (month) => ({ year: month.slice(0, 4) }),
}

/** [조회 조건] 탭에 해당하는 필수 입력과 선택 필터를 조회 양식에 제공한다. */
function ReportFilters({ tab, query }) {
  if (tab === 'ledger') return <>
    <Field label="시작월"><input name="fromMonth" type="month" defaultValue={query.fromMonth} className={inputClass} required /></Field>
    <Field label="종료월"><input name="toMonth" type="month" defaultValue={query.toMonth} className={inputClass} required /></Field>
    <Field label="정산 종류"><select name="runType" defaultValue={query.runType} className={inputClass}>
      <option value="">전체</option><option value="REGULAR">정기</option><option value="EXTRA">추가</option>
    </select></Field>
  </>
  if (tab === 'compare') return <>
    <Field label="기준월"><input name="baseMonth" type="month" defaultValue={query.baseMonth} className={inputClass} required /></Field>
    <Field label="비교"><select name="compareTo" defaultValue={query.compareTo} className={inputClass}>
      <option value="PREV_MONTH">전월</option><option value="PREV_YEAR">전년 동월</option>
    </select></Field>
  </>
  return <Field label="연도"><input type="number" name="year" min={1} max={9999} defaultValue={query.year}
    className={inputClass} required /></Field>
}

/** [급여 조회 탭] 제출한 조건 → 탭별 API와 그리드. 처음 연 탭은 숨겨져도 입력과 응답을 보존한다. */
function ReportPanel({ tab, label, selected, month }) {
  const [query, setQuery] = useState(() => initialQueries[tab](month))
  const [response, setResponse] = useState(null)
  const [exporting, setExporting] = useState(false)
  const [exportError, setExportError] = useState(null)
  const loading = response?.query !== query
  const visible = loading ? null : response
  const Table = views[tab]

  useEffect(() => {
    const controller = new AbortController()
    payrollApi[tab](query, controller.signal).then((data) => {
      if (!controller.signal.aborted) setResponse({ query, data })
    }).catch((error) => { if (!controller.signal.aborted) setResponse({ query, error }) })
    return () => controller.abort()
  }, [query, tab])

  /** [조회] 해당 탭의 폼을 제출하고 새 조건으로 서버 집계를 요청한다. */
  function search(event) {
    event.preventDefault()
    setExportError(null)
    setQuery(Object.fromEntries(new FormData(event.currentTarget)))
  }

  /** [엑셀] 표시된 급여대장의 조건을 그대로 보내고 응답 파일로 저장한다. */
  async function exportLedger() {
    if (exporting || !visible?.data) return
    setExporting(true)
    setExportError(null)
    try {
      const { blob, name } = await payrollApi.exportLedger(visible.query)
      downloadBlob(blob, name || 'payroll-ledger-' + visible.query.fromMonth + '-' + visible.query.toMonth + '.xlsx')
    } catch (error) {
      setExportError(error)
    } finally {
      setExporting(false)
    }
  }

  return <section id={'report-panel-' + tab} role="tabpanel" aria-labelledby={'report-tab-' + tab} hidden={!selected}>
    <form onSubmit={search} className="mb-2 flex flex-wrap items-center gap-1.5">
      <div className="flex flex-wrap gap-1">
        <ReportFilters tab={tab} query={query} />
      </div>
      <Button primary type="submit" disabled={exporting}>조회</Button>
      {tab === 'ledger' && <Button disabled={!visible?.data || exporting} onClick={exportLedger}>{exporting ? '받는 중…' : '엑셀'}</Button>}
    </form>
    <p className="mb-3 text-xs text-tool">확정된 정산만 집계합니다.</p>
    <ErrorNotice error={visible?.error} />
    {exportError?.status === 403 ? <p role="alert" className="mb-3 border border-check bg-check/10 p-3">다운로드 권한이 없어요.</p> :
      <ErrorNotice error={exportError} />}
    {loading && <p role="status" className="text-tool">조회 중…</p>}
    {visible?.data && <Table data={visible.data} query={visible.query} label={label} />}
  </section>
}

/** [급여 조회] 첫 선택에서 탭을 열고, 이후 전환은 해당 탭의 조회 상태를 그대로 표시한다. */
export default function Reports() {
  const [month] = useState(currentMonth)
  const [active, setActive] = useState(tabs[0][0])
  const [opened, setOpened] = useState(() => new Set([tabs[0][0]]))

  function select(tab) {
    setActive(tab)
    setOpened((previous) => previous.has(tab) ? previous : new Set([...previous, tab]))
  }

  /** [탭 키보드 이동] 방향키나 처음·끝 키로 탭을 열고 선택한 탭으로 초점을 옮긴다. */
  function handleTabKey(event, index) {
    const destinations = { ArrowLeft: (index + tabs.length - 1) % tabs.length,
      ArrowRight: (index + 1) % tabs.length, Home: 0, End: tabs.length - 1 }
    const next = destinations[event.key]
    if (typeof next !== 'number') return
    event.preventDefault()
    event.currentTarget.parentElement.querySelectorAll('[role="tab"]')[next].focus()
    select(tabs[next][0])
  }

  return <>
    <PageHeading path="급여 > 급여 조회" title="급여 조회" />
    <div role="tablist" aria-label="급여 조회" className="flex flex-wrap border-b border-line">
      {tabs.map(([tab, label], index) => <button key={tab} id={'report-tab-' + tab} type="button" role="tab"
        aria-controls={'report-panel-' + tab} aria-selected={active === tab} tabIndex={active === tab ? 0 : -1}
        className={'border-b-2 px-4 py-2 ' + (active === tab ? 'border-brand font-semibold text-brand' : 'border-transparent text-tool')}
        onClick={() => select(tab)} onKeyDown={(event) => handleTabKey(event, index)}>{label}</button>)}
    </div>
    {tabs.map(([tab, label]) => opened.has(tab) ?
      <ReportPanel key={tab} tab={tab} label={label} selected={active === tab} month={month} /> :
      <section key={tab} id={'report-panel-' + tab} role="tabpanel" aria-labelledby={'report-tab-' + tab} hidden />)}
  </>
}
