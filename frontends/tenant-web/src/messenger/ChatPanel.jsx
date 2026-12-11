import { useEffect, useLayoutEffect, useRef, useState } from 'react'
import { useNavigate } from 'react-router'
import Avatar from './Avatar'
import { buildChatRows } from './chatRows'
import { formatClock } from './format'
import { MessengerApiError, messengerErrorMessage } from './messengerApi'
import { useMessenger } from './messengerContext'
import { directPeerId, typingNames } from './messengerState'
import RoomMembersModal from './RoomMembersModal'
import { internalPathOf, splitHeadline } from './systemMessage'

const MAX_LENGTH = 4000
const TYPING_RESEND_MS = 2000
const TYPING_IDLE_MS = 3000
const NEAR_BOTTOM_PX = 120
const LOAD_OLDER_AT_PX = 60

function MessageRow({ row, allReadLabel, onRetry, onDiscard, onNavigate }) {
  const navigate = useNavigate()
  const { message, mine, system, showName, showTime, unreadBy, unreadNames, allRead } = row

  if (system) {
    // 결재 알림처럼 이동할 곳이 있는 알림은 눌러서 바로 가는 카드로 보여 준다.
    const path = internalPathOf(message.linkPath)
    if (path) {
      const { headline, body } = splitHeadline(message.content)
      return (
        <li className="my-2 flex justify-center">
          <button
            type="button"
            onClick={() => {
              navigate(path)
              onNavigate?.()
            }}
            className="max-w-[min(80%,28rem)] rounded-2xl bg-label px-4 py-2.5 text-left text-xs text-ink hover:bg-brand/10 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-brand"
          >
            <span className="block text-[13px] font-semibold">{headline}</span>
            {body && <span className="mt-1 block break-words whitespace-pre-wrap text-tool">{body}</span>}
            <span className="mt-2 flex items-center justify-between gap-6 text-[11px]">
              <span className="font-semibold text-brand">바로 가기 →</span>
              <span className="text-tool">{formatClock(message.createdAt)}</span>
            </span>
          </button>
        </li>
      )
    }
    return (
      <li className="my-2 flex justify-center">
        <span className="max-w-[80%] rounded-full bg-label px-3 py-1 text-center text-xs whitespace-pre-wrap text-tool">
          {message.content}
        </span>
      </li>
    )
  }

  const pending = message.localId != null
  const failed = pending && message.status === 'failed'
  const time = pending ? '' : formatClock(message.createdAt)

  const bubble = (
    <span
      className={`max-w-[min(70%,32rem)] rounded-2xl px-3 py-2 text-sm leading-relaxed break-words whitespace-pre-wrap ${
        mine ? 'rounded-br-sm bg-brand text-white' : 'rounded-bl-sm bg-label text-ink'
      } ${pending && !failed ? 'opacity-60' : ''} ${failed ? 'bg-rose-50 text-rose-700 ring-1 ring-rose-300' : ''}`}
    >
      {message.content}
    </span>
  )

  if (mine) {
    // 안 읽은 사람이 있으면 그 수를, 모두 읽었으면 마지막 메시지에만 "읽음"을 보여 준다.
    let readMark = null
    if (unreadBy > 0) {
      readMark = (
        <span
          className="font-semibold text-brand"
          title={`${unreadNames.join(', ')}님이 아직 읽지 않았습니다.`}
          aria-label={`${unreadBy}명이 아직 읽지 않았습니다.`}
        >
          {unreadBy}
        </span>
      )
    } else if (allRead) {
      readMark = <span>{allReadLabel}</span>
    }
    const showTimeMark = showTime && Boolean(time)
    return (
      <li className={`flex flex-col items-end ${showTime || pending ? 'mb-2' : 'mb-0.5'}`}>
        <div className="flex items-end justify-end gap-1.5">
          {(readMark || showTimeMark) && (
            <span className="flex shrink-0 flex-col items-end pb-0.5 text-[10px] leading-tight text-tool">
              {readMark}
              {showTimeMark && <span>{time}</span>}
            </span>
          )}
          {bubble}
        </div>
        {failed && (
          <div role="alert" className="mt-1 flex items-center gap-2 text-[11px] text-rose-600">
            <span>전송하지 못했습니다.</span>
            <button type="button" onClick={onRetry} className="font-semibold underline">
              다시 보내기
            </button>
            <button type="button" onClick={onDiscard} className="text-tool underline">
              삭제
            </button>
          </div>
        )}
      </li>
    )
  }

  return (
    <li className={`flex items-start gap-2 ${showTime ? 'mb-2' : 'mb-0.5'}`}>
      <span className="w-7 shrink-0">{showName && <Avatar name={message.senderName} size="sm" />}</span>
      <div className="min-w-0">
        {showName && <div className="mb-0.5 text-xs font-semibold text-ink">{message.senderName || '(알 수 없음)'}</div>}
        <div className="flex items-end gap-1.5">
          {bubble}
          {showTime && time && <span className="shrink-0 pb-0.5 text-[10px] text-tool">{time}</span>}
        </div>
      </div>
    </li>
  )
}

/**
 * 방 하나의 대화 화면. 위로 스크롤하면 이전 메시지를 읽고, 아래에 붙어 있을 때만 새 메시지를 따라 내려간다.
 * 팝업에서는 onBack(목록으로 돌아가기)·onNavigate(알림 카드로 다른 화면에 갈 때)·headerExtra(팝업 조작 버튼)를 받는다.
 */
function ChatPanel({ roomId, onBack, onNavigate, headerExtra }) {
  const navigate = useNavigate()
  const embedded = Boolean(onBack)
  const {
    rooms, messages, pending, typing, me,
    setActiveRoom, ensureRoom, ensureMessages, loadOlder, send, retry, discard, sendTyping,
  } = useMessenger()

  const room = rooms.find((r) => r.id === roomId)
  const bucket = messages[roomId]
  const items = bucket?.items
  const waiting = pending[roomId]

  const [load, setLoad] = useState({ status: 'loading', error: '' })
  const [olderBusy, setOlderBusy] = useState(false)
  const [text, setText] = useState('')
  const [membersOpen, setMembersOpen] = useState(false)

  const listRef = useRef(null)
  const textareaRef = useRef(null)
  const stickRef = useRef(true)
  const anchorRef = useRef(null)
  const typingRef = useRef({ active: false, sentAt: 0, idleTimer: null })

  // 방을 열면 읽어 오고, 닫으면 '보고 있는 방'을 비운다.
  useEffect(() => {
    let cancelled = false
    setActiveRoom(roomId)
    async function open() {
      try {
        await ensureRoom(roomId)
        await ensureMessages(roomId)
        if (!cancelled) setLoad({ status: 'ready', error: '' })
      } catch (error) {
        if (cancelled) return
        if (error instanceof MessengerApiError && error.status === 404) setLoad({ status: 'notfound', error: '' })
        else setLoad({ status: 'error', error: messengerErrorMessage(error, '메시지를 불러오지 못했습니다.') })
      }
    }
    open()
    return () => {
      cancelled = true
      setActiveRoom(null)
    }
  }, [roomId, ensureRoom, ensureMessages, setActiveRoom])

  // 방을 읽어 온 뒤에 목록에서 사라졌다면(이 탭이나 다른 탭·기기에서 나감) 목록 화면으로 돌아간다.
  useEffect(() => {
    if (load.status !== 'ready' || room) return
    if (onBack) onBack()
    else navigate('/messenger', { replace: true })
  }, [load.status, room, navigate, onBack])

  const stopTyping = () => {
    const state = typingRef.current
    clearTimeout(state.idleTimer)
    state.idleTimer = null
    if (state.active) {
      state.active = false
      sendTyping(roomId, false)
    }
  }

  // 방을 바꾸거나 나가면 입력 중 표시를 끈다.
  useEffect(() => {
    const state = typingRef.current
    return () => {
      clearTimeout(state.idleTimer)
      if (state.active) {
        state.active = false
        sendTyping(roomId, false)
      }
    }
  }, [roomId, sendTyping])

  // 스크롤 위치: 이전 메시지를 붙이면 보던 자리를 유지하고, 아래에 붙어 있으면 새 메시지를 따라 내려간다.
  useLayoutEffect(() => {
    const element = listRef.current
    if (!element) return
    const anchor = anchorRef.current
    if (anchor) {
      if (items?.[0]?.id !== anchor.firstId) {
        element.scrollTop += element.scrollHeight - anchor.height
        anchorRef.current = null
      } else if (!olderBusy) {
        anchorRef.current = null
      }
      return
    }
    if (stickRef.current) element.scrollTop = element.scrollHeight
  }, [items, waiting?.length, olderBusy, load.status])

  // 입력창 높이를 글자 수에 맞춘다. (최대 5줄 정도)
  useLayoutEffect(() => {
    const element = textareaRef.current
    if (!element) return
    element.style.height = 'auto'
    element.style.height = `${Math.min(element.scrollHeight, 120)}px`
  }, [text])

  function handleScroll(event) {
    const element = event.currentTarget
    stickRef.current = element.scrollHeight - element.scrollTop - element.clientHeight < NEAR_BOTTOM_PX
    if (element.scrollTop >= LOAD_OLDER_AT_PX || olderBusy || !bucket?.hasMoreBefore) return
    anchorRef.current = { height: element.scrollHeight, firstId: items?.[0]?.id }
    setOlderBusy(true)
    loadOlder(roomId)
      .catch(() => {
        anchorRef.current = null
      })
      .finally(() => setOlderBusy(false))
  }

  function handleChange(event) {
    const value = event.target.value
    setText(value)
    const state = typingRef.current
    if (!value.trim()) {
      stopTyping()
      return
    }
    const now = Date.now()
    if (!state.active || now - state.sentAt > TYPING_RESEND_MS) {
      sendTyping(roomId, true)
      state.active = true
      state.sentAt = now
    }
    clearTimeout(state.idleTimer)
    state.idleTimer = setTimeout(stopTyping, TYPING_IDLE_MS)
  }

  function submit() {
    const content = text.trim()
    if (!content) return
    stopTyping()
    stickRef.current = true
    send(roomId, content)
    setText('')
  }

  function handleKeyDown(event) {
    // 한글 조합 중의 Enter 는 글자를 확정하는 키라서 보내지 않는다.
    if (event.key !== 'Enter' || event.shiftKey) return
    if (event.nativeEvent.isComposing || event.keyCode === 229) return
    event.preventDefault()
    submit()
  }

  if (load.status === 'notfound') {
    return (
      <div className="grid flex-1 place-items-center p-6 text-center text-sm text-tool">
        <div>
          <p>대화방을 찾을 수 없습니다.</p>
          <button
            type="button"
            onClick={() => (onBack ? onBack() : navigate('/messenger'))}
            className="mt-3 rounded-md border border-line px-3 py-1.5 text-xs font-semibold text-ink hover:bg-label"
          >
            목록으로
          </button>
        </div>
      </div>
    )
  }

  const isSystem = room?.type === 'SYSTEM'
  const peerId = room ? directPeerId(room, me) : null
  const peer = peerId != null ? room.members.find((member) => member.employeeId === peerId) : null
  const names = typingNames({ typing }, roomId)
  const rows = buildChatRows([...(items ?? []), ...(waiting ?? [])], me, isSystem ? null : room?.members)
  const allReadLabel = room?.type === 'GROUP' ? '모두 읽음' : '읽음'

  let subtitle = ''
  if (room?.type === 'DIRECT') {
    subtitle = peer?.departmentName ?? ''
  } else if (room?.type === 'GROUP') {
    subtitle = `${room.members.length}명 · ${room.members.map((member) => member.name).join(', ')}`
  } else if (isSystem) {
    subtitle = '시스템 알림'
  }

  return (
    <div className="flex min-h-0 flex-1 flex-col">
      <header className="flex shrink-0 items-center gap-3 border-b border-line px-4 py-2.5">
        <button
          type="button"
          aria-label="대화방 목록으로"
          onClick={() => (onBack ? onBack() : navigate('/messenger'))}
          className={`rounded border border-line px-2 py-1 text-xs text-tool hover:bg-label ${embedded ? '' : 'md:hidden'}`}
        >
          ←
        </button>
        <Avatar name={room?.name} system={isSystem} />
        <div className="min-w-0 flex-1">
          <h2 className="truncate text-sm font-bold text-ink">{room?.name ?? '…'}</h2>
          <p className="truncate text-xs text-tool">{subtitle}</p>
        </div>
        {room?.type === 'GROUP' && (
          <button
            type="button"
            onClick={() => setMembersOpen(true)}
            className="shrink-0 rounded-lg border border-line px-2.5 py-1.5 text-xs font-semibold text-ink hover:bg-label focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-brand"
          >
            대화 상대 {room.members.length}
          </button>
        )}
        {headerExtra}
      </header>

      <div ref={listRef} onScroll={handleScroll} className="min-h-0 flex-1 overflow-y-auto px-4 py-3">
        {load.status === 'loading' && (
          <p role="status" className="py-6 text-center text-xs text-tool">
            불러오는 중…
          </p>
        )}
        {load.status === 'error' && (
          <p role="alert" className="py-6 text-center text-xs text-rose-600">
            {load.error}
          </p>
        )}
        {olderBusy && (
          <p role="status" className="pb-2 text-center text-[11px] text-tool">
            이전 메시지를 불러오는 중…
          </p>
        )}
        {load.status === 'ready' && rows.length === 0 && (
          <p className="py-6 text-center text-xs text-tool">첫 메시지를 보내 보세요.</p>
        )}
        <ul>
          {rows.map((row) =>
            row.kind === 'divider' ? (
              <li key={row.key} className="my-3 flex justify-center">
                <span className="rounded-full bg-label px-3 py-0.5 text-[11px] text-tool">{row.label}</span>
              </li>
            ) : (
              <MessageRow
                key={row.key}
                row={row}
                allReadLabel={allReadLabel}
                onRetry={() => retry(roomId, row.message.localId)}
                onDiscard={() => discard(roomId, row.message.localId)}
                onNavigate={onNavigate}
              />
            ),
          )}
        </ul>
      </div>

      <div className="h-5 shrink-0 px-4 text-xs text-tool" aria-live="polite">
        {names.length > 0 && (
          <span className="inline-flex items-center gap-1">
            <span>{names.join(', ')}님이 입력 중</span>
            <span aria-hidden="true" className="inline-flex items-center gap-0.5">
              {[0, 1, 2].map((i) => (
                <span
                  key={i}
                  className="typing-dot h-1 w-1 rounded-full bg-tool"
                  style={{ animationDelay: `${i * 0.2}s` }}
                />
              ))}
            </span>
          </span>
        )}
      </div>

      {/* 전체 화면에서는 오른쪽 아래에 AI 도우미 버튼(fixed)이 떠 있어서 보내기 버튼이 가려지지 않게 오른쪽을 비운다. 팝업은 그 위에 뜨므로 비우지 않는다. */}
      <div className={`shrink-0 border-t border-line ${embedded ? 'p-3' : 'py-3 pr-20 pl-4'}`}>
        {isSystem ? (
          <p className="py-1.5 text-center text-xs text-tool">알림방에는 메시지를 보낼 수 없습니다.</p>
        ) : (
          <div className="flex items-end gap-2">
            <textarea
              ref={textareaRef}
              value={text}
              rows={1}
              maxLength={MAX_LENGTH}
              onChange={handleChange}
              onKeyDown={handleKeyDown}
              onBlur={stopTyping}
              placeholder="메시지를 입력하세요. (Enter 전송, Shift+Enter 줄바꿈)"
              aria-label="메시지 입력"
              className="max-h-[120px] min-h-[38px] flex-1 resize-none rounded-lg border border-line px-3 py-2 text-sm outline-none focus:border-brand focus:ring-1 focus:ring-brand"
            />
            <button
              type="button"
              onClick={submit}
              disabled={!text.trim()}
              className="h-[38px] shrink-0 rounded-lg bg-brand px-4 text-sm font-semibold text-white hover:bg-brand-dark disabled:cursor-not-allowed disabled:bg-line disabled:text-tool"
            >
              보내기
            </button>
          </div>
        )}
      </div>

      {membersOpen && room?.type === 'GROUP' && (
        <RoomMembersModal
          room={room}
          me={me}
          onClose={() => setMembersOpen(false)}
          onLeft={() => (onBack ? onBack() : navigate('/messenger', { replace: true }))}
        />
      )}
    </div>
  )
}

export default ChatPanel
