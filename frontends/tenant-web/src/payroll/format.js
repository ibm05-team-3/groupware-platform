
/** 급여 API의 숫자와 상태를 화면 문자열로 바꾼다. 원본 행의 숫자는 유지한다. */
const integer = new Intl.NumberFormat('ko-KR', { maximumFractionDigits: 0 })
const decimal = new Intl.NumberFormat('ko-KR', { maximumFractionDigits: 2 })
const seoul = new Intl.DateTimeFormat('sv-SE', { timeZone: 'Asia/Seoul', year: 'numeric', month: '2-digit' })
export const currentMonth = () => seoul.format(new Date()).slice(0, 7)
export const number = (value) => value == null ? '—' : integer.format(value)
export const won = (value) => value == null ? '—' : number(value) + '원'
export const quantity = (value) => value == null ? '—' : decimal.format(value)
export const percent = (value) => value == null ? '—' : (value > 0 ? '+' : '') + decimal.format(value) + '%'

export const steps = [
  ['TARGET', '대상 확인'], ['ATTENDANCE', '근태 반영'], ['REVIEW', '금액 검토'],
  ['CONFIRMED', '확정'], ['SENT', '명세서 발송'],
]
export const labels = Object.fromEntries(steps)
