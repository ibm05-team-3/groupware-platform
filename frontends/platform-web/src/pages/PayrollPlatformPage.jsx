import { useEffect, useState } from 'react'
import AdminScreen from './AdminScreen.jsx'

const BACKEND_API_BASE_URL = import.meta.env.VITE_BACKEND_API_BASE_URL

const INSURANCE_TYPES = [
  { value: 'NATIONAL_PENSION', label: '국민연금' },
  { value: 'HEALTH', label: '건강보험' },
  { value: 'LONG_TERM_CARE', label: '장기요양보험' },
  { value: 'EMPLOYMENT', label: '고용보험' },
]

/** 응답 JSON. 본문이 없거나 형식이 아니면 빈 객체다. */
async function readBody(response) {
  const text = await response.text()
  if (!text) return {}
  try {
    return JSON.parse(text)
  } catch {
    return {}
  }
}

/** 실패 본문을 화면에 적을 문장으로 바꾼다. */
function failureMessage(status, body, fallback) {
  if (status === 401 || status === 403 || body.code === 'ACCESS_DENIED') return '본사 권한이 없습니다.'
  if (body.code === 'TAX_TABLE_EXISTS') return '같은 시행일의 간이세액표가 이미 있습니다.'
  if (body.code === 'INVALID_CSV') {
    const line = body.line ? `${body.line}행: ` : ''
    return `${line}${body.reason || body.detail || 'CSV를 확인하세요.'}`
  }
  if (body.code === 'DUPLICATE_RATE') return '같은 보험과 시작일의 요율이 이미 있습니다.'
  if (body.code === 'RESOURCE_NOT_FOUND') return '해당 요율을 찾지 못했습니다.'
  if (body.code === 'VALIDATION_FAILED') {
    const overlap = Array.isArray(body.errors) && body.errors.some((error) => error.code === 'PERIOD_OVERLAP')
    if (overlap) return '보험 요율 기간이 겹칩니다.'
    return body.detail || '입력값을 확인하세요.'
  }
  return body.detail || fallback
}

function Field({ id, label, children }) {
  return (
    <label htmlFor={id} className="grid gap-1.5 text-[13px] font-medium text-ink">
      {label}
      {children}
    </label>
  )
}

const controlClass = 'rounded-lg border border-line bg-white px-3 py-2 text-[13px] font-normal text-ink outline-none focus:border-brand focus:ring-2 focus:ring-brand'

/** 본사 급여 /platform/payroll API. 간이세액표 업로드와 4대보험 요율 저장. */
function PayrollPlatformPage({ title, sections = [] }) {
  const [effectiveDate, setEffectiveDate] = useState('')
  const [file, setFile] = useState(null)
  const [taxMessage, setTaxMessage] = useState('')
  const [taxSubmitting, setTaxSubmitting] = useState(false)
  const [rate, setRate] = useState({
    rowStatus: 'C',
    id: '',
    insuranceType: 'NATIONAL_PENSION',
    startDate: '',
    endDate: '',
    employeeRate: '',
    employerRate: '',
    baseMin: '',
    baseMax: '',
    remark: '',
  })
  const [rateMessage, setRateMessage] = useState('')
  const [rateSubmitting, setRateSubmitting] = useState(false)

  useEffect(() => {
    document.title = title
  }, [title])

  function changeRate(event) {
    const { name, value } = event.target
    setRate((current) => ({ ...current, [name]: value }))
  }

  async function uploadTaxTable(event) {
    event.preventDefault()
    setTaxMessage('')
    if (!file) {
      setTaxMessage('CSV 파일을 선택하세요.')
      return
    }
    setTaxSubmitting(true)
    try {
      const body = new FormData()
      body.set('effectiveDate', effectiveDate)
      body.set('file', file)
      const response = await fetch(`${BACKEND_API_BASE_URL}/payroll-service/platform/payroll/tax-tables`, {
        method: 'POST',
        credentials: 'include',
        body,
      })
      const result = await readBody(response)
      if (response.status === 201) {
        const warnings = Array.isArray(result.warnings) && result.warnings.length > 0 ? ` ${result.warnings.join(' ')}` : ''
        setTaxMessage(`${result.effectiveDate} 간이세액표 ${result.rows}행을 등록했습니다.${warnings}`)
        setFile(null)
        return
      }
      setTaxMessage(failureMessage(response.status, result, '간이세액표를 등록하지 못했습니다.'))
    } catch {
      setTaxMessage('간이세액표를 등록하지 못했습니다.')
    } finally {
      setTaxSubmitting(false)
    }
  }

  async function saveRate(event) {
    event.preventDefault()
    setRateMessage('')
    const row = { rowStatus: rate.rowStatus }
    if (rate.rowStatus !== 'C') {
      if (rate.id === '') {
        setRateMessage('수정과 삭제는 요율 ID가 필요합니다.')
        return
      }
      row.id = Number(rate.id)
    }
    if (rate.rowStatus !== 'D') {
      row.insuranceType = rate.insuranceType
      row.startDate = rate.startDate
      if (rate.endDate !== '') row.endDate = rate.endDate
      row.employeeRate = Number(rate.employeeRate)
      row.employerRate = Number(rate.employerRate)
      if (rate.baseMin !== '') row.baseMin = Number(rate.baseMin)
      if (rate.baseMax !== '') row.baseMax = Number(rate.baseMax)
      if (rate.remark !== '') row.remark = rate.remark
    }
    setRateSubmitting(true)
    try {
      const response = await fetch(`${BACKEND_API_BASE_URL}/payroll-service/platform/payroll/insurance-rates/batch`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        credentials: 'include',
        body: JSON.stringify({ rows: [row] }),
      })
      const result = await readBody(response)
      if (response.ok) {
        setRateMessage(`추가 ${result.created}건, 수정 ${result.updated}건, 삭제 ${result.deleted}건을 저장했습니다.`)
        return
      }
      setRateMessage(failureMessage(response.status, result, '보험 요율을 저장하지 못했습니다.'))
    } catch {
      setRateMessage('보험 요율을 저장하지 못했습니다.')
    } finally {
      setRateSubmitting(false)
    }
  }

  return (
    <AdminScreen sections={sections}>
      <h1 className="text-base font-bold text-ink">{title}</h1>
      <p className="mt-2 max-w-3xl text-[13px] text-tool">
        모든 회사에 같이 적용하는 급여 기준입니다. 본사 API `/platform/payroll` 두 개를 이 화면에서 호출합니다.
      </p>

      <form className="mt-4 max-w-3xl rounded-lg border border-line bg-white p-4" onSubmit={uploadTaxTable}>
        <h2 className="text-[13px] font-semibold text-ink">간이세액표</h2>
        <p className="mt-1 text-[13px] text-tool">POST /payroll-service/platform/payroll/tax-tables</p>
        <div className="mt-3 grid gap-3 sm:grid-cols-2">
          <Field id="effective-date" label="시행일">
            <input id="effective-date" name="effectiveDate" type="date" required value={effectiveDate} onChange={(event) => setEffectiveDate(event.target.value)} className={controlClass} />
          </Field>
          <Field id="tax-file" label="CSV">
            <input
              id="tax-file"
              name="file"
              type="file"
              accept=".csv,text/csv"
              required
              key={file ? file.name : 'empty'}
              onChange={(event) => setFile(event.target.files?.[0] ?? null)}
              className="text-[13px] font-normal file:mr-3 file:rounded-lg file:border-0 file:bg-label file:px-3 file:py-1.5 file:text-[13px] file:font-semibold file:text-ink"
            />
          </Field>
        </div>
        <button type="submit" disabled={taxSubmitting} className="mt-3 rounded-lg bg-brand px-3 py-1.5 text-[13px] font-semibold text-white hover:bg-brand-dark disabled:opacity-60">
          간이세액표 등록
        </button>
        {taxMessage !== '' && <p className="mt-3 text-[13px] text-ink">{taxMessage}</p>}
      </form>

      <form className="mt-4 max-w-3xl rounded-lg border border-line bg-white p-4" onSubmit={saveRate}>
        <h2 className="text-[13px] font-semibold text-ink">4대보험 요율</h2>
        <p className="mt-1 text-[13px] text-tool">POST /payroll-service/platform/payroll/insurance-rates/batch</p>
        <div className="mt-3 grid gap-3 sm:grid-cols-2">
          <Field id="row-status" label="작업">
            <select id="row-status" name="rowStatus" value={rate.rowStatus} onChange={changeRate} className={controlClass}>
              <option value="C">추가</option>
              <option value="U">수정</option>
              <option value="D">삭제</option>
            </select>
          </Field>
          <Field id="rate-id" label="요율 ID">
            <input id="rate-id" name="id" inputMode="numeric" value={rate.id} onChange={changeRate} disabled={rate.rowStatus === 'C'} className={controlClass} />
          </Field>
          <Field id="insurance-type" label="보험">
            <select id="insurance-type" name="insuranceType" value={rate.insuranceType} onChange={changeRate} disabled={rate.rowStatus === 'D'} className={controlClass}>
              {INSURANCE_TYPES.map((type) => (
                <option key={type.value} value={type.value}>{type.label}</option>
              ))}
            </select>
          </Field>
          <Field id="start-date" label="시작일">
            <input id="start-date" name="startDate" type="date" required={rate.rowStatus !== 'D'} value={rate.startDate} onChange={changeRate} disabled={rate.rowStatus === 'D'} className={controlClass} />
          </Field>
          <Field id="end-date" label="종료일">
            <input id="end-date" name="endDate" type="date" value={rate.endDate} onChange={changeRate} disabled={rate.rowStatus === 'D'} className={controlClass} />
          </Field>
          <Field id="employee-rate" label="근로자 요율(%)">
            <input id="employee-rate" name="employeeRate" inputMode="decimal" required={rate.rowStatus !== 'D'} value={rate.employeeRate} onChange={changeRate} disabled={rate.rowStatus === 'D'} className={controlClass} />
          </Field>
          <Field id="employer-rate" label="사업주 요율(%)">
            <input id="employer-rate" name="employerRate" inputMode="decimal" required={rate.rowStatus !== 'D'} value={rate.employerRate} onChange={changeRate} disabled={rate.rowStatus === 'D'} className={controlClass} />
          </Field>
          <Field id="base-min" label="기준 하한">
            <input id="base-min" name="baseMin" inputMode="numeric" value={rate.baseMin} onChange={changeRate} disabled={rate.rowStatus === 'D'} className={controlClass} />
          </Field>
          <Field id="base-max" label="기준 상한">
            <input id="base-max" name="baseMax" inputMode="numeric" value={rate.baseMax} onChange={changeRate} disabled={rate.rowStatus === 'D'} className={controlClass} />
          </Field>
          <Field id="remark" label="비고">
            <input id="remark" name="remark" value={rate.remark} onChange={changeRate} disabled={rate.rowStatus === 'D'} className={controlClass} />
          </Field>
        </div>
        <button type="submit" disabled={rateSubmitting} className="mt-3 rounded-lg bg-brand px-3 py-1.5 text-[13px] font-semibold text-white hover:bg-brand-dark disabled:opacity-60">
          요율 저장
        </button>
        {rateMessage !== '' && <p className="mt-3 text-[13px] text-ink">{rateMessage}</p>}
      </form>
    </AdminScreen>
  )
}

export default PayrollPlatformPage
