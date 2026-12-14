export const payTypes = { MONTHLY: '월급', HOURLY: '시급' }
export const inputModes = { ...payTypes, ANNUAL: '연봉' }
export const elementKinds = { PAYMENT: '지급', DEDUCTION: '공제' }
export const categories = { FIXED: '고정', HOURLY: '시간', VARIABLE: '변동', INSURANCE: '4대보험', INCOME_TAX: '소득세', OTHER: '기타' }
export const calculations = { FIXED: '고정 금액', HOURLY_X_HOURS: '시급 × 시간',
  ORDINARY_HOURLY_X_RATE: '통상시급 × 배율', PERCENT: '정률', MANUAL: '직접 입력', SYSTEM: '시스템' }

export const moneyValue = (value) => value === '' || value == null ? null : Number(value)
