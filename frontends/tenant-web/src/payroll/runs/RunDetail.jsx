
import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { Link, useNavigate, useOutletContext, useParams, useSearchParams } from 'react-router'
import { downloadBlob, payrollApi } from '../api'
import { Badge, Button, Dialog, ErrorNotice, ExcelButton, Metric, PageHeading, ReasonDialog, StepBar } from '../components/Controls'
import { Grid } from '../components/Grid'
import Toast from '../components/Toast'
import { mustRefresh } from '../errors'
import { number, percent, won } from '../format'
import { amountMissingColumn, attendanceFields, basisColumns, exportReview, reviewTotal, runColumns } from './runGrid'
import { runTypeConfig, stageIndex } from './runTypeConfig'

const final = (status) => ['CONFIRMED', 'SENT'].includes(status)
// ③과 ④는 같은 검토 데이터를 표시한다. 두 화면 사이에서는 조회 조건을 바꾸지 않는다.
const requestedLines = (stage) => ['REVIEW', 'CONFIRMED'].includes(stage) ? null : stage
const excelFields = Object.fromEntries(attendanceFields)
const noElements = []
const issueFields = {
  empNo: '사번', employeeName: '이름', payDate: '지급일', payments: '지급 항목',
  calcDetail: '계산 근거', totalPayment: '지급 합계', totalDeduction: '공제 합계', netPay: '실지급 합계',
}

function viewFor(config, status, requested) {
  if (requested && requested !== 'SENT' && stageIndex(config, requested) >= 0
    && (stageIndex(config, requested) <= stageIndex(config, status) || (status === 'REVIEW' && requested === 'CONFIRMED'))) return requested
  return final(status) ? 'CONFIRMED' : status
}

/** [요약] 정산의 저장된 합계와 이전 확정 정기 정산의 실지급으로 지표를 표시한다. */
function RunSummary({ status, summary, warnings, config }) {
  const calculated = !['TARGET', 'ATTENDANCE'].includes(status)
  const prior = summary.prevTotalNet
  const difference = prior == null || prior === 0 ? null : (summary.totalNet - prior) * 100 / prior
  return <div className="mt-3 grid gap-2 sm:grid-cols-2 xl:grid-cols-4">
    <Metric label="인원" value={number(summary.headcount) + '명'}
      note={summary.warnings?.unassigned ? '미배정 ' + summary.warnings.unassigned + '명' : undefined} />
    <Metric label="지급 총액" value={calculated ? won(summary.totalPayment) : '계산 전'} />
    <Metric label="공제 총액" value={calculated ? won(summary.totalDeduction) : '계산 전'} />
    <Metric label="실지급 총액" value={calculated ? won(summary.totalNet) : '계산 전'} emphasis={calculated} note={
      calculated && [config.variance && difference != null && '전월 대비 ' + percent(difference), '확인 필요 ' + warnings + '건'].filter(Boolean).join(' · ')
    } />
  </div>
}

/** [확정 보기] 확정 대상의 경고를 확인하고 포함 직원과 정산 상태를 표시한다. */
function ConfirmOverview({ run, lines, config }) {
  const details = {
    amountMissing: amountMissingColumn,
    attendanceMissing: { field: 'attendanceMissing', headerName: '근태', width: 120,
      cellRenderer: ({ value }) => value ? <Badge tone="warning">근태 누락</Badge> : '—' },
    changeRate: { field: 'changeRate', headerName: '전월 대비', width: 130, type: 'number', valueFormatter: ({ value }) => percent(value) },
  }
  const warningColumns = [
    { field: 'empNo', headerName: '사번', width: 100 },
    { field: 'employeeName', headerName: '이름', width: 118 },
    { field: 'departmentName', headerName: '부서', minWidth: 120, flex: 1 },
    ...config.warningFields.map((field) => details[field]),
  ]
  return <section className="mt-3 space-y-2">
    <h2 className="border-l-4 border-brand pl-2.5 text-base font-bold">확인 필요 목록</h2>
    <p className="text-tool">{final(run.status) ? '확정된 정산입니다.' : config.warningPrompt}</p>
    <p className="text-xs text-tool">총 {number(lines.length)}건</p>
    <Grid label="확인 필요 직원" rows={lines.filter(config.hasWarning)} columns={warningColumns}
      rowClassRules={{ 'row-warning': ({ data }) => config.hasWarning(data) }} />
  </section>
}

/** [엑셀 오류] 문제 응답의 행·필드·코드를 셀 위치로 안내한다. */
function ImportErrors({ error }) {
  if (error?.code !== 'INVALID_EXCEL' || !error.errors?.length) return null
  return <ul aria-label="엑셀 오류 목록" className="mt-3 max-h-36 list-disc overflow-auto border border-line bg-label py-2 pr-3 pl-7">
    {error.errors.map(({ rowIndex, field, code }, index) =>
      <li key={index}>{rowIndex != null ? rowIndex + '행 · ' : ''}{excelFields[field] ?? field} · {code}</li>)}
  </ul>
}

/** [발급 오류] 비어 있는 기재사항과 5-4 줄에 있는 해당 직원의 사번을 표시한다. */
function IssueErrors({ error, lines }) {
  const codes = new Set(error?.lineIds)
  const employees = lines.filter(({ lineId }) => codes.has(lineId)).map(({ empNo }) => empNo)
  return <>
    <ErrorNotice error={error} />
    {error?.code === 'PAYSLIP_REQUIRED_FIELD_MISSING' && <dl className="space-y-1 text-tool">
      <div><dt className="inline font-semibold">누락 항목 </dt><dd className="inline">{error.fields.map((field) => issueFields[field] ?? field).join(', ')}</dd></div>
      {employees.length > 0 && <div><dt className="inline font-semibold">사번 </dt><dd className="inline">{employees.join(', ')}</dd></div>}
    </dl>}
  </>
}

/** [정산 상세] 다른 정산 ID의 편집 상태를 공유하지 않도록 화면을 분리한다. */
export default function RunDetailRoute({ runType = 'REGULAR' }) {
  const { runId } = useParams()
  return <RunDetail key={runType + ':' + runId} runId={runId} runType={runType} />
}

/** [정산 상세] 5-3 상태와 5-4 직원 줄 → 단계별 그리드, 변경·엑셀·단계 작업 → 5-5~5-10. */
function RunDetail({ runId, runType }) {
  const [query, setQuery] = useSearchParams()
  const navigate = useNavigate()
  const requested = query.get('stage')
  const lineStage = requestedLines(requested)
  const setLayoutDirty = useOutletContext()
  const [revision, setRevision] = useState(0)
  const [run, setRun] = useState(null)
  const [lines, setLines] = useState([])
  const [changes, setChanges] = useState({})
  const [errorCells, setErrorCells] = useState({})
  const [error, setError] = useState(null)
  const [notice, setNotice] = useState('')
  const [attendanceResult, setAttendanceResult] = useState(null)
  const [loading, setLoading] = useState(true)
  const [busy, setBusy] = useState(false)
  const [selected, setSelected] = useState(null)
  const [modal, setModal] = useState(null)
  const [modalError, setModalError] = useState(null)
  const fileInput = useRef(null)
  const grid = useRef(null)
  const changedCount = Object.keys(changes).length
  const config = runTypeConfig(run?.runType ?? runType)
  const labels = Object.fromEntries(config.steps)
  const view = viewFor(config, run?.status, requested)
  const locked = final(run?.status)
  const editable = Boolean(run) && !locked && run.status === view && !loading && !busy

  useEffect(() => {
    setLayoutDirty(Boolean(changedCount))
    if (!changedCount) return undefined
    const unload = (event) => { event.preventDefault(); event.returnValue = '' }
    window.addEventListener('beforeunload', unload)
    return () => {
      setLayoutDirty(false)
      window.removeEventListener('beforeunload', unload)
    }
  }, [changedCount, setLayoutDirty])

  useEffect(() => {
    const controller = new AbortController()
    async function load() {
      setLoading(true)
      try {
        const detail = await payrollApi.run(runId, controller.signal)
        const stage = viewFor(runTypeConfig(detail.runType ?? runType), detail.status, lineStage)
        const result = await payrollApi.lines(runId, stage === 'CONFIRMED' ? 'REVIEW' : stage, controller.signal)
        if (!controller.signal.aborted) {
          setChanges({})
          setErrorCells({})
          setRun(detail)
          setLines(result.content)
          setSelected((current) => result.content.some(({ lineId }) => lineId === current) ? current : result.content[0]?.lineId)
        }
      } catch (failure) {
        if (!controller.signal.aborted) {
          setRun(null)
          setLines([])
          setError(failure)
        }
      } finally {
        if (!controller.signal.aborted) setLoading(false)
      }
    }
    load()
    return () => controller.abort()
  }, [runId, runType, lineStage, revision])

  function refresh() {
    setChanges({})
    setErrorCells({})
    setLoading(true)
    setRevision((value) => value + 1)
  }

  function open(kind, values) {
    setModalError(null)
    setModal({ kind, ...values })
  }

  /** [저장·단계 작업] 성공 또는 최신 데이터가 필요한 409에서 다시 읽고, 유효성 오류 입력은 보존한다. */
  async function operate(action, success, { reload = true, close = false, onFailure } = {}) {
    if (busy || loading) return
    setBusy(true)
    setError(null)
    setModalError(null)
    setNotice('')
    try {
      const result = await action()
      if (close) setModal(null)
      if (reload) refresh()
      if (success) setNotice(typeof success === 'function' ? success(result) : success)
    } catch (failure) {
      if (mustRefresh(failure)) {
        setModal(null)
        setError(failure)
        refresh()
      } else if (!onFailure?.(failure)) {
        if (close) setModalError(failure)
        else setError(failure)
      }
    } finally {
      setBusy(false)
    }
  }

  /** [단계 이동] 미저장 입력을 확인한 뒤 읽을 단계를 URL과 5-4에 반영한다. */
  function showStage(stage) {
    if (busy || loading || stage === viewFor(config, run.status, requested)) return
    if (changedCount && !window.confirm('저장하지 않은 변경이 있어요. 이동할까요?')) return
    setError(null)
    setNotice('')
    setChanges({})
    setErrorCells({})
    if (requestedLines(stage) !== lineStage) setLoading(true)
    setQuery({ stage })
  }

  /** [셀 변경] 서버 원본과 다른 필드만 줄 ID 기준으로 적재한다. */
  const update = useCallback((lineId, field, value) => {
    const source = lines.find((line) => line.lineId === lineId)
    if (!source) return
    setChanges((current) => {
      const fields = { ...current[lineId] }
      if (field === 'items' ? !value.length : (source[field] ?? null) === value) delete fields[field]
      else fields[field] = value
      const next = { ...current }
      if (Object.keys(fields).length) next[lineId] = fields
      else delete next[lineId]
      return next
    })
    setErrorCells((current) => ({ ...current, [lineId]: current[lineId]?.filter((key) => key !== field && !(field === 'items' && key.startsWith('items'))) }))
  }, [lines, setChanges, setErrorCells])

  const toggle = useCallback((row, included) => {
    if (!editable) return
    update(row.lineId, 'included', included)
  }, [editable, update])
  const elements = run?.elements ?? noElements
  const columns = useMemo(() => runColumns({ step: view, elements, editable, errors: errorCells, onToggle: toggle, config }),
    [view, elements, editable, errorCells, toggle, config])
  const visibleLines = useMemo(() => view === 'TARGET' ? lines : lines.filter((line) => line.included), [view, lines])
  const rowData = useMemo(() => visibleLines.map((row) => {
    const patch = changes[row.lineId]
    if (!patch) return row
    return { ...row, ...patch, items: row.items?.map((item) => {
      const changed = patch.items?.find((entry) => entry.elementId === item.elementId)
      return changed ? { ...item, ...changed, edited: !!changed.editReason } : item
    }) }
  }), [visibleLines, changes])

  /** [그리드 편집] 근태·제외 사유는 바로 기록하고 금액은 사유를 확인한 뒤 기록한다. */
  function handleCellEdit({ data, column, oldValue, newValue }) {
    if (!editable || Object.is(oldValue, newValue)) return
    const field = column.getColId()
    if (field.startsWith('item-')) {
      if (Number.isSafeInteger(newValue) && newValue >= 0) {
        const elementId = Number(field.slice(5))
        const item = data.items.find((item) => item.elementId === elementId)
        if (config.requiresAmountReason(item)) open('amount', { lineId: data.lineId, elementId, amount: newValue, item })
        else stageAmount(data.lineId, elementId, newValue)
      }
    } else update(data.lineId, field, field === 'excludeReason' ? (newValue ?? '') : (newValue ?? null))
  }

  function acceptAmount(form) {
    const reason = String(form.get('reason')).trim()
    if (!reason) return
    stageAmount(modal.lineId, modal.elementId, modal.amount, reason)
    setModal(null)
  }

  function stageAmount(lineId, elementId, amount, editReason) {
    const previous = lines.find((line) => line.lineId === lineId)?.items.find((item) => item.elementId === elementId)
    const items = (changes[lineId]?.items ?? []).filter((item) => item.elementId !== elementId)
    if (previous?.amount !== amount || (editReason != null && previous?.editReason !== editReason)) {
      items.push(editReason == null ? { elementId, amount } : { elementId, amount, editReason })
    }
    update(lineId, 'items', items)
  }

  function finishEditing() {
    const api = grid.current?.api
    if (!api?.getEditingCells().length) return true
    api.stopEditing()
    setNotice({ text: '편집을 마쳤어요. 변경 사항을 확인하고 다시 눌러 주세요.' })
    return false
  }

  function saveLines() {
    if (!finishEditing()) return
    const rows = lines.filter((line) => changes[line.lineId]).map(({ lineId, version }) =>
      ({ rowStatus: 'U', id: lineId, version, ...changes[lineId] }))
    return operate(() => payrollApi.saveLines(runId, rows), '저장했습니다.', {
      onFailure(failure) {
        const marked = {}
        for (const field of failure.errors ?? []) {
          const id = rows[field.rowIndex]?.id
          if (id != null && field.field) (marked[id] ??= []).push(field.field)
        }
        setErrorCells(marked)
        return false
      },
    })
  }

  /** [확정] 미완료 경고가 있으면 사유를 받아 같은 버전으로 강제 확정을 다시 요청한다. */
  function confirmRun(force, reason = null) {
    return operate(() => payrollApi.confirm(runId, { force, reason, version: run.version }),
      '정산을 확정했습니다.', {
        close: force,
        onFailure(failure) {
          if (!force && failure.code === 'UNRESOLVED_WARNINGS') {
            open('force')
            return true
          }
          return false
        },
      })
  }

  function requireSaved(action) {
    if (!finishEditing()) return
    if (changedCount) {
      setNotice({ text: '먼저 변경 사항을 저장해 주세요.' })
      return
    }
    action()
  }

  /** [근태 불러오기] 확인 후 5-7-1을 호출하고 반영 인원과 누락 목록을 유지한 채 정산을 다시 읽는다. */
  function importAttendance() {
    return operate(async () => {
      try {
        const result = await payrollApi.importAttendance(runId)
        setAttendanceResult(result)
      } catch (failure) {
        // 근태 가져오기의 계약 오류는 서버 안내를 사용하고 기존 409 다시 조회 동작을 유지한다.
        if ([400, 409, 503].includes(failure.status)) throw { ...failure, showDetail: true }
        throw failure
      }
    }, null, { close: true })
  }

  function upload(event) {
    const file = event.target.files?.[0]
    event.target.value = ''
    if (!file) return
    return operate(() => payrollApi.uploadAttendance(runId, file), (result) => {
      const missing = Array.isArray(result.notFound) ? result.notFound : []
      return '반영 ' + result.updated + '건 · 제외 ' + result.skipped + '건 · 미확인 ' + missing.length + '건'
        + (missing.length ? ' (' + missing.join(', ') + ')' : '')
    })
  }

  if (!run) return <>
    <PageHeading path={'급여 > ' + config.title} title={config.title} />
    <ErrorNotice error={error} className="mt-3" />
    {loading && <p role="status" className="mt-3 text-tool">정산을 불러오는 중…</p>}
    {!loading && <div className="mt-3"><Button onClick={() => { setError(null); refresh() }}>다시 조회</Button></div>}
  </>

  const stageDisabled = loading || busy
  const warnings = lines.filter(config.hasWarning).length
  const selectedRow = rowData.find((row) => row.lineId === selected) ?? rowData[0]
  const earlierStep = run.status === view && ['ATTENDANCE', 'REVIEW'].includes(view) ? config.steps[stageIndex(config, view) - 1][0] : null
  const exportButton = <ExcelButton disabled={stageDisabled} onClick={() => operate(async () => {
    const rows = ['REVIEW', 'CONFIRMED'].includes(view) ? lines : (await payrollApi.lines(runId, 'REVIEW')).content
    exportReview({ ...run, runType: config.type }, rows.filter((line) => line.included))
  }, null, { reload: false })} />
  const payslipFilters = new URLSearchParams({ payMonth: run.payMonth })
  if (config.payslipRunType) payslipFilters.set('runType', config.payslipRunType)
  const payslipsPath = '/payroll/payslips?' + payslipFilters
  return <>
    <PageHeading path={['급여', <Link className="hover:underline" to={config.path}>{config.title}</Link>, run.name]}
      title={run.name} meta={<>
        {config.kinds && <Badge tone="neutral">{config.kinds[run.extraKind]}</Badge>}
        <span className="text-tool">지급일 {run.payDate} · 정산 기간 {run.periodFrom} ~ {run.periodTo}</span>
        <Badge status={run.status}>{run.status === 'SENT' ? undefined : labels[run.status]}</Badge>
      </>} actions={locked ? <>
        {exportButton}
        <Link className="rounded border border-line bg-white px-3 py-2 text-brand" to={payslipsPath}>명세서 화면으로</Link>
        {run.status === 'CONFIRMED' && <Button primary disabled={stageDisabled} onClick={() => open('issue')}>명세서 발급</Button>}
      </> : <>
        {config.toolbar.delete && <Button disabled={stageDisabled} onClick={() => open('delete')}>삭제</Button>}
        {view === 'CONFIRMED' && run.status === 'REVIEW'
          && <Button disabled={stageDisabled} onClick={() => showStage('REVIEW')}>금액 검토로</Button>}
        {earlierStep && <Button disabled={stageDisabled} onClick={() => requireSaved(() => open('unlock', { step: earlierStep }))}>이전 단계</Button>}
        {editable && view === 'REVIEW' && <Button onClick={() => requireSaved(() => open('calculate'))}>다시 계산</Button>}
        {['REVIEW', 'CONFIRMED'].includes(view) && exportButton}
        {editable && ['TARGET', 'ATTENDANCE'].includes(view) && <Button primary
          onClick={() => requireSaved(() => operate(async () => {
            await payrollApi.changeStep(runId, view, 'lock', { version: run.version })
            setQuery({})
          }, '다음 단계로 이동했습니다.'))}>단계 확정</Button>}
        {editable && view === 'REVIEW' && <Button primary onClick={() => requireSaved(() => showStage('CONFIRMED'))}>확정</Button>}
        {view === 'CONFIRMED' && <Button primary disabled={stageDisabled} onClick={() => confirmRun(false)}>확정</Button>}
      </>} />
    <StepBar className="mt-3" actual={run.status} view={view} stages={config.steps} onSelect={showStage} payslipsPath={locked ? payslipsPath : undefined} />
    <RunSummary status={run.status} summary={run.summary} config={config} warnings={view === 'REVIEW' || view === 'CONFIRMED'
      ? warnings : config.warningCount(run.summary.warnings)} />
    <ErrorNotice error={error} className="mt-3" />
    <ImportErrors error={error} />
    <Toast persistent={typeof notice === 'object'} onClose={() => setNotice('')}>
      {typeof notice === 'object' ? notice.text : notice}
    </Toast>
    {attendanceResult && <div className="no-print mt-3 flex items-start justify-between gap-3 border border-line bg-white p-3">
      <div role="status" className="min-w-0">
        <p className="font-semibold text-ink">{number(attendanceResult.updated)}명 반영</p>
        {attendanceResult.missing.length > 0 && <>
          <p className="text-tool">근태 누락 {number(attendanceResult.missing.length)}명</p>
          <ul className="max-h-32 overflow-y-auto text-tool">
            {attendanceResult.missing.map(({ employeeId, empNo, employeeName }) =>
              <li key={employeeId}>{empNo} {employeeName}</li>)}
          </ul>
        </>}
      </div>
      <Button onClick={() => setAttendanceResult(null)}>닫기</Button>
    </div>}
    {view === 'CONFIRMED' ? <ConfirmOverview run={run} lines={visibleLines} config={config} /> : <>
      <div className="mt-3 flex flex-wrap items-center justify-between gap-2">
        <div role="status" className="text-xs text-tool">
          {loading ? '조회 중…' : '총 ' + number(visibleLines.length) + '건'}
          {changedCount > 0 && ' · 변경 ' + changedCount + '건'}
        </div>
        {editable && <div className="no-print flex gap-1.5">
          {view === 'TARGET' && config.toolbar.reloadTargets && <Button onClick={() => requireSaved(() => operate(
            () => payrollApi.reloadTargets(runId), (result) => '추가 ' + result.added + '건 · 제외 ' + result.removed + '건'))}>대상 다시 불러오기</Button>}
          {view === 'ATTENDANCE' && config.toolbar.attendanceExcel && <>
            <Button onClick={() => requireSaved(() => open('attendanceImport'))}>근태 불러오기</Button>
            <Button onClick={() => operate(async () => {
              downloadBlob(await payrollApi.template(runId), 'attendance-' + run.payMonth + '.xlsx')
            }, null, { reload: false })}>양식 받기</Button>
            <Button onClick={() => requireSaved(() => fileInput.current?.click())}>엑셀 업로드</Button>
            <input ref={fileInput} type="file" hidden accept=".xlsx" onChange={upload} />
          </>}
          <Button primary disabled={!changedCount} onClick={saveLines}>저장</Button>
        </div>}
      </div>
      <div className="mt-3">
      <Grid key={view} ref={grid} label={labels[view]} rows={rowData} columns={columns} loading={loading}
        totals={view === 'REVIEW' ? reviewTotal(lines, run.summary) : undefined}
        readOnlyEdit stopEditingWhenCellsLoseFocus onCellEditRequest={handleCellEdit}
        onRowClicked={({ data, node }) => { if (view === 'REVIEW' && !node.rowPinned && data) setSelected(data.lineId) }}
        onCellFocused={({ rowIndex, rowPinned }) => {
          if (view !== 'REVIEW' || rowIndex == null || rowPinned) return
          const row = rowData[rowIndex]
          if (row) setSelected(row.lineId)
        }}
        rowClassRules={{
          'row-excluded': ({ data, node }) => !node.rowPinned && !data?.included,
          'row-current': ({ data }) => view === 'REVIEW' && data?.lineId === selected,
          'row-warning': ({ data }) => view === 'ATTENDANCE' ? data?.included && data.attendanceMissing : view === 'REVIEW' && config.hasWarning(data),
        }} />
      </div>
      {view === 'REVIEW' && <>
        <p className="mt-3 text-xs text-tool">주황 행은 확인 필요 · 굵은 글자와 점은 수기 수정 · 행을 선택하면 계산 근거를 볼 수 있어요.</p>
        {selectedRow && <section className="mt-3 space-y-2">
          <h2 className="border-l-4 border-brand pl-2.5 text-base font-bold">계산 근거 — {selectedRow.empNo} {selectedRow.employeeName}</h2>
          <Grid label="계산 근거" rows={selectedRow.items ?? []} columns={basisColumns} />
        </section>}
      </>}
    </>}
    {modal?.kind === 'amount' && <ReasonDialog title="수기 수정 사유" onClose={() => setModal(null)} onSubmit={acceptAmount}
      reason={modal.item.editReason ?? ''}>
      <p>{modal.item.name} · {won(modal.item.amount)} → {won(modal.amount)}</p>
    </ReasonDialog>}
    {modal?.kind === 'attendanceImport' && <Dialog title="근태 불러오기" busy={busy} submit="불러오기"
      onClose={() => setModal(null)} onSubmit={importAttendance}>
      <p>근태 서비스의 {run.periodFrom} ~ {run.periodTo} 기록으로 근무일·근무시간·연장·휴일을 덮어써요. 야간 시간은 직접 입력해 주세요.</p>
      <ErrorNotice error={modalError} />
    </Dialog>}
    {modal?.kind === 'delete' && <Dialog title="추가 급여 삭제" submit="삭제" busy={busy}
      onClose={() => setModal(null)} onSubmit={() => operate(async () => {
        await payrollApi.deleteRun(runId, run.version)
        navigate(config.path)
      }, null, { close: true, reload: false })}>
      <p>삭제하면 되돌릴 수 없어요.</p>
      <ErrorNotice error={modalError} />
    </Dialog>}
    {modal?.kind === 'calculate' && <Dialog title="수기 수정을 유지할까요?" busy={busy} submit="다시 계산"
      onClose={() => setModal(null)} onSubmit={(form) => operate(
        () => payrollApi.calculate(runId, form.get('keepEdited') === 'on'), '다시 계산했습니다.', { close: true })}>
      <ErrorNotice error={modalError} />
      <label className="flex items-center gap-2"><input name="keepEdited" className="accent-check" type="checkbox" defaultChecked />수기 수정 및 사유 유지</label>
    </Dialog>}
    {modal?.kind === 'unlock' && <ReasonDialog title={labels[modal.step] + ' 단계로 돌아가기'} busy={busy}
      onClose={() => setModal(null)} onSubmit={(form) => {
        const reason = String(form.get('reason')).trim()
        if (reason) operate(async () => {
          await payrollApi.changeStep(runId, modal.step, 'unlock', { version: run.version, reason })
          setQuery({})
        }, '이전 단계의 잠금을 풀었습니다.', { close: true })
      }}>
      <ErrorNotice error={modalError} />
    </ReasonDialog>}
    {modal?.kind === 'force' && <ReasonDialog title="확인 필요 건이 있어요" submit="그래도 확정" busy={busy}
      onClose={() => setModal(null)} onSubmit={(form) => {
        const reason = String(form.get('reason')).trim()
        if (reason) confirmRun(true, reason)
      }}>
      <p>확인 필요 목록을 검토한 뒤에도 확정하려면 사유를 남겨 주세요.</p>
      <ErrorNotice error={modalError} />
    </ReasonDialog>}
    {modal?.kind === 'issue' && <Dialog title="명세서 발급" submit="발급" busy={busy}
      onClose={() => setModal(null)} onSubmit={() => operate(
        () => payrollApi.issuePayslips(runId),
        ({ issued, skipped }) => '발급 ' + number(issued) + '건 · 이미 발급 ' + number(skipped) + '건',
        { close: true, reload: false })}>
      <p>확정된 {number(run.summary.headcount)}명의 명세서를 만들어요. 만든 명세서는 고칠 수 없어요.</p>
      <IssueErrors error={modalError} lines={lines} />
    </Dialog>}
  </>
}
