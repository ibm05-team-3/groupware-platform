/**
 * clientMsgId 로 쓸 UUID. crypto.randomUUID 는 https 나 localhost 에서만 있어서
 * 로컬 개발 도메인(http://*.lvh.me)에서는 getRandomValues 로 직접 만든다.
 */
export function newClientMsgId() {
  if (typeof crypto.randomUUID === 'function') return crypto.randomUUID()
  const bytes = crypto.getRandomValues(new Uint8Array(16))
  bytes[6] = (bytes[6] & 0x0f) | 0x40
  bytes[8] = (bytes[8] & 0x3f) | 0x80
  const hex = Array.from(bytes, (b) => b.toString(16).padStart(2, '0'))
  return [hex.slice(0, 4), hex.slice(4, 6), hex.slice(6, 8), hex.slice(8, 10), hex.slice(10)]
    .map((part) => part.join(''))
    .join('-')
}
