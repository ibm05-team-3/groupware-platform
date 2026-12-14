/** 대시보드 카드는 그 데이터를 읽는 권한이 있을 때만 켠다. */
import { allows } from '../../menuAccess.js'

/** 카드별 표시. 권한이 없으면 빈 자리도 만들지 않는다. */
export function dashboardCards(permissions, data) {
  const can = (permission) => allows(permissions, permission)
  const approval = can('hr:getMyEmployee')
  const payroll = can('payroll:getDashboard') && !!data?.payroll
  const attendance = can('attendance:getDashboard') && !!data?.today
  return {
    attendanceKpi: attendance,
    payrollKpi: payroll,
    todo: approval || payroll,
    attendanceToday: attendance,
    activity: can('attendance:getMyCalendar') || approval,
    attendanceActivity: can('attendance:getMyCalendar'),
    approval,
    clock: can('attendance:clockIn') || can('attendance:clockOut') || can('attendance:getMyCalendar'),
    punchIn: can('attendance:clockIn'),
    punchOut: can('attendance:clockOut'),
    leave: can('attendance:getMyLeave') && !!data?.leave,
    away: (can('attendance:getMyLeave') || can('attendance:getDashboard')) && data?.leavesToday != null,
    holidays: can('attendance:listHolidays'),
    payslip: can('payroll:getMyPayslips') && !!data?.payslip,
  }
}

export function hasDashboardCards(cards) {
  return cards.attendanceKpi || cards.payrollKpi || cards.todo || cards.attendanceToday
    || cards.activity || cards.clock || cards.leave || cards.away || cards.holidays || cards.payslip
}
