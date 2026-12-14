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

/** 달력 날짜 차이로 기록 묶음을 고른다. DST/연도 경계를 시각 차이와 분리한다. */
export function historyGroup(value, now = new Date()) {
  const date = new Date(value)
  const day = (item) =>
    Date.UTC(item.getFullYear(), item.getMonth(), item.getDate())
  const difference = Math.round((day(now) - day(date)) / 86400000)
  if (difference === 0) return '오늘'
  if (difference === 1) return '어제'
  if (difference >= 2 && difference <= 7) return '지난 7일'
  return '이전'
}
/** 기록 행 시간: 오늘은 시각, 어제는 접두어+시각, 나머지는 월일. */
export function historyTime(value, now = new Date()) {
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return ''
  const time = `${String(date.getHours()).padStart(2, '0')}:${String(date.getMinutes()).padStart(2, '0')}`
  const group = historyGroup(value, now)
  if (group === '오늘') return time
  if (group === '어제') return `어제 ${time}`
  return `${date.getMonth() + 1}월 ${date.getDate()}일`
}
/** 제목 검색·최신순 정렬 → 비어 있지 않은 날짜 묶음. 원본 배열은 변경하지 않는다. */
export function groupHistory(items, query = '', now = new Date()) {
  const filtered = items
    .filter((item) =>
      (item.title || '')
        .toLocaleLowerCase()
        .includes(query.toLocaleLowerCase()),
    )
    .sort(
      (a, b) => (Date.parse(b.updatedAt) || 0) - (Date.parse(a.updatedAt) || 0),
    )
  return ['오늘', '어제', '지난 7일', '이전']
    .map((label) => ({
      label,
      items: filtered.filter(
        (item) => historyGroup(item.updatedAt, now) === label,
      ),
    }))
    .filter((group) => group.items.length)
}
