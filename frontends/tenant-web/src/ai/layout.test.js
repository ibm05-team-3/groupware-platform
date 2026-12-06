/** 도킹 계산·저장값 해석·경로별 추천·기록 날짜는 실제 브라우저 없이 검사한다. */
import test from 'node:test'
import assert from 'node:assert/strict'
import { clampWidth, widthRange } from './layout.js'
import { suggestionsFor, ASSISTANT_NAME } from './assistant.js'
import { historyDate } from './layout.js'
test('기본/최소/최대·잘못된 저장값 복원', () => {
  assert.equal(clampWidth(null, 1440), 420)
  assert.equal(clampWidth('', 1440), 420)
  assert.equal(clampWidth('broken', 1440), 420)
  assert.equal(clampWidth('540', 1440), 540)
  assert.equal(clampWidth(Infinity, 1440), 420)
  assert.equal(clampWidth(100, 1440), 340)
  assert.equal(clampWidth(999, 1440), 999)
  assert.equal(clampWidth(2000, 1440), 1280)
})
test('뷰포트 변경 후 본문 최소 폭과 패널 최소 제한', () => {
  assert.deepEqual(widthRange(1000), { min: 340, max: 840 })
  assert.equal(clampWidth(760, 1000), 760)
  assert.deepEqual(widthRange(0), { min: 0, max: 0 })
  assert.equal(clampWidth(420, 800), 420)
  assert.equal(clampWidth(600, 768), 600)
})
test('화면별 추천 3개와 단일 이름', () => {
  assert.equal(ASSISTANT_NAME, '링키')
  assert.equal(suggestionsFor('/payroll/detail')[0], '내 급여명세서 보여줘')
  assert.equal(suggestionsFor('/approvals/inbox')[0], '결재 대기 문서 보여줘')
  assert.equal(suggestionsFor('/attendance')[0], '남은 연차 알려줘')
  assert.equal(suggestionsFor('/members').length, 3)
})
test('오늘/어제/월일 및 잘못된 시간', () => {
  const now = new Date(2026, 11, 3, 18, 0)
  assert.equal(historyDate(new Date(2026, 11, 3, 14, 20), now), '오늘 14:20')
  assert.equal(historyDate(new Date(2026, 11, 2, 23, 59), now), '어제')
  assert.equal(historyDate(new Date(2026, 11, 1), now), '12월 1일')
  assert.equal(historyDate('invalid', now), '')
  assert.equal(
    historyDate(new Date(2025, 11, 31), new Date(2026, 0, 1)),
    '어제',
  )
})
