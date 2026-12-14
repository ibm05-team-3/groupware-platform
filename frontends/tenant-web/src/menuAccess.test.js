import assert from 'node:assert/strict'
import { describe, it } from 'node:test'
import { allows, firstVisiblePath, headerMenus, visibleGroups, visibleSections } from './menuAccess.js'

const MEMBER = [
  'hr:listOrgCharts',
  'hr:getMyEmployee',
  'hr:getMyEmployeeDetail',
  'payroll:getMyPayslips',
  'attendance:getMyCalendar',
  'attendance:getMyLeave',
  'attendance:listHolidays',
]

describe('allows', () => {
  it('matches the permission or the service wildcard', () => {
    assert.equal(allows(['hr:saveGrades'], 'hr:saveGrades'), true)
    assert.equal(allows(['hr:*'], 'hr:saveGrades'), true)
    assert.equal(allows(['approval:*'], 'approval:createForm'), true)
    assert.equal(allows(['user:*'], 'user:assignTenantRole'), true)
    assert.equal(allows(['hr:*'], 'payroll:getRuns'), false)
    assert.equal(allows(null, 'hr:saveGrades'), false)
    assert.equal(allows(['hr:*'], '*:*'), false)
  })
})

describe('visible menus', () => {
  it('shows a member only the menus their permissions open', () => {
    const labels = visibleSections(MEMBER).flatMap((section) => section.groups.flatMap((group) => group.items.map((item) => item.label)))
    assert.deepEqual(labels, [
      '내 인사정보',
      '내 급여명세서',
      '내 근태 달력',
      '내 연차',
      '결재함',
      '새 결재 작성',
      '결재선 관리',
    ])
    assert.deepEqual(headerMenus(MEMBER).map((item) => item.label), ['인사관리', '급여관리', '근태관리', '전자결재'])
  })

  it('drops an empty group and opens the first allowed screen', () => {
    const groups = visibleGroups(['payroll:getRuns'], [
      { label: '급여', items: [
        { to: '/payroll', label: '급여 대시보드', permissions: ['payroll:getDashboard'] },
        { to: '/payroll/runs', label: '급여 정산', permissions: ['payroll:getRuns'] },
      ] },
      { label: '급여 설정', items: [{ to: '/payroll/elements', label: '급여 항목', permissions: ['payroll:getElements'] }] },
    ])
    assert.deepEqual(groups.map((group) => group.label), ['급여'])
    assert.equal(firstVisiblePath(['payroll:getMyPayslips'], 'payroll'), '/payroll/my-payslips')
    assert.equal(firstVisiblePath(['attendance:getDashboard'], 'attendance'), '')
    assert.equal(firstVisiblePath(['attendance:getDashboard', 'attendance:getMyCalendar'], 'attendance'), '/attendance/me')
    assert.equal(firstVisiblePath([], 'hr'), '')
  })

  it('keeps employee attendance screens and drops manager screens', () => {
    const labels = visibleSections([
      'attendance:getMyCalendar',
      'attendance:getMyLeave',
      'attendance:listHolidays',
    ]).flatMap((section) => section.groups.flatMap((group) => group.items.map((item) => item.to)))
    assert.deepEqual(labels, ['/attendance/me', '/attendance/leaves'])
    assert.equal(firstVisiblePath([
      'attendance:getMyCalendar',
      'attendance:getMyLeave',
      'attendance:listHolidays',
    ], 'attendance'), '/attendance/me')
    assert.equal(firstVisiblePath(['attendance:saveHolidays'], 'attendance'), '/attendance/holidays')
    assert.equal(firstVisiblePath(['hr:listOrgCharts'], 'hr'), '')
    assert.equal(firstVisiblePath(['hr:saveOrgCharts'], 'hr'), '/hr/org-charts')
    assert.equal(firstVisiblePath(['hr:confirmOrgChart'], 'hr'), '/hr/org-charts')
  })

  it('shows membership and form admin only with those permissions', () => {
    assert.equal(headerMenus(['user:assignTenantRole']).some((item) => item.to === '/iam'), true)
    assert.equal(headerMenus(['user:*']).some((item) => item.to === '/iam'), true)
    assert.equal(headerMenus(['hr:*']).some((item) => item.to === '/iam'), false)
    const forms = visibleSections(['approval:createForm']).flatMap((section) => section.groups.flatMap((group) => group.items.map((item) => item.to)))
    assert.deepEqual(forms, ['/approvals/forms'])
  })
})
