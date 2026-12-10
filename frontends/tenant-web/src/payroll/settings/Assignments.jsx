import { useEffect, useState } from 'react'
import { payrollApi } from '../api'
import { Badge, Button, Dialog, ErrorNotice, ExcelButton, HeaderButton, Metric, PageHeading, SearchField, SearchPanel, searchInputClass } from '../components/Controls'
import { Grid } from '../components/Grid'
import Tabs from '../components/Tabs'
import Toast from '../components/Toast'
import useUnsaved from '../components/useUnsaved'
import { currentMonth, number, won } from '../format'
import { CheckField, InputField, SelectField, ValidationFields } from './FormFields'
import ItemPicker from './ItemPicker'
import { elementKinds, inputModes, moneyValue } from './options'
import { exportRows } from './exportRows'
import { availableAssignmentItems, reconcileAssignmentItems } from './assignmentItems'

const statuses = { ASSIGNED: '배정', UNASSIGNED: '미배정', MISSING_INFO: '정보 누락' }
const seoulDate = new Intl.DateTimeFormat('sv-SE', { timeZone: 'Asia/Seoul', year: 'numeric', month: '2-digit', day: '2-digit' })
const initial = () => ({ structureId: '', inputMode: 'MONTHLY', baseAmount: '', startDate: seoulDate.format(new Date()),
  taxFamilyCount: 1, taxChildCount: 0, withholdingRate: 100, pension: true, health: true, employment: true,
  insuranceAcquiredDate: '', insuranceLostDate: '', remark: '', items: [] })
const initialQuery = { page: 0, size: 20 }
const tabs = [['items', '개인 항목'], ['history', '배정 이력']]
const labels = { structureId: '급여 체계', inputMode: '입력 방식', baseAmount: '금액', startDate: '적용 시작일',
  taxFamilyCount: '공제대상가족 수', taxChildCount: '자녀 수', insuranceAcquiredDate: '보험 취득일', insuranceLostDate: '보험 상실일' }
const listFields = [['empNo', '사번', 74], ['name', '이름', 80], ['departmentName', '부서', 84], ['gradeName', '직급', 65],
  ['structureName', '급여 체계', 105], ['baseAmount', '기본 금액', 87]]
const historyColumns = [['structureName', '급여 체계'], ['inputMode', '입력 방식'], ['baseAmount', '금액'],
  ['startDate', '시작일'], ['endDate', '종료일']].map(([field, headerName]) => ({
  field, headerName, minWidth: 105, flex: 1, valueFormatter: ({ value }) =>
    field === 'baseAmount' ? number(value) : field === 'inputMode' ? inputModes[value] : value ?? '—',
}))
const employeeKey = ({ data }) => String(data.employeeId)
const assignmentKey = ({ data }) => String(data.assignmentId)
const employeeError = (error) => error?.status === 503 ? { ...error, code: 'ASSIGNMENT_HR_UNAVAILABLE' } : error

function modeOptions(structure) {
  if (structure?.payType === 'HOURLY') return { HOURLY: inputModes.HOURLY }
  return structure?.annualInput ? { MONTHLY: inputModes.MONTHLY, ANNUAL: inputModes.ANNUAL } : { MONTHLY: inputModes.MONTHLY }
}

function corePayload(draft) {
  return { structureId: Number(draft.structureId), inputMode: draft.inputMode,
    baseAmount: moneyValue(draft.baseAmount), startDate: draft.startDate || null }
}

function assignmentPayload(draft) {
  const { taxFamilyCount, taxChildCount, withholdingRate, pension, health, employment,
    insuranceAcquiredDate, insuranceLostDate, items, version, remark } = draft
  return { ...corePayload(draft), taxFamilyCount: moneyValue(taxFamilyCount), taxChildCount: moneyValue(taxChildCount),
    withholdingRate: Number(withholdingRate), pension, health, employment,
    insuranceAcquiredDate: insuranceAcquiredDate || null, insuranceLostDate: insuranceLostDate || null,
    version, remark, items: items.map(({ elementId, amount, action }) => ({ elementId, amount: action === 'ADD' ? moneyValue(amount) : null, action })) }
}

/** [배정 기본 폼] 체계에 허용된 입력 방식과 금액·적용일을 개인 및 일괄 배정에서 받는다. */
function AssignmentCore({ draft, structures, onChange }) {
  const structure = structures.find(({ id }) => Number(draft.structureId) === id)
  const options = modeOptions(structure)
  const structureNames = Object.fromEntries(structures.map(({ id, name, use }) => [id, name + (use ? '' : ' (사용 안 함)')]))
  const input = (name) => ({ value: draft[name] ?? '', onChange: (event) => onChange(name, event.target.value) })
  return <div className="grid gap-1 sm:grid-cols-2">
    <SelectField label="급여 체계 *" options={structureNames} blank="선택" required value={draft.structureId}
      onChange={(event) => {
        const id = event.target.value
        const modes = modeOptions(structures.find((row) => row.id === Number(id)))
        onChange('structureId', id, { inputMode: modes[draft.inputMode] ? draft.inputMode : Object.keys(modes)[0] })
      }} />
    <SelectField label="입력 방식 *" options={options} {...input('inputMode')} />
    <InputField label="금액 *" type="number" required min={0} step={1} {...input('baseAmount')} />
    <InputField label="적용 시작일 *" type="date" required {...input('startDate')} />
  </div>
}

/** [원천징수·보험] 개인 배정의 가족·보험 조건을 폼으로 편집한다. */
function TaxAndInsurance({ draft, onChange }) {
  const input = (name) => ({ value: draft[name] ?? '', onChange: (event) => onChange(name, event.target.value) })
  return <>
    <h3 className="border-l-4 border-brand pl-2 font-bold">원천징수·보험</h3>
    <div className="grid gap-1 sm:grid-cols-2">
      <InputField label="공제대상가족 수" type="number" required min={1} {...input('taxFamilyCount')} />
      <InputField label="8~20세 자녀 수" type="number" required min={0} {...input('taxChildCount')} />
      <SelectField label="원천징수 비율" options={{ 80: '80%', 100: '100%', 120: '120%' }} {...input('withholdingRate')} />
      <InputField label="보험 취득일" type="date" {...input('insuranceAcquiredDate')} />
      <InputField label="보험 상실일" type="date" {...input('insuranceLostDate')} />
      <InputField label="비고" maxLength={500} {...input('remark')} />
    </div>
    <div className="grid gap-1 sm:grid-cols-3">
      {[['pension', '국민연금'], ['health', '건강보험'], ['employment', '고용보험']].map(([name, label]) => <CheckField
        key={name} label={label} checked={!!draft[name]} onChange={(event) => onChange(name, event.target.checked)} />)}
    </div>
  </>
}

/** [개인 항목] 체계 항목과 개인 추가·제외를 함께 표시한다. 필수 항목은 제외할 수 없다. */
function PersonalItems({ structure, catalog, draft, onChange, busy, openPicker }) {
  const scheme = structure?.items ?? []
  const overrides = new Map(draft.items.map((item) => [item.elementId, item]))
  const byId = new Map(catalog.map((item) => [item.id, item]))
  const rows = [
    ...scheme.map((row) => ({ ...row, source: '체계', amount: row.defaultAmount, excluded: overrides.get(row.elementId)?.action === 'EXCLUDE' })),
    ...draft.items.filter(({ action }) => action === 'ADD').map((row) => ({ ...row, source: '개인', kind: byId.get(row.elementId)?.kind })),
  ]
  function patch(id, entry) {
    const rest = draft.items.filter((item) => item.elementId !== id)
    onChange('items', entry ? [...rest, entry] : rest)
  }
  const columns = [
    { field: 'source', headerName: '출처', width: 74 },
    { field: 'elementName', headerName: '항목', minWidth: 130, flex: 1 },
    { field: 'kind', headerName: '구분', width: 72, valueFormatter: ({ value }) => elementKinds[value] ?? '—' },
    { field: 'amount', headerName: '금액', width: 115, type: 'numericColumn', valueFormatter: ({ value }) => number(value),
      editable: ({ data }) => !busy && data.source === '개인', cellEditor: 'agNumberCellEditor', cellDataType: 'number',
      cellEditorParams: { min: 0, precision: 0 } },
    { colId: 'exclude', headerName: '제외', width: 76, cellRenderer: ({ data }) => data.source === '체계' &&
      <input type="checkbox" className="accent-check" disabled={busy || data.required} checked={!!data.excluded}
        aria-label={data.elementName + ' 제외'} onChange={(event) => patch(data.elementId, event.target.checked ?
          { elementId: data.elementId, action: 'EXCLUDE', amount: null } : null)} /> },
    { colId: 'itemAction', headerName: '비고', width: 110, cellRenderer: ({ data }) => data.source === '개인' ?
      <button type="button" className="text-brand underline" disabled={busy} onClick={() => patch(data.elementId, null)}>빼기</button>
      : data.required ? '필수' : '' },
  ]
  return <>
    <div className="flex justify-end"><Button disabled={busy || !structure} onClick={openPicker}>개인 항목 추가</Button></div>
    <Grid label="개인 항목" rows={rows} columns={columns} readOnlyEdit stopEditingWhenCellsLoseFocus
      onCellEditRequest={({ data, newValue }) => patch(data.elementId, { ...overrides.get(data.elementId), amount: moneyValue(newValue) })} />
  </>
}

/** [고정 지급 예상] 400ms 동안 입력을 모으고 조건이 바뀌면 이전 계산 요청을 취소한다. */
function AssignmentPreview({ payload }) {
  const [response, setResponse] = useState(null)
  useEffect(() => {
    if (!payload) return undefined
    const controller = new AbortController()
    const timer = setTimeout(() => payrollApi.previewAssignment(JSON.parse(payload), controller.signal)
      .then((value) => { if (!controller.signal.aborted) setResponse({ payload, value }) })
      .catch((error) => { if (!controller.signal.aborted) setResponse({ payload, error }) }), 400)
    return () => { clearTimeout(timer); controller.abort() }
  }, [payload])
  const result = response?.payload === payload ? response : null
  return <section className="space-y-2 bg-label p-2.5" aria-label="고정 지급 예상">
    <h3 className="font-bold">고정 지급 예상</h3>
    <ErrorNotice error={result?.error} />
    {result?.value ? <div className="grid gap-1 sm:grid-cols-3">
      <Metric label="지급 합계" value={won(result.value.totalPayment)} /><Metric label="공제 합계" value={won(result.value.totalDeduction)} />
      <Metric label="실지급" value={won(result.value.netPay)} emphasis />
    </div> : !result?.error && <p className="text-xs text-tool">{payload ? '계산 중…' : '값을 채우면 계산돼요.'}</p>}
  </section>
}

/** [일괄 배정] 선택된 직원 ID와 공통 폼을 3-4로 전달한다. */
function BulkDialog({ count, structures, onClose, onSubmit, busy, error }) {
  const [draft, setDraft] = useState(initial)
  return <Dialog title="일괄 배정" submit="배정" onClose={onClose} busy={busy} onSubmit={() => onSubmit(corePayload(draft))}>
    <p>{count}명에게 같은 급여 체계를 배정합니다.</p>
    <AssignmentCore draft={draft} structures={structures} onChange={(name, value, extra) => setDraft({ ...draft, [name]: value, ...extra })} />
    <ErrorNotice error={error} />
    <ValidationFields error={error} fields={labels} />
  </Dialog>
}

/** [직원별 급여] 직원 조회 → 선택 상세와 체계 → 배정 저장·이력·미리보기로 연결한다. */
export default function Assignments() {
  const [query, setQuery] = useState(initialQuery)
  const [response, setResponse] = useState(null)
  const [lookups, setLookups] = useState({ structures: [], elements: [], departments: null, employment: null })
  const [detail, setDetail] = useState(null)
  const [draft, setDraft] = useState(null)
  const [base, setBase] = useState(null)
  const [structure, setStructure] = useState(null)
  const [tab, setTab] = useState('items')
  const [checked, setChecked] = useState(new Set())
  const [modal, setModal] = useState(null)
  const [error, setError] = useState(null)
  const [message, setMessage] = useState('')
  const [busy, setBusy] = useState(false)
  const dirty = draft !== base
  const permitMove = useUnsaved(dirty)
  const result = response?.query === query ? response : null
  const rows = result?.value?.content ?? []
  const selected = detail?.employee.id
  const structureId = Number(draft?.structureId)

  useEffect(() => {
    const controller = new AbortController()
    payrollApi.assignments(query, controller.signal).then((value) => {
      if (!controller.signal.aborted) setResponse({ query, value })
    }).catch((error) => { if (!controller.signal.aborted) setResponse({ query, error }) })
    return () => controller.abort()
  }, [query])

  useEffect(() => {
    const controller = new AbortController()
    const assign = (key, value) => { if (!controller.signal.aborted) setLookups((prev) => ({ ...prev, [key]: value })) }
    const signal = controller.signal
    payrollApi.structureList({}, signal).then(({ content }) => assign('structures', content)).catch((error) => assign('structureError', error))
    payrollApi.elements({ use: true }, signal).then(({ content }) => assign('elements', content)).catch((error) => assign('elementError', error))
    payrollApi.departments(signal).then((value) => assign('departments', value)).catch(() => assign('departments', []))
    payrollApi.employmentTypes(signal).then((value) => assign('employment', value)).catch(() => assign('employment', []))
    return () => controller.abort()
  }, [])

  useEffect(() => {
    if (!structureId) return undefined
    const controller = new AbortController()
    payrollApi.structure(structureId, controller.signal).then((value) => {
      if (controller.signal.aborted) return
      setStructure({ id: structureId, detail, value })
      setDraft((form) => {
        if (Number(form?.structureId) !== structureId) return form
        const items = reconcileAssignmentItems(form.items, value)
        return items.length === form.items.length ? form : { ...form, items }
      })
    }).catch((error) => { if (!controller.signal.aborted) setStructure({ id: structureId, detail, error }) })
    return () => controller.abort()
  }, [structureId, detail])

  const scheme = structure?.id === structureId && structure.detail === detail ? structure.value : null
  const preview = draft && scheme && draft.startDate &&
    [draft.inputMode, draft.baseAmount, draft.taxFamilyCount, draft.taxChildCount, draft.withholdingRate]
      .every((value) => value != null && value !== '') &&
    draft.items.every((item) => item.action !== 'ADD' || item.amount != null && item.amount !== '') ? draft : null
  // 입력 객체를 기준으로 미리보기를 캐시한다. 조회나 그리드 선택은 계산 조건을 바꾸지 않는다.
  const [previewMonth] = useState(currentMonth)

  function install(data) {
    const form = data.current ?? initial()
    setDetail(data)
    setDraft(form)
    setBase(form)
  }

  async function select(id) {
    if (busy || !permitMove()) return
    setBusy(true)
    setError(null)
    setMessage('')
    setTab('items')
    try { install(await payrollApi.assignment(id)) }
    catch (error) { setError(error) }
    finally { setBusy(false) }
  }

  function change(name, value, extra) {
    const next = { ...draft, [name]: value, ...extra }
    if (name === 'structureId' && String(value) !== String(draft.structureId)) next.items = []
    setDraft(Object.keys(next).every((key) => next[key] === base[key]) ? base : next)
  }

  function search(event) {
    event.preventDefault()
    if (!permitMove()) return
    setDetail(null)
    setDraft(null)
    setBase(null)
    setChecked(new Set())
    setQuery({ ...Object.fromEntries(new FormData(event.currentTarget)), page: 0, size: 20 })
  }

  /** [배정 저장] 선택한 직원 경로에 폼과 버전을 보내고 목록을 다시 조회한다. */
  async function save(event) {
    event.preventDefault()
    if (busy || !dirty || !selected) return
    setBusy(true)
    setError(null)
    setMessage('')
    try {
      install(await payrollApi.saveAssignment(selected, assignmentPayload(draft)))
      setQuery((previous) => ({ ...previous }))
      setMessage('저장했습니다.')
    } catch (error) {
      setError(error)
      if (error.code === 'VERSION_CONFLICT') {
        try { install(await payrollApi.assignment(selected)); setQuery((previous) => ({ ...previous })) }
        catch (failure) { setError(failure) }
      }
    } finally { setBusy(false) }
  }

  async function bulk(payload) {
    if (busy) return
    setBusy(true)
    setError(null)
    try {
      const { assigned } = await payrollApi.bulkAssignments({ ...payload, employeeIds: [...checked] })
      setModal(null)
      setChecked(new Set())
      setDetail(null); setDraft(null); setBase(null)
      setQuery((previous) => ({ ...previous }))
      setMessage(number(assigned) + '명을 배정했습니다.')
    } catch (error) { setError(error) }
    finally { setBusy(false) }
  }

  function pageTo(p) {
    if (!permitMove()) return
    setDetail(null); setDraft(null); setBase(null); setChecked(new Set())
    setQuery({ ...query, page: p })
  }

  function toggle(id, value) {
    setChecked((previous) => {
      const next = new Set(previous)
      if (value) next.add(id)
      else next.delete(id)
      return next
    })
  }

  const exportCols = [...listFields.map(([field, label]) => [label, (row) => row[field]]), ['상태', (row) => statuses[row.status]]]
  const columns = [{ colId: 'check', headerName: '', width: 44, cellStyle: { paddingInline: 0, textAlign: 'center' },
    headerComponent: () => <input type="checkbox" className="accent-check" aria-label="이 페이지 전체 선택"
      checked={rows.length > 0 && rows.every((row) => checked.has(row.employeeId))}
      onChange={(event) => setChecked(new Set(event.target.checked ? rows.map((row) => row.employeeId) : []))} />,
    cellRenderer: ({ data }) => <input type="checkbox" className="accent-check" aria-label={data.name + ' 선택'}
      checked={checked.has(data.employeeId)} onChange={(event) => toggle(data.employeeId, event.target.checked)} /> },
  ...listFields.map(([field, headerName, width]) => ({ field, headerName, width,
    type: field === 'baseAmount' ? 'number' : field === 'gradeName' ? 'center' : undefined,
    valueFormatter: ({ value }) => field === 'baseAmount' ? number(value) : value ?? '—' })),
  { field: 'status', headerName: '상태', width: 85, cellRenderer: ({ value }) =>
    <Badge tone={value === 'UNASSIGNED' ? 'warning' : value === 'MISSING_INFO' ? 'error' : 'progress'}>{statuses[value]}</Badge> }]
  const emp = detail?.employee
  return <>
    <PageHeading path="급여 > 직원별 급여" title="직원별 급여" actions={<>
      <Button disabled={busy || !checked.size} onClick={() => { if (permitMove()) { setError(null); setModal('bulk') } }}>일괄 배정</Button>
      <HeaderButton icon="save" type="submit" form="assignment-edit" disabled={busy || !dirty || !scheme}>저장</HeaderButton>
      <HeaderButton icon="search" type="submit" form="assignment-search" disabled={busy}>조회</HeaderButton>
    </>} />
    <form id="assignment-search" onSubmit={search}>
      <SearchPanel>
        <SearchField label="부서">
          <select name="departmentId" className={searchInputClass}>
            <option value="">전체</option>
            {(lookups.departments ?? []).map(({ id, name }) => <option key={id} value={id}>{name}</option>)}
          </select>
        </SearchField>
        <SearchField label="고용 형태">
          <select name="employmentType" className={searchInputClass}>
            <option value="">전체</option>
            {(lookups.employment ?? []).map(({ code, name }) => <option key={code} value={code}>{name}</option>)}
          </select>
        </SearchField>
        <SearchField label="배정 상태">
          <select name="status" className={searchInputClass}>
            <option value="">전체</option>
            {Object.entries(statuses).map(([key, name]) => <option key={key} value={key}>{name}</option>)}
          </select>
        </SearchField>
        <SearchField label="이름·사번"><input name="q" className={searchInputClass} /></SearchField>
      </SearchPanel>
    </form>
    <ErrorNotice error={employeeError(result?.error)} className="mt-3" />
    <Toast onClose={() => setMessage('')}>{message}</Toast>
    <div className="grid items-start gap-4 xl:grid-cols-[minmax(0,55fr)_minmax(22rem,45fr)]">
      <div className="min-w-0">
        <div className="mt-4 mb-1.5 flex h-6 items-end">
          <h2 className="whitespace-nowrap text-[16px] font-extrabold">급여정보</h2>
          <span className="ml-2 whitespace-nowrap rounded-full bg-orange-50 px-2 py-0.5 text-[12px] font-bold text-orange-500">{result?.value?.totalElements ?? 0}건</span>
          <div className="no-print ml-auto">
            <ExcelButton disabled={!rows.length} onClick={() => exportRows('payroll-assignments', exportCols, rows)} />
          </div>
        </div>
        <Grid label="직원별 급여 목록" loading={!result} rows={rows.map((row) => ({ ...row, current: row.employeeId === selected }))} columns={columns}
          getRowId={employeeKey} rowClassRules={{ 'row-current': ({ data }) => data.current }}
          onRowClicked={({ data, event }) => { if (!event.target.closest('input')) select(data.employeeId) }} />
        {result?.value?.totalPages > 1 && <div className="mt-2 flex justify-end gap-1.5">
          <Button disabled={busy || !query.page} onClick={() => pageTo(query.page - 1)}>이전</Button>
          <span>{query.page + 1} / {result.value.totalPages}</span>
          <Button disabled={busy || query.page + 1 >= result.value.totalPages} onClick={() => pageTo(query.page + 1)}>다음</Button>
        </div>}
      </div>
      <div className="min-w-0">
        <h2 className="mt-4 mb-1.5 flex h-6 items-end text-[16px] font-extrabold">급여상세</h2>
        <section aria-label="급여상세" className="min-h-0 min-w-0 space-y-3 border border-line bg-white p-4">
      {modal !== 'bulk' && <><ErrorNotice error={employeeError(error)} /><ValidationFields error={error} fields={labels} /></>}
      <ErrorNotice error={lookups.structureError ?? lookups.elementError ?? (structure?.id === structureId ? structure.error : null)} />
      {!draft ? <p className="text-tool">{busy ? '직원 정보를 불러오는 중…' : '직원을 선택해 주세요.'}</p> : <>
        <h2 className="text-lg font-bold">{emp.empNo} {emp.name}</h2>
        <p className="text-xs text-tool">{[emp.departmentName, emp.gradeName, emp.hireDate].filter(Boolean).join(' · ')}{dirty && ' · 변경됨'}</p>
        <form id="assignment-edit" className="space-y-2 [--payroll-label-width:8rem]" onSubmit={save}>
          <h3 className="border-l-4 border-brand pl-2 font-bold">급여 기본</h3>
          <AssignmentCore draft={draft} structures={lookups.structures.filter(({ id, use }) => use || id === structureId)} onChange={change} />
          <TaxAndInsurance draft={draft} onChange={change} />
        </form>
        <Tabs label="직원별 급여 상세" tabs={tabs} active={tab} onSelect={setTab}>
          {tab === 'items' ? <PersonalItems structure={scheme} catalog={lookups.elements} draft={draft} onChange={change}
            busy={busy} openPicker={() => setModal('items')} /> :
            <Grid label="배정 이력" rows={detail.history} columns={historyColumns} getRowId={assignmentKey} />}
        </Tabs>
        <PreviewForDraft draft={preview} month={previewMonth} />
      </>}
        </section>
      </div>
    </div>
    {modal === 'bulk' && <BulkDialog count={checked.size} structures={lookups.structures.filter(({ use }) => use)}
      onClose={() => { setModal(null); setError(null) }} onSubmit={bulk} busy={busy} error={employeeError(error)} />}
    {modal === 'items' && <ItemPicker title="개인 항목 추가"
      items={scheme ? availableAssignmentItems(lookups.elements, scheme, draft.items) : []}
      onClose={() => setModal(null)} onSelect={(items) => {
        change('items', [...draft.items, ...items.map(({ id, name }) => ({ elementId: id, elementName: name, amount: 0, action: 'ADD' }))])
        setModal(null)
      }} />}
  </>
}

/** [미리보기 조건] 저장 폼으로부터 계산에 사용할 조건을 만든다. */
function PreviewForDraft({ draft, month }) {
  // JSON은 원래 값이 같은 편집에서 불필요한 요청을 다시 보내지 않기 위한 비교 키다.
  const payload = draft ? JSON.stringify({ ...assignmentPayload(draft), payMonth: month }) : null
  return <AssignmentPreview payload={payload} />
}
