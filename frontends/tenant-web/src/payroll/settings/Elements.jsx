
import { useEffect, useState } from 'react'
import { payrollApi } from '../api'
import { Button, ErrorNotice, PageHeading } from '../components/Controls'
import EditableGrid from '../components/EditableGrid'
import useEditableRows from '../components/useEditableRows'
import useUnsaved from '../components/useUnsaved'
import Toast from '../components/Toast'
import { number, quantity } from '../format'
import { InputField, SelectField } from './FormFields'
import { calculations, categories, elementKinds, moneyValue } from './options'
import { exportRows } from './exportRows'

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
      <Button disabled={busy} onClick={resetSearch}>초기화</Button>
      <Button disabled={loading || busy} onClick={() => editor.add([fresh])}>행 추가</Button>
      <Button disabled={loading || busy || !checked.size} onClick={() => { editor.toggleDelete(checked); setChecked(new Set()) }}>삭제</Button>
      <Button disabled={!editor.rows.length || loading} onClick={() => exportRows('payroll-elements',
        columns.map(({ headerName, field, valueFormatter }) => [headerName, (row) => valueFormatter ?
          valueFormatter({ value: row[field], data: row }) : typeof row[field] === 'boolean' ? (row[field] ? '예' : '아니오') : row[field]]),
        editor.rows.filter((row) => row.rowStatus !== 'D'))}>엑셀</Button>
      <Button primary disabled={busy} type="submit" form="elements-search">조회</Button>
      <Button primary disabled={loading || busy || !editor.changes.length} onClick={save}>저장</Button>
    </>} />
    <form id="elements-search" className="grid gap-1 sm:grid-cols-2 xl:grid-cols-4" onSubmit={search}>
      <SelectField label="구분" name="kind" blank="전체" options={elementKinds}
        onChange={(event) => setFilterKind(event.target.value)} />
      <SelectField key={filterKind} label="분류" name="category" blank="전체" options={visibleCategory} />
      <SelectField label="사용 여부" name="use" blank="전체" options={{ true: '사용', false: '미사용' }} />
      <InputField label="항목명·코드" name="q" />
    </form>
    <ErrorNotice error={error} />
    <Toast onClose={() => setMessage('')}>{message}</Toast>
    <div className="flex justify-between gap-2 text-xs">
      <span>{loading ? '조회 중…' : '총 ' + number(editor.rows.length) + '건'}</span>
      {editor.changes.length > 0 && <strong className="text-check">변경 {editor.changes.length}건 · 추가 {counts[0]} · 수정 {counts[1]} · 삭제 {counts[2]}</strong>}
    </div>
    <EditableGrid label="급여 항목 목록" rows={loading ? [] : editor.rows} columns={columns} checked={checked}
      canCheck={(row) => !row.system} onCheck={setChecked} errors={editor.errors} busy={busy || loading} onEdit={change} />
  </>
}
