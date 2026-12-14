import { useEffect, useState } from 'react'
import AdminScreen from './AdminScreen.jsx'

const BACKEND_API_BASE_URL = import.meta.env.VITE_BACKEND_API_BASE_URL
const PAYROLL = `${BACKEND_API_BASE_URL}/payroll-service/payroll`
const PLATFORM_PAYROLL = `${BACKEND_API_BASE_URL}/payroll-service/platform/payroll`
const PREVIEW_ROWS = [['incomeTax', '소득세'], ['localIncomeTax', '지방소득세'], ['nationalPension', '국민연금'], ['health', '건강보험'], ['longTermCare', '장기요양보험'], ['employment', '고용보험']]

const TABS = [['tax', '간이세액표'], ['children', '자녀 공제'], ['insurance', '4대보험 요율']]
const INSURERS = { NATIONAL_PENSION: '국민연금', HEALTH: '건강보험', LONG_TERM_CARE: '장기요양보험', EMPLOYMENT: '고용보험' }
const INSURANCE_TYPES = Object.entries(INSURERS).map(([value, label]) => ({ value, label }))
const FAMILY_COUNTS = Array.from({ length: 11 }, (_, index) => index + 1)

const controlClass = 'h-7 w-full min-w-0 rounded-[3px] border border-line bg-white px-2 text-[12.5px] font-normal text-ink outline-none focus:border-brand'
const dialogControl = 'rounded-lg border border-line bg-white px-3 py-2 text-[13px] font-normal text-ink outline-none focus:border-brand focus:ring-2 focus:ring-brand'

const number = (value) => (value == null || value === '' ? '—' : Number(value).toLocaleString('ko-KR'))
const rateText = (value) => (value == null || value === '' ? '—' : `${Number(value).toLocaleString('ko-KR', { maximumFractionDigits: 6 })}%`)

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

function ChoiceRadio({ checked, label, onSelect }) {
  return (
    <button type="button" role="radio" aria-checked={checked} onClick={onSelect} className="inline-flex items-center gap-1.5 text-xs text-ink">
      <span className={`grid size-3.5 place-items-center rounded-full border ${checked ? 'border-check' : 'border-[#b7c0ce]'}`}>
        {checked ? <span className="size-2 rounded-full bg-check" /> : null}
      </span>
      <span className={checked ? 'font-semibold' : ''}>{label}</span>
    </button>
  )
}

function SearchField({ label, children }) {
  return (
    <div className="flex min-h-9 min-w-72 flex-1 items-stretch">
      <div className="flex w-32 shrink-0 items-center justify-center border-r border-line bg-label px-2 text-center text-[12.5px] font-bold">{label}</div>
      <div className="flex min-w-0 flex-1 items-center px-2 py-1">{children}</div>
    </div>
  )
}

function Field({ id, label, children }) {
  return (
    <label htmlFor={id} className="grid gap-1.5 text-[13px] font-medium text-ink">
      {label}
      {children}
    </label>
  )
}

function currentPayDate() {
  const now = new Date()
  return `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, '0')}-25`
}

function PreviewPanel() {
  const [result, setResult] = useState(null)
  const [message, setMessage] = useState('')
  const [busy, setBusy] = useState(false)

  async function calculate(event) {
    event.preventDefault()
    const fields = Object.fromEntries(new FormData(event.currentTarget))
    setBusy(true)
    setMessage('')
    setResult(null)
    try {
      const response = await fetch(`${PAYROLL}/calculations/withholding-preview`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        credentials: 'include',
        body: JSON.stringify({
          taxableAmount: Number(fields.taxableAmount),
          taxFamilyCount: Number(fields.taxFamilyCount),
          taxChildCount: Number(fields.taxChildCount),
          withholdingRate: Number(fields.withholdingRate),
          payDate: fields.payDate,
        }),
      })
      const body = await readBody(response)
      if (!response.ok) {
        setMessage(failureMessage(response.status, body, '계산하지 못했습니다.'))
        return
      }
      setResult(body)
    } catch {
      setMessage('계산하지 못했습니다.')
    } finally {
      setBusy(false)
    }
  }

  const values = result ? PREVIEW_ROWS.map(([key, name]) => ({ key, name, amount: result[key] })) : []
  return (
    <section aria-label="계산 미리보기" className="space-y-3 border border-line bg-white p-4">
      <h2 className="border-l-4 border-brand pl-2.5 font-bold">계산 미리보기</h2>
      <form className="space-y-1.5" onSubmit={calculate}>
        <PreviewField label="과세 급여"><input name="taxableAmount" className={controlClass} inputMode="numeric" min={0} required /></PreviewField>
        <PreviewField label="공제대상가족 수"><input name="taxFamilyCount" className={controlClass} inputMode="numeric" min={1} required defaultValue="1" /></PreviewField>
        <PreviewField label="8~20세 자녀 수"><input name="taxChildCount" className={controlClass} inputMode="numeric" min={0} required defaultValue="0" /></PreviewField>
        <PreviewField label="원천징수 비율">
          <select name="withholdingRate" className={controlClass} defaultValue="100">
            <option value="80">80%</option>
            <option value="100">100%</option>
            <option value="120">120%</option>
          </select>
        </PreviewField>
        <PreviewField label="지급일"><input name="payDate" className={controlClass} type="date" required defaultValue={currentPayDate()} /></PreviewField>
        <button type="submit" disabled={busy} className="rounded border border-brand bg-brand px-3 py-2 text-[13px] font-medium text-white disabled:opacity-60">계산</button>
      </form>
      {message !== '' && <p className="text-[13px] text-ink">{message}</p>}
      {result && (
        <dl className="divide-y divide-line border border-line">
          {values.map(({ key, name, amount }) => (
            <div key={key} className="flex items-center justify-between gap-1 p-2">
              <dt>{name}</dt><dd className="tabular-nums">{number(amount)}원</dd>
            </div>
          ))}
          <div className="flex justify-between gap-1 bg-label p-2 font-bold">
            <dt>공제 합계</dt>
            <dd className="tabular-nums">{number(values.reduce((sum, row) => sum + row.amount, 0))}원</dd>
          </div>
        </dl>
      )}
    </section>
  )
}

function PreviewField({ label, children }) {
  return (
    <label className="flex min-w-0 items-stretch border border-line">
      <span className="flex w-32 shrink-0 items-center justify-center border-r border-line bg-label px-2 text-center text-[12.5px] font-semibold">{label}</span>
      <span className="min-w-0 flex-1 p-1">{children}</span>
    </label>
  )
}

const emptyRate = () => ({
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

/** 본사 급여 공통 기준. 조회 배치는 원천징수·4대보험을 따른다. 업로드와 추가는 목록 오른쪽, 수정·삭제는 행에서 고른다. */
function PayrollPlatformPage({ title, sections = [] }) {
  const year = String(new Date().getFullYear())
  const [tab, setTab] = useState('tax')
  const [conditions, setConditions] = useState({ tax: {}, children: {}, insurance: { year } })
  const [versions, setVersions] = useState([])
  const [rows, setRows] = useState([])
  const [summary, setSummary] = useState('')
  const [formulas, setFormulas] = useState([])
  const [loading, setLoading] = useState(true)
  const [loadMessage, setLoadMessage] = useState('')
  const [editorOpen, setEditorOpen] = useState(false)
  const [effectiveDate, setEffectiveDate] = useState('')
  const [file, setFile] = useState(null)
  const [taxMessage, setTaxMessage] = useState('')
  const [taxSubmitting, setTaxSubmitting] = useState(false)
  const [rate, setRate] = useState(emptyRate)
  const [rateMessage, setRateMessage] = useState('')
  const [rateSubmitting, setRateSubmitting] = useState(false)
  const [pendingDelete, setPendingDelete] = useState(null)
  const query = conditions[tab]
  const label = TABS.find(([key]) => key === tab)?.[1]

  useEffect(() => {
    document.title = title
  }, [title])

  useEffect(() => {
    const controller = new AbortController()
    fetch(`${PAYROLL}/tax-tables/versions`, { credentials: 'include', signal: controller.signal })
      .then((response) => (response.ok ? response.json() : Promise.reject(new Error(String(response.status)))))
      .then((body) => { if (!controller.signal.aborted) setVersions(Array.isArray(body.content) ? body.content : []) })
      .catch(() => { if (!controller.signal.aborted) setVersions([]) })
    return () => controller.abort()
  }, [])

  useEffect(() => {
    const controller = new AbortController()
    const params = new URLSearchParams()
    if (tab === 'insurance' && query.year) params.set('year', query.year)
    if (tab !== 'insurance' && query.effectiveDate) params.set('effectiveDate', query.effectiveDate)
    if (tab === 'tax' && query.salaryFrom) params.set('salaryFrom', query.salaryFrom)
    if (tab === 'tax' && query.salaryTo) params.set('salaryTo', query.salaryTo)
    const path = tab === 'tax' ? '/tax-tables' : tab === 'children' ? '/child-deductions' : '/insurance-rates'
    setLoading(true)
    setLoadMessage('')
    fetch(`${PAYROLL}${path}?${params}`, { credentials: 'include', signal: controller.signal })
      .then(async (response) => {
        const body = await readBody(response)
        if (!response.ok) throw new Error(failureMessage(response.status, body, '기준을 불러오지 못했습니다.'))
        return body
      })
      .then((body) => {
        if (controller.signal.aborted) return
        const nextRows = tab === 'children' ? (body.effectiveDate ? [body] : []) : (body.content ?? [])
        setRows(nextRows)
        setFormulas(Array.isArray(body.formulas) ? body.formulas : [])
        setSummary(body.effectiveDate ? `${body.effectiveDate} 시행` : '')
        setLoading(false)
      })
      .catch((error) => {
        if (controller.signal.aborted) return
        setRows([])
        setFormulas([])
        setSummary('')
        setLoadMessage(error.message === 'Failed to fetch' ? '기준을 불러오지 못했습니다.' : error.message)
        setLoading(false)
      })
    return () => controller.abort()
  }, [tab, query])

  useEffect(() => {
    if (!editorOpen) return undefined
    function onKey(event) {
      if (event.key === 'Escape') setEditorOpen(false)
    }
    document.addEventListener('keydown', onKey)
    return () => document.removeEventListener('keydown', onKey)
  }, [editorOpen])

  function search(event) {
    event.preventDefault()
    setConditions((previous) => ({ ...previous, [tab]: Object.fromEntries(new FormData(event.currentTarget)) }))
  }

  function changeRate(event) {
    const { name, value } = event.target
    setRate((current) => ({ ...current, [name]: value }))
  }

  function openEditor() {
    setTaxMessage('')
    setRate(emptyRate())
    setRateMessage('')
    setEditorOpen(true)
  }

  function openRate(row) {
    setRate({
      rowStatus: 'U',
      id: String(row.id),
      insuranceType: row.insuranceType,
      startDate: row.startDate ?? '',
      endDate: row.endDate ?? '',
      employeeRate: row.employeeRate ?? '',
      employerRate: row.employerRate ?? '',
      baseMin: row.baseMin ?? '',
      baseMax: row.baseMax ?? '',
      remark: row.remark ?? '',
    })
    setRateMessage('')
    setEditorOpen(true)
  }

  function reloadInsurance() {
    setConditions((previous) => ({ ...previous, insurance: { ...previous.insurance } }))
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
      const response = await fetch(`${PLATFORM_PAYROLL}/tax-tables`, {
        method: 'POST',
        credentials: 'include',
        body,
      })
      const result = await readBody(response)
      if (response.status === 201) {
        const warnings = Array.isArray(result.warnings) && result.warnings.length > 0 ? ` ${result.warnings.join(' ')}` : ''
        setTaxMessage(`${result.effectiveDate} 간이세액표 ${result.rows}행을 등록했습니다.${warnings}`)
        setFile(null)
        setConditions((previous) => ({ ...previous, tax: { ...previous.tax } }))
        return
      }
      setTaxMessage(failureMessage(response.status, result, '간이세액표를 등록하지 못했습니다.'))
    } catch {
      setTaxMessage('간이세액표를 등록하지 못했습니다.')
    } finally {
      setTaxSubmitting(false)
    }
  }

  async function sendRate(row, onSuccess) {
    setRateSubmitting(true)
    try {
      const response = await fetch(`${PLATFORM_PAYROLL}/insurance-rates/batch`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        credentials: 'include',
        body: JSON.stringify({ rows: [row] }),
      })
      const result = await readBody(response)
      if (response.ok) {
        onSuccess(`추가 ${result.created}건, 수정 ${result.updated}건, 삭제 ${result.deleted}건을 저장했습니다.`)
        reloadInsurance()
        return
      }
      setRateMessage(failureMessage(response.status, result, '보험 요율을 저장하지 못했습니다.'))
    } catch {
      setRateMessage('보험 요율을 저장하지 못했습니다.')
    } finally {
      setRateSubmitting(false)
    }
  }

  function saveRate(event) {
    event.preventDefault()
    setRateMessage('')
    const row = {
      rowStatus: rate.rowStatus,
      insuranceType: rate.insuranceType,
      startDate: rate.startDate,
      employeeRate: Number(rate.employeeRate),
      employerRate: Number(rate.employerRate),
    }
    if (rate.rowStatus === 'U') row.id = Number(rate.id)
    if (rate.endDate !== '') row.endDate = rate.endDate
    if (rate.baseMin !== '') row.baseMin = Number(rate.baseMin)
    if (rate.baseMax !== '') row.baseMax = Number(rate.baseMax)
    if (rate.remark !== '') row.remark = rate.remark
    sendRate(row, (message) => {
      setRateMessage(message)
      setEditorOpen(false)
    })
  }

  function deleteRate() {
    if (!pendingDelete) return
    setRateMessage('')
    sendRate({ rowStatus: 'D', id: pendingDelete.id }, (message) => {
      setRateMessage(message)
      setPendingDelete(null)
    })
  }

  return (
    <AdminScreen sections={sections}>
      <div className="flex items-center gap-3">
        <h1 className="text-[22px] font-extrabold tracking-tight text-ink">{title}</h1>
        <p className="ml-auto text-xs text-tool">공통 자료 &gt; {title}</p>
      </div>
      <div className="mt-2 border-y border-t-ink/70 border-b-line">
        <div className="flex min-h-9 flex-wrap border-b border-line">
          <div className="flex w-32 shrink-0 items-center justify-center border-r border-line bg-label text-[12.5px] font-bold">구분</div>
          <div role="radiogroup" aria-label="구분" className="flex flex-1 flex-wrap items-center gap-4 px-2 py-1">
            {TABS.map(([key, name]) => <ChoiceRadio key={key} checked={tab === key} label={name} onSelect={() => setTab(key)} />)}
          </div>
        </div>
        <form key={tab} onSubmit={search} className="flex w-full flex-wrap">
          {tab === 'insurance' ? (
            <SearchField label="연도">
              <input name="year" type="number" min={1} max={9999} defaultValue={query.year} className={controlClass} required />
            </SearchField>
          ) : (
            <SearchField label="시행일">
              <select name="effectiveDate" className={controlClass} defaultValue={query.effectiveDate ?? ''}>
                <option value="">최신 시행일</option>
                {versions.map(({ effectiveDate: date }) => <option key={date} value={date}>{date}</option>)}
              </select>
            </SearchField>
          )}
          {tab === 'tax' && (
            <>
              <SearchField label="월급여 이상 (천원)">
                <input name="salaryFrom" type="number" min={0} defaultValue={query.salaryFrom ?? ''} className={controlClass} />
              </SearchField>
              <SearchField label="월급여 미만 (천원)">
                <input name="salaryTo" type="number" min={0} defaultValue={query.salaryTo ?? ''} className={controlClass} />
              </SearchField>
            </>
          )}
          <div className="flex items-center px-2">
            <button type="submit" className="inline-flex h-7 items-center rounded-[3px] border border-line bg-white px-2.5 text-[12.5px] font-semibold text-ink">조회</button>
          </div>
        </form>
      </div>

      <div className="mt-3 grid items-start gap-3 xl:grid-cols-[minmax(0,3fr)_minmax(22rem,1fr)]">
        <div className="min-w-0 space-y-2">
          <div className="flex items-center justify-between gap-3">
            <p className="text-xs text-tool">{summary ? `${summary} · ` : ''}총 {number(rows.length)}건</p>
            {tab === 'tax' && (
              <button type="button" onClick={openEditor} className="inline-flex h-7 items-center rounded-[3px] bg-brand px-2.5 text-[12.5px] font-semibold text-white hover:bg-brand-dark">
                업로드
              </button>
            )}
            {tab === 'insurance' && (
              <button type="button" onClick={openEditor} className="inline-flex h-7 items-center rounded-[3px] bg-brand px-2.5 text-[12.5px] font-semibold text-white hover:bg-brand-dark">
                추가
              </button>
            )}
          </div>
          {loadMessage !== '' && <p className="text-[13px] text-ink">{loadMessage}</p>}
          {rateMessage !== '' && !editorOpen && !pendingDelete && <p className="text-[13px] text-ink">{rateMessage}</p>}
          <div className="overflow-x-auto border border-line bg-white">
            <table className="w-full min-w-[40rem] border-collapse text-left text-[12.5px]">
              <thead className="bg-label text-tool">
                {tab === 'tax' ? (
                  <>
                    <tr>
                      <th colSpan={2} className="border-b border-r border-line px-2 py-1 text-center font-medium">월급여 (천원)</th>
                      <th colSpan={11} className="border-b border-line px-2 py-1 text-center font-medium">공제대상가족 수 (본인 포함)</th>
                    </tr>
                    <tr>
                      <th className="border-r border-line px-2 py-1.5 text-center font-medium">이상</th>
                      <th className="border-r border-line px-2 py-1.5 text-center font-medium">미만</th>
                      {FAMILY_COUNTS.map((count) => <th key={count} className="px-2 py-1.5 text-center font-medium">{count}명</th>)}
                    </tr>
                  </>
                ) : (
                  <tr>
                    {(tab === 'children'
                      ? ['시행일', '1명', '2명', '3명부터 1명당']
                      : ['보험', '시작일', '종료일', '근로자 (%)', '사업주 (%)', '기준소득 하한', '기준소득 상한', '비고', '']
                    ).map((heading) => <th key={heading} className="border-b border-line px-2 py-1.5 font-medium">{heading}</th>)}
                  </tr>
                )}
              </thead>
              <tbody>
                {loading && (
                  <tr><td colSpan={13} className="px-3 py-6 text-tool">불러오는 중</td></tr>
                )}
                {!loading && rows.length === 0 && (
                  <tr><td colSpan={13} className="px-3 py-6 text-tool">조회된 기준이 없습니다.</td></tr>
                )}
                {!loading && tab === 'tax' && rows.map((row) => (
                  <tr key={row.salaryFrom} className="border-t border-line">
                    <td className="px-2 py-1.5 text-right tabular-nums">{number(row.salaryFrom)}</td>
                    <td className="px-2 py-1.5 text-right tabular-nums">{number(row.salaryTo)}</td>
                    {FAMILY_COUNTS.map((count) => (
                      <td key={count} className="px-2 py-1.5 text-right tabular-nums">{number(row.taxByFamily?.[count - 1])}</td>
                    ))}
                  </tr>
                ))}
                {!loading && tab === 'children' && rows.map((row) => (
                  <tr key={row.effectiveDate} className="border-t border-line">
                    <td className="px-2 py-1.5">{row.effectiveDate}</td>
                    <td className="px-2 py-1.5 text-right tabular-nums">{number(row.oneChild)}</td>
                    <td className="px-2 py-1.5 text-right tabular-nums">{number(row.twoChildren)}</td>
                    <td className="px-2 py-1.5 text-right tabular-nums">{number(row.extraPerChild)}</td>
                  </tr>
                ))}
                {!loading && tab === 'insurance' && rows.map((row) => (
                  <tr key={row.id} className="border-t border-line">
                    <td className="px-2 py-1.5">{INSURERS[row.insuranceType] ?? row.insuranceType}</td>
                    <td className="px-2 py-1.5">{row.startDate}</td>
                    <td className="px-2 py-1.5">{row.endDate || '—'}</td>
                    <td className="px-2 py-1.5 text-right tabular-nums">{rateText(row.employeeRate)}</td>
                    <td className="px-2 py-1.5 text-right tabular-nums">{rateText(row.employerRate)}</td>
                    <td className="px-2 py-1.5 text-right tabular-nums">{number(row.baseMin)}</td>
                    <td className="px-2 py-1.5 text-right tabular-nums">{number(row.baseMax)}</td>
                    <td className="px-2 py-1.5">{row.remark || '—'}</td>
                    <td className="whitespace-nowrap px-2 py-1.5">
                      <button type="button" onClick={() => openRate(row)} className="mr-1 rounded border border-line bg-white px-2 py-1 text-[12px] font-semibold text-ink">수정</button>
                      <button type="button" onClick={() => setPendingDelete(row)} className="rounded border border-line bg-white px-2 py-1 text-[12px] font-semibold text-ink">삭제</button>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          {formulas.length > 0 && (
            <ul className="list-disc space-y-1 pl-5 text-xs text-tool">
              {formulas.map((formula) => <li key={formula}>{formula}</li>)}
            </ul>
          )}
        </div>

        <PreviewPanel />
      </div>

      {editorOpen && (
        <div className="fixed inset-0 z-40 flex items-center justify-center bg-ink/40 px-4" onClick={() => setEditorOpen(false)}>
          <form
            role="dialog"
            aria-modal="true"
            aria-labelledby="payroll-editor-title"
            className="grid max-h-[90vh] w-full max-w-3xl gap-4 overflow-auto rounded-lg border border-line bg-white p-5"
            onClick={(event) => event.stopPropagation()}
            onSubmit={tab === 'tax' ? uploadTaxTable : saveRate}
          >
            <h2 id="payroll-editor-title" className="text-base font-bold text-ink">{tab === 'tax' ? '간이세액표 업로드' : rate.rowStatus === 'U' ? '4대보험 요율 수정' : '4대보험 요율 추가'}</h2>
            {tab === 'tax' ? (
              <div className="grid gap-3 sm:grid-cols-2">
                <Field id="effective-date" label="시행일">
                  <input id="effective-date" name="effectiveDate" type="date" required value={effectiveDate} onChange={(event) => setEffectiveDate(event.target.value)} className={dialogControl} />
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
            ) : (
              <div className="grid gap-3 sm:grid-cols-2">
                <Field id="insurance-type" label="보험">
                  <select id="insurance-type" name="insuranceType" value={rate.insuranceType} onChange={changeRate} className={dialogControl}>
                    {INSURANCE_TYPES.map((type) => <option key={type.value} value={type.value}>{type.label}</option>)}
                  </select>
                </Field>
                <Field id="start-date" label="시작일">
                  <input id="start-date" name="startDate" type="date" required value={rate.startDate} onChange={changeRate} className={dialogControl} />
                </Field>
                <Field id="end-date" label="종료일">
                  <input id="end-date" name="endDate" type="date" value={rate.endDate} onChange={changeRate} className={dialogControl} />
                </Field>
                <Field id="employee-rate" label="근로자 요율(%)">
                  <input id="employee-rate" name="employeeRate" inputMode="decimal" required value={rate.employeeRate} onChange={changeRate} className={dialogControl} />
                </Field>
                <Field id="employer-rate" label="사업주 요율(%)">
                  <input id="employer-rate" name="employerRate" inputMode="decimal" required value={rate.employerRate} onChange={changeRate} className={dialogControl} />
                </Field>
                <Field id="base-min" label="기준 하한">
                  <input id="base-min" name="baseMin" inputMode="numeric" value={rate.baseMin} onChange={changeRate} className={dialogControl} />
                </Field>
                <Field id="base-max" label="기준 상한">
                  <input id="base-max" name="baseMax" inputMode="numeric" value={rate.baseMax} onChange={changeRate} className={dialogControl} />
                </Field>
                <Field id="remark" label="비고">
                  <input id="remark" name="remark" value={rate.remark} onChange={changeRate} className={dialogControl} />
                </Field>
              </div>
            )}
            {(tab === 'tax' ? taxMessage : rateMessage) !== '' && <p className="text-[13px] text-ink">{tab === 'tax' ? taxMessage : rateMessage}</p>}
            <div className="flex justify-end gap-2">
              <button type="button" onClick={() => setEditorOpen(false)} className="rounded-lg border border-line bg-white px-3 py-1.5 text-[13px] font-semibold text-ink">닫기</button>
              <button type="submit" disabled={tab === 'tax' ? taxSubmitting : rateSubmitting} className="rounded-lg bg-brand px-3 py-1.5 text-[13px] font-semibold text-white hover:bg-brand-dark disabled:opacity-60">
                {tab === 'tax' ? '등록' : '저장'}
              </button>
            </div>
          </form>
        </div>
      )}
      {pendingDelete && (
        <div className="fixed inset-0 z-40 flex items-center justify-center bg-ink/40 px-4" onClick={() => setPendingDelete(null)}>
          <div role="dialog" aria-modal="true" aria-labelledby="rate-delete-title" className="grid w-full max-w-md gap-4 rounded-lg border border-line bg-white p-5" onClick={(event) => event.stopPropagation()}>
            <h2 id="rate-delete-title" className="text-base font-bold text-ink">이 요율을 삭제할까요?</h2>
            <p className="text-[13px] text-ink">{INSURERS[pendingDelete.insuranceType] ?? pendingDelete.insuranceType} · {pendingDelete.startDate}</p>
            {rateMessage !== '' && <p className="text-[13px] text-ink">{rateMessage}</p>}
            <div className="flex justify-end gap-2">
              <button type="button" onClick={() => setPendingDelete(null)} className="rounded-lg border border-line bg-white px-3 py-1.5 text-[13px] font-semibold text-ink">취소</button>
              <button type="button" onClick={deleteRate} disabled={rateSubmitting} className="rounded-lg bg-brand px-3 py-1.5 text-[13px] font-semibold text-white hover:bg-brand-dark disabled:opacity-60">삭제</button>
            </div>
          </div>
        </div>
      )}
    </AdminScreen>
  )
}

export default PayrollPlatformPage
