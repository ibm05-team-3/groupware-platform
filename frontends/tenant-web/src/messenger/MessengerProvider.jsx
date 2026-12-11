/**
 * 메신저 전역 상태. 테넌트 화면 전체를 감싸서, 어느 화면에 있어도
 * 헤더의 안 읽은 수 배지가 맞고 새 메시지가 바로 들어오게 한다.
 *
 * - 시작하면 REST 로 방 목록을 읽고, 권한이 없으면(401·403·404) 메신저를 숨기고 연결도 하지 않는다.
 * - 이어서 WebSocket 을 연다. 끊기면 다시 연결하고, 돌아오면 끊긴 동안의 메시지를 REST 로 채운다.
 * - 메시지 보내기와 읽음 처리는 REST 로 한다. (서버 설계: 요청마다 JWT 검증, clientMsgId 로 재전송 중복 방지)
 */

import { useCallback, useEffect, useLayoutEffect, useMemo, useReducer, useRef, useState } from 'react'
import { newClientMsgId } from './clientMsgId'
import { MessengerContext } from './messengerContext'
import {
  createRoom as createRoomApi,
  fetchMyEmployeeId,
  getRoom,
  inviteMembers as inviteMembersApi,
  leaveRoom as leaveRoomApi,
  listMessages,
  listRooms,
  markRead,
  MessengerApiError,
  messengerWsUrl,
  sendMessage,
} from './messengerApi'
import { createMessengerSocket } from './messengerSocket'
import { initialState, lastServerMessageId, reducer, totalUnread } from './messengerState'

const PAGE_SIZE = 50
const MAX_CATCH_UP_PAGES = 20
const READ_DELAY_MS = 250
const UNAVAILABLE_STATUSES = [401, 403, 404]

function isUnavailable(error) {
  return error instanceof MessengerApiError && UNAVAILABLE_STATUSES.includes(error.status)
}

function isAbort(error) {
  return error instanceof DOMException && error.name === 'AbortError'
}

function tabVisible() {
  return document.visibilityState === 'visible'
}

export default function MessengerProvider({ children }) {
  const [state, dispatch] = useReducer(reducer, initialState)
  const [gaveUp, setGaveUp] = useState(false)

  const stateRef = useRef(state)
  useLayoutEffect(() => {
    stateRef.current = state
  })

  const socketRef = useRef(null)
  const activeRoomRef = useRef(null)
  const readTimersRef = useRef(new Map())
  const lastReadSentRef = useRef(new Map())
  const olderLoadingRef = useRef(new Set())
  const roomFetchRef = useRef(new Set())

  /** 방 목록을 다시 읽는다. 시작할 때와 재연결 뒤에 쓴다. */
  const loadRooms = useCallback(async (signal) => {
    try {
      const rooms = await listRooms(signal)
      dispatch({ type: 'roomsLoaded', rooms })
      return true
    } catch (error) {
      if (isAbort(error)) return false
      dispatch({ type: 'roomsFailed', unavailable: isUnavailable(error) })
      return !isUnavailable(error)
    }
  }, [])

  /** 방 하나를 읽어 목록에 넣는다. 새로 초대된 방이나 목록에 없는 방 주소로 들어왔을 때 쓴다. */
  const fetchRoom = useCallback(async (roomId) => {
    if (roomFetchRef.current.has(roomId)) return null
    roomFetchRef.current.add(roomId)
    try {
      const room = await getRoom(roomId)
      dispatch({ type: 'roomUpserted', room })
      return room
    } finally {
      roomFetchRef.current.delete(roomId)
    }
  }, [])

  /** 이 방의 마지막 메시지까지 읽음 처리한다. 짧게 모아서 한 번만 보낸다. */
  const scheduleRead = useCallback((roomId) => {
    const timers = readTimersRef.current
    if (timers.has(roomId)) return
    timers.set(
      roomId,
      setTimeout(async () => {
        timers.delete(roomId)
        const current = stateRef.current
        const room = current.rooms.find((r) => r.id === roomId)
        if (!room) return
        const last = Math.max(room.lastMessage?.id ?? 0, lastServerMessageId(current.messages[roomId]) ?? 0)
        if (last <= 0) return
        dispatch({ type: 'roomRead', roomId })
        if ((lastReadSentRef.current.get(roomId) ?? 0) >= last) return
        lastReadSentRef.current.set(roomId, last)
        try {
          await markRead(roomId, last)
        } catch {
          // 다음 메시지나 다시 열 때 다시 보낸다.
          lastReadSentRef.current.delete(roomId)
        }
      }, READ_DELAY_MS),
    )
  }, [])

  /** 끊긴 동안 놓친 메시지를 REST 로 채운다. */
  const catchUp = useCallback(async (roomId) => {
    for (let page = 0; page < MAX_CATCH_UP_PAGES; page += 1) {
      const bucket = stateRef.current.messages[roomId]
      const after = lastServerMessageId(bucket)
      if (after == null) return
      const result = await listMessages(roomId, { after, limit: PAGE_SIZE })
      dispatch({ type: 'messagesLoaded', roomId, mode: 'after', messages: result.messages, hasMore: result.hasMore })
      if (!result.hasMore || result.messages.length === 0) return
    }
  }, [])

  const handleReconnected = useCallback(async () => {
    await loadRooms()
    const loaded = Object.entries(stateRef.current.messages).filter(([, bucket]) => bucket.loaded)
    await Promise.allSettled(loaded.map(([roomId]) => catchUp(Number(roomId))))
    const active = activeRoomRef.current
    if (active != null && tabVisible()) scheduleRead(active)
  }, [catchUp, loadRooms, scheduleRead])

  const handleEvent = useCallback(
    (frame) => {
      const data = frame.data ?? {}
      switch (frame.type) {
        case 'ready':
          dispatch({ type: 'ready', employeeId: data.employeeId })
          break
        case 'message.new': {
          const known = stateRef.current.rooms.some((room) => room.id === data.roomId)
          const viewing = activeRoomRef.current === data.roomId && tabVisible()
          dispatch({ type: 'messageReceived', message: data, viewing })
          if (!known) fetchRoom(data.roomId).catch(() => {})
          else if (viewing && data.senderEmployeeId !== stateRef.current.me) scheduleRead(data.roomId)
          break
        }
        case 'read':
          dispatch({
            type: 'memberRead',
            roomId: data.roomId,
            employeeId: data.employeeId,
            lastReadMessageId: data.lastReadMessageId,
          })
          if (data.employeeId === stateRef.current.me) dispatch({ type: 'roomRead', roomId: data.roomId })
          break
        case 'typing':
          dispatch({
            type: 'typingChanged',
            roomId: data.roomId,
            employeeId: data.employeeId,
            name: data.name,
            typing: Boolean(data.typing),
            now: Date.now(),
          })
          break
        case 'room.new':
          fetchRoom(data.roomId).catch(() => {})
          break
        case 'room.updated':
          // 멤버가 바뀐 방. 이름·멤버 목록을 서버 기준으로 다시 읽는다. 보고 있는 방이면 안 읽은 수도 바로 정리한다.
          fetchRoom(data.roomId)
            .then(() => {
              if (activeRoomRef.current === data.roomId && tabVisible()) scheduleRead(data.roomId)
            })
            .catch(() => {})
          break
        case 'room.left':
          // 다른 탭·기기에서 이 방을 나갔다.
          dispatch({ type: 'roomRemoved', roomId: data.roomId })
          break
        default:
          break
      }
    },
    [fetchRoom, scheduleRead],
  )

  // 시작: 방 목록 → WebSocket. 권한이 없으면 연결하지 않는다.
  useEffect(() => {
    const controller = new AbortController()
    const readTimers = readTimersRef.current
    const socket = createMessengerSocket({
      url: messengerWsUrl(),
      onEvent: handleEvent,
      onStatus: (status) => {
        dispatch({ type: 'connection', status })
        if (status === 'open') setGaveUp(false)
      },
      onReconnected: handleReconnected,
      onGiveUp: () => setGaveUp(true),
    })
    socketRef.current = socket

    async function start() {
      const available = await loadRooms(controller.signal)
      if (controller.signal.aborted || !available) return
      socket.connect()
      const employeeId = await fetchMyEmployeeId(controller.signal)
      if (employeeId != null && !controller.signal.aborted) dispatch({ type: 'meResolved', employeeId })
    }
    start()

    return () => {
      controller.abort()
      socket.close()
      socketRef.current = null
      for (const timer of readTimers.values()) clearTimeout(timer)
      readTimers.clear()
    }
  }, [handleEvent, handleReconnected, loadRooms])

  // 네트워크가 돌아오거나 탭으로 돌아오면 기다리지 않고 다시 연결한다.
  useEffect(() => {
    function reconnect() {
      socketRef.current?.reconnectNow()
    }
    function onVisibility() {
      if (!tabVisible()) return
      reconnect()
      const active = activeRoomRef.current
      if (active != null) scheduleRead(active)
    }
    window.addEventListener('online', reconnect)
    document.addEventListener('visibilitychange', onVisibility)
    return () => {
      window.removeEventListener('online', reconnect)
      document.removeEventListener('visibilitychange', onVisibility)
    }
  }, [scheduleRead])

  // 입력 중 표시가 있을 때만 1초마다 만료를 확인한다.
  const hasTyping = Object.keys(state.typing).length > 0
  useEffect(() => {
    if (!hasTyping) return undefined
    const timer = setInterval(() => dispatch({ type: 'typingExpired', now: Date.now() }), 1000)
    return () => clearInterval(timer)
  }, [hasTyping])

  const actions = useMemo(() => {
    /** 지금 보고 있는 방. 이 방의 새 메시지는 안 읽은 수를 올리지 않고 바로 읽음 처리한다. */
    function setActiveRoom(roomId) {
      activeRoomRef.current = roomId
      if (roomId != null && tabVisible()) scheduleRead(roomId)
    }

    /** 주소로 들어온 방이 목록에 없으면 서버에서 읽는다. 없는 방이면 MessengerApiError(404). */
    async function ensureRoom(roomId) {
      if (stateRef.current.rooms.some((room) => room.id === roomId)) return
      await fetchRoom(roomId)
    }

    /** 방의 최근 메시지를 읽어 둔다. 이미 읽었으면 읽음 처리만 한다. */
    async function ensureMessages(roomId) {
      const bucket = stateRef.current.messages[roomId]
      if (!bucket?.loaded) {
        const result = await listMessages(roomId, { limit: PAGE_SIZE })
        dispatch({ type: 'messagesLoaded', roomId, mode: 'latest', messages: result.messages, hasMore: result.hasMore })
      }
      if (activeRoomRef.current === roomId && tabVisible()) scheduleRead(roomId)
    }

    /** 위로 스크롤했을 때 더 오래된 메시지를 읽는다. */
    async function loadOlder(roomId) {
      const bucket = stateRef.current.messages[roomId]
      if (!bucket?.loaded || !bucket.hasMoreBefore || bucket.items.length === 0) return
      if (olderLoadingRef.current.has(roomId)) return
      olderLoadingRef.current.add(roomId)
      try {
        const result = await listMessages(roomId, { before: bucket.items[0].id, limit: PAGE_SIZE })
        dispatch({ type: 'messagesLoaded', roomId, mode: 'before', messages: result.messages, hasMore: result.hasMore })
      } finally {
        olderLoadingRef.current.delete(roomId)
      }
    }

    async function post(roomId, pending) {
      try {
        const message = await sendMessage(roomId, { content: pending.content, clientMsgId: pending.clientMsgId })
        dispatch({ type: 'sendSucceeded', roomId, localId: pending.localId, message })
      } catch {
        dispatch({ type: 'pendingFailed', roomId, localId: pending.localId })
      }
    }

    /** 바로 화면에 '보내는 중'으로 올리고 REST 로 보낸다. */
    function send(roomId, content) {
      const text = content.trim()
      if (!text) return
      const current = stateRef.current
      const pending = {
        localId: newClientMsgId(),
        clientMsgId: newClientMsgId(),
        status: 'sending',
        content: text,
        senderEmployeeId: current.me,
        createdAt: new Date().toISOString(),
      }
      dispatch({ type: 'pendingAdded', roomId, pending })
      post(roomId, pending)
    }

    /** 실패한 메시지를 같은 clientMsgId 로 다시 보낸다. 이미 저장됐다면 서버가 새로 만들지 않는다. */
    function retry(roomId, localId) {
      const pending = (stateRef.current.pending[roomId] ?? []).find((p) => p.localId === localId)
      if (!pending || pending.status !== 'failed') return
      dispatch({ type: 'pendingRetrying', roomId, localId })
      post(roomId, pending)
    }

    function discard(roomId, localId) {
      dispatch({ type: 'pendingRemoved', roomId, localId })
    }

    function sendTyping(roomId, typing) {
      return socketRef.current?.send({ type: 'typing', roomId, typing }) ?? false
    }

    /** 방을 만들고 목록에 넣는다. 이미 있는 1:1 방이면 기존 방이 돌아온다. */
    async function createRoom(request) {
      const room = await createRoomApi(request)
      dispatch({ type: 'roomUpserted', room })
      return room
    }

    /** 그룹방에 직원을 초대한다. 바뀐 방 정보를 목록에 반영하고 돌려준다. */
    async function inviteMembers(roomId, memberEmployeeIds) {
      const room = await inviteMembersApi(roomId, memberEmployeeIds)
      dispatch({ type: 'roomUpserted', room })
      return room
    }

    /** 그룹방에서 나간다. 성공하면 내 목록에서 방이 사라진다. */
    async function leaveRoom(roomId) {
      await leaveRoomApi(roomId)
      dispatch({ type: 'roomRemoved', roomId })
    }

    function reconnect() {
      setGaveUp(false)
      socketRef.current?.reconnectNow()
    }

    function reloadRooms() {
      return loadRooms()
    }

    return {
      setActiveRoom,
      ensureRoom,
      ensureMessages,
      loadOlder,
      send,
      retry,
      discard,
      sendTyping,
      createRoom,
      inviteMembers,
      leaveRoom,
      reconnect,
      reloadRooms,
    }
  }, [fetchRoom, loadRooms, scheduleRead])

  const value = useMemo(
    () => ({ ...state, unread: totalUnread(state.rooms), gaveUp, ...actions }),
    [state, gaveUp, actions],
  )

  return <MessengerContext.Provider value={value}>{children}</MessengerContext.Provider>
}
