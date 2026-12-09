/**
 * 결재 문서 날짜 계산 도우미. 작성 화면과 AI 기안 도우미가 같은 규칙을 쓰도록 한곳에 둔다.
 */

/** 'YYYY-MM-DD' 문자열 → 실제 달력에 있는 날짜(Date). 형식이 틀리거나 없는 날짜면 null. */
export function parseIsoDate(isoString) {
  if (typeof isoString !== 'string' || !/^\d{4}-\d{2}-\d{2}$/.test(isoString)) return null
  const [y, m, d] = isoString.split('-').map(Number)
  const date = new Date(y, m - 1, d)
  if (date.getFullYear() !== y || date.getMonth() !== m - 1 || date.getDate() !== d) return null
  return date
}

/** 시작일~종료일 사이의 주말(토·일)을 제외한 평일 일수를 계산한다. */
export function countWeekdays(startIso, endIso) {
  const start = parseIsoDate(startIso)
  const end = parseIsoDate(endIso)
  if (!start || !end || end < start) return null

  let count = 0
  const cursor = new Date(start.getTime())
  while (cursor <= end) {
    const day = cursor.getDay()
    if (day !== 0 && day !== 6) {
      count += 1
    }
    cursor.setDate(cursor.getDate() + 1)
  }
  return count
}

/** 휴가 유형이 반차(오전/오후)인지 */
export function isHalfDayLeave(leaveType) {
  return typeof leaveType === 'string' && leaveType.includes('반차')
}
