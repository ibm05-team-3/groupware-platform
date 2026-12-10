import { useEffect, useState } from 'react'
import { payrollApi } from '../api'
import { Badge, Button, Dialog, ErrorNotice, Field, HeaderButton, inputClass, PageHeading, SearchField, SearchPanel, searchInputClass } from '../components/Controls'
import { Grid } from '../components/Grid'
import Icon from '../../hr/components/Icon'
import EditableGrid from '../components/EditableGrid'
import Tabs from '../components/Tabs'
import Toast from '../components/Toast'
import useEditableRows from '../components/useEditableRows'
import useUnsaved from '../components/useUnsaved'
import { number, quantity } from '../format'
import { CheckField, InputField, SelectField, ValidationFields } from './FormFields'
import ItemPicker from './ItemPicker'
import { calculations, categories, moneyValue, payTypes } from './options'

const newStructure = { name: '', payType: 'MONTHLY', annualInput: false, payDayRule: 'THIS_MONTH_25',
  periodStartDay: 1, attendanceMode: 'MANUAL', payslipFooter: '', remark: '', use: true, items: [] }
const labels = { name: '체계명', payType: '급여 형태', payDayRule: '지급일', periodStartDay: '정산 기간 시작일',
  attendanceMode: '근태 반영' }
const tabs = [['base', '기본 설정'], ['PAYMENT', '지급 항목'], ['DEDUCTION', '공제 항목']]
const sectionButton = 'inline-flex h-6 shrink-0 items-center gap-1 whitespace-nowrap rounded-[3px] bg-tool px-2 text-[12px] text-white hover:bg-slate-600 disabled:cursor-not-allowed disabled:bg-slate-300'
const saveButton = 'inline-flex h-6 shrink-0 items-center gap-1 whitespace-nowrap rounded-[3px] bg-brand px-2 text-[12px] font-semibold text-white hover:bg-brand-dark disabled:cursor-not-allowed disabled:bg-slate-300'
const payDays = Object.fromEntries(['THIS_MONTH', 'NEXT_MONTH'].flatMap((part) => Array.from({ length: 28 }, (_, index) => [
  part + '_' + String(index + 1).padStart(2, '0'), (part === 'THIS_MONTH' ? '당월 ' : '익월 ') + (index + 1) + '일',
])))
const listColumns = [
  { field: 'name', headerName: '체계명', minWidth: 140, flex: 1 },
  { field: 'payType', headerName: '급여 형태', width: 98, valueFormatter: ({ value }) => payTypes[value] },
  { field: 'headcount', headerName: '인원', width: 76, type: 'numericColumn', valueFormatter: ({ value }) => number(value) },
  { field: 'use', headerName: '사용', width: 86, cellRenderer: ({ value }) => <Badge tone={value ? 'progress' : 'neutral'}>{value ? '사용' : '미사용'}</Badge> },
]
const getId = ({ data }) => String(data.id)

/** [기본 설정] 체계 DTO의 기본값을 표시하고 폼 키를 변경한다. */
function StructureFields({ draft, onChange, duplicate }) {
  const text = (name) => ({ value: draft[name] ?? '', onChange: (event) => onChange(name, event.target.value) })
  const check = (name) => ({ checked: draft[name], onChange: (event) => onChange(name, event.target.checked) })
  return <div className="grid gap-1 sm:grid-cols-2">
    <div>
      <InputField label="체계명 *" required maxLength={100} aria-invalid={duplicate || undefined} {...text('name')} />
      {duplicate && <p role="alert" className="mt-1 text-xs text-check">이미 같은 이름의 체계가 있어요.</p>}
    </div>
    <SelectField label="급여 형태 *" options={payTypes} value={draft.payType} onChange={(event) => onChange('payType', event.target.value)} />
    <CheckField label="연봉 허용" disabled={draft.payType !== 'MONTHLY'} {...check('annualInput')} />
    <SelectField label="지급일 *" options={payDays} {...text('payDayRule')} />
    <InputField label="정산 시작일" type="number" min={1} max={28} required value={draft.periodStartDay}
      onChange={(event) => onChange('periodStartDay', event.target.value)} />
    <Field label="근태 반영"><select className={inputClass} {...text('attendanceMode')}>
      <option value="MANUAL">직접 입력</option>
      <option value="LINKED" disabled>근태 연동 (근태 서비스 연동 후)</option>
    </select></Field>
    <InputField label="명세서 문구" maxLength={500} {...text('payslipFooter')} />
    <CheckField label="사용 여부" {...check('use')} />
    <div className="sm:col-span-2"><InputField label="비고" maxLength={500} {...text('remark')} /></div>
  </div>
}

/** [체계 관리] 목록과 선택 상세를 읽고 기본 설정 및 두 항목 탭의 최종 상태를 한 요청으로 저장한다. */
export default function Structures() {
  const [query, setQuery] = useState({ use: '', payType: '', q: '' })
  const [list, setList] = useState([])
  const [listLoaded, setListLoaded] = useState(false)
  const [companyEmpty, setCompanyEmpty] = useState(false)
  const [listingError, setListingError] = useState(null)
  const [catalog, setCatalog] = useState([])
  const [catalogError, setCatalogError] = useState(null)
  const [selected, setSelected] = useState(null)
  const [draft, setDraft] = useState(null)
  const [base, setBase] = useState(null)
  const [tab, setTab] = useState('base')
  const [checked, setChecked] = useState(new Set())
  const [modal, setModal] = useState(null)
  const [error, setError] = useState(null)
  const [message, setMessage] = useState(null)
  const [busy, setBusy] = useState(false)
  const editor = useEditableRows()
  const resetItems = editor.reset
  const dirty = !!draft && (draft !== base || !!editor.changes.length)
  const permitMove = useUnsaved(dirty)
  const visible = list.filter((row) => (!query.payType || row.payType === query.payType)
    && (!query.q || row.name.toLocaleLowerCase().includes(query.q.toLocaleLowerCase())))
  const byId = new Map(catalog.map((item) => [item.id, item]))
  const activeItems = editor.rows.filter((item) => item.kind === tab)

  useEffect(() => {
    const controller = new AbortController()
    const signal = controller.signal
    payrollApi.structureList({ use: query.use }, signal).then(async ({ content }) => {
      if (signal.aborted) return
      const empty = !query.use && content.length === 0
      setList(content)
      setCompanyEmpty(empty)
      setListingError(null)
      if (empty) {
        const { content: options } = await payrollApi.elements({ kind: 'PAYMENT', use: true }, signal)
        if (signal.aborted) return
        setSelected(null)
        setDraft(newStructure)
        setBase(null)
        setTab('base')
        const basic = options.find(({ code }) => code === 'BASE_PAY')
        resetItems(basic ? [{ elementId: basic.id, elementName: basic.name, elementUse: basic.use,
          kind: basic.kind, defaultAmount: null, defaultRate: null, required: true, sortOrder: basic.sortOrder }] : [])
      }
    }).catch((error) => { if (!signal.aborted) setListingError(error) })
      .finally(() => { if (!signal.aborted) setListLoaded(true) })
    return () => controller.abort()
  }, [query, resetItems])

  useEffect(() => {
    const controller = new AbortController()
    payrollApi.elements({ use: true }, controller.signal).then(({ content }) => {
      if (!controller.signal.aborted) setCatalog(content)
    }).catch((failure) => { if (!controller.signal.aborted) setCatalogError(failure) })
    return () => controller.abort()
  }, [query])

  function install(value) {
    setDraft(value)
    setBase(value)
    editor.reset(value.items)
    setChecked(new Set())
  }

  /** [행 선택] 저장하지 않은 편집을 확인하고 버전이 있는 상세를 불러온다. */
  async function open(id) {
    if (busy || !permitMove()) return
    setSelected(id)
    setMessage((previous) => previous?.persistent ? previous : null)
    setError(null)
    setTab('base')
    if (id == null) {
      install(newStructure)
      setBase(null)
      return
    }
    setBusy(true)
    setDraft(null)
    try { install(await payrollApi.structure(id)) }
    catch (failure) { setError(failure) }
    finally { setBusy(false) }
  }

  function search(event) {
    event.preventDefault()
    if (!permitMove()) return
    setDraft(null)
    setSelected(null)
    setError(null)
    setQuery(Object.fromEntries(new FormData(event.currentTarget)))
  }

  function change(name, value) {
    if (name === 'name' && error?.code === 'DUPLICATE_NAME') setError(null)
    const next = { ...draft, [name]: value }
    if (name === 'payType' && value === 'HOURLY') next.annualInput = false
    setDraft(base && Object.keys(next).every((field) => next[field] === base[field]) ? base : next)
  }

  /** [저장·복사·삭제] 서버 결과로 목록을 갱신하고 충돌 시 최신 상세 버전을 읽는다. */
  async function mutate(action, announcement) {
    if (busy) return
    setBusy(true)
    setError(null)
    setMessage((previous) => previous?.persistent ? previous : null)
    try {
      const saved = await action()
      if (saved) { setSelected(saved.id); install(saved) }
      else { setSelected(null); setDraft(null); editor.reset() }
      setModal(null)
      setQuery((last) => ({ ...last }))
      const persistent = typeof announcement === 'function' && saved?.draftRunExists
      setMessage((previous) => previous?.persistent && !persistent ? previous : {
        text: typeof announcement === 'function' ? announcement(saved) : announcement, persistent,
      })
    } catch (failure) {
      setError(failure.status === 403 ? { ...failure, code: 'POLICY_SAVE_FORBIDDEN' } : failure)
      if (!(modal === 'copy' && failure.code === 'DUPLICATE_NAME')) {
        setModal(null)
        if (failure.code === 'DUPLICATE_NAME') setTab('base')
      }
      if (failure.code === 'VERSION_CONFLICT' && selected != null) {
        try { install(await payrollApi.structure(selected)); setQuery((last) => ({ ...last })) } catch (reloadError) { setError(reloadError) }
      }
    } finally { setBusy(false) }
  }

  function save(event) {
    event.preventDefault()
    if (!dirty) return
    const { id, name, payType, annualInput, payDayRule, periodStartDay, attendanceMode, payslipFooter, remark, use, version } = draft
    const values = editor.rows.filter((row) => row.rowStatus !== 'D')
    const items = values.map(({ elementId, defaultAmount, defaultRate, required, sortOrder }) =>
      ({ elementId, defaultAmount, defaultRate, required, sortOrder }))
    mutate(async () => {
      try {
        return await payrollApi.saveStructure(id, {
          name: name.trim(), payType, annualInput, payDayRule, periodStartDay: Number(periodStartDay),
          attendanceMode, payslipFooter, remark, use, version, items,
        })
      } catch (failure) {
        editor.mapErrors(failure.errors, values, ({ field }) => /items\[(\d+)\]/.exec(field)?.[1])
        throw failure
      }
    }, (saved) => saved.draftRunExists ? '저장했습니다. 작성 중인 정산은 [대상 다시 불러오기]를 해야 반영돼요.' : '저장했습니다.')
  }

  const columns = [
    { field: 'elementName', headerName: '항목', minWidth: 130, flex: 1,
      valueFormatter: ({ data }) => data.elementName + (data.elementUse ? '' : ' (사용 안 함)') },
    { field: 'elementId', headerName: '분류', width: 84, valueFormatter: ({ value }) => categories[byId.get(value)?.category] ?? '—' },
    { colId: 'calc', headerName: '계산 방식', width: 118, valueGetter: ({ data }) => calculations[byId.get(data.elementId)?.calcType] ?? '—' },
    ...[['defaultAmount', '기본 금액', 0], ['defaultRate', '배율·요율', 4], ['sortOrder', '순서', 0]].map(([field, headerName, precision]) =>
      ({ field, headerName, width: 105, editable: true, type: 'numericColumn', cellDataType: 'number',
        cellEditor: 'agNumberCellEditor', cellEditorParams: { min: 0, precision }, valueFormatter: ({ value }) => quantity(value) })),
    { field: 'required', headerName: '필수', width: 73,
      cellRenderer: ({ data }) => <input type="checkbox" className="accent-check" aria-label={data.elementName + ' 필수'}
        disabled={busy || data.rowStatus === 'D'} checked={data.required}
        onChange={(event) => editor.update(data.key, { required: event.target.checked })} /> },
  ]

  return <>
    <PageHeading path="급여 > 급여 설정 > 급여 체계" title="급여 체계" actions={
      <HeaderButton icon="search" disabled={busy} type="submit" form="structures-search">조회</HeaderButton>
    } />
    <form id="structures-search" onSubmit={search}>
      <SearchPanel>
        <SearchField label="급여 형태">
          <select name="payType" className={searchInputClass}>
            <option value="">전체</option>
            {Object.entries(payTypes).map(([key, name]) => <option key={key} value={key}>{name}</option>)}
          </select>
        </SearchField>
        <SearchField label="사용 여부">
          <select name="use" className={searchInputClass}>
            <option value="">전체</option>
            <option value="true">사용</option>
            <option value="false">미사용</option>
          </select>
        </SearchField>
        <SearchField label="체계명"><input name="q" className={searchInputClass} /></SearchField>
      </SearchPanel>
    </form>
    <ErrorNotice error={listingError} className="mt-3" />
    <Toast persistent={message?.persistent} onClose={() => setMessage(null)}>{message?.text}</Toast>
    <div className="grid items-start gap-4 xl:grid-cols-[minmax(0,2fr)_minmax(0,3fr)]">
      <div className="min-w-0">
        <div className="mt-4 mb-1.5 flex h-6 items-end">
          <h2 className="whitespace-nowrap text-[16px] font-extrabold">체계정보</h2>
          <span className="ml-2 whitespace-nowrap rounded-full bg-orange-50 px-2 py-0.5 text-[12px] font-bold text-orange-500">{visible.length}건</span>
          <div className="no-print ml-auto flex gap-1">
            <button type="button" disabled={busy || !listLoaded} onClick={() => open(null)} className={sectionButton}><Icon name="plus" size={12} />신규</button>
            <button type="button" disabled={busy || draft?.id == null} onClick={() => { if (permitMove()) { setError(null); setModal('copy') } }} className={sectionButton}><Icon name="copy" size={12} />복사</button>
            <button type="button" disabled={busy || draft?.id == null} onClick={() => setModal('delete')} className={sectionButton}><Icon name="minus" size={12} />삭제</button>
          </div>
        </div>
        {companyEmpty && <p role="status" className="mb-1.5 border border-line bg-label p-3">급여 체계가 없어요.</p>}
        <Grid label="급여 체계 목록" rows={visible.map((row) => ({ ...row, current: row.id === selected }))} columns={listColumns}
          getRowId={getId} rowClassRules={{ 'row-current': ({ data }) => data.current }} onRowClicked={({ data }) => open(data.id)} />
      </div>
      <div className="min-w-0">
        <div className="mt-4 mb-1.5 flex h-6 items-end">
          <h2 className="whitespace-nowrap text-[16px] font-extrabold">체계상세</h2>
          <div className="no-print ml-auto flex gap-1">
            <button type="submit" form="structure-edit" disabled={busy || !listLoaded || !dirty} className={saveButton}><Icon name="save" size={12} />저장</button>
          </div>
        </div>
        <section aria-label="체계상세" className="min-h-0 min-w-0 space-y-3 border border-line bg-white p-4">
      <ErrorNotice error={error?.code === 'DUPLICATE_NAME' ? null : error} />
      <ValidationFields error={error} fields={labels} />
      {!draft ? <p className="text-tool">{busy ? '체계를 불러오는 중…' : '급여 체계를 선택하거나 신규로 만드세요.'}</p> : <>
        <div className="flex items-center gap-2"><h2 className="text-lg font-bold">{draft.id ? draft.name : '새 급여 체계'}</h2>
          <Badge tone={draft.use ? 'progress' : 'neutral'}>{draft.use ? '사용' : '미사용'}</Badge>
          <span className="text-xs text-tool">변경 {editor.changes.length + Number(draft !== base)}건</span>
        </div>
        {draft.draftRunExists && <p className="border border-check bg-check/10 p-2">작성 중인 정산이 있어요. 저장하면 다음 정산부터 반영돼요.</p>}
        <Tabs label="급여 체계 설정" tabs={tabs} active={tab} onSelect={(next) => { setTab(next); setChecked(new Set()) }}>
          <div className="min-h-64">
          <form id="structure-edit" className="[--payroll-label-width:7rem]" onSubmit={save}>
            <div hidden={tab !== 'base'}><StructureFields draft={draft} onChange={change} duplicate={error?.code === 'DUPLICATE_NAME'} /></div>
          </form>
          {tab !== 'base' && <>
            <div className="flex justify-end gap-1.5">
              <Button disabled={busy} onClick={() => setModal('items')}>항목 추가</Button>
              <Button disabled={busy || !checked.size} onClick={() => { editor.toggleDelete(checked); setChecked(new Set()) }}>항목 빼기</Button>
            </div>
            <ErrorNotice error={catalogError} />
            <EditableGrid label={tab === 'PAYMENT' ? '지급 항목' : '공제 항목'} rows={activeItems} columns={columns}
              checked={checked} onCheck={setChecked} errors={editor.errors} busy={busy}
              onEdit={(row, field, value) => editor.update(row.key, { [field]: field === 'sortOrder' ? value ?? 0 : moneyValue(value) })} />
          </>}
          </div>
        </Tabs>
      </>}
        </section>
      </div>
    </div>
    {modal === 'items' && <ItemPicker onClose={() => setModal(null)}
      items={catalog.filter((item) => item.kind === tab && !editor.rows.some((row) => row.elementId === item.id))}
      onSelect={(items) => {
        editor.add(items.map((item) => ({ elementId: item.id, elementName: item.name, elementUse: item.use,
          kind: item.kind, defaultAmount: null, defaultRate: null, required: false, sortOrder: item.sortOrder })))
        setModal(null)
      }} />}
    {modal === 'copy' && <Dialog title="급여 체계 복사" submit="복사" busy={busy} onClose={() => setModal(null)}
      onSubmit={(form) => mutate(() => payrollApi.copyStructure(draft.id, String(form.get('name')).trim()), '복사했습니다.')}>
      <Field label="새 체계명"><input name="name" className={inputClass} required maxLength={100} defaultValue={draft.name + ' 복사'}
        aria-invalid={error?.code === 'DUPLICATE_NAME' || undefined} /></Field>
      {error?.code === 'DUPLICATE_NAME' && <p role="alert" className="text-xs text-check">이미 같은 이름의 체계가 있어요.</p>}
    </Dialog>}
    {modal === 'delete' && <Dialog title="급여 체계 삭제" submit="삭제" busy={busy} onClose={() => setModal(null)}
      onSubmit={() => mutate(() => payrollApi.deleteStructure(draft.id, draft.version), '삭제했습니다.')}>
      <p>{draft.name} 체계를 삭제할까요?</p>
    </Dialog>}
  </>
}
