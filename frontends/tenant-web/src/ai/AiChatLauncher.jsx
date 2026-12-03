/** 회사 화면 → 고정 AI 버튼/패널. 상태는 라우트 밖 Launcher에 보존하고 새로고침 시 닫는다. */
import { useEffect, useRef, useState } from 'react'
import { useLocation } from 'react-router'
import { useAiChat } from './useAiChat.js'
import AiCard from './AiCard.jsx'
import { appUrl } from '../tenantHost.js'
import { ConversationList, Feedback } from './ConversationActions.jsx'

export default function AiChatLauncher() {
  const [open, setOpen] = useState(false)
  const [draft, setDraft] = useState('')
  const input = useRef(null)
  const bottom = useRef(null)
  const route = useLocation().pathname
  const chat = useAiChat(open, route)
  useEffect(() => {
    if (!open) return
    input.current?.focus()
    const escape = e => { if (e.key === 'Escape') setOpen(false) }
    window.addEventListener('keydown', escape)
    return () => window.removeEventListener('keydown', escape)
  }, [open])
  useEffect(() => { bottom.current?.scrollIntoView({ block: 'end' }) }, [chat.messages, chat.progress])
  const submit = e => {
    e.preventDefault()
    if (!draft.trim() || chat.busy) return
    chat.send(draft)
    setDraft('')
  }
  return <>{!open && <button className="fixed bottom-6 right-6 z-50 rounded-full bg-brand p-4 text-white shadow-lg" aria-label="AI 도우미 열기" onClick={() => setOpen(true)}>AI</button>}
    <aside role="dialog" aria-label="AI 도우미" aria-hidden={!open} className={`${open ? 'flex' : 'hidden'} fixed inset-y-0 right-0 z-50 w-full flex-col border-l border-line bg-white text-ink shadow-xl sm:w-[400px]`}>
    <header className="flex flex-wrap items-center gap-2 border-b border-line p-3">
      <h2 className="mr-auto font-bold">AI 도우미</h2>
      <button onClick={chat.list}>대화 목록</button><button onClick={chat.reset}>새 대화</button>
      <button aria-label="AI 도우미 닫기" onClick={() => setOpen(false)}>닫기</button>
    </header>
    <div className="flex-1 overflow-y-auto p-4">
      {chat.sessions && <ConversationList chat={chat} />}
      {chat.messages.map(m => <article key={m.key ?? m.id} className="mb-4 rounded border border-line p-3">
        <strong>{m.role === 'USER' ? '나' : 'AI'}</strong><p className="whitespace-pre-wrap break-words">{m.content}</p>
        {m.stopped && <p>중단됨</p>}
        {(m.cards || []).map((card,i) => <AiCard key={`${card.confirmationId || i}`} card={card} historical={m.historical} />)}
        {m.role === 'ASSISTANT' && m.id && !m.pending && <Feedback message={m} onError={chat.failed} />}
      </article>)}
      <p aria-live="polite">{chat.progress}</p>
      {chat.error && <p role="alert">{chat.error}</p>}
      {chat.login && <a href={appUrl('/login',window.location)}>로그인 화면으로</a>}
      <div ref={bottom} />
    </div>
    <form onSubmit={submit} className="border-t border-line p-3">
      <label htmlFor="ai-message" className="sr-only">질문</label>
      <textarea ref={input} id="ai-message" maxLength={10000} rows={3} value={draft} onChange={e => setDraft(e.target.value)}
        onKeyDown={e => { if (e.key === 'Enter' && !e.shiftKey && !e.nativeEvent.isComposing) { e.preventDefault(); submit(e) } }}
        className="w-full rounded border border-line p-2" />
      <div className="flex items-center justify-between"><span className="text-tool">{draft.length}/10,000</span>
        <button disabled={chat.busy || !draft.trim()} className="rounded bg-brand px-4 py-2 text-white disabled:opacity-50">보내기</button></div>
    </form>
  </aside></>
}
