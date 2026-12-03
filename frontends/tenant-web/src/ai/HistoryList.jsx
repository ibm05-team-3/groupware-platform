/** 기록 목록 → 선택/항목 안 삭제 확인. 기존 DELETE·소유권/늦은 응답 처리 통로를 재사용한다. */
import { useRef, useState } from 'react'
import { json } from './api.js'
import { groupHistory, historyTime } from './layout.js'
import { screenName } from './assistant.js'
import { Icon, IconButton } from './icons.jsx'
export default function HistoryList({ chat }) {
  const [asking, setAsking] = useState(null)
  const [deleting, setDeleting] = useState(null)
  const [query, setQuery] = useState('')
  const groups = groupHistory(chat.sessions, query)
  const lock = useRef(false)
  async function remove(id) {
    if (lock.current) return
    lock.current = true
    setDeleting(id)
    if (chat.sessionId === id) chat.stop()
    try {
      await json(`/sessions/${encodeURIComponent(id)}`, { method: 'DELETE' })
      chat.deleted(id)
    } catch (error) {
      chat.failed(error)
    } finally {
      lock.current = false
      setDeleting(null)
      setAsking(null)
    }
  }
  /** 검색/삭제 버튼은 제외하고 기록 열기 버튼 사이에서만 화살표 포커스를 옮긴다. */
  function moveFocus(event) {
    if (
      !['ArrowUp', 'ArrowDown'].includes(event.key) ||
      !event.target.matches('[data-history-open]')
    )
      return
    event.preventDefault()
    const buttons = [
      ...event.currentTarget.querySelectorAll(
        '[data-history-open]:not(:disabled)',
      ),
    ]
    const index = buttons.indexOf(event.target)
    buttons[
      Math.max(
        0,
        Math.min(
          buttons.length - 1,
          index + (event.key === 'ArrowDown' ? 1 : -1),
        ),
      )
    ]?.focus()
  }
  return (
    <nav
      aria-label="대화 기록 목록"
      className="mx-auto w-full max-w-3xl py-3"
      onKeyDown={moveFocus}
    >
      <label className="mb-6 flex items-center gap-2 rounded-full border border-line px-4 py-2.5 text-tool">
        <Icon name="search" />
        <input
          aria-label="대화 검색"
          placeholder="대화 검색"
          value={query}
          onChange={(event) => setQuery(event.target.value)}
          className="min-w-0 flex-1 bg-transparent text-sm text-ink outline-none"
        />
      </label>
      {!chat.sessions.length ? (
        <div className="py-12 text-center text-tool">
          <p>아직 대화가 없어요</p>
          <button
            className="mt-3 rounded-full border border-line px-3 py-1.5 text-xs text-brand"
            onClick={chat.reset}
          >
            새 대화 시작
          </button>
        </div>
      ) : !groups.length ? (
        <p className="py-12 text-center text-tool">검색 결과가 없어요</p>
      ) : (
        groups.map((group) => (
          <section key={group.label} className="mb-6">
            <h3 className="mb-2 px-3 text-xs font-bold text-tool">
              {group.label}
            </h3>
            <div className="space-y-0.5">
              {group.items.map((item) => (
                <div
                  key={item.id}
                  className={`group rounded-xl border-l-[3px] ${chat.sessionId === item.id ? 'border-brand bg-brand/10' : 'border-transparent hover:bg-label'}`}
                >
                  <div className="flex items-center gap-2 px-3 py-2.5">
                    <button
                      data-history-open
                      className="flex min-w-0 flex-1 items-center gap-3 text-left"
                      disabled={chat.busy || deleting !== null}
                      onClick={() => chat.load(item.id)}
                    >
                      <Icon
                        name="bubble"
                        className="h-5 w-5 shrink-0 text-tool"
                      />
                      <span className="min-w-0 flex-1">
                        <span
                          className={`block truncate text-sm font-medium ${chat.sessionId === item.id ? 'text-brand' : 'text-ink'}`}
                        >
                          {item.title || '새 대화'}
                        </span>
                        <span className="mt-1 block text-xs text-tool">
                          {[
                            screenName(item.entryRoute),
                            historyTime(item.updatedAt),
                          ]
                            .filter(Boolean)
                            .join(' · ')}
                        </span>
                      </span>
                    </button>
                    <IconButton
                      name="trash"
                      label={`${item.title || '대화'} 삭제`}
                      disabled={deleting !== null || chat.busy}
                      onClick={() => setAsking(item.id)}
                      className="opacity-0 group-hover:opacity-100 group-focus-within:opacity-100"
                    />
                  </div>
                  {asking === item.id && (
                    <div className="mx-3 flex items-center gap-3 border-t border-line py-3 text-xs">
                      <span className="mr-auto">삭제할까요?</span>
                      <button
                        disabled={deleting !== null}
                        onClick={() => remove(item.id)}
                        className="rounded-full bg-brand px-3 py-1 text-white"
                      >
                        삭제
                      </button>
                      <button
                        disabled={deleting !== null}
                        onClick={() => setAsking(null)}
                      >
                        취소
                      </button>
                    </div>
                  )}
                </div>
              ))}
            </div>
          </section>
        ))
      )}
    </nav>
  )
}
