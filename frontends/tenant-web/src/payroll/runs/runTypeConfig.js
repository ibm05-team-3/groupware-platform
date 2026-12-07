
import { steps } from '../format'

/** 정산 상세의 단계·금액 편집·경고·버튼은 정산 종류 정책에서 정한다. */
const regular = {
  type: 'REGULAR',
  title: '급여 정산',
  path: '/payroll/runs',
  steps,
  variance: true,
  requiresAmountReason: () => true,
  toolbar: { reloadTargets: true, attendanceExcel: true, delete: false },
  warningFields: ['attendanceMissing', 'changeRate'],
  hasWarning: (row) => row?.included && (row.attendanceMissing || Math.abs(row.changeRate ?? 0) >= 5),
  warningCount: (warnings) => (warnings?.attendanceMissing ?? 0) + (warnings?.largeChange ?? 0),
  warningPrompt: '근태 누락 또는 전월 대비 5% 이상 변동한 직원을 확인해 주세요.',
}

export function runTypeConfig() {
  return regular
}

/** 현재 상태에서 열 수 있는 단계와 이전 잠금의 경로 값을 찾는다. */
export function stageIndex(config, status) {
  return config.steps.findIndex(([key]) => key === status)
}
