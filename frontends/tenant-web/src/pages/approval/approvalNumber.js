/**
 * 결재 작성 화면 숫자 입력 도우미. 화면에는 천 단위 쉼표를 찍어 보여 주고,
 * 상태에는 쉼표 없는 숫자 문자열만 담아 서버로 보내는 값(Number)이 달라지지 않게 한다.
 *
 * @author 문경완
 */

/** 입력 도중에도 허용하는 모양: 부호(선택) + 정수부 + 소수점(선택) + 소수부 */
const PARTIAL_NUMBER = /^-?\d*\.?\d*$/

/** 입력 문자열에서 쉼표와 공백을 걷어 낸다. */
export function stripNumberFormat(text) {
  return String(text ?? '').replace(/[,\s]/g, '')
}

/** 쉼표를 걷은 문자열이 숫자 입력 중인 모양인지(빈 값, '-', '12.' 포함). */
export function isPartialNumber(raw) {
  return PARTIAL_NUMBER.test(raw)
}

/**
 * 상태 값(숫자 또는 숫자 문자열) → 화면 표시 문자열.
 * 정수부에만 쉼표를 찍고, 입력 중인 '12.'나 '1.50' 같은 소수부는 그대로 둔다.
 */
export function formatNumberInput(value) {
  if (value === null || value === undefined || value === '') return ''
  const raw = stripNumberFormat(value)
  if (!isPartialNumber(raw)) return String(value)

  const negative = raw.startsWith('-')
  const body = negative ? raw.slice(1) : raw
  const dotIndex = body.indexOf('.')
  const integerPart = dotIndex === -1 ? body : body.slice(0, dotIndex)
  const decimalPart = dotIndex === -1 ? '' : body.slice(dotIndex)

  const grouped = integerPart.replace(/\B(?=(\d{3})+(?!\d))/g, ',')
  return `${negative ? '-' : ''}${grouped}${decimalPart}`
}
