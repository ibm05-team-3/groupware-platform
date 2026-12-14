/** POST SSE 텍스트 조각 → 완결 이벤트. CRLF·주석·깨진 JSON을 처리한다. */
export function createSseParser(onEvent) {
  let buffer = '',
    event = '',
    data = []
  function line(value) {
    if (!value) {
      if (data.length) {
        let parsed
        try {
          parsed = JSON.parse(data.join('\n'))
        } catch {
          data = []
          event = ''
          return
        }
        onEvent(event || 'message', parsed)
      }
      event = ''
      data = []
      return
    }
    if (value.startsWith(':')) return
    const colon = value.indexOf(':')
    const field = colon < 0 ? value : value.slice(0, colon)
    const text = colon < 0 ? '' : value.slice(colon + 1).replace(/^ /, '')
    if (field === 'event') event = text
    if (field === 'data') data.push(text)
  }
  return {
    push(chunk) {
      buffer += chunk
      let i
      while ((i = buffer.indexOf('\n')) >= 0) {
        line(buffer.slice(0, i).replace(/\r$/, ''))
        buffer = buffer.slice(i + 1)
      }
    },
    end() {
      if (buffer) line(buffer.replace(/\r$/, ''))
      buffer = ''
      line('')
    },
  }
}
export const stages = {
  CLASSIFY: '질문 이해',
  PLAN: '작업 계획',
  DISPATCH: '작업 배정',
  EXECUTE: '도구 실행',
  MEMORY: '대화 기억',
  MERGE: '답변 정리',
  MONITOR: '마무리',
}
