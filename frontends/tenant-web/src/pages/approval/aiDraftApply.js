/**
 * AI 초안 → 작성 화면 입력값. 서버가 걸러 준 값을 입력칸 위에 덮어쓰고,
 * 화면이 직접 계산하는 값(휴가 일수, 지출 합계)은 AI가 아니라 같은 규칙으로 다시 맞춘다.
 */
import { countWeekdays, isHalfDayLeave } from './approvalDates.js'

/** 시작일-종료일 쌍. 작성 화면의 DATE_RANGE_PAIRS와 같은 키를 쓴다. */
const DATE_PAIRS = [
  ['start_date', 'end_date'],
  ['departure_date', 'return_date'],
]

/**
 * @param {Array} fields 양식 상세의 fields
 * @param {Object} current 지금 입력된 formData
 * @param {{formData?: Object}} draft 서버가 돌려준 초안
 * @returns {Object} 새 formData (current는 바꾸지 않는다)
 */
export function applyDraft(fields, current, draft) {
  const known = new Set(fields.map((field) => field.fieldKey))
  const given = draft?.formData && typeof draft.formData === 'object' ? draft.formData : {}
  const next = { ...current }
  for (const [key, value] of Object.entries(given)) {
    if (known.has(key)) next[key] = value
  }

  for (const [startKey, endKey] of DATE_PAIRS) {
    if (known.has(startKey) && known.has(endKey) && next[startKey] && next[endKey] && next[startKey] > next[endKey]) {
      next[endKey] = next[startKey]
    }
  }

  const touchedLeave = ['leave_type', 'start_date', 'end_date', 'days'].some((key) => key in given)
  if (touchedLeave && known.has('start_date') && known.has('end_date') && known.has('days')) {
    if (isHalfDayLeave(next.leave_type)) {
      if (next.start_date) next.end_date = next.start_date
      next.days = 0.5
    } else {
      const weekdays = countWeekdays(next.start_date, next.end_date)
      next.days = weekdays !== null ? weekdays : ''
    }
  }

  if (known.has('total_amount')) {
    for (const field of fields) {
      const sumKey = field.fieldType === 'ITEM_LIST' ? field.optionsJson?.sum_key : null
      if (sumKey && field.fieldKey in given) {
        const rows = Array.isArray(next[field.fieldKey]) ? next[field.fieldKey] : []
        next.total_amount = rows.reduce((sum, row) => sum + (Number(row[sumKey]) || 0), 0)
      }
    }
  }
  return next
}
