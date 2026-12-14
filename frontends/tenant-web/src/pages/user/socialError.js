/**
 * @author 조휘재
 * 작성일: 2026-12-07
 */

const MESSAGES = {
  invalid_invitation: '초대 링크가 유효하지 않습니다.',
  invalid_signup: '가입 링크가 유효하지 않습니다.',
  account_linked: '소셜 계정이 다른 회원에 연결되어 있습니다.',
  link_session: '로그인 상태에서 다시 연결해 주세요.',
  social_profile: '소셜 프로필을 확인하지 못했습니다.',
  social_cancelled: '소셜 로그인을 취소했습니다.',
  social_failed: '소셜 로그인에 실패했습니다.',
}

/** 소셜 로그인 실패 코드의 화면 문장. 모르거나 비어 있으면 일반 실패 문장 또는 빈 문자열이다. */
export function socialErrorMessage(code) {
  if (typeof code !== 'string' || code === '') return ''
  return MESSAGES[code] ?? MESSAGES.social_failed
}

/** 주소에 실린 실패 문장. 실패 코드가 없으면 빈 문자열이다. */
export function socialErrorText(search) {
  const params = search instanceof URLSearchParams ? search : new URLSearchParams(search ?? '')
  return socialErrorMessage(params.get('social_error'))
}
