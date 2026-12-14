/** 메신저 화면에서 쓰는 시간·글자 서식. */

function toDate(value) {
  // new Date(null) 은 1970년이 된다. 값이 없으면 날짜도 없는 것으로 본다.
  if (value == null || value === '') return null
  const date = value instanceof Date ? value : new Date(value)
  return Number.isNaN(date.getTime()) ? null : date
}

function pad(n) {
  return String(n).padStart(2, '0')
}

function sameDay(a, b) {
  return a.getFullYear() === b.getFullYear() && a.getMonth() === b.getMonth() && a.getDate() === b.getDate()
}

/** 말풍선 옆 시각. 예: 오후 3:07 */
export function formatClock(value) {
  const date = toDate(value)
  if (!date) return ''
  const hours = date.getHours()
  const period = hours < 12 ? '오전' : '오후'
  const hour12 = hours % 12 === 0 ? 12 : hours % 12
  return `${period} ${hour12}:${pad(date.getMinutes())}`
}

/** 방 목록의 마지막 시각. 오늘이면 시각, 어제면 '어제', 그 외는 월/일. */
export function formatListTime(value, now = new Date()) {
  const date = toDate(value)
  if (!date) return ''
  if (sameDay(date, now)) return formatClock(date)
  const yesterday = new Date(now)
  yesterday.setDate(now.getDate() - 1)
  if (sameDay(date, yesterday)) return '어제'
  if (date.getFullYear() === now.getFullYear()) return `${date.getMonth() + 1}/${date.getDate()}`
  return `${date.getFullYear()}.${pad(date.getMonth() + 1)}.${pad(date.getDate())}`
}

const WEEKDAYS = ['일', '월', '화', '수', '목', '금', '토']

/** 날짜 구분선. 예: 2026년 12월 10일 목요일 */
export function formatDateDivider(value) {
  const date = toDate(value)
  if (!date) return ''
  return `${date.getFullYear()}년 ${date.getMonth() + 1}월 ${date.getDate()}일 ${WEEKDAYS[date.getDay()]}요일`
}

/** 두 시각이 같은 날인지. */
export function isSameDay(a, b) {
  const first = toDate(a)
  const second = toDate(b)
  return Boolean(first && second && sameDay(first, second))
}

/** 안 읽은 수 배지 글자. 99 를 넘으면 99+ */
export function formatBadge(count) {
  if (!count || count < 1) return ''
  return count > 99 ? '99+' : String(count)
}

/** 마지막 메시지 한 줄 미리보기. */
export function previewOf(message) {
  if (!message) return ''
  return String(message.content ?? '').replace(/\s+/g, ' ').trim()
}
