/**
 * AI 기안 도우미 API (ai-service POST /ai/chat).
 *
 * 세션 쿠키(credentials: 'include')를 api-gateway로 보내면 게이트웨이가 JWT로 바꿔 ai-service에 넘긴다.
 * 토큰은 만들거나 저장하지 않는다. 결재 도메인의 approval.draft 에이전트가 양식을 읽어 값을 만들고,
 * 그 값을 표 카드의 fill로 돌려준다. 서버에는 아무것도 저장되지 않으며 화면 입력칸만 채운다.
 * 응답(SSE)은 이 파일에서 직접 읽는다. 챗봇 패널 코드는 쓰지 않는다.
 */

const CHAT_URL = `${import.meta.env?.VITE_BACKEND_API_BASE_URL ?? ''}/ai-service/ai/chat`

/** 서버 코드·상태 → 사용자 안내 문구 */
export function draftErrorMessage(status, code) {
  const byCode = {
    SERVICE_UNAVAILABLE: 'AI 기안 도우미를 지금은 사용할 수 없습니다.',
    ENGINE_FAILED: '초안을 만들지 못했습니다. 문장을 바꿔 다시 시도해 주세요.',
    VALIDATION_FAILED: '요청 내용을 확인해 주세요.',
  }
  if (byCode[code]) return byCode[code]
  if (status === 401) return '로그인이 만료되었습니다. 다시 로그인해 주세요.'
  if (status === 403) return '이 기능을 사용할 권한이 없습니다.'
  return '초안을 만들지 못했습니다. 잠시 후 다시 시도해 주세요.'
}

/**
 * 요청 문장 + 선택한 양식 → /ai/chat 요청 본문.
 * 작성 화면에서 이미 고른 양식이 있으므로 문장 앞에 양식 이름을 붙여 에이전트가 같은 양식을 고르게 한다.
 */
export function buildDraftRequest(message, formDetail, route = '/approvals/new') {
  return {
    message: `${formDetail.name} 양식으로 기안 초안을 작성해 줘: ${message.trim()}`,
    context: { route: String(route).slice(0, 255) },
  }
}

/** SSE 텍스트 조각 → 완결된 이벤트. CRLF·주석 줄·깨진 JSON을 건너뛴다. */
export function createSseParser(onEvent) {
  let buffer = ''
  let event = ''
  let data = []

  function line(value) {
    if (!value) {
      if (data.length) {
        try {
          onEvent(event || 'message', JSON.parse(data.join('\n')))
        } catch {
          // 깨진 이벤트 하나가 전체 응답을 막지 않게 건너뛴다.
        }
      }
      event = ''
      data = []
      return
    }
    if (value.startsWith(':')) return
    const colon = value.indexOf(':')
    const field = colon < 0 ? value : value.slice(0, colon)
    const text = colon < 0 ? '' : value.slice(colon + 1).replace(/^ /, '')
    if (field === 'event') event = text
    if (field === 'data') data.push(text)
  }

  return {
    push(chunk) {
      buffer += chunk
      let index
      while ((index = buffer.indexOf('\n')) >= 0) {
        line(buffer.slice(0, index).replace(/\r$/, ''))
        buffer = buffer.slice(index + 1)
      }
    },
    end() {
      if (buffer) line(buffer.replace(/\r$/, ''))
      buffer = ''
      line('')
    },
  }
}

/** 이벤트 목록 → 채울 값. 채울 값이 없으면 사용자에게 보여 줄 message를 가진 Error를 던진다. */
export function draftFromEvents(events, formDetail) {
  let text = ''
  let fillCard = null
  let status = ''
  for (const { name, data } of events) {
    if (name === 'error') throw new Error(draftErrorMessage(200, data?.code))
    if (name === 'delta' && typeof data?.text === 'string') text += data.text
    if (name === 'card' && data?.type === 'table' && data.fill && typeof data.fill === 'object') fillCard = data
    if (name === 'done') status = data?.status ?? ''
  }
  const fill = fillCard?.fill
  if (!fill || typeof fill.formData !== 'object' || fill.formData === null || Array.isArray(fill.formData)) {
    const guide = status === 'NEED_INFO' ? text.trim() : ''
    throw new Error(guide || draftErrorMessage(200, 'ENGINE_FAILED'))
  }
  if (formDetail?.id != null && fill.formId !== formDetail.id) {
    throw new Error('선택한 양식과 다른 양식으로 초안이 만들어져서 적용하지 않았어요. 양식 이름을 문장에 넣어 다시 시도해 주세요.')
  }
  return {
    title: typeof fill.title === 'string' ? fill.title : '',
    formData: fill.formData,
    warnings: Array.isArray(fill.warnings) ? fill.warnings.filter((w) => typeof w === 'string') : [],
  }
}

/** 초안 요청. 실패하면 사용자에게 보여 줄 message를 가진 Error를 던진다. */
export async function requestDraft(message, formDetail, signal) {
  let response
  try {
    response = await fetch(CHAT_URL, {
      method: 'POST',
      credentials: 'include',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(buildDraftRequest(message, formDetail, globalThis.location?.pathname)),
      signal,
    })
  } catch (error) {
    if (error?.name === 'AbortError') throw error
    throw new Error('서버에 연결할 수 없습니다. 잠시 후 다시 시도해 주세요.')
  }
  if (!response.ok) {
    const body = await response.json().catch(() => null)
    throw Object.assign(new Error(draftErrorMessage(response.status, body?.code)), { status: response.status })
  }

  const events = []
  const parser = createSseParser((name, data) => events.push({ name, data }))
  const decoder = new TextDecoder()
  try {
    const reader = response.body.getReader()
    for (;;) {
      const { done, value } = await reader.read()
      if (done) break
      parser.push(decoder.decode(value, { stream: true }))
    }
    parser.end()
  } catch (error) {
    if (error?.name === 'AbortError') throw error
    throw new Error('응답을 끝까지 받지 못했습니다. 잠시 후 다시 시도해 주세요.')
  }
  return draftFromEvents(events, formDetail)
}
