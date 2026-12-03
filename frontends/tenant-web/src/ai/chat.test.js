/** 순수 SSE/카드 규칙 검사. 브라우저·백엔드 없이 Node 내장 테스트로 실행한다. */
import test from 'node:test'
import assert from 'node:assert/strict'
import { createSseParser, stages } from './chatSse.js'
import { shortcutPath, citationUrl } from './cardRules.js'
test('잘린 조각과 CRLF·주석·여러 이벤트를 결합한다', () => {
  const seen = [],
    parser = createSseParser((name, data) => seen.push([name, data]))
  const source =
    ':ping\r\nevent: delta\r\ndata: {"text":"안녕"}\r\n\r\nevent: done\ndata: {"status":"SUCCESS"}\n\n'
  for (const c of source) parser.push(c)
  parser.end()
  assert.deepEqual(seen, [
    ['delta', { text: '안녕' }],
    ['done', { status: 'SUCCESS' }],
  ])
})
test('깨진 JSON은 버리고 다음 이벤트·여러 data 줄을 읽는다', () => {
  const seen = [],
    parser = createSseParser((name, data) => seen.push([name, data]))
  parser.push(
    'event: bad\ndata: {bad}\n\nevent: card\ndata: {"type":\ndata: "table"}\n\n',
  )
  parser.end()
  assert.deepEqual(seen, [['card', { type: 'table' }]])
})
test('빈 줄 종료 없는 마지막 이벤트와 일곱 단계', () => {
  const seen = [],
    parser = createSseParser((name, data) => seen.push([name, data]))
  parser.push('event: done\ndata: {}')
  parser.end()
  assert.deepEqual(seen, [['done', {}]])
  assert.equal(Object.keys(stages).length, 7)
})
test('외부·스크립트·프로토콜 상대·역슬래시·제어문자 탐색 거절', () => {
  for (const path of [
    'https://evil.test',
    'javascript:alert(1)',
    '//evil.test',
    '/\\evil.test',
    '/%2fother',
    '/\n/evil',
    '/%zz',
  ])
    assert.equal(shortcutPath(path), null)
  assert.equal(shortcutPath('/payroll?month=2026-11'), '/payroll?month=2026-11')
})
test('근거 링크는 https만', () => {
  assert.equal(citationUrl('https://example.com/a'), 'https://example.com/a')
  for (const url of [
    'http://example.com',
    'javascript:alert(1)',
    '/relative',
    null,
  ])
    assert.equal(citationUrl(url), null)
})
