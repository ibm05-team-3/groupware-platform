/** 입력 → 길이/IME 검사 → 전송 또는 현재 요청 중단. textarea 크기는 입력 내용에만 맞춘다. */
import { useEffect, useRef, useState } from 'react'
import { ASSISTANT_NAME } from './assistant.js'
import { Icon } from './icons.jsx'
export default function Composer({ open, busy, send, stop }) {
  const [draft, setDraft] = useState('')
  const input = useRef(null)
  useEffect(() => {
    if (open) input.current?.focus()
  }, [open])
  useEffect(() => {
    if (!open) return
    const element = input.current
    function resize() {
      element.style.height = 'auto'
      element.style.height = `${Math.min(192, Math.max(24, element.scrollHeight))}px`
    }
    let previousWidth = -1
    const observer = new ResizeObserver((entries) => {
      const width = entries[0].contentRect.width
      if (width !== previousWidth) {
        previousWidth = width
        resize()
      }
    })
    observer.observe(element)
    resize()
    return () => observer.disconnect()
  }, [draft, open])
  function submit(event) {
    event.preventDefault()
    if (busy || !draft.trim()) return
    send(draft)
    setDraft('')
  }
  return (
    <div className="shrink-0 px-4 pt-2 pb-4">
      <form
        onSubmit={submit}
        className="mx-auto w-full max-w-3xl rounded-3xl border border-line bg-white p-3 shadow-sm focus-within:border-brand focus-within:shadow-md"
      >
        <label className="sr-only" htmlFor="ai-message">
          질문
        </label>
        <textarea
          ref={input}
          id="ai-message"
          rows={1}
          maxLength={10000}
          placeholder={`${ASSISTANT_NAME}에게 물어보세요`}
          value={draft}
          onChange={(event) => setDraft(event.target.value)}
          onKeyDown={(event) => {
            if (
              event.key === 'Enter' &&
              !event.shiftKey &&
              !event.nativeEvent.isComposing
            )
              submit(event)
          }}
          className="block max-h-48 w-full resize-none bg-transparent px-1 text-sm leading-6 text-ink outline-none placeholder:text-tool"
        />
        <div className="mt-2 flex items-center justify-end gap-2">
          {draft.length > 9000 && (
            <span className="mr-auto text-xs text-tool">
              {draft.length.toLocaleString()} / 10,000
            </span>
          )}
          {busy ? (
            <button
              type="button"
              aria-label="응답 멈춤"
              title="멈춤"
              onClick={stop}
              className="flex h-9 w-9 items-center justify-center rounded-full bg-brand text-white"
            >
              <Icon name="stop" filled />
            </button>
          ) : (
            <button
              type="submit"
              aria-label="보내기"
              title="보내기"
              disabled={!draft.trim()}
              className="flex h-9 w-9 items-center justify-center rounded-full bg-brand text-white disabled:bg-label disabled:text-tool"
            >
              <Icon name="send" />
            </button>
          )}
        </div>
      </form>
      <p className="mt-2 text-center text-[10px] leading-4 text-tool">
        {ASSISTANT_NAME}는 실수할 수 있어요. 중요한 정보는 화면에서 확인하세요.
      </p>
    </div>
  )
}
