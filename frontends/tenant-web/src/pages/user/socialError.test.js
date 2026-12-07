import assert from 'node:assert/strict'
import test from 'node:test'
import { socialErrorMessage, socialErrorText } from './socialError.js'

test('a known code uses its sentence', () => {
  assert.equal(socialErrorMessage('social_cancelled'), '소셜 로그인을 취소했습니다.')
})

test('an unknown code uses the generic sentence', () => {
  assert.equal(socialErrorMessage('other'), '소셜 로그인에 실패했습니다.')
})

test('an empty code shows nothing', () => {
  assert.equal(socialErrorMessage(''), '')
  assert.equal(socialErrorMessage(null), '')
})

test('failure text is the sentence for that code', () => {
  assert.equal(socialErrorText('?social_error=invalid_invitation'), '초대 링크가 유효하지 않습니다.')
})

test('a missing link session asks to connect again while logged in', () => {
  assert.equal(socialErrorMessage('link_session'), '로그인 상태에서 다시 연결해 주세요.')
})
