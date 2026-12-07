
import { useEffect, useState } from 'react'
import { payrollApi } from '../api'
import { Dialog, ErrorNotice, Field, inputClass } from '../components/Controls'
import { currentMonth } from '../format'

const validationText = {
  REQUIRED: '필수 입력 항목이에요.',
  PAYMENT_ONLY: '사용 중인 지급 항목만 선택해 주세요.',
  INVALID_VALUE: '입력값을 확인해 주세요.',
}

/** [칸 오류] 생성 API의 필드별 오류를 입력 아래에 표시한다. */
function FieldErrors({ error, field }) {
  return error?.errors?.filter((entry) => entry.field === field)
    .map(({ code }) => <p role="alert" key={code} className="text-xs text-check">{validationText[code] ?? validationText.INVALID_VALUE}</p>)
}

/** [추가 급여 만들기] 1-1 지급 항목과 2-1 체계를 선택하고 5-2 생성 응답의 ID로 상세를 연다. */
export default function CreateExtraRun({ config, onClose, onCreated }) {
  const [month] = useState(currentMonth)
  const [structures, setStructures] = useState([])
  const [elements, setElements] = useState(null)
  const [loadError, setLoadError] = useState(null)
  const [error, setError] = useState(null)
  const [busy, setBusy] = useState(false)

  useEffect(() => {
    const controller = new AbortController()
    const handleError = (failure) => { if (!controller.signal.aborted) setLoadError(failure) }
    payrollApi.structures(controller.signal)
      .then(({ content }) => { if (!controller.signal.aborted) setStructures(content) }).catch(handleError)
    payrollApi.paymentElements(controller.signal).then(({ content }) => {
      if (!controller.signal.aborted) setElements(content.filter((element) => element.kind === 'PAYMENT' && element.use))
    }).catch(handleError)
    return () => controller.abort()
  }, [])

  /** [만들기] 필수값을 확인하고 선택 ID와 지급일을 보낸다. 실패하면 입력을 유지한다. */
  async function create(form) {
    const fields = Object.fromEntries([...form].filter(([key, value]) => key !== 'elementIds' && value))
    const elementIds = form.getAll('elementIds').map(Number)
    if (!elementIds.length) {
      setError({ code: 'VALIDATION_FAILED', errors: [{ field: 'elementIds', code: 'REQUIRED' }] })
      return
    }
    setError(null)
    setBusy(true)
    try {
      if (fields.structureId) fields.structureId = Number(fields.structureId)
      if (fields.name?.trim()) fields.name = fields.name.trim()
      else delete fields.name
      const run = await payrollApi.createRun({ ...fields, elementIds, runType: config.type })
      onCreated(run.runId)
    } catch (failure) {
      setError(failure)
    } finally {
      setBusy(false)
    }
  }

  return <Dialog title={config.createLabel} onClose={onClose} onSubmit={create} busy={busy} submit="만들기">
    <ErrorNotice error={error} />
    <fieldset className="space-y-2 border border-line px-3 py-2">
      <legend className="px-1 font-semibold">종류 *</legend>
      <div className="flex flex-wrap gap-x-4 gap-y-2">
        {Object.entries(config.kinds).map(([value, label]) => <label key={value} className="flex items-center gap-1.5">
          <input type="radio" name="extraKind" value={value} className="accent-check" required />{label}
        </label>)}
      </div>
      <FieldErrors error={error} field="extraKind" />
    </fieldset>
    <Field label="귀속월 *"><input name="payMonth" type="month" className={inputClass} defaultValue={month} required /></Field>
    <FieldErrors error={error} field="payMonth" />
    <Field label="지급일 *"><input name="payDate" type="date" className={inputClass} required /></Field>
    <FieldErrors error={error} field="payDate" />
    <Field label="이름"><input name="name" className={inputClass} maxLength={100} /></Field>
    <p className="text-xs text-tool">비우면 '{month} 상여'처럼 만들어져요.</p>
    <FieldErrors error={error} field="name" />
    <Field label="급여 체계"><select name="structureId" className={inputClass}>
      <option value="">직원 배정 기준</option>
      {structures.map(({ id, name }) => <option key={id} value={id}>{name}</option>)}
    </select></Field>
    <FieldErrors error={error} field="structureId" />
    <fieldset className="space-y-2 border border-line px-3 py-2">
      <legend className="px-1 font-semibold">지급 항목 *</legend>
      {loadError && <ErrorNotice error={loadError} />}
      {!loadError && !elements && <p role="status" className="text-tool">지급 항목을 불러오는 중…</p>}
      {elements?.length === 0 && <p className="text-tool">사용 중인 지급 항목이 없어요.</p>}
      <div className="grid max-h-40 gap-1.5 overflow-auto sm:grid-cols-2">
        {elements?.map(({ id, name, taxable }) => <label key={id} className="flex flex-wrap items-center gap-1.5">
          <input type="checkbox" name="elementIds" value={id} className="accent-check" />
          <span>{name}</span><span className="text-xs text-tool">({taxable ? '과세' : '비과세'})</span>
        </label>)}
      </div>
      <FieldErrors error={error} field="elementIds" />
    </fieldset>
    <FieldErrors error={error} field="targets" />
    <p className="text-xs text-tool">공제는 고용보험·소득세·지방소득세만 자동 계산해요(간이 처리).</p>
  </Dialog>
}
