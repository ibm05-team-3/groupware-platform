
import { useEffect, useState } from 'react'
import { payrollApi } from '../api'
import { Badge, Button, ErrorNotice, ExcelButton, HeaderButton, PageHeading, SearchField, searchInputClass } from '../components/Controls'
import { Grid } from '../components/Grid'
import MasterDetail from '../components/MasterDetail'
import { currentMonth, number } from '../format'
import { InputField, SelectField, ValidationFields } from './FormFields'
import { exportRows } from './exportRows'

const tabs = [['tax', '간이세액표'], ['children', '자녀 공제'], ['insurance', '4대보험 요율']]

/** [구분] 급여 조회의 구분 라디오와 같은 동그라미. */
function ChoiceRadio({ checked, label, onSelect }) {
  return <button type="button" role="radio" aria-checked={checked} onClick={onSelect} className="inline-flex items-center gap-1.5 text-xs text-ink">
    <span className={'grid size-3.5 place-items-center rounded-full border ' + (checked ? 'border-check' : 'border-[#b7c0ce]')}>
      {checked ? <span className="size-2 rounded-full bg-check" /> : null}
    </span>
    <span className={checked ? 'font-semibold' : ''}>{label}</span>
  </button>
}
const insurers = { NATIONAL_PENSION: '국민연금', HEALTH: '건강보험', LONG_TERM_CARE: '장기요양보험', EMPLOYMENT: '고용보험' }
const rateFormat = new Intl.NumberFormat('ko-KR', { maximumFractionDigits: 6 })
const rates = (value) => value == null ? '—' : rateFormat.format(value) + '%'
const moneyCol = (field, headerName, width = 112) => ({
  field, headerName, width, type: 'numericColumn', valueFormatter: ({ value }) => number(value),
})
const taxCols = [
  { headerName: '월급여 (천원)', children: [moneyCol('salaryFrom', '이상', 97), moneyCol('salaryTo', '미만', 97)]
    .map((column) => ({ ...column, pinned: 'left' })) },
  { headerName: '공제대상가족 수 (본인 포함)', children: Array.from({ length: 11 }, (_, index) => ({
    ...moneyCol(undefined, (index + 1) + '명', 87), colId: 'family-' + (index + 1),
    valueGetter: ({ data }) => data.taxByFamily[index],
  })) },
]
const insuranceCols = [
  { field: 'insuranceType', headerName: '보험', width: 123, valueFormatter: ({ value }) => insurers[value] },
  { field: 'startDate', headerName: '시작일', width: 109 }, { field: 'endDate', headerName: '종료일', width: 109 },
  ...[['employeeRate', '근로자 (%)'], ['employerRate', '사업주 (%)']].map(([field, headerName]) => ({
    field, headerName, width: 103, type: 'numericColumn', valueFormatter: ({ value }) => rates(value),
  })),
  moneyCol('baseMin', '기준소득 하한'), moneyCol('baseMax', '기준소득 상한'),
  { field: 'remark', headerName: '비고', minWidth: 100, flex: 1 },
]
const childCols = [{ field: 'effectiveDate', headerName: '시행일', width: 120 },
  moneyCol('oneChild', '1명'), moneyCol('twoChildren', '2명'), moneyCol('extraPerChild', '3명부터 1명당', 153)]
const previewKeys = [['incomeTax', '소득세'], ['localIncomeTax', '지방소득세'], ['nationalPension', '국민연금'],
  ['health', '건강보험'], ['longTermCare', '장기요양보험'], ['employment', '고용보험']]
const readers = {
  tax: (query, signal) => payrollApi.taxTables(query, signal),
  children: (query, signal) => payrollApi.childDeductions(query, signal),
  insurance: (query, signal) => payrollApi.insuranceRates(query, signal),
}
const columns = { tax: taxCols, children: childCols, insurance: insuranceCols }

/** [계산 미리보기] 입력한 과세급여와 지급일을 보내 근로자 부담과 계산 근거를 읽는다. */
function Preview() {
  const [month] = useState(currentMonth)
  const [result, setResult] = useState(null)
  const [error, setError] = useState(null)
  const [busy, setBusy] = useState(false)

  async function calculate(event) {
    event.preventDefault()
    if (busy) return
    const fields = Object.fromEntries(new FormData(event.currentTarget))
    setBusy(true)
    setError(null)
    setResult(null)
    try {
      setResult(await payrollApi.previewWithholding({ ...fields, taxableAmount: Number(fields.taxableAmount),
        taxFamilyCount: Number(fields.taxFamilyCount), taxChildCount: Number(fields.taxChildCount),
        withholdingRate: Number(fields.withholdingRate) }))
    } catch (error) { setError(error) }
    finally { setBusy(false) }
  }

  const values = result ? previewKeys.map(([key, label]) => ({ key, label, amount: result[key], detail: result.calcDetail?.[key] })) : []
  return <>
    <h2 className="border-l-4 border-brand pl-2.5 font-bold">계산 미리보기</h2>
    <form className="space-y-1.5 [--payroll-label-width:8rem]" onSubmit={calculate}>
      <InputField label="과세 급여" name="taxableAmount" type="number" min={0} required />
      <InputField label="공제대상가족 수" name="taxFamilyCount" type="number" min={1} required defaultValue={1} />
      <InputField label="8~20세 자녀 수" name="taxChildCount" type="number" min={0} required defaultValue={0} />
      <SelectField label="원천징수 비율" name="withholdingRate" options={{ 80: '80%', 100: '100%', 120: '120%' }} defaultValue={100} />
      <InputField label="지급일" name="payDate" type="date" defaultValue={month + '-25'} required />
      <Button primary disabled={busy} type="submit">계산</Button>
    </form>
    <ErrorNotice error={error} />
    <ValidationFields error={error} fields={{ taxableAmount: '과세 급여', taxFamilyCount: '공제대상가족 수', taxChildCount: '자녀 수', payDate: '지급일' }} />
    {result && <dl className="divide-y divide-line border border-line">
      {values.map(({ key, label, amount, detail }) => <div key={key} className="flex items-center justify-between gap-1 p-2" title={detail}>
        <dt>{label}</dt><dd className="tabular-nums">{number(amount)}원</dd>
      </div>)}
      <div className="flex justify-between gap-1 bg-label p-2 font-bold"><dt>공제 합계</dt>
        <dd>{number(values.reduce((sum, row) => sum + row.amount, 0))}원</dd></div>
    </dl>}
  </>
}

/** [원천징수·4대보험] 기준표를 조회하고 구분별 조건과 서버 데이터를 화면에 표시한다. */
export default function Withholding() {
  const [year] = useState(() => currentMonth().slice(0, 4))
  const [versions, setVersions] = useState([])
  const [versionError, setVersionError] = useState(null)
  const [tab, setTab] = useState('tax')
  const [conditions, setConditions] = useState({ tax: {}, children: {}, insurance: { year } })
  const [response, setResponse] = useState(null)
  const query = conditions[tab]
  const status = response?.query === query ? response : null
  const value = status?.value
  const rows = tab === 'children' ? (value ? [value] : []) : value?.content ?? []
  const label = tabs.find(([key]) => key === tab)?.[1]

  useEffect(() => {
    const controller = new AbortController()
    payrollApi.taxVersions(controller.signal).then(({ content }) => {
      if (!controller.signal.aborted) setVersions(content)
    }).catch((error) => { if (!controller.signal.aborted) setVersionError(error) })
    return () => controller.abort()
  }, [])

  useEffect(() => {
    const controller = new AbortController()
    readers[tab](query, controller.signal).then((value) => {
      if (!controller.signal.aborted) setResponse({ query, value })
    }).catch((error) => { if (!controller.signal.aborted) setResponse({ query, error }) })
    return () => controller.abort()
  }, [tab, query])

  function search(event) {
    event.preventDefault()
    setConditions((previous) => ({ ...previous, [tab]: Object.fromEntries(new FormData(event.currentTarget)) }))
  }

  function exportTable() {
    const exportColumns = columns[tab].flatMap((column) => column.children ?? column).map(({ headerName, field, valueGetter, valueFormatter }) =>
      [headerName, (row) => {
        const value = valueGetter ? valueGetter({ data: row }) : row[field]
        return valueFormatter ? valueFormatter({ value }) : value
      }])
    exportRows('payroll-' + tab, exportColumns, rows)
  }

  return <>
    <PageHeading path="급여 > 급여 설정 > 원천징수·4대보험" title="원천징수·4대보험" meta={<Badge tone="neutral">조회 전용</Badge>} help={[
      '법정 기준표는 본사가 관리하고 모든 회사에 똑같이 적용돼요.',
    ]} actions={<>
      <ExcelButton disabled={!rows.length} onClick={exportTable} />
      <HeaderButton icon="search" type="submit" form="withholding-search">조회</HeaderButton>
    </>} />
    <div className="mt-1.5 border-y border-t-ink/70 border-b-line">
      <div className="flex min-h-9 flex-wrap border-b border-line">
        <div className="flex w-32 shrink-0 items-center justify-center border-r border-line bg-label text-[12.5px] font-bold">구분</div>
        <div role="radiogroup" aria-label="구분" className="flex flex-1 flex-wrap items-center gap-4 px-2 py-1">
          {tabs.map(([key, title]) => <ChoiceRadio key={key} checked={tab === key} label={title} onSelect={() => setTab(key)} />)}
        </div>
      </div>
      <form key={tab} id="withholding-search" onSubmit={search} className="flex w-full flex-wrap">
        {tab === 'insurance' ? <SearchField label="연도">
          <input name="year" type="number" min={1} max={9999} defaultValue={query.year} className={searchInputClass} required />
        </SearchField> : <SearchField label="시행일">
          <select name="effectiveDate" className={searchInputClass} defaultValue={query.effectiveDate ?? ''}>
            <option value="">최신 시행일</option>
            {versions.map(({ effectiveDate }) => <option key={effectiveDate} value={effectiveDate}>{effectiveDate}</option>)}
          </select>
        </SearchField>}
        {tab === 'tax' && <>
          <SearchField label="월급여 이상 (천원)">
            <input name="salaryFrom" type="number" min={0} defaultValue={query.salaryFrom} className={searchInputClass} />
          </SearchField>
          <SearchField label="월급여 미만 (천원)">
            <input name="salaryTo" type="number" min={0} defaultValue={query.salaryTo} className={searchInputClass} />
          </SearchField>
        </>}
      </form>
    </div>
    <div className="mt-3 min-w-0 space-y-2">
      {tab !== 'insurance' && <ErrorNotice error={versionError} />}
      <ErrorNotice error={status?.error} />
      <MasterDetail wideMaster master={<>
        <p className="text-xs text-tool">{value?.effectiveDate ? value.effectiveDate + ' 시행 · ' : ''}총 {number(rows.length)}건</p>
        <Grid label={label} loading={!status} rows={rows} columns={columns[tab]}
          getRowId={({ data }) => String(data.id ?? data.salaryFrom ?? data.effectiveDate)} />
        {!!value?.formulas?.length && <ul className="list-disc space-y-1 pl-5 text-xs text-tool">
          {value.formulas.map((formula) => <li key={formula}>{formula}</li>)}
        </ul>}
      </>}><Preview /></MasterDetail>
    </div>
  </>
}
