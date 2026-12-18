/**
 * 백엔드 호출 공통.
 * 실패 응답은 ProblemDetail({ title, status, detail })이므로 detail 을 화면 메시지로 쓴다.
 * 테넌트·사용자 정보는 보내지 않는다 → 서버가 인증 토큰(지금은 고정 테넌트)에서 꺼낸다.
 */
export class ApiError extends Error {
  readonly status: number

  constructor(status: number, message: string) {
    super(message)
    this.status = status
  }
}

type Query = Record<string, string | number | boolean | null | undefined>

function toQueryString(query?: Query): string {
  if (!query) return ''
  const params = new URLSearchParams()
  for (const [key, value] of Object.entries(query)) {
    if (value !== undefined && value !== null && value !== '') params.append(key, String(value))
  }
  const text = params.toString()
  return text ? `?${text}` : ''
}

async function request<T>(method: string, url: string, body?: unknown, query?: Query): Promise<T> {
  // 파일 업로드(FormData)는 브라우저가 Content-Type(multipart 경계 포함)을 직접 붙인다
  const isForm = body instanceof FormData
  const response = await fetch(url + toQueryString(query), {
    method,
    credentials: 'include',
    headers: body === undefined || isForm ? undefined : { 'Content-Type': 'application/json' },
    body: body === undefined ? undefined : isForm ? body : JSON.stringify(body),
  })
  if (!response.ok) {
    let message = `요청에 실패했습니다. (${response.status})`
    try {
      const problem = await response.json()
      message = problem.detail ?? problem.title ?? message
      // @Valid 입력 오류는 detail 이 일반 문구라 필드 오류를 덧붙인다
      if (Array.isArray(problem.errors) && problem.errors.length > 0) {
        message += '\n' + problem.errors.map((e: { field?: string; defaultMessage?: string }) =>
          `- ${e.field ?? ''} ${e.defaultMessage ?? ''}`).join('\n')
      }
    } catch {
      // 본문이 JSON 이 아니면 서버(백엔드)가 아니라 중간(Vite 프록시·게이트웨이)이 돌려준 응답 → 서버가 꺼져 있거나 재시작 중
      if (response.status >= 502 && response.status <= 504) {
        message = `서버에 연결할 수 없습니다. 잠시 후 다시 시도해 주세요. (${response.status})`
      }
    }
    throw new ApiError(response.status, message)
  }
  if (response.status === 204) return undefined as T
  return (await response.json()) as T
}

export const api = {
  get: <T>(url: string, query?: Query) => request<T>('GET', url, undefined, query),
  post: <T>(url: string, body?: unknown) => request<T>('POST', url, body ?? {}),
  put: <T>(url: string, body: unknown) => request<T>('PUT', url, body),
  delete: <T = void>(url: string) => request<T>('DELETE', url),
}

let lastAlert = { message: '', closedAt: 0 }

/**
 * 화면 공통 오류 표시. 화면을 열 때 여러 요청이 같은 이유로 실패하면(서버 꺼짐 등) 같은 alert 를 한 번만 띄운다.
 * alert 가 떠 있는 동안 밀려 있던 실패는 닫히자마자(수 ms 안) 들어오므로 0.5초만 본다.
 * 길게 잡으면 사용자가 바로 다시 누른 [저장]의 실패까지 숨겨져 저장된 줄 안다.
 */
export function showError(error: unknown) {
  const message = error instanceof Error ? error.message : '알 수 없는 오류가 발생했습니다.'
  if (message === lastAlert.message && Date.now() - lastAlert.closedAt < 500) return
  window.alert(message)
  lastAlert = { message, closedAt: Date.now() } // alert 는 닫힐 때까지 멈추므로 닫힌 시각이 기준
}
