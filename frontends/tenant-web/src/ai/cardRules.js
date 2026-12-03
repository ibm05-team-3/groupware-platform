/** 서버 카드의 탐색 주소 검사. React 텍스트 출력과 함께 외부/스크립트 경로를 차단한다. */
export function shortcutPath(path) {
  if (typeof path !== 'string') return null
  let decoded
  try { decoded = decodeURIComponent(path) } catch { return null }
  return /^\/(?!\/)/.test(decoded) && !/[\\\s\u0000-\u001f\u007f]/.test(decoded) ? path : null
}
export function citationUrl(url) {
  try { const value = new URL(url); return value.protocol === 'https:' ? value.href : null } catch { return null }
}
export function text(value) { return value == null ? '' : typeof value === 'object' ? JSON.stringify(value) : String(value) }
