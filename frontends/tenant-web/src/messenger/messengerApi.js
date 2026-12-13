/**
 * 메신저(approval-service 의 messenger 패키지) REST API 호출 모듈.
 *
 * 세션 쿠키(credentials: 'include')를 api-gateway 로 보내면 게이트웨이가 JWT 로 바꿔 넘긴다.
 * 메시지 보내기·읽음 처리는 REST 이고, 받기·타이핑·접속 상태는 WebSocket(messengerSocket.js)이다.
 */

const BACKEND_API_BASE_URL = import.meta.env.VITE_BACKEND_API_BASE_URL ?? ''
const MESSENGER_API_BASE = `${BACKEND_API_BASE_URL}/approval-service/messenger`

/** 서버 표준 에러 응답({ code, message })을 감싼다. */
export class MessengerApiError extends Error {
  constructor(status, code, message) {
    super(message || `요청에 실패했습니다. (${status})`)
    this.name = 'MessengerApiError'
    this.status = status
    this.code = code || 'UNKNOWN_ERROR'
  }
}

function defaultErrorMessage(status) {
  if (status === 401) return '로그인이 만료되었습니다. 다시 로그인해 주세요.'
  if (status === 403) return '메신저를 사용할 권한이 없습니다.'
  if (status === 404) return '대화방을 찾을 수 없습니다.'
  return `요청 처리 중 오류가 발생했습니다. (${status})`
}

/** 화면에 보여 줄 실패 문구. */
export function messengerErrorMessage(error, fallback = '요청을 처리하지 못했습니다.') {
  if (error instanceof MessengerApiError) return error.message
  return fallback
}

async function request(path, { method = 'GET', body, signal } = {}) {
  const headers = {}
  const init = { method, credentials: 'include', headers, signal }
  if (body !== undefined) {
    headers['Content-Type'] = 'application/json'
    init.body = JSON.stringify(body)
  }

  const response = await fetch(`${MESSENGER_API_BASE}${path}`, init)
  if (response.status === 204) return null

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
    const message =
      typeof parsed?.message === 'string' && parsed.message.trim()
        ? parsed.message
        : defaultErrorMessage(response.status)
    throw new MessengerApiError(response.status, code, message)
  }
  return parsed
}

/** 내 대화방 목록 (최근 메시지 순, 안 읽은 수 포함). */
export function listRooms(signal) {
  return request('/rooms', { signal })
}

export function getRoom(roomId, signal) {
  return request(`/rooms/${roomId}`, { signal })
}

/** 방 만들기. 이미 있는 1:1 방이면 기존 방이 돌아온다. */
export function createRoom({ type, name, memberEmployeeIds }) {
  return request('/rooms', { method: 'POST', body: { type, name, memberEmployeeIds } })
}

/**
 * 그룹방에 직원을 초대한다. 이미 방에 있는 직원은 서버가 무시하고, 모두 이미 있으면 409(ALREADY_MEMBER)다.
 * 바뀐 방 정보(RoomResponse)가 돌아온다.
 */
export function inviteMembers(roomId, memberEmployeeIds) {
  return request(`/rooms/${roomId}/members`, { method: 'POST', body: { memberEmployeeIds } })
}

/** 내가 그룹방에서 나간다. 1:1 방과 알림방은 400(NOT_GROUP_ROOM)이다. */
export function leaveRoom(roomId) {
  return request(`/rooms/${roomId}/members/me`, { method: 'DELETE' })
}

/**
 * 메시지 한 페이지. 커서가 없으면 가장 최근 쪽이다. messages 는 항상 id 오름차순이다.
 * before 는 더 오래된 쪽, after 는 더 새로운 쪽이며 둘을 함께 쓸 수 없다.
 * @returns {Promise<{messages: Array, hasMore: boolean}>}
 */
export function listMessages(roomId, { before, after, limit } = {}, signal) {
  const params = new URLSearchParams()
  if (before != null) params.set('before', String(before))
  if (after != null) params.set('after', String(after))
  if (limit != null) params.set('limit', String(limit))
  const query = params.toString()
  return request(`/rooms/${roomId}/messages${query ? `?${query}` : ''}`, { signal })
}

/** 메시지 전송. 같은 clientMsgId 로 다시 보내면 서버가 새로 저장하지 않고 기존 메시지를 돌려준다. */
export function sendMessage(roomId, { content, clientMsgId }) {
  return request(`/rooms/${roomId}/messages`, { method: 'POST', body: { content, clientMsgId } })
}

/** 이 id 까지 읽은 것으로 올린다. */
export function markRead(roomId, lastReadMessageId) {
  return request(`/rooms/${roomId}/read`, { method: 'POST', body: { lastReadMessageId } })
}

/** WebSocket 주소. API 주소가 있으면 그 호스트로, 없으면(개발 프록시) 현재 페이지 호스트로 연다. */
export function messengerWsUrl() {
  if (BACKEND_API_BASE_URL) {
    return `${BACKEND_API_BASE_URL.replace(/^http/, 'ws')}/approval-service/messenger/ws`
  }
  const scheme = window.location.protocol === 'https:' ? 'wss' : 'ws'
  return `${scheme}://${window.location.host}/approval-service/messenger/ws`
}

/** 로그인한 계정에 연결된 직원 id. WebSocket ready 가 오기 전에 '내 메시지'를 가르는 데 쓴다. 못 읽으면 null. */
export async function fetchMyEmployeeId(signal) {
  try {
    const response = await fetch(`${BACKEND_API_BASE_URL}/hr-service/hr/employees/me`, {
      credentials: 'include',
      signal,
    })
    if (!response.ok) return null
    const body = await response.json().catch(() => null)
    return typeof body?.id === 'number' ? body.id : null
  } catch {
    return null
  }
}
