/** 확인 → 한 번만 호출/만료/과거 비활성. 기존 ref 잠금과 상태를 보존한다. */
import { useEffect, useRef, useState } from 'react'
import { json, errorText } from '../api.js'
import { text } from '../cardRules.js'
import { Icon } from '../icons.jsx'
function failure(reason = '') {
  if (reason.startsWith('PERMISSION_DENIED')) return '권한이 없어요'
  if (reason.startsWith('NOT_FOUND')) return '요청한 내용을 찾을 수 없어요'
  if (reason.startsWith('BAD_REQUEST')) return '입력 내용을 확인해 주세요'
  return '처리하지 못했습니다. 잠시 후 확인해 주세요.'
}

export default function ConfirmationCard({ card, historical }) {
  const [now, setNow] = useState(() => Date.now()),
    [status, setStatus] = useState('')
  const locked = useRef(false)
  useEffect(() => {
    const timer = setInterval(() => setNow(Date.now()), 1000)
    return () => clearInterval(timer)
  }, [])
  const remaining = Math.max(
    0,
    Math.floor((Date.parse(card.expiresAt) - now) / 1000),
  )
  const disabled =
    historical ||
    status !== '' ||
    !Number.isFinite(remaining) ||
    remaining <= 0 ||
    !card.confirmationId
  async function decide(decision) {
    if (disabled || locked.current) return
    locked.current = true
    setStatus('처리 중…')
    try {
      const data = await json(
        `/confirmations/${encodeURIComponent(card.confirmationId)}`,
        { method: 'POST', body: JSON.stringify({ decision }) },
      )
      setStatus(
        {
          EXECUTED: '실행했어요',
          CANCELLED: '취소했어요',
          FAILED:
            '실행하지 못했어요 (처리하지 못했습니다. 잠시 후 확인해 주세요.)',
        }[data.status] || '처리 상태를 확인해 주세요',
      )
      if (data.status === 'FAILED')
        setStatus(`실행하지 못했어요 (${failure(data.reason)})`)
      if (data.status === 'EXECUTED' && data.result)
        setStatus('실행했어요: ' + text(data.result))
    } catch (e) {
      setStatus(errorText(e))
    }
  }
  return (
    <section className="rounded-xl border border-line border-l-4 border-l-brand bg-white p-3">
      <p className="mb-3 font-semibold">{text(card.description)}</p>
      <dl>
        {Object.entries(card.args || {}).map(([key, value]) => (
          <div key={key}>
            <dt className="inline font-semibold">{key}: </dt>
            <dd className="inline break-all">{text(value)}</dd>
          </div>
        ))}
      </dl>
      {historical ? (
        <p>이전 확인 요청</p>
      ) : (
        <>
          <p
            className={
              remaining < 60
                ? 'my-3 text-xs text-check'
                : 'my-3 text-xs text-tool'
            }
          >
            {remaining > 0 && Number.isFinite(remaining)
              ? `${Math.floor(remaining / 60)}:${String(remaining % 60).padStart(2, '0')} 남음`
              : '만료'}
          </p>
          <div className="flex gap-3">
            <button
              className="rounded bg-brand px-3 py-1 text-white disabled:opacity-50"
              disabled={disabled}
              onClick={() => decide('CONFIRM')}
            >
              실행
            </button>
            <button disabled={disabled} onClick={() => decide('CANCEL')}>
              취소
            </button>
          </div>
        </>
      )}
      <p
        role="status"
        className="mt-3 flex items-start gap-2 break-all text-tool"
      >
        {status && (
          <Icon name={status.startsWith('실행했') ? 'check' : 'close'} />
        )}
        {status}
      </p>
    </section>
  )
}
