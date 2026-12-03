/** 도킹 범위/저장값 복원·기록 날짜 표시. DOM/저장소를 읽지 않는 순수 함수다. */
export const DEFAULT_WIDTH = 420
export const MIN_CONTENT_WIDTH = 160
export function widthRange(containerWidth) {
  const max = Math.max(0, containerWidth - MIN_CONTENT_WIDTH)
  return { min: Math.min(340, max), max }
}
export function clampWidth(value, containerWidth) {
  const { min, max } = widthRange(containerWidth)
  const numeric =
    typeof value === 'string' && value.trim() === '' ? NaN : Number(value)
  return Math.max(
    min,
    Math.min(
      max,
      Number.isFinite(numeric) && value !== null ? numeric : DEFAULT_WIDTH,
    ),
  )
}
export function historyDate(value, now = new Date()) {
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return ''
  const calendarDay = (item) =>
    Date.UTC(item.getFullYear(), item.getMonth(), item.getDate())
  const days = Math.round((calendarDay(now) - calendarDay(date)) / 86400000)
  if (days === 0)
    return `오늘 ${String(date.getHours()).padStart(2, '0')}:${String(date.getMinutes()).padStart(2, '0')}`
  if (days === 1) return '어제'
  return `${date.getMonth() + 1}월 ${date.getDate()}일`
}
