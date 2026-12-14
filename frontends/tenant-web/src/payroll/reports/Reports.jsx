
import { useEffect, useState } from 'react'
import { createPortal } from 'react-dom'
import { downloadBlob, payrollApi } from '../api'
import { ErrorNotice, ExcelButton, HeaderButton, PageHeading, SearchField, searchInputClass } from '../components/Controls'
import { currentMonth } from '../format'
import { AnnualTable, ComparisonTable, LedgerTable } from './ReportTables'

const tabs = [['ledger', '급여대장'], ['compare', '월별 비교'], ['annual', '연간 누계']]
const views = { ledger: LedgerTable, compare: ComparisonTable, annual: AnnualTable }

/** [구분] 멤버십 초대 화면의 구분 라디오와 같은 동그라미. */
function ChoiceRadio({ checked, label, onSelect }) {
  return <button type="button" role="radio" aria-checked={checked} onClick={onSelect} className="inline-flex items-center gap-1.5 text-xs text-ink">
    <span className={'grid size-3.5 place-items-center rounded-full border ' + (checked ? 'border-check' : 'border-[#b7c0ce]')}>
      {checked ? <span className="size-2 rounded-full bg-check" /> : null}
    </span>
    <span className={checked ? 'font-semibold' : ''}>{label}</span>
  </button>
}
const initialQueries = {
  ledger: (month) => ({ fromMonth: month.slice(0, 4) + '-01', toMonth: month, runType: '' }),
  compare: (month) => ({ baseMonth: month, compareTo: 'PREV_MONTH' }),
  annual: (month) => ({ year: month.slice(0, 4) }),
}

/** [조회 조건] 탭에 해당하는 필수 입력과 선택 필터를 조회 양식에 제공한다. */
function ReportFilters({ tab, query }) {
  if (tab === 'ledger') return <>
    <SearchField label="시작월"><input name="fromMonth" type="month" defaultValue={query.fromMonth} className={searchInputClass} required /></SearchField>
    <SearchField label="종료월"><input name="toMonth" type="month" defaultValue={query.toMonth} className={searchInputClass} required /></SearchField>
    <SearchField label="정산 종류"><select name="runType" defaultValue={query.runType} className={searchInputClass}>
      <option value="">전체</option><option value="REGULAR">정기</option><option value="EXTRA">추가</option>
    </select></SearchField>
  </>
  if (tab === 'compare') return <>
    <SearchField label="기준월"><input name="baseMonth" type="month" defaultValue={query.baseMonth} className={searchInputClass} required /></SearchField>
    <SearchField label="비교"><select name="compareTo" defaultValue={query.compareTo} className={searchInputClass}>
      <option value="PREV_MONTH">전월</option><option value="PREV_YEAR">전년 동월</option>
    </select></SearchField>
  </>
  return <SearchField label="연도"><input type="number" name="year" min={1} max={9999} defaultValue={query.year}
    className={searchInputClass} required /></SearchField>
}

/** [급여 조회] 제출한 조건 → 구분별 API와 그리드. 처음 고른 구분은 숨겨져도 입력과 응답을 보존한다. */
function ReportPanel({ tab, label, selected, month, filterHost }) {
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

  const form = <form id={'report-search-' + tab} onSubmit={search} hidden={!selected} className="flex w-full flex-wrap">
    <ReportFilters tab={tab} query={query} />
  </form>
  return <>
    {filterHost ? createPortal(form, filterHost) : null}
    <section id={'report-panel-' + tab} aria-label={label} hidden={!selected} className="mt-3">
    <ErrorNotice error={visible?.error} />
    {exportError?.status === 403 ? <p role="alert" className="mb-3 border border-check bg-check/10 p-3">다운로드 권한이 없어요.</p> :
      <ErrorNotice error={exportError} />}
    {loading && <p role="status" className="text-tool">조회 중…</p>}
    {visible?.data && <Table data={visible.data} query={visible.query} label={label} excel={tab === 'ledger' &&
      <span title={!visible?.data ? '조회한 뒤 받을 수 있어요' : undefined}>
        <ExcelButton disabled={exporting} onClick={exportLedger}>{exporting ? '받는 중…' : '엑셀'}</ExcelButton>
      </span>} />}
    </section>
  </>
}

/** [급여 조회] 구분 라디오로 급여대장·월별 비교·연간 누계를 바꾸고, 고른 조건은 그대로 둔다. */
export default function Reports() {
  const [month] = useState(currentMonth)
  const [active, setActive] = useState(tabs[0][0])
  const [opened, setOpened] = useState(() => new Set([tabs[0][0]]))
  const [filterHost, setFilterHost] = useState(null)

  function select(tab) {
    setActive(tab)
    setOpened((previous) => previous.has(tab) ? previous : new Set([...previous, tab]))
  }

  return <>
    <PageHeading path="급여 > 급여 조회" title="급여 조회" help={[
      '구분에서 급여대장, 월별 비교, 연간 누계 중 하나를 고릅니다.',
      '[조회]를 누르면 확정된 정산만 집계합니다.',
    ]} actions={
      <HeaderButton icon="search" type="submit" form={'report-search-' + active}>조회</HeaderButton>
    } />
    <div className="mt-1.5 border-y border-t-ink/70 border-b-line">
      <div className="flex min-h-9 flex-wrap border-b border-line">
        <div className="flex w-32 shrink-0 items-center justify-center border-r border-line bg-label text-[12.5px] font-bold">구분</div>
        <div role="radiogroup" aria-label="구분" className="flex flex-1 flex-wrap items-center gap-4 px-2 py-1">
          {tabs.map(([key, title]) => <ChoiceRadio key={key} checked={active === key} label={title} onSelect={() => select(key)} />)}
        </div>
      </div>
      <div ref={setFilterHost} />
    </div>
    {tabs.map(([tab, label]) => opened.has(tab) ?
      <ReportPanel key={tab} tab={tab} label={label} selected={active === tab} month={month} filterHost={filterHost} /> : null)}
  </>
}
