/** useAiChat에서 질문·답변 말풍선의 React key를 만든다. 화면 상태에서만 사용한다. */
let counter = 0

/** 보안 컨텍스트에서는 브라우저 UUID, 로컬 HTTP에서는 시각과 모듈 카운터를 반환한다. */
export function nextMessageKey() {
  const crypto = globalThis.crypto
  if (typeof crypto?.randomUUID === 'function') return crypto.randomUUID()
  return `m-${Date.now().toString(36)}-${++counter}`
}
