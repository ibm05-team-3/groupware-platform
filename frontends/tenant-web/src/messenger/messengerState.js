/**
 * 메신저 화면 상태. 화면 밖에서도 테스트할 수 있게 순수 함수(리듀서)로 둔다.
 *
 * - rooms    : 내 대화방 (최근 메시지 순). 서버 RoomResponse 모양 그대로.
 * - messages : 방별로 읽어 온 메시지 { items(id 오름차순), hasMoreBefore, loaded }
 * - pending  : 보내는 중이거나 실패한 내 메시지. 서버가 id 를 주기 전이라 따로 둔다.
 * - typing   : 방별로 입력 중인 사람 (일정 시간 지나면 만료)
 */

/** "입력 중" 표시가 서버 신호 없이 남아 있을 수 있는 최대 시간(ms). 정지 신호가 유실돼도 풀린다. */
export const TYPING_TTL_MS = 5000

export const initialState = {
  me: null,
  roomsStatus: 'loading', // loading | ready | unavailable | error
  rooms: [],
  messages: {},
  pending: {},
  typing: {},
  connection: 'connecting', // connecting | open | closed
}

function time(value) {
  const t = new Date(value).getTime()
  return Number.isNaN(t) ? 0 : t
}

/** 최근 메시지(없으면 만든 시각)가 늦은 방이 위로. */
export function sortRooms(rooms) {
  return [...rooms].sort((a, b) => {
    const diff = time(b.lastMessageAt ?? b.createdAt) - time(a.lastMessageAt ?? a.createdAt)
    return diff !== 0 ? diff : b.id - a.id
  })
}

/** id 기준으로 합치고 오름차순으로 정렬한다. 같은 id 는 나중 것으로 덮는다. */
export function mergeMessages(existing, incoming) {
  const byId = new Map()
  for (const message of existing) byId.set(message.id, message)
  for (const message of incoming) byId.set(message.id, message)
  return [...byId.values()].sort((a, b) => a.id - b.id)
}

/** 안 읽은 메시지 총합 (헤더 배지). */
export function totalUnread(rooms) {
  return rooms.reduce((sum, room) => sum + (room.unreadCount ?? 0), 0)
}

function emptyBucket() {
  return { items: [], hasMoreBefore: true, loaded: false }
}

function lastIdOf(room) {
  return room.lastMessage?.id ?? 0
}

/**
 * 새 메시지를 방 목록과 읽어 둔 메시지에 반영한다.
 * @param countUnread 남이 보낸 메시지이고 지금 그 방을 보고 있지 않으면 true
 */
function applyMessage(state, message, countUnread) {
  const roomId = message.roomId

  const bucket = state.messages[roomId]
  const messages = bucket?.loaded
    ? { ...state.messages, [roomId]: { ...bucket, items: mergeMessages(bucket.items, [message]) } }
    : state.messages

  const rooms = state.rooms.map((room) => {
    if (room.id !== roomId) return room
    // 이미 같거나 더 새로운 마지막 메시지를 알고 있으면 중복 도착이다. 안 읽은 수를 또 올리지 않는다.
    if (lastIdOf(room) >= message.id) return room
    return {
      ...room,
      lastMessage: message,
      lastMessageAt: message.createdAt,
      unreadCount: countUnread ? (room.unreadCount ?? 0) + 1 : room.unreadCount,
    }
  })

  return { ...state, messages, rooms: sortRooms(rooms) }
}

/** 내가 방금 보낸 것과 같은 본문의 대기 메시지 하나를 뺀다. (WebSocket 으로 내 메시지가 먼저 돌아온 경우) */
function dropMatchingPending(pending, roomId, content) {
  const list = pending[roomId]
  if (!list?.length) return pending
  const index = list.findIndex((p) => p.status === 'sending' && p.content === content)
  if (index < 0) return pending
  const next = list.filter((_, i) => i !== index)
  return { ...pending, [roomId]: next }
}

export function reducer(state, action) {
  switch (action.type) {
    case 'roomsLoaded':
      return { ...state, rooms: sortRooms(action.rooms), roomsStatus: 'ready' }

    case 'roomsFailed':
      return { ...state, roomsStatus: action.unavailable ? 'unavailable' : 'error' }

    case 'roomUpserted': {
      const exists = state.rooms.some((room) => room.id === action.room.id)
      const rooms = exists
        ? state.rooms.map((room) => (room.id === action.room.id ? action.room : room))
        : [...state.rooms, action.room]
      return { ...state, rooms: sortRooms(rooms) }
    }

    case 'roomRemoved': {
      // 내가 방에서 나갔다. (이 화면에서 나갔거나, 다른 탭·기기에서 나가서 room.left 가 온 경우)
      const { roomId } = action
      const without = (byRoom) => {
        if (!(roomId in byRoom)) return byRoom
        const next = { ...byRoom }
        delete next[roomId]
        return next
      }
      return {
        ...state,
        rooms: state.rooms.filter((room) => room.id !== roomId),
        messages: without(state.messages),
        pending: without(state.pending),
        typing: without(state.typing),
      }
    }

    case 'connection':
      return { ...state, connection: action.status }

    case 'ready': {
      return { ...state, me: action.employeeId, connection: 'open' }
    }

    case 'meResolved':
      return state.me == null ? { ...state, me: action.employeeId } : state

    case 'messagesLoaded': {
      const { roomId, mode } = action
      const bucket = state.messages[roomId] ?? emptyBucket()
      let next
      if (mode === 'before') {
        next = { ...bucket, items: mergeMessages(bucket.items, action.messages), hasMoreBefore: action.hasMore }
      } else if (mode === 'after') {
        next = { ...bucket, items: mergeMessages(bucket.items, action.messages), loaded: true }
      } else {
        // 가장 최근 쪽. 이미 읽어 둔 게 있으면 합친다.
        next = {
          items: mergeMessages(bucket.items, action.messages),
          hasMoreBefore: bucket.loaded ? bucket.hasMoreBefore : action.hasMore,
          loaded: true,
        }
      }
      return { ...state, messages: { ...state.messages, [roomId]: next } }
    }

    case 'messageReceived': {
      const { message, viewing } = action
      const mine = message.senderEmployeeId != null && message.senderEmployeeId === state.me
      const pending = mine ? dropMatchingPending(state.pending, message.roomId, message.content) : state.pending
      const next = applyMessage({ ...state, pending }, message, !mine && !viewing)
      return next
    }

    case 'pendingAdded': {
      const list = state.pending[action.roomId] ?? []
      return { ...state, pending: { ...state.pending, [action.roomId]: [...list, action.pending] } }
    }

    case 'pendingFailed': {
      const list = state.pending[action.roomId]
      if (!list) return state
      const next = list.map((p) => (p.localId === action.localId ? { ...p, status: 'failed' } : p))
      return { ...state, pending: { ...state.pending, [action.roomId]: next } }
    }

    case 'pendingRetrying': {
      const list = state.pending[action.roomId]
      if (!list) return state
      const next = list.map((p) => (p.localId === action.localId ? { ...p, status: 'sending' } : p))
      return { ...state, pending: { ...state.pending, [action.roomId]: next } }
    }

    case 'pendingRemoved': {
      const list = state.pending[action.roomId]
      if (!list) return state
      return { ...state, pending: { ...state.pending, [action.roomId]: list.filter((p) => p.localId !== action.localId) } }
    }

    case 'sendSucceeded': {
      const list = state.pending[action.roomId] ?? []
      const pending = { ...state.pending, [action.roomId]: list.filter((p) => p.localId !== action.localId) }
      return applyMessage({ ...state, pending }, action.message, false)
    }

    case 'roomRead': {
      const rooms = state.rooms.map((room) =>
        room.id === action.roomId && room.unreadCount > 0 ? { ...room, unreadCount: 0 } : room,
      )
      return rooms.some((room, i) => room !== state.rooms[i]) ? { ...state, rooms } : state
    }

    case 'memberRead': {
      // 다른 사람이 어디까지 읽었는지. 줄어드는 방향(옛 이벤트가 늦게 도착)은 무시한다.
      const { roomId, employeeId, lastReadMessageId } = action
      let changed = false
      const rooms = state.rooms.map((room) => {
        if (room.id !== roomId || !room.members) return room
        let touched = false
        const members = room.members.map((member) => {
          if (member.employeeId !== employeeId || (member.lastReadMessageId ?? 0) >= lastReadMessageId) return member
          touched = true
          return { ...member, lastReadMessageId }
        })
        if (!touched) return room
        changed = true
        return { ...room, members }
      })
      return changed ? { ...state, rooms } : state
    }

    case 'typingChanged': {
      const { roomId, employeeId, name, typing, now } = action
      if (employeeId === state.me) return state
      const room = { ...(state.typing[roomId] ?? {}) }
      if (typing) room[employeeId] = { name, expiresAt: now + TYPING_TTL_MS }
      else delete room[employeeId]
      const typingState = { ...state.typing }
      if (Object.keys(room).length === 0) delete typingState[roomId]
      else typingState[roomId] = room
      return { ...state, typing: typingState }
    }

    case 'typingExpired': {
      let changed = false
      const typingState = {}
      for (const [roomId, people] of Object.entries(state.typing)) {
        const alive = {}
        for (const [employeeId, entry] of Object.entries(people)) {
          if (entry.expiresAt > action.now) alive[employeeId] = entry
          else changed = true
        }
        if (Object.keys(alive).length > 0) typingState[roomId] = alive
      }
      return changed ? { ...state, typing: typingState } : state
    }

    default:
      return state
  }
}

/** 방에서 입력 중인 사람들의 이름. */
export function typingNames(state, roomId) {
  return Object.values(state.typing[roomId] ?? {}).map((entry) => entry.name)
}

/** 1:1 방의 상대 직원 id. 1:1 이 아니면 null. */
export function directPeerId(room, me) {
  if (room.type !== 'DIRECT') return null
  const peer = (room.members ?? []).find((member) => member.employeeId !== me)
  return peer?.employeeId ?? null
}

/** 가장 큰 서버 메시지 id. 재연결 뒤 이 id 이후를 가져온다. */
export function lastServerMessageId(bucket) {
  const items = bucket?.items ?? []
  return items.length ? items[items.length - 1].id : null
}
