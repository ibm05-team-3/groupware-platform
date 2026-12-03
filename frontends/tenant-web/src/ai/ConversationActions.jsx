/** 대화/피드백 버튼 → 쿠키 API. 재조회 확인 카드는 Launcher에서 읽기 전용으로 표시한다. */
import { useRef, useState } from 'react'
import { json } from './api.js'
export function Feedback({ message, onError }) {
  const [vote,setVote] = useState(message.feedback), [pending,setPending] = useState(false)
  const lock = useRef(false)
  async function choose(value) {
    if (lock.current) return
    lock.current = true; const previous = vote; setVote(value); setPending(true)
    try { await json(`/messages/${message.id}/feedback`,{method:'POST',body:JSON.stringify({feedback:value})}) }
    catch (e) { setVote(previous); onError(e) }
    finally { lock.current = false; setPending(false) }
  }
  return <div className="flex gap-3">{['UP','DOWN'].map(value => <button key={value} disabled={pending} aria-label={value === 'UP' ? '도움 됨':'도움 안 됨'} aria-pressed={vote === value} onClick={() => choose(value)} className={vote === value ? 'rounded bg-label p-1':'p-1'}>{value === 'UP' ? '👍':'👎'}</button>)}</div>
}
export function ConversationList({ chat }) {
  const [deleting,setDeleting] = useState(null)
  const lock = useRef(false)
  async function remove(id) {
    if (lock.current || !window.confirm('이 대화를 삭제할까요?')) return
    lock.current = true; setDeleting(id)
    if (chat.session.current === id) chat.stop()
    try { await json(`/sessions/${encodeURIComponent(id)}`,{method:'DELETE'}); if (chat.session.current === id) chat.reset(); await chat.list() }
    catch (e) { chat.failed(e) }
    finally { lock.current = false; setDeleting(null) }
  }
  return <nav aria-label="대화 목록" className="mb-4 border-b border-line">
    <h3 className="font-semibold">대화 목록</h3>
    {!chat.sessions.length && <p>저장된 대화가 없어요</p>}
    {chat.sessions.map(item => <div className="mb-3 flex items-center gap-2" key={item.id}>
      <button className="min-w-0 flex-1 text-left" disabled={chat.busy || deleting !== null} onClick={() => chat.load(item.id)}><span className="block truncate">{item.title || '새 대화'}</span><time className="text-sm text-tool">{new Date(item.updatedAt).toLocaleString()}</time></button>
      <button disabled={deleting !== null || chat.busy} aria-label={`${item.title || '대화'} 삭제`} onClick={() => remove(item.id)}>삭제</button>
    </div>)}
  </nav>
}
