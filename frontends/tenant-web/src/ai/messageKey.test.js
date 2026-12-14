import assert from 'node:assert/strict'
import test from 'node:test'
import { nextMessageKey } from './messageKey.js'

/** 보안 컨텍스트별 crypto를 재현하고 각 테스트가 끝나면 원래 속성을 복구한다. */
function replaceCrypto(t, crypto) {
  const original = Object.getOwnPropertyDescriptor(globalThis, 'crypto')
  t.after(() => {
    if (original) Object.defineProperty(globalThis, 'crypto', original)
    else delete globalThis.crypto
  })
  Object.defineProperty(globalThis, 'crypto', { configurable: true, value: crypto })
}

test('randomUUID가 있으면 브라우저 UUID를 사용한다', (t) => {
  const uuid = 'fd365bd9-4602-44ef-b5ed-7d98cf916826'
  const crypto = {
    randomUUID() {
      assert.equal(this, crypto)
      return uuid
    },
  }
  replaceCrypto(t, crypto)
  assert.equal(nextMessageKey(), uuid)
})

test('randomUUID가 없으면 연속 호출도 서로 다른 말풍선 키를 만든다', (t) => {
  replaceCrypto(t, {})
  t.mock.method(Date, 'now', () => 1234567890)
  const first = nextMessageKey()
  const second = nextMessageKey()
  assert.match(first, /^m-kf12oi-\d+$/)
  assert.match(second, /^m-kf12oi-\d+$/)
  assert.notEqual(first, second)
})
