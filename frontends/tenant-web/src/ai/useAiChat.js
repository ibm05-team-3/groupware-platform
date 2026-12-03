/** Launcher의 요청/대화 상태. 토큰은 다루지 않으며 마지막 대화 ID만 탭 저장소에 둔다. */
import { useEffect, useRef, useState } from 'react'
import { request, json, errorText } from './api.js'
import { createSseParser, stages } from './chatSse.js'
const storageKey = 'ai:last-session'
function remembered() { try { return sessionStorage.getItem(storageKey) } catch { return null } }
export function useAiChat(open, route) {
  const [messages, setMessages] = useState([]), [sessions, setSessions] = useState(null)
  const [busy, setBusy] = useState(false), [progress, setProgress] = useState(''), [error, setError] = useState('')
  const [login, setLogin] = useState(false)
  const session = useRef(remembered()), job = useRef(null)
  function remember(id) { session.current = id; try { if (id) sessionStorage.setItem(storageKey, id); else sessionStorage.removeItem(storageKey) } catch { /* 탭 저장소 사용 불가 시에도 계속한다. */ } }
  function stop() {
    job.current?.abort(); job.current = null; setBusy(false); setProgress('')
    setMessages(old => old.map(m => m.pending ? { ...m, pending:false, stopped:true } : m))
  }
  function begin() { stop(); const controller = new AbortController(); job.current = controller; setError(''); setLogin(false); return controller }
  function failed(e) { setError(errorText(e)); setLogin(e.status === 401) }
  function reset() { stop(); remember(null); setMessages([]); setSessions(null); setError('') }
  function deleted(id) {
    // 삭제 응답이 늦어도 사용자가 새로 선택한 대화/전송은 중단하지 않는다.
    if (session.current === id) { stop(); remember(null); setMessages([]); setError('') }
    setSessions(old => old?.filter(item => item.id !== id) ?? null)
  }
  async function send(text) {
    if (job.current || !text.trim()) return
    const controller = begin(), key = crypto.randomUUID()
    setBusy(true); setSessions(null)
    setMessages(old => [...old, { key:key+'u', role:'USER', content:text }, { key, role:'ASSISTANT', content:'', cards:[], pending:true }])
    const change = fn => setMessages(old => old.map(m => m.key === key ? fn(m) : m))
    let done = false
    try {
      const response = await request('', { method:'POST', signal:controller.signal, body:JSON.stringify({ ...(session.current ? { sessionId:session.current } : {}), message:text, context:{ route:route.slice(0,255) } }) })
      if (!response.body) throw new Error('NO_STREAM')
      const parser = createSseParser((name, data) => {
        if (job.current !== controller || done) return
        if (name === 'run' && data.sessionId) remember(data.sessionId)
        if (name === 'step') setProgress(stages[data.stage] || '처리 중')
        if (name === 'delta' && typeof data.text === 'string') change(m => ({ ...m, content:m.content+data.text }))
        if (name === 'card') change(m => ({ ...m, cards:[...m.cards,data] }))
        if (name === 'error') { done = true; setError(errorText(data)); change(m => ({ ...m, pending:false, stopped:true })) }
        if (name === 'done') { done = true; change(m => ({ ...m, id:data.messageId, pending:false })) }
      })
      const reader = response.body.getReader(), decoder = new TextDecoder()
      try { while (true) { const part = await reader.read(); if (part.done) break; parser.push(decoder.decode(part.value, { stream:true })) } parser.push(decoder.decode()); parser.end() }
      finally { reader.releaseLock() }
      if (!done && job.current === controller) { change(m => ({ ...m, pending:false, stopped:true })); setError('응답이 중단됐어요') }
    } catch (e) { if (job.current === controller) { change(m => ({ ...m, pending:false, stopped:true })); if (e.name !== 'AbortError') failed(e) } }
    finally { if (job.current === controller) { job.current = null; setBusy(false); setProgress('') } }
  }
  async function load(id) {
    const controller = begin(); setBusy(true); setSessions(null)
    try {
      const items = []; let after = 0
      while (true) {
        const data = await json(`/sessions/${encodeURIComponent(id)}/messages?limit=200&afterId=${after}`, { signal:controller.signal })
        items.push(...data.items); if (data.items.length < 200) break; after = data.items.at(-1).id
      }
      if (job.current === controller) { remember(id); setMessages(items.map(m => ({ ...m, historical:true }))) }
    } catch (e) { if (job.current === controller && e.name !== 'AbortError') { failed(e); if (e.status === 404) remember(null) } }
    finally { if (job.current === controller) { job.current = null; setBusy(false) } }
  }
  async function list() {
    const controller = begin(); setBusy(true)
    try { const data = await json('/sessions', { signal:controller.signal }); if (job.current === controller) setSessions(data.items) }
    catch (e) { if (job.current === controller && e.name !== 'AbortError') failed(e) }
    finally { if (job.current === controller) { job.current = null; setBusy(false) } }
  }
  // 패널 열림 전환에만 외부 요청을 시작/취소한다. 메시지 변경으로 조회를 재시작하지 않는다.
  // eslint-disable-next-line react/set-state-in-effect, react-hooks/exhaustive-deps
  useEffect(() => { if (!open) stop(); else if (session.current && !messages.length) load(session.current); return () => { job.current?.abort(); job.current = null } }, [open])
  return { messages, setMessages, sessions, session, busy, progress, error, login, list, load, reset, send, failed, stop, deleted, back() { setSessions(null) } }
}
