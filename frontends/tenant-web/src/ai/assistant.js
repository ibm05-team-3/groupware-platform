/** 이름·화면별 추천 질문의 단일 출처. 토큰/주체 정보는 포함하지 않는다. */
export const ASSISTANT_NAME = '링키'
export const SUGGESTIONS = {
  '/payroll': [
    '내 급여명세서 보여줘',
    '이번 달 실수령액 알려줘',
    '급여명세서는 어디서 봐?',
  ],
  '/approvals': [
    '결재 작성 화면 열어줘',
    '휴가 신청서 쓰는 방법 알려줘',
    '결재선은 어디서 바꿔?',
  ],
  '/attendance': [
    '남은 연차 알려줘',
    '내 근태 내역 보여줘',
    '휴가는 어디서 신청해?',
  ],
  default: [
    '급여명세서는 어디서 봐?',
    '남은 연차 알려줘',
    '결재 작성 화면 열어줘',
  ],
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
  '/iam': '멤버쉽',
}
export function screenName(route) {
  const prefix = Object.keys(SCREEN_NAMES).find(
    (key) => route === key || route?.startsWith(key + '/'),
  )
  return SCREEN_NAMES[prefix] || ''
}
