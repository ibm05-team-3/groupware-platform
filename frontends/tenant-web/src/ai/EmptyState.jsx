/** 빈 대화 → 인사말·현재 화면에 맞는 추천 질문 → 기존 전송 함수. */
import { ASSISTANT_NAME, suggestionsFor } from './assistant.js'
import { Icon } from './icons.jsx'
export default function EmptyState({ name, route, send, busy }) {
  return (
    <div className="flex min-h-full flex-col items-center justify-center text-center px-7 py-12">
      <Icon name="sparkle" className="mb-6 h-9 w-9 text-brand" />
      <h2 className="bg-linear-to-r from-brand to-brand-dark/60 bg-clip-text text-[28px] leading-snug font-bold text-transparent">
        {name ? `${name}님, 안녕하세요` : '안녕하세요'}
      </h2>
      <p className="mt-3 text-xl font-medium text-ink">무엇을 도와드릴까요?</p>
      <p className="mt-2 text-sm text-tool">
        {ASSISTANT_NAME}에게 편하게 물어보세요.
      </p>
      <div className="mt-8 flex flex-col items-center gap-3">
        {suggestionsFor(route).map((question) => (
          <button
            key={question}
            disabled={busy}
            onClick={() => send(question)}
            className="rounded-full border border-line px-4 py-2.5 text-center text-sm text-brand hover:bg-brand/5 disabled:opacity-40"
          >
            {question}
          </button>
        ))}
      </div>
    </div>
  )
}
