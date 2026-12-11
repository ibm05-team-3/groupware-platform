/**
 * 알림(SYSTEM) 메시지 표시용 순수 함수. React 에 의존하지 않아서 node --test 로 검사한다.
 */

/**
 * 서버가 준 linkPath 가 앱 안 경로일 때만 돌려준다. 아니면 null.
 * 서버가 만든 값이지만, 외부 주소로 보내는 값(//host, https://…, javascript:…)은 화면에서도 한 번 더 막는다.
 */
export function internalPathOf(linkPath) {
  if (typeof linkPath !== 'string') return null
  const path = linkPath.trim()
  if (!path.startsWith('/') || path.startsWith('//')) return null
  if (path.includes('\\') || /\s/.test(path)) return null
  return path
}

/** 알림 본문의 첫 줄(제목)과 나머지로 나눈다. 줄이 하나뿐이면 body 는 빈 문자열이다. */
export function splitHeadline(content) {
  const text = String(content ?? '').trim()
  const index = text.indexOf('\n')
  if (index < 0) return { headline: text, body: '' }
  return { headline: text.slice(0, index).trim(), body: text.slice(index + 1).trim() }
}
