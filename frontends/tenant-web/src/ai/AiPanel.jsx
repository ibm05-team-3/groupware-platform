/** Dock → 패널 헤더·대화/기록 전환·입력. 이름 조회는 한 번만 하며 요청 상태와 분리한다. */
import { useEffect, useRef, useState } from 'react'
import { useLocation } from 'react-router'
import { appUrl } from '../tenantHost.js'
import { useAiChat } from './useAiChat.js'
import { ASSISTANT_NAME } from './assistant.js'
import { Icon, IconButton } from './icons.jsx'
import EmptyState from './EmptyState.jsx'
import Composer from './Composer.jsx'
import MessageList from './MessageList.jsx'
import HistoryList from './HistoryList.jsx'
export default function AiPanel({ open, setOpen, expanded, onExpand }) {
  const route = useLocation().pathname
  const chat = useAiChat(open, route)
  const [name, setName] = useState('')
  const nameRequest = useRef(null)
  useEffect(() => {
    if (!open) return
    const escape = (event) => {
      if (event.key === 'Escape') setOpen(false)
    }
    window.addEventListener('keydown', escape)
    return () => window.removeEventListener('keydown', escape)
  }, [open, setOpen])
  useEffect(() => {
    let active = true
    if (!nameRequest.current)
      nameRequest.current = fetch(
        `${import.meta.env.VITE_BACKEND_API_BASE_URL || ''}/hr-service/hr/employees/me/name`,
        { credentials: 'include' },
      )
        .then((response) => (response.ok ? response.json() : null))
        .catch(() => null)
    nameRequest.current.then((data) => {
      if (active && typeof data?.name === 'string') setName(data.name)
    })
    return () => {
      active = false
    }
  }, [])
  return (
    <aside
      role="complementary"
      aria-label={ASSISTANT_NAME}
      className="flex h-full min-w-0 flex-col bg-white text-sm leading-relaxed text-ink"
    >
      <header className="flex h-16 shrink-0 items-center gap-2 px-4">
        {chat.sessions ? (
          <IconButton name="back" label="대화로 돌아가기" onClick={chat.back} />
        ) : (
          <span className="text-brand">
            <Icon name="sparkle" className="h-5 w-5" />
          </span>
        )}
        <h2 className="mr-auto text-base font-semibold">
          {chat.sessions ? '대화 기록' : ASSISTANT_NAME}
        </h2>
        <IconButton name="history" label="대화 기록" onClick={chat.list} />
        <IconButton name="new" label="새 대화" onClick={chat.reset} />
        <IconButton
          name={expanded ? 'shrink' : 'expand'}
          label={expanded ? '기본 크기' : '넓게'}
          onClick={onExpand}
        />
        <IconButton
          name="close"
          label={`${ASSISTANT_NAME} 닫기`}
          onClick={() => setOpen(false)}
        />
      </header>
      {chat.error && (
        <div
          role="alert"
          className="mx-4 mb-2 rounded-xl border border-check/20 bg-check/10 p-3 text-ink"
        >
          {chat.error}
          {chat.login && (
            <a
              className="ml-2 underline"
              href={appUrl('/login', window.location)}
            >
              로그인하기
            </a>
          )}
        </div>
      )}
      {chat.sessions && (
        <div className="min-h-0 flex-1 overflow-y-auto px-4">
          <HistoryList chat={chat} />
        </div>
      )}
      <MessageList chat={chat} visible={!chat.sessions}>
        <EmptyState
          name={name}
          route={route}
          send={chat.send}
          busy={chat.busy}
        />
      </MessageList>
      {!chat.sessions && (
        <Composer
          open={open}
          busy={chat.busy}
          send={chat.send}
          stop={chat.stop}
        />
      )}
    </aside>
  )
}
