import assert from 'node:assert/strict'
import test from 'node:test'
import { buildRows } from './membershipRows.js'

test('an assigned employee shows the same account label as the member list', () => {
  const userId = '00000000-0000-0000-0000-0000000000aa'
  const { employeeRows, memberRows } = buildRows(
    [{ id: 35, empNo: '000103', name: '박도윤', department: '인사팀', userId }],
    [],
    [{ userId, email: 'person@example.com' }],
  )

  assert.equal(employeeRows[0].email, 'person@example.com')
  assert.equal(employeeRows[0].status, 'assigned')
  assert.equal(memberRows[0].email, 'person@example.com')
})

test('a linked employee without a member email shows users.id', () => {
  const userId = '00000000-0000-0000-0000-0000000000aa'
  const { employeeRows, memberRows } = buildRows(
    [{ id: 35, empNo: '000103', name: '박도윤', department: '인사팀', userId }],
    [],
    [{ userId, email: '  ' }],
  )

  assert.equal(employeeRows[0].email, userId)
  assert.equal(employeeRows[0].status, 'assigned')
  assert.equal(memberRows[0].email, userId)
})
