/**
 * @author 조휘재
 * 작성일: 2026-11-24
 */

import { Link } from 'react-router'

const year = new Date().getFullYear()

/** 서비스 이름, 이용약관, 개인정보 처리 방침, 올해 저작권 표시. */
function Footer() {
  const linkClass = 'text-xs text-tool underline-offset-2 hover:underline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-brand'

  return (
    <footer className="border-t border-line bg-label px-4 py-4 sm:px-8 md:px-12">
      <Link to="/" className="font-logo inline-block text-lg font-bold tracking-wide text-brand focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-brand">
        GROUPWARE
      </Link>
      <p className="mt-3 flex gap-3">
        <Link to="/terms" className={linkClass}>
          이용약관
        </Link>
        <Link to="/privacy" className={linkClass}>
          개인정보처리방침
        </Link>
      </p>
      <p className="mt-3 text-xs text-tool">© {year} GROUPWARE</p>
    </footer>
  )
}

export default Footer
