/**
 * @author 조휘재
 * 작성일: 2026-11-24
 */

import { useEffect } from 'react'
import { socialErrorText } from './socialError'

/** 랜딩 페이지 */
function HomePage() {
  const socialError = socialErrorText(window.location.search)

  useEffect(() => {
    document.title = 'GROUPWARE'
  }, [])

  return socialError
    ? <p className="mx-auto max-w-md whitespace-pre-wrap px-4 py-8 text-sm text-ink sm:text-base">{socialError}</p>
    : null
}

export default HomePage
