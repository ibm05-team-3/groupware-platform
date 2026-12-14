/**
 * AI 기안 도우미. 한 문장으로 요청하면 선택한 양식의 입력칸과 제목을 채워 준다.
 * 결재자 지정과 상신은 하지 않으며, 채운 값은 사용자가 확인하고 고친다.
 */

import { useEffect, useRef, useState } from 'react'
import { requestDraft } from './aiDraftApi.js'
import { getDraftPlaceholder } from './aiDraftPlaceholders.js'

function AiDraftAssistant({ formDetail, disabled, onApply }) {
  const [message, setMessage] = useState('')
  const [loading, setLoading] = useState(false)
  const [error, setError] = useState('')
  const [warnings, setWarnings] = useState([])
  const abortRef = useRef(null)

  // 양식을 바꾸면 진행 중인 요청을 끊고 이전 양식에 대한 안내는 지운다. 옛 양식 기준 초안이 새 양식에 들어가지 않게 한다.
  useEffect(() => {
    abortRef.current?.abort()
    abortRef.current = null
    setLoading(false)
    setWarnings([])
    setError('')
  }, [formDetail?.id])

  // 화면을 떠나면 진행 중인 요청을 끊는다.
  useEffect(() => () => abortRef.current?.abort(), [])

  const blocked = disabled || loading || !formDetail
  const canSubmit = !blocked && message.trim().length > 0

  async function handleCreate() {
    if (!canSubmit) return
    abortRef.current?.abort()
    const controller = new AbortController()
    abortRef.current = controller
    setLoading(true)
    setError('')
    setWarnings([])
    try {
      const draft = await requestDraft(message, formDetail, controller.signal)
      onApply(draft)
      setWarnings(draft.warnings)
    } catch (e) {
      if (e?.name !== 'AbortError') setError(e.message)
    } finally {
      if (abortRef.current === controller) {
        abortRef.current = null
        setLoading(false)
      }
    }
  }

  function handleKeyDown(event) {
    // 한글 조합 중 Enter는 글자 확정이므로 요청하지 않는다.
    if (event.key === 'Enter' && !event.nativeEvent.isComposing) {
      event.preventDefault()
      handleCreate()
    }
  }

  return (
      <section
          aria-label="AI 기안 도우미"
          className="grid gap-3 rounded-lg border border-brand/30 bg-brand/5 p-4"
      >
        <label htmlFor="ai-draft-message" className="text-xs font-semibold text-ink">
          AI 기안 도우미
        </label>
        <input
            id="ai-draft-message"
            type="text"
            maxLength={500}
            value={message}
            disabled={blocked}
            placeholder={getDraftPlaceholder(formDetail)}
            onChange={(e) => setMessage(e.target.value)}
            onKeyDown={handleKeyDown}
            className="rounded-lg border border-line bg-white px-3 py-2 text-sm font-normal outline-none focus:border-brand focus:ring-1 focus:ring-brand disabled:bg-label"
        />
        <p className="text-xs text-tool">
          {formDetail ? `선택한 「${formDetail.name}」 양식에 맞춰 입력란을 채워요.` : '결재 양식을 먼저 선택해 주세요.'}
          {' '}입력한 내용 위에 덮어쓰니, 상신 전에 직접 확인하세요.
        </p>
        <div className="flex items-center gap-3">
          <button
              type="button"
              disabled={!canSubmit}
              onClick={handleCreate}
              className="rounded-lg bg-brand px-4 py-2 text-sm font-semibold text-white hover:bg-brand-dark disabled:opacity-50"
          >
            {loading ? '작성 중…' : 'AI로 작성'}
          </button>
          {loading && <span role="status" className="text-xs text-tool">초안을 만들고 있어요.</span>}
        </div>
        {error && (
            <p role="alert" className="text-xs font-medium text-rose-600">
              {error}
            </p>
        )}
        {warnings.length > 0 && (
            <ul role="status" className="grid gap-1 rounded border border-amber-300 bg-amber-50 px-3 py-2 text-xs text-amber-800">
              {warnings.map((warning) => (
                  <li key={warning}>{warning}</li>
              ))}
            </ul>
        )}
      </section>
  )
}

export default AiDraftAssistant