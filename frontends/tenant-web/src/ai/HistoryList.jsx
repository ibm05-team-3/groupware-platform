/** 기록 목록 → 선택/항목 안 삭제 확인. 기존 DELETE·소유권/늦은 응답 처리 통로를 재사용한다. */
import { useRef, useState } from 'react'
import { json } from './api.js'
import { historyDate } from './layout.js'
import { IconButton } from './icons.jsx'
export default function HistoryList({ chat }) {
  const [asking, setAsking] = useState(null)
  const [deleting, setDeleting] = useState(null)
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
  return (
    <nav aria-label="대화 기록 목록" className="mx-auto w-full max-w-3xl space-y-2 py-3">
      {!chat.sessions.length && (
        <p className="py-12 text-center text-tool">아직 대화가 없어요</p>
      )}
      {chat.sessions.map((item) => (
        <div
          key={item.id}
          className={`group rounded-xl p-3 ${chat.sessionId === item.id ? 'bg-brand/5' : 'hover:bg-label'}`}
        >
          <div className="flex items-center gap-2">
            <button
              className="min-w-0 flex-1 text-left"
              disabled={chat.busy || deleting !== null}
              onClick={() => chat.load(item.id)}
            >
              <span className="block truncate font-medium">
                {item.title || '새 대화'}
              </span>
              <time className="mt-1 block text-xs text-tool">
                {historyDate(item.updatedAt)}
              </time>
            </button>
            <IconButton
              name="trash"
              label={`${item.title || '대화'} 삭제`}
              disabled={deleting !== null || chat.busy}
              onClick={() => setAsking(item.id)}
              className="opacity-100 sm:opacity-0 sm:group-hover:opacity-100 sm:focus:opacity-100"
            />
          </div>
          {asking === item.id && (
            <div className="mt-3 flex items-center gap-3 border-t border-line pt-3 text-xs">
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
    </nav>
  )
}
