
/** 화면 기본 오류 문구와 다시 조회 조건. 서버 문구를 표시하는 요청은 showDetail을 지정한다. */
const messages = {
  VERSION_CONFLICT: '다른 사람이 먼저 수정했어요. 최신 내용을 다시 불러옵니다.',
  REGULAR_RUN_EXISTS: '이미 그 달 정기 정산이 있어요.',
  PERIOD_INVALID: '정산 기간 종료일을 시작일 이후로 입력해 주세요.',
  STEP_ORDER_INVALID: '정산 단계가 바뀌었어요. 최신 내용을 다시 불러옵니다.',
  STEP_LOCKED: '이 단계는 잠겨 있어요. 최신 내용을 다시 불러옵니다.',
  RUN_ALREADY_CONFIRMED: '이미 확정된 정산이에요. 최신 내용을 다시 불러옵니다.',
  RUN_NOT_CONFIRMED: '정산을 확정한 뒤 명세서를 발급할 수 있어요. 최신 내용을 다시 불러옵니다.',
  RUN_NOT_DELETABLE: '지금 상태에서는 정산을 삭제할 수 없어요. 최신 내용을 다시 불러옵니다.',
  PAYSLIP_REQUIRED_FIELD_MISSING: '필수 기재사항이 비어 있어요.',
  ASSIGNMENT_REQUIRED: '미배정 직원은 포함할 수 없어요. 직원별 급여에서 먼저 배정해 주세요.',
  INVALID_EXCEL: '엑셀 파일을 확인해 주세요.',
  EDIT_REASON_REQUIRED: '수기 수정 사유를 입력해 주세요.',
  REASON_REQUIRED: '사유를 입력해 주세요.',
  RULE_NOT_FOUND: '지급일에 사용할 세금 또는 보험 기준이 없어요.',
  UNRESOLVED_WARNINGS: '확인 필요 건이 있어요. 계속하려면 사유를 입력해 주세요.',
  VALIDATION_FAILED: '입력값을 확인해 주세요.',
  RESULT_TOO_LARGE: '기간을 좁혀 다시 조회해 주세요.',
  STRUCTURE_IN_USE: '사용 중인 체계예요. 사용 안 함으로 바꾸세요.',
  DUPLICATE_NAME: '이미 같은 이름의 체계가 있어요.',
  DUPLICATE_CODE: '이미 같은 코드의 급여 항목이 있어요.',
  ELEMENT_IN_USE: '정산·체계에 쓰인 항목이에요. 사용 안 함으로 바꾸세요.',
  SYSTEM_ELEMENT_LOCKED: '기본 항목의 고정된 설정은 변경할 수 없어요.',
}

export function errorText(error) {
  if (error?.showDetail && error.detail) return error.detail
  const code = error?.errors?.some((field) => field.code === 'ASSIGNMENT_REQUIRED') ? 'ASSIGNMENT_REQUIRED' : error?.code
  if (code === 'POLICY_SAVE_FORBIDDEN') return '급여 정책은 승인 담당자만 바꿀 수 있어요.'
  if (code === 'ASSIGNMENT_HR_UNAVAILABLE') return '인사 정보를 불러오지 못했어요. 잠시 후 다시 시도해 주세요.'
  if (error?.status === 401) return '로그인이 필요해요.'
  if (error?.status === 403) return '권한이 없어요.'
  if (error?.status === 404) return '찾을 수 없어요.'
  if (error?.status === 503) return '잠시 후 다시 시도해 주세요.'
  return messages[code] ?? '요청을 처리하지 못했어요. 잠시 후 다시 시도해 주세요.'
}

export const mustRefresh = (error) => ['VERSION_CONFLICT', 'STEP_ORDER_INVALID', 'STEP_LOCKED', 'RUN_ALREADY_CONFIRMED',
  'RUN_NOT_CONFIRMED', 'RUN_NOT_DELETABLE'].includes(error?.code)
