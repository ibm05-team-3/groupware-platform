/** Gateway 쿠키 인증만 사용한다. Authorization/토큰은 만들거나 저장하지 않는다. */
const base = `${import.meta.env.VITE_BACKEND_API_BASE_URL || ''}/ai-service/ai/chat`
const mock =
  import.meta.env.DEV &&
  new URLSearchParams(window.location.search).get('aiMock') === '1'
export function errorText(error) {
  if (error.status === 401) return '로그인이 필요해요'
  if (error.status === 403) return '회사 안에서 이용할 수 있어요'
  return (
    {
      SESSION_NOT_FOUND: '대화를 찾을 수 없어요',
      CONFIRMATION_EXPIRED: '시간이 지나 실행되지 않았어요',
      CONFIRMATION_ALREADY_DECIDED: '이미 처리된 요청이에요',
      CONFIRMATION_NOT_FOUND: '찾을 수 없어요',
      VALIDATION_FAILED: '입력 내용을 확인해 주세요',
      SERVICE_UNAVAILABLE:
        '서비스에 연결할 수 없어요. 잠시 후 다시 시도해 주세요.',
    }[error.code] ||
    (error.status === 404
      ? '찾을 수 없어요'
      : '처리하지 못했어요. 잠시 후 다시 시도해 주세요.')
  )
}
export async function request(path = '', options = {}) {
  const config = {
    ...options,
    credentials: 'include',
    headers: { 'Content-Type': 'application/json' },
  }
  const response = mock
    ? await (await import('./mock.js')).mockRequest(path, config)
    : await fetch(base + path, config)
  if (!response.ok) {
    const body = await response.json().catch(() => ({}))
    throw Object.assign(new Error('AI_REQUEST_FAILED'), {
      status: response.status,
      code: body.code,
    })
  }
  return response
}
export async function json(path, options) {
  const response = await request(path, options)
  return response.status === 204 ? null : response.json()
}
