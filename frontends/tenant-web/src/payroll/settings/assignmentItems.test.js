
import assert from 'node:assert/strict'
import test from 'node:test'
import { availableAssignmentItems, reconcileAssignmentItems } from './assignmentItems.js'

test('같은 체계의 최신 응답에서 빠진 직책수당을 개인 추가 후보에 돌려준다', () => {
  const position = { id: 9, kind: 'PAYMENT', use: true, system: false }
  const catalog = [position, { id: 1, kind: 'PAYMENT', use: true, system: true }, { id: 2, kind: 'PAYMENT', use: false }]
  const original = { id: 12, items: [{ elementId: 9 }] }
  const latest = { ...original, items: [] }
  const overrides = [{ elementId: 9, action: 'EXCLUDE' }]

  assert.deepEqual(availableAssignmentItems(catalog, original, overrides), [])
  const updated = reconcileAssignmentItems(overrides, latest)
  assert.deepEqual(updated, [])
  assert.deepEqual(availableAssignmentItems(catalog, latest, updated), [position])
})
