
import { useEffect, useState } from 'react'
import { payrollApi } from '../api'
import { ErrorNotice, ExcelButton, HeaderButton, PageHeading, SearchField, SearchPanel, searchInputClass } from '../components/Controls'
import Icon from '../../hr/components/Icon'
import EditableGrid from '../components/EditableGrid'
import useEditableRows from '../components/useEditableRows'
import useUnsaved from '../components/useUnsaved'
import Toast from '../components/Toast'
import { quantity } from '../format'
import { calculations, categories, elementKinds, moneyValue } from './options'
import { exportRows } from './exportRows'

const sectionButton = 'inline-flex h-6 shrink-0 items-center gap-1 whitespace-nowrap rounded-[3px] bg-tool px-2 text-[12px] text-white hover:bg-slate-600 disabled:cursor-not-allowed disabled:bg-slate-300'

const required = ['code', 'name', 'kind', 'category', 'calcType']
const options = { PAYMENT: ['FIXED', 'HOURLY', 'VARIABLE'], DEDUCTION: ['INSURANCE', 'INCOME_TAX', 'OTHER'] }
const fields = ['code', 'name', 'kind', 'category', 'taxable', 'nontaxCode', 'nontaxLimit', 'calcType', 'calcRate',
  'ordinaryWage', 'formulaText', 'sortOrder', 'remark', 'use']
const locked = ['code', 'kind', 'calcType']
const emptyQuery = { kind: '', category: '', use: '', q: '' }
const fresh = { code: '', name: '', kind: 'PAYMENT', category: '', taxable: true,
  nontaxCode: null, nontaxLimit: null, calcType: '', calcRate: null, ordinaryWage: false, sortOrder: 0, use: true }

function makePayload(row) {
  if (row.rowStatus === 'D') return { rowStatus: 'D', id: row.id, version: row.version }
  const values = Object.fromEntries(fields.map((field) => [field, row[field]]))
  return { ...values, code: values.code.trim(), name: values.name.trim(), id: row.id, version: row.version, rowStatus: row.rowStatus }
}

/** [급여 항목] 서버 목록 → 편집 그리드. C/U/D 행만 제출하고 입력 실패의 행 번호를 그리드에 복원한다. */
export default function Elements() {
  const [query, setQuery] = useState(emptyQuery)
  const [loaded, setLoaded] = useState(null)
  const [filterKind, setFilterKind] = useState('')
  const [checked, setChecked] = useState(new Set())
  const [error, setError] = useState(null)
  const [message, setMessage] = useState('')
  const [busy, setBusy] = useState(false)
  const editor = useEditableRows()
  const permitMove = useUnsaved(editor.changes.length > 0)
  const reset = editor.reset

  useEffect(() => {
    const controller = new AbortController()
    payrollApi.elements(query, controller.signal).then(({ content }) => {
      if (!controller.signal.aborted) { reset(content); setChecked(new Set()); setLoaded(query) }
    }).catch((error) => { if (!controller.signal.aborted) { setError(error); setLoaded(query) } })
    return () => controller.abort()
  }, [query, reset])

  function search(event) {
    event.preventDefault()
    if (!permitMove()) return
    setError(null)
    setMessage('')
    setQuery(Object.fromEntries(new FormData(event.currentTarget)))
  }

  function resetSearch() {
    if (!permitMove()) return
    document.getElementById('elements-search').reset()
    setFilterKind('')
    setError(null)
    setMessage('')
    setQuery({ ...emptyQuery })
  }

  function change(row, field, value) {
    const patch = { [field]: value }
    if (field === 'kind' && value !== row.kind) {
      Object.assign(patch, { category: '', taxable: value === 'PAYMENT', nontaxCode: null, nontaxLimit: null })
    }
    if (field === 'taxable' && value) Object.assign(patch, { nontaxCode: null, nontaxLimit: null })
    if (['calcRate', 'sortOrder', 'nontaxLimit'].includes(field)) patch[field] = moneyValue(value)
    if (field === 'nontaxCode' && !value) patch.nontaxCode = null
    editor.update(row.key, patch)
  }

  /** [저장] 변경된 행 순서로 필수값과 오류 칸을 연결한 후 1-2에 한 번만 보낸다. */
  async function save() {
    if (!editor.changes.length || busy || loaded !== query) return
    const invalid = []
    editor.changes.forEach((row, rowIndex) => {
      if (row.rowStatus === 'D') return
      for (const field of required) if (!row[field]?.trim()) invalid.push({ field, rowIndex })
      if (row.kind === 'PAYMENT' && !row.taxable && !row.nontaxCode) invalid.push({ field: 'nontaxCode', rowIndex })
      if (['PERCENT', 'ORDINARY_HOURLY_X_RATE'].includes(row.calcType) && row.calcRate == null) invalid.push({ field: 'calcRate', rowIndex })
    })
    setMessage('')
    if (invalid.length) {
      editor.mapErrors(invalid, editor.changes)
      setError({ code: 'VALIDATION_FAILED' })
      return
    }
    setBusy(true)
    setError(null)
    try {
      await payrollApi.saveElements(editor.changes.map(makePayload))
      setQuery((previous) => ({ ...previous }))
      setMessage('저장했습니다.')
    } catch (failure) {
      setError(failure.status === 403 ? { ...failure, code: 'POLICY_SAVE_FORBIDDEN' } : failure)
      if (failure.code === 'VERSION_CONFLICT') setQuery((previous) => ({ ...previous }))
      else editor.mapErrors(failure.errors, editor.changes)
    } finally { setBusy(false) }
  }

  const writable = (field) => ({ data }) => !(data.system && locked.includes(field))
  const text = (field, headerName, width) => ({ field, headerName, width, editable: writable(field),
    headerClass: required.includes(field) ? 'required-header' : undefined,
    cellClass: ({ data }) => !writable(field)({ data }) ? 'cell-readonly' : '' })
  const combo = (field, label, names, values, width) => ({
    ...text(field, label, width), cellEditor: 'agSelectCellEditor',
    cellEditorParams: ({ data }) => ({ values: [...new Set(['', ...values(data)])] }),
    valueFormatter: ({ value }) => names[value] ?? '',
  })
  const numeric = (field, label, width, precision = 0) => ({
    ...text(field, label, width), type: 'numericColumn', cellDataType: 'number', cellEditor: 'agNumberCellEditor',
    cellEditorParams: { min: 0, precision }, valueFormatter: ({ value }) => value == null ? '' : quantity(value),
  })
  const flag = (field, headerName, width) => ({
    field, headerName, width, cellRenderer: ({ data }) => <input type="checkbox" className="accent-check"
      aria-label={(data.name || '새 항목') + ' ' + headerName} checked={!!data[field]}
      disabled={busy || data.rowStatus === 'D' || (field === 'taxable' && data.kind !== 'PAYMENT')}
      onChange={(event) => change(data, field, event.target.checked)} />,
  })
  const columns = [
    text('code', '코드', 132), text('name', '항목명', 156),
    combo('kind', '구분', elementKinds, () => Object.keys(elementKinds), 80),
    combo('category', '분류', categories, (row) => options[row.kind] ?? [], 88),
    flag('taxable', '과세', 70),
    { ...combo('nontaxCode', '비과세 유형', { MEAL: '식대' }, () => ['', 'MEAL'], 104),
      editable: ({ data }) => data.kind === 'PAYMENT' && !data.taxable },
    { ...numeric('nontaxLimit', '비과세 월 한도', 130), editable: ({ data }) => data.kind === 'PAYMENT' && !data.taxable },
    combo('calcType', '계산 방식', calculations, () => Object.keys(calculations), 148),
    numeric('calcRate', '배율·요율', 105, 4), flag('ordinaryWage', '통상임금', 91),
    text('formulaText', '계산 방법 문구', 205), numeric('sortOrder', '순서', 75), flag('use', '사용', 70),
  ]
  const visibleCategory = Object.fromEntries((options[filterKind] ?? Object.keys(categories)).map((key) => [key, categories[key]]))
  const loading = loaded !== query
  const counts = ['C', 'U', 'D'].map((status) => editor.changes.filter((row) => row.rowStatus === status).length)
  return <>
    <PageHeading path="급여 > 급여 설정 > 급여 항목" title="급여 항목" actions={<>
      <HeaderButton icon="save" disabled={loading || busy || !editor.changes.length} onClick={save}>저장</HeaderButton>
      <HeaderButton icon="search" disabled={busy} type="submit" form="elements-search">조회</HeaderButton>
      <HeaderButton icon="reset" disabled={busy} onClick={resetSearch}>초기화</HeaderButton>
    </>} />
    <form id="elements-search" onSubmit={search}>
      <SearchPanel>
        <SearchField label="구분">
          <select name="kind" className={searchInputClass} onChange={(event) => setFilterKind(event.target.value)}>
            <option value="">전체</option>
            {Object.entries(elementKinds).map(([key, name]) => <option key={key} value={key}>{name}</option>)}
          </select>
        </SearchField>
        <SearchField key={filterKind} label="분류">
          <select name="category" className={searchInputClass}>
            <option value="">전체</option>
            {Object.entries(visibleCategory).map(([key, name]) => <option key={key} value={key}>{name}</option>)}
          </select>
        </SearchField>
        <SearchField label="사용 여부">
          <select name="use" className={searchInputClass}>
            <option value="">전체</option>
            <option value="true">사용</option>
            <option value="false">미사용</option>
          </select>
        </SearchField>
        <SearchField label="항목명·코드"><input name="q" className={searchInputClass} /></SearchField>
      </SearchPanel>
    </form>
    <ErrorNotice error={error} className="mt-3" />
    <Toast onClose={() => setMessage('')}>{message}</Toast>
    <div className="mt-4 mb-1.5 flex h-6 items-end">
      <h2 className="whitespace-nowrap text-[16px] font-extrabold">항목 목록</h2>
      <span className="ml-2 whitespace-nowrap rounded-full bg-orange-50 px-2 py-0.5 text-[12px] font-bold text-orange-500">{loading ? 0 : editor.rows.length}건</span>
      {editor.changes.length > 0 && <strong className="ml-3 text-xs text-check">변경 {editor.changes.length}건 · 추가 {counts[0]} · 수정 {counts[1]} · 삭제 {counts[2]}</strong>}
      <div className="no-print ml-auto flex gap-1">
        <button type="button" disabled={loading || busy} onClick={() => editor.add([fresh])} className={sectionButton}><Icon name="plus" size={12} />행 추가</button>
        <button type="button" disabled={loading || busy || !checked.size} onClick={() => { editor.toggleDelete(checked); setChecked(new Set()) }} className={sectionButton}><Icon name="minus" size={12} />삭제</button>
        <ExcelButton disabled={!editor.rows.length || loading} onClick={() => exportRows('payroll-elements',
          columns.map(({ headerName, field, valueFormatter }) => [headerName, (row) => valueFormatter ?
            valueFormatter({ value: row[field], data: row }) : typeof row[field] === 'boolean' ? (row[field] ? '예' : '아니오') : row[field]]),
          editor.rows.filter((row) => row.rowStatus !== 'D'))} />
      </div>
    </div>
    <EditableGrid label="급여 항목 목록" rows={loading ? [] : editor.rows} columns={columns} checked={checked}
      canCheck={(row) => !row.system} onCheck={setChecked} errors={editor.errors} busy={busy || loading} onEdit={change} />
  </>
}
