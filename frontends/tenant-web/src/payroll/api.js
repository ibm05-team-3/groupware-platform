
/** 급여 화면의 Gateway 요청, ProblemDetail, 파일 전송을 한곳에서 처리한다. */
const gateway = (import.meta.env.VITE_BACKEND_API_BASE_URL || '').replace(/\/+$/, '')
const base = gateway + '/payroll-service/payroll'

/** @typedef {{ status: number, code: string, detail?: string, errors: Array<{rowIndex?: number, field?: string, code?: string}> }} PayrollError */

/**
 * 화면 → Gateway 급여 API. 쿠키로 인증하고 서버 오류는 화면의 문구 매핑으로 전달한다.
 * @param {string} path
 * @param {{method?: string, body?: object|FormData, query?: object, signal?: AbortSignal, file?: boolean}} options
 */
async function request(path, { method = 'GET', body, query, signal, file = false, serviceBase = base } = {}) {
  const params = new URLSearchParams(Object.entries(query ?? {}).filter(([, value]) => value != null && value !== ''))
  const headers = { Accept: file ? 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet' : 'application/json' }
  const multipart = body instanceof FormData
  if (body && !multipart) headers['Content-Type'] = 'application/json'
  let response
  try {
    response = await fetch(serviceBase + path + (params.size ? '?' + params : ''), {
      method, credentials: 'include', headers, signal,
      body: body && (multipart ? body : JSON.stringify(body)),
    })
  } catch (failure) {
    if (failure.name === 'AbortError') throw failure
    throw { status: 0, code: 'NETWORK_ERROR', errors: [] }
  }
  if (!response.ok) {
    const problem = await response.json().catch(() => null)
    throw {
      status: response.status, code: problem?.code ?? 'REQUEST_FAILED', detail: problem?.detail,
      errors: Array.isArray(problem?.errors) ? problem.errors : [],
      fields: Array.isArray(problem?.fields) ? problem.fields : [],
      lineIds: Array.isArray(problem?.lineIds) ? problem.lineIds : [],
    }
  }
  if (file) return { blob: await response.blob(), name: downloadName(response.headers.get('Content-Disposition')) }
  return response.status === 204 ? null : response.json()
}

const runPath = (id) => '/runs/' + encodeURIComponent(id)

/** RFC 5987 파일명을 우선 해석하고 헤더를 읽지 못하면 호출 화면의 이름을 사용한다. */
function downloadName(disposition) {
  const encoded = disposition?.match(/(?:^|;)\s*filename\*\s*=\s*UTF-8'[^']*'([^;]+)/i)?.[1].trim()
  if (encoded) {
    try {
      return decodeURIComponent(encoded)
    } catch {
      return undefined
    }
  }
  const plain = disposition?.match(/(?:^|;)\s*filename\s*=\s*(?:"([^"]+)"|([^;]+))/i)
  return (plain?.[1] ?? plain?.[2])?.trim()
}

/** 정산 목록·상세 화면 → 급여 정산 API. 버전과 변경 행은 호출 화면에서 결정한다. */
export const payrollApi = {
  runs: (query, signal) => request('/runs', { query, signal }),
  structures: (signal) => request('/structures', { query: { use: true }, signal }),
  structureList: (query, signal) => request('/structures', { query, signal }),
  structure: (id, signal) => request('/structures/' + id, { signal }),
  saveStructure: (id, body) => id == null ? request('/structures', { method: 'POST', body })
    : request('/structures/' + id, { method: 'PUT', body }),
  copyStructure: (id, name) => request('/structures/' + id + '/copy', { method: 'POST', body: { name } }),
  deleteStructure: (id, version) => request('/structures/' + id, { method: 'DELETE', query: { version } }),
  elements: (query, signal) => request('/elements', { query, signal }),
  saveElements: (rows) => request('/elements/batch', { method: 'POST', body: { rows } }),
  departments: (signal) => request('/departments', { serviceBase: gateway + '/hr-service/hr', signal }),
  employmentTypes: (signal) => request('/common-codes', {
    serviceBase: gateway + '/hr-service/hr', query: { groupCodes: 'EMPLOYMENT_TYPE' }, signal,
  }),
  assignments: (query, signal) => request('/assignments', { query, signal }),
  assignment: (id, signal) => request('/assignments/employees/' + id, { signal }),
  saveAssignment: (id, body) => request('/assignments/employees/' + id, { method: 'PUT', body }),
  bulkAssignments: (body) => request('/assignments/bulk', { method: 'POST', body }),
  previewAssignment: (body, signal) => request('/calculations/preview', { method: 'POST', body, signal }),
  taxVersions: (signal) => request('/tax-tables/versions', { signal }),
  taxTables: (query, signal) => request('/tax-tables', { query, signal }),
  childDeductions: (query, signal) => request('/child-deductions', { query, signal }),
  insuranceRates: (query, signal) => request('/insurance-rates', { query, signal }),
  previewWithholding: (body) => request('/calculations/withholding-preview', { method: 'POST', body }),
  paymentElements: (signal) => request('/elements', { query: { kind: 'PAYMENT', use: true }, signal }),
  createRun: (body) => request('/runs', { method: 'POST', body }),
  deleteRun: (id, version) => request(runPath(id), { method: 'DELETE', query: { version } }),
  run: (id, signal) => request(runPath(id), { signal }),
  lines: (id, step, signal) => request(runPath(id) + '/lines', { query: { step }, signal }),
  saveLines: (id, rows) => request(runPath(id) + '/lines/batch', { method: 'POST', body: { rows } }),
  reloadTargets: (id) => request(runPath(id) + '/targets/reload', { method: 'POST' }),
  calculate: (id, keepEdited) => request(runPath(id) + '/calculate', { method: 'POST', body: { keepEdited } }),
  changeStep: (id, step, action, body) => request(runPath(id) + '/steps/' + step + '/' + action, { method: 'POST', body }),
  confirm: (id, body) => request(runPath(id) + '/confirm', { method: 'POST', body }),
  issuePayslips: (id) => request(runPath(id) + '/payslips', { method: 'POST' }),
  payslips: (query, signal) => request('/payslips', { query, signal }),
  payslip: (id, signal) => request('/payslips/' + encodeURIComponent(id), { signal }),
  sendPayslips: (payslipIds) => request('/payslips/send', { method: 'POST', body: { payslipIds, channels: ['APP'] } }),
  myPayslips: (year, signal) => request('/my-payslips', { query: { year }, signal }),
  myPayslip: (id, signal) => request('/my-payslips/' + encodeURIComponent(id), { signal }),
  dashboard: (month, signal) => request('/dashboard', { query: { month }, signal }),
  ledger: (query, signal) => request('/reports/ledger', { query, signal }),
  compare: (query, signal) => request('/reports/compare', { query, signal }),
  annual: (query, signal) => request('/reports/annual', { query, signal }),
  exportLedger: (query) => request('/reports/ledger.xlsx', { query, file: true }),
  template: async (id) => (await request(runPath(id) + '/attendance/template.xlsx', { file: true })).blob,
  /** 정산 ID → 서버가 정산 기간·포함 직원을 조회해 반영하고 반영·제외·누락을 반환한다. */
  importAttendance: (id) => request(runPath(id) + '/attendance/import', { method: 'POST' }),
  uploadAttendance(id, file) {
    const body = new FormData()
    body.append('file', file)
    return request(runPath(id) + '/attendance/upload', { method: 'POST', body })
  },
}

/** 파일 응답을 브라우저 다운로드로 넘긴 뒤 임시 주소를 해제한다. */
export function downloadBlob(blob, name) {
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = name
  link.click()
  setTimeout(() => URL.revokeObjectURL(url), 1000)
}
