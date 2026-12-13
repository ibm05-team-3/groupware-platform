/**
 * 전자결재 서비스(approval-service) REST API 호출 모듈.
 *
 * 브라우저의 HttpOnly 세션 쿠키(credentials: 'include')를 api-gateway로 전달하면,
 * 게이트웨이가 이를 JWT Bearer 토큰으로 변환해 approval-service로 프록시한다.
 *
 * @author 문경완
 */

const BACKEND_API_BASE_URL = import.meta.env.VITE_BACKEND_API_BASE_URL
const APPROVAL_API_BASE = `${BACKEND_API_BASE_URL}/approval-service/approval`

/**
 * 백엔드 GlobalExceptionHandler가 반환하는 표준 에러 응답을 감싸는 예외 클래스.
 */
export class ApprovalApiError extends Error {
  /**
   * @param {number} status HTTP 상태 코드
   * @param {string} code   서버 에러 코드 (예: FORM_CODE_DUPLICATED, VERSION_CONFLICT)
   * @param {string} message 사용자 안내 메시지
   */
  constructor(status, code, message) {
    super(message || `요청에 실패했습니다. (${status})`)
    this.name = 'ApprovalApiError'
    this.status = status
    this.code = code || 'UNKNOWN_ERROR'
  }
}

/**
 * HTTP 상태 코드에 따른 기본 안내 메시지를 반환한다.
 */
function defaultErrorMessage(status) {
  if (status === 401) return '로그인이 만료되었습니다. 다시 로그인해 주세요.'
  if (status === 403) return '해당 기능을 사용할 권한이 없습니다.'
  if (status === 404) return '요청한 데이터를 찾을 수 없습니다.'
  if (status === 409) return '이미 처리되었거나 충돌이 발생했습니다. 새로고침 후 다시 시도해 주세요.'
  return `요청 처리 중 오류가 발생했습니다. (${status})`
}

/**
 * 공통 JSON fetch 래퍼.
 * - 204 No Content 응답은 null을 반환한다.
 * - 4xx/5xx 응답은 서버의 { code, message }를 파싱해 ApprovalApiError를 던진다.
 */
async function request(path, { method = 'GET', body, signal } = {}) {
  const headers = {}
  const init = {
    method,
    credentials: 'include',
    headers,
    signal,
  }

  // FormData가 아닌 일반 객체 본문은 JSON 문자열로 직렬화한다.
  if (body !== undefined) {
    if (body instanceof FormData) {
      init.body = body
    } else {
      headers['Content-Type'] = 'application/json'
      init.body = JSON.stringify(body)
    }
  }

  const response = await fetch(`${APPROVAL_API_BASE}${path}`, init)

  if (response.status === 204) {
    return null
  }

  const text = await response.text()
  let parsed = null
  if (text) {
    try {
      parsed = JSON.parse(text)
    } catch {
      parsed = null
    }
  }

  if (!response.ok) {
    const code = typeof parsed?.code === 'string' ? parsed.code : `HTTP_${response.status}`
    const message = typeof parsed?.message === 'string' && parsed.message.trim()
        ? parsed.message
        : defaultErrorMessage(response.status)
    throw new ApprovalApiError(response.status, code, message)
  }

  return parsed
}

/* =====================================================================
 * 1. 결재 양식 관리 API
 * ===================================================================== */

/** 양식 목록 조회 (useYn: 생략 시 전체, 'Y' 사용중만, 'N' 미사용만) */
export function listForms(useYn, signal) {
  const query = useYn ? `?useYn=${encodeURIComponent(useYn)}` : ''
  return request(`/forms${query}`, { signal })
}

/** 양식 상세 조회 (입력 필드 전체 포함) */
export function getForm(formId, signal) {
  return request(`/forms/${formId}`, { signal })
}

/** 새 결재 양식 생성 */
export function createForm(payload) {
  return request('/forms', { method: 'POST', body: payload })
}

/** 기존 결재 양식 및 입력 필드 수정 */
export function updateForm(formId, payload) {
  return request(`/forms/${formId}`, { method: 'PUT', body: payload })
}

/** 양식 사용/미사용 상태 전환 */
export function changeFormStatus(formId, active) {
  return request(`/forms/${formId}/status`, { method: 'PATCH', body: { active } })
}

/** 불러올 수 있는 기본 양식 목록 (이미 있는 코드는 alreadyAdded=true) */
export function listFormTemplates(signal) {
  return request('/forms/templates', { signal })
}

/** 고른 기본 양식만 이 회사의 양식으로 만든다. 응답: { createdCodes, skippedCodes } */
export function importFormTemplates(codes) {
  return request('/forms/templates/import', { method: 'POST', body: { codes } })
}

/* =====================================================================
 * 2. 결재선 관리 API
 * ===================================================================== */

/** 결재선 목록 조회 (scope: 'ALL' | 'COMMON' | 'MY') */
export function listLines(scope = 'ALL', signal) {
  return request(`/lines?scope=${encodeURIComponent(scope)}`, { signal })
}

/** 새 결재선 생성 */
export function createLine(payload) {
  return request('/lines', { method: 'POST', body: payload })
}

/** 기존 결재선 수정 */
export function updateLine(lineId, payload) {
  return request(`/lines/${lineId}`, { method: 'PUT', body: payload })
}

/** 결재선 논리 삭제 */
export function deleteLine(lineId) {
  return request(`/lines/${lineId}`, { method: 'DELETE' })
}

/* =====================================================================
 * 3. 결재 문서 · 결재함 API
 * ===================================================================== */

/** 결재함 문서 목록 조회 (box: 'DRAFT' | 'PENDING' | 'COMPLETED' | 'REFERENCE' | 'ALL') */
export function listDocuments({ box = 'PENDING', page = 0, size = 20 } = {}, signal) {
  const params = new URLSearchParams({
    box,
    page: String(page),
    size: String(size),
  })
  return request(`/documents?${params}`, { signal })
}

/** 결재함 탭별 문서 건수 조회 */
export function getBoxCounts(signal) {
  return request('/documents/counts', { signal })
}

/** 결재 문서 상세 조회 */
export function getDocument(documentId, signal) {
  return request(`/documents/${documentId}`, { signal })
}

/** 새 결재 문서 임시저장 또는 즉시 상신 */
export function createDocument(payload) {
  return request('/documents', { method: 'POST', body: payload })
}

/** 임시저장·회수 상태 결재 문서 수정 또는 상신 */
export function updateDocument(documentId, payload) {
  return request(`/documents/${documentId}`, { method: 'PUT', body: payload })
}

/** 임시저장(DRAFT) 결재 문서 삭제 */
export function deleteDocument(documentId) {
  return request(`/documents/${documentId}`, { method: 'DELETE' })
}

/** 결재 승인 (comment 선택) */
export function approveDocument(documentId, comment) {
  return request(`/documents/${documentId}/approve`, {
    method: 'POST',
    body: { comment: comment || null },
  })
}

/** 결재 반려 (comment 필수) */
export function rejectDocument(documentId, comment) {
  return request(`/documents/${documentId}/reject`, {
    method: 'POST',
    body: { comment },
  })
}

/** 기안 회수 (1단계 결재 전까지만 가능) */
export function withdrawDocument(documentId) {
  return request(`/documents/${documentId}/withdraw`, { method: 'POST' })
}

/* =====================================================================
 * 4. 결재 문서 첨부파일 API
 * ===================================================================== */

/** 첨부파일 업로드 (multipart/form-data) */
export function uploadAttachment(documentId, file) {
  const formData = new FormData()
  formData.append('file', file)
  return request(`/documents/${documentId}/attachments`, {
    method: 'POST',
    body: formData,
  })
}

/** 첨부파일 논리 삭제 */
export function deleteAttachment(documentId, attachmentId) {
  return request(`/documents/${documentId}/attachments/${attachmentId}`, {
    method: 'DELETE',
  })
}

/**
 * 첨부파일 다운로드.
 * 세션 쿠키를 포함해 바이너리(Blob)를 받은 뒤 브라우저 다운로드를 트리거한다.
 */
export async function downloadAttachment(documentId, attachmentId, fallbackFileName) {
  const response = await fetch(
      `${APPROVAL_API_BASE}/documents/${documentId}/attachments/${attachmentId}/download`,
      { credentials: 'include' }
  )

  if (!response.ok) {
    const parsed = await response.json().catch(() => null)
    throw new ApprovalApiError(
        response.status,
        parsed?.code || `HTTP_${response.status}`,
        parsed?.message || defaultErrorMessage(response.status)
    )
  }

  const blob = await response.blob()
  const objectUrl = URL.createObjectURL(blob)
  try {
    const link = document.createElement('a')
    link.href = objectUrl
    link.download = fallbackFileName || 'attachment'
    document.body.appendChild(link)
    link.click()
    link.remove()
  } finally {
    URL.revokeObjectURL(objectUrl)
  }
}