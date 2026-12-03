/** 서버 카드 → 텍스트/안전 탐색/사용자 확인. 확인 실행은 API 한 번만 호출하며 과거 카드는 실행하지 않는다. */
import { useEffect, useRef, useState } from 'react'
import { useNavigate } from 'react-router'
import { json, errorText } from './api.js'
import { shortcutPath, citationUrl, text } from './cardRules.js'
function failure(reason = '') {
  if (reason.startsWith('PERMISSION_DENIED')) return '권한이 없어요'
  if (reason.startsWith('NOT_FOUND')) return '요청한 내용을 찾을 수 없어요'
  if (reason.startsWith('BAD_REQUEST')) return '입력 내용을 확인해 주세요'
  return '처리하지 못했습니다. 잠시 후 확인해 주세요.'
}

function Confirmation({ card, historical }) {
  const [now, setNow] = useState(() => Date.now()), [status, setStatus] = useState('')
  const locked = useRef(false)
  useEffect(() => { const timer = setInterval(() => setNow(Date.now()),1000); return () => clearInterval(timer) }, [])
  const remaining = Math.max(0, Math.floor((Date.parse(card.expiresAt)-now)/1000))
  const disabled = historical || status !== '' || !Number.isFinite(remaining) || remaining <= 0 || !card.confirmationId
  async function decide(decision) {
    if (disabled || locked.current) return
    locked.current = true; setStatus('처리 중…')
    try {
      const data = await json(`/confirmations/${encodeURIComponent(card.confirmationId)}`, {method:'POST',body:JSON.stringify({decision})})
      setStatus(({EXECUTED:'실행했어요',CANCELLED:'취소했어요',FAILED:'실행하지 못했어요 (처리하지 못했습니다. 잠시 후 확인해 주세요.)'})[data.status] || '처리 상태를 확인해 주세요')
      if (data.status === 'FAILED') setStatus(`실행하지 못했어요 (${failure(data.reason)})`)
      if (data.status === 'EXECUTED' && data.result) setStatus('실행했어요: '+text(data.result))
    } catch (e) { setStatus(errorText(e)) }
  }
  return <section className="rounded border border-line bg-label p-3">
    <p>{text(card.description)}</p>
    <dl>{Object.entries(card.args || {}).map(([key,value]) => <div key={key}><dt className="inline font-semibold">{key}: </dt><dd className="inline break-all">{text(value)}</dd></div>)}</dl>
    {historical ? <p>이전 확인 요청</p> : <><p>{remaining > 0 && Number.isFinite(remaining) ? `${Math.floor(remaining/60)}:${String(remaining%60).padStart(2,'0')}` : '만료'}</p>
      <div className="flex gap-3"><button className="rounded bg-brand px-3 py-1 text-white disabled:opacity-50" disabled={disabled} onClick={() => decide('CONFIRM')}>확인</button>
        <button disabled={disabled} onClick={() => decide('CANCEL')}>취소</button></div></>}
    <p role="status" className="break-all">{status}</p>
  </section>
}
export default function AiCard({ card, historical = false }) {
  const navigate = useNavigate()
  if (!card || typeof card !== 'object') return null
  if (card.type === 'confirm') return <Confirmation card={card} historical={historical} />
  if (card.type === 'shortcut') { const path = shortcutPath(card.path); return path ? <button className="rounded border border-line p-2" onClick={() => navigate(path)}>{text(card.title || card.label || path)}</button> : null }
  if (card.type === 'citation') { const url = citationUrl(card.url); return <p>{url ? <a className="underline" href={url} target="_blank" rel="noopener noreferrer">{text(card.title || url)}</a> : text(card.title)}</p> }
  if (card.type === 'table' && Array.isArray(card.columns) && Array.isArray(card.rows)) {
    const columns = card.columns.slice(0,10)
    return <div className="overflow-x-auto"><table className="w-full border-collapse text-left text-sm"><thead><tr>{columns.map((col,i) => <th className="border border-line p-2" key={i}>{text(col)}</th>)}</tr></thead>
      <tbody>{card.rows.slice(0,20).map((row,i) => <tr key={i}>{columns.map((col,j) => <td className="border border-line p-2" key={j}>{text(row?.[col])}</td>)}</tr>)}</tbody></table>{(card.columns.length > 10 || card.rows.length > 20) && <p>…</p>}</div>
  }
  return null
}
