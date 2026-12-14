import assert from 'node:assert/strict'
import { describe, it } from 'node:test'
import { dashboardCards, hasDashboardCards } from './dashboardCards.js'

const FULL = {
  today: { presentCount: 1 },
  payroll: { month: 12 },
  leave: { remain: 1, granted: 2 },
  leavesToday: { count: 0 },
  payslip: { id: 's1' },
}

describe('dashboardCards', () => {
  it('hides every card when the user has no matching permission', () => {
    const cards = dashboardCards([], FULL)
    assert.equal(hasDashboardCards(cards), false)
    assert.equal(cards.attendanceKpi, false)
    assert.equal(cards.attendanceToday, false)
    assert.equal(cards.activity, false)
    assert.equal(cards.clock, false)
    assert.equal(cards.leave, false)
    assert.equal(cards.away, false)
    assert.equal(cards.holidays, false)
    assert.equal(cards.payslip, false)
    assert.equal(cards.todo, false)
  })

  it('shows a member the cards their attendance and payroll permissions open', () => {
    const cards = dashboardCards([
      'attendance:clockIn',
      'attendance:clockOut',
      'attendance:getMyCalendar',
      'attendance:getMyLeave',
      'attendance:listHolidays',
      'payroll:getMyPayslips',
      'hr:getMyEmployee',
    ], FULL)
    assert.equal(cards.attendanceKpi, false)
    assert.equal(cards.attendanceToday, false)
    assert.equal(cards.clock, true)
    assert.equal(cards.punchIn, true)
    assert.equal(cards.punchOut, true)
    assert.equal(cards.leave, true)
    assert.equal(cards.away, true)
    assert.equal(cards.holidays, true)
    assert.equal(cards.activity, true)
    assert.equal(cards.attendanceActivity, true)
    assert.equal(cards.approval, true)
    assert.equal(cards.todo, true)
    assert.equal(cards.payslip, true)
    assert.equal(cards.payrollKpi, false)
  })

  it('shows the company attendance cards only with getDashboard and a payload', () => {
    const cards = dashboardCards(['attendance:getDashboard'], FULL)
    assert.equal(cards.attendanceKpi, true)
    assert.equal(cards.attendanceToday, true)
    assert.equal(cards.away, true)
    assert.equal(cards.clock, false)
    assert.equal(dashboardCards(['attendance:getDashboard'], {}).attendanceKpi, false)
  })

  it('treats a service wildcard as that service permission', () => {
    const cards = dashboardCards(['attendance:*', 'payroll:*'], FULL)
    assert.equal(cards.attendanceToday, true)
    assert.equal(cards.clock, true)
    assert.equal(cards.holidays, true)
    assert.equal(cards.payrollKpi, true)
    assert.equal(cards.payslip, true)
    assert.equal(cards.approval, false)
  })

  it('hides leave, away, and payslip cards when the payload is missing', () => {
    const cards = dashboardCards([
      'attendance:getMyLeave',
      'payroll:getMyPayslips',
      'payroll:getDashboard',
    ], {})
    assert.equal(cards.leave, false)
    assert.equal(cards.away, false)
    assert.equal(cards.payslip, false)
    assert.equal(cards.payrollKpi, false)
    assert.equal(cards.todo, false)
  })
})
