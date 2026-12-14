/** 메시지 → 질문 말풍선 또는 상자 없는 답변·카드·평가/복사. HTML/마크다운을 해석하지 않는다. */
import { useState } from 'react'
import AiCard from './cards/index.jsx'
import Feedback from './Feedback.jsx'
import { Icon, IconButton } from './icons.jsx'

/** Clipboard API를 쓸 수 없을 때 임시 입력란을 선택해 복사한다. 결과와 관계없이 제거하고 초점을 돌려준다. */
function copyWithTextarea(text) {
  const focused = document.activeElement
  const textarea = document.createElement('textarea')
  textarea.value = text
  textarea.readOnly = true
  textarea.tabIndex = -1
  textarea.className = 'fixed -left-[9999px] top-0'
  document.body.appendChild(textarea)
  try {
    textarea.select()
    return document.execCommand('copy')
  } finally {
    textarea.remove()
    focused?.focus({ preventScroll: true })
  }
}

/** 답변 복사 버튼 → Clipboard API → 사용 불가 또는 실패 시 임시 입력란 복사. */
async function copyAnswer(text) {
  if (typeof navigator.clipboard?.writeText === 'function') {
    try {
      await navigator.clipboard.writeText(text)
      return true
    } catch {
      // 브라우저가 Clipboard API 요청을 거절하면 임시 입력란 방식으로 재시도한다.
    }
  }
  return copyWithTextarea(text)
}

export default function Message({ message, onError, progress }) {
  const [copied, setCopied] = useState('')
  async function copy() {
    try {
      if (!await copyAnswer(message.content)) {
        setCopied('복사하지 못했어요')
        return
      }
      setCopied('복사했어요')
      setTimeout(() => setCopied(''), 2000)
    } catch {
      setCopied('복사하지 못했어요')
    }
  }
  if (message.role === 'USER')
    return (
      <article className="mb-7 flex justify-end">
        <p className="max-w-[85%] rounded-2xl rounded-tr-md bg-label px-4 py-3 whitespace-pre-wrap break-words">
          {message.content}
        </p>
      </article>
    )
  return (
    <article className="mb-8 flex gap-3">
      <span className="mt-1 flex h-7 w-7 shrink-0 items-center justify-center rounded-full bg-brand/5 text-brand">
        <Icon name="sparkle" />
      </span>
      <div className="min-w-0 flex-1">
        {message.pending && !message.content && (
          <div
            aria-live="polite"
            className="flex items-center gap-2 py-1 text-tool"
          >
            <span>{progress ? `${progress} 중` : '답변 준비 중'}</span>
            <span className="motion-safe:animate-pulse" aria-hidden="true">
              •••
            </span>
          </div>
        )}
        <p className="leading-7 whitespace-pre-wrap break-words">
          {message.content}
        </p>
        <div className="mt-3 space-y-3">
          {(message.cards || []).map((card, index) => (
            <AiCard
              key={card.confirmationId || index}
              card={card}
              historical={message.historical}
            />
          ))}
        </div>
        {message.stopped && (
          <p className="mt-2 text-xs text-tool">응답이 중단됐어요</p>
        )}
        {!message.pending && message.content && (
          <div className="mt-2 flex items-center text-tool">
            {message.id && <Feedback message={message} onError={onError} />}
            <IconButton name="copy" label="답변 복사" onClick={copy} />
            <span role="status" className="text-xs">
              {copied}
            </span>
          </div>
        )}
      </div>
    </article>
  )
}
