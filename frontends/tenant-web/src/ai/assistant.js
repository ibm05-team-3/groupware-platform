/** 이름·화면별 추천 질문의 단일 출처. 토큰/주체 정보는 포함하지 않는다. */
export const ASSISTANT_NAME = '링키'
export const SUGGESTIONS = {
  '/payroll': [
    '내 급여명세서 보여줘',
    '이번 달 실수령액 알려줘',
    '급여명세서는 어디서 봐?',
  ],
  '/approvals': [
    '결재 대기 문서 보여줘',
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
    '결재 대기 문서 보여줘',
  ],
}
export function suggestionsFor(path) {
  const prefix = Object.keys(SUGGESTIONS).find(
    (key) => key !== 'default' && path.startsWith(key),
  )
  return SUGGESTIONS[prefix || 'default']
}
