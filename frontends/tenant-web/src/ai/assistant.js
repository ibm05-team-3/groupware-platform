/** 이름·빈 화면 추천 질문의 단일 출처. 토큰/주체 정보는 포함하지 않는다.
 *  추천 문구는 랜딩 예시 질문과 같다. */
export const ASSISTANT_NAME = '링키'
export const SUGGESTIONS = {
  default: ['이번 주 금요일 연차 쓸래', '급여명세서는 어디서 봐?'],
}
export function suggestionsFor(path) {
  const prefix = Object.keys(SUGGESTIONS).find(
    (key) => key !== 'default' && path.startsWith(key),
  )
  return SUGGESTIONS[prefix || 'default']
}

/** 경로 → 기록에 표시할 화면 이름. 알 수 없는 경로는 표시하지 않는다. */
export const SCREEN_NAMES = {
  '/payroll': '급여 관리',
  '/attendance': '근태 관리',
  '/approvals': '전자결재',
  '/members': '인사정보관리',
  '/iam': '멤버십',
}
export function screenName(route) {
  const prefix = Object.keys(SCREEN_NAMES).find(
    (key) => route === key || route?.startsWith(key + '/'),
  )
  return SCREEN_NAMES[prefix] || ''
}
