/**
 * AI 기안 도우미 입력칸의 안내 문구. 기본 결재 양식(양식 코드)마다 그 양식에 맞는 예시 한 문장을 보여 준다.
 *
 * @author 문경완
 */

/** 기본 양식 코드 → 예시 문장 */
const PLACEHOLDERS_BY_CODE = {
  VAC: '예: 이번 주 금요일이랑 다음 주 월요일 연차 쓸래, 가족 행사야',
  EXP: '예: 어제 팀 회식 지출 결의서 써줘, 법인카드로 식비 125000원',
  TRP: '예: 다음 주 화요일부터 목요일까지 부산 출장, KTX 타고 가고 경비는 40만 원쯤 들어',
  DRF: '예: 다음 달 1일부터 시행할 사무실 보안 점검에 대해 업무 협조 기안 써줘',
}

/** 기본 양식이 아니거나 양식을 아직 고르지 않았을 때 쓰는 문구 */
const FALLBACK_PLACEHOLDER = '예: 작성할 내용을 한 문장으로 적어 주세요'

/**
 * @param {{code?: string}|null} formDetail 선택한 양식 상세
 * @returns {string} 입력칸 placeholder
 */
export function getDraftPlaceholder(formDetail) {
  return PLACEHOLDERS_BY_CODE[formDetail?.code] ?? FALLBACK_PLACEHOLDER
}
