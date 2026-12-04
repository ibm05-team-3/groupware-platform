/** 기록 날짜 경계·검색·화면 이름을 서버 없이 검증한다. */
import test from 'node:test'
import assert from 'node:assert/strict'
import { historyGroup, historyTime, groupHistory } from './layout.js'
import { screenName } from './assistant.js'
test('오늘/어제/지난7일의 양 끝/이전과 연도 경계', () => {
  const now = new Date(2026, 0, 2, 10)
  const ago = (days) => new Date(2026, 0, 2 - days, 17, 40)
  assert.equal(historyGroup(ago(0), now), '오늘')
  assert.equal(historyGroup(ago(1), now), '어제')
  assert.equal(historyGroup(ago(2), now), '지난 7일')
  assert.equal(historyGroup(ago(7), now), '지난 7일')
  assert.equal(historyGroup(ago(8), now), '이전')
  assert.equal(historyTime(ago(0), now), '17:40')
  assert.equal(historyTime(ago(1), now), '어제 17:40')
  assert.equal(historyTime(ago(3), now), '12월 30일')
})
test('화면 경계와 모르는 경로', () => {
  assert.equal(screenName('/payroll/detail'), '급여 관리')
  assert.equal(screenName('/attendance'), '근태 관리')
  assert.equal(screenName('/approvals/inbox'), '전자결재')
  assert.equal(screenName('/members'), '조직원 관리')
  assert.equal(screenName('/iam'), '멤버쉽')
  for (const path of [null, undefined, '', '/unknown', '/payroll-other'])
    assert.equal(screenName(path), '')
})
test('최신순·대소문자 무시 검색·빈 묶음 생략·원본 보존', () => {
  const now = new Date(2026, 11, 3)
  const items = [
    {
      id: 1,
      title: 'PAYROLL',
      updatedAt: new Date(2026, 11, 2, 9).toISOString(),
    },
    {
      id: 2,
      title: 'payroll detail',
      updatedAt: new Date(2026, 11, 3, 10).toISOString(),
    },
  ]
  const grouped = groupHistory(items, 'PayRoll', now)
  assert.deepEqual(
    grouped.map((group) => group.label),
    ['오늘', '어제'],
  )
  assert.equal(grouped[0].items[0].id, 2)
  assert.equal(items[0].id, 1)
  assert.deepEqual(groupHistory(items, '없음', now), [])
})
