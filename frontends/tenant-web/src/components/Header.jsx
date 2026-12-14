/**
 * @author 조휘재
 * 작성일: 2026-11-24
 */

import { useEffect, useRef, useState } from 'react'
import { NavLink, useLocation, useNavigate } from 'react-router'
import { logout, useSession } from '../session'

const MY_LINKS = [
  { to: '/my/settings', label: '계정 설정' },
]

const SECTION_LINKS = [
  { href: '#features', label: '기능' },
  { href: '#linky', label: '링키' },
  { href: '#start', label: '시작' },
  { href: '#faq', label: '질문' },
]

/** 랜딩의 구역으로 이동한다. 홈에서만 보여 준다. */
function SectionLinks({ className = '' }) {
  const linkClass = 'rounded-lg px-2 py-1.5 text-sm font-medium whitespace-nowrap text-ink hover:bg-brand/10 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-brand sm:px-3'

  return (
    <nav aria-label="소개" className={className}>
      {SECTION_LINKS.map((item) => (
        <a key={item.href} href={item.href} className={linkClass}>
          {item.label}
        </a>
      ))}
    </nav>
  )
}

/** 선택한 메뉴와 그 외 메뉴의 글자색과 배경을 가른다. */
function linkClass(isActive) {
  return `rounded-lg px-2 py-1.5 text-sm font-medium focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-brand sm:px-3 ${
    isActive ? 'bg-brand text-white' : 'text-ink hover:bg-brand/10'
  }`
}

/** 로그인 회원의 프로필 메뉴. 버튼 글자는 MY 로 고정하고, 로그아웃하면 로그인 화면으로 보낸다. */
function MyMenu() {
  const navigate = useNavigate()
  const location = useLocation()
  const [open, setOpen] = useState(false)
  const [loggingOut, setLoggingOut] = useState(false)
  const rootRef = useRef(null)

  useEffect(() => {
    setOpen(false)
  }, [location.pathname])

  useEffect(() => {
    if (!open) return undefined

    function onPointerDown(event) {
      if (!rootRef.current?.contains(event.target)) setOpen(false)
    }

    function onKeyDown(event) {
      if (event.key === 'Escape') setOpen(false)
    }

    document.addEventListener('pointerdown', onPointerDown)
    document.addEventListener('keydown', onKeyDown)
    return () => {
      document.removeEventListener('pointerdown', onPointerDown)
      document.removeEventListener('keydown', onKeyDown)
    }
  }, [open])

  return (
    <div ref={rootRef} className="relative">
      <button
        type="button"
        aria-expanded={open}
        aria-controls="my-menu"
        onClick={() => setOpen((value) => !value)}
        aria-label="MY"
        className="inline-flex h-8 min-w-8 items-center justify-center rounded-full bg-brand px-2 text-xs font-semibold text-white focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-brand"
      >
        MY
      </button>
      {open && (
        <div
          id="my-menu"
          className="absolute top-full right-0 z-20 mt-2 grid min-w-max gap-1 rounded-lg border border-line bg-white p-2"
          onClick={() => setOpen(false)}
        >
          {MY_LINKS.map((item) => (
            <NavLink
              key={item.to}
              to={item.to}
              className={({ isActive }) =>
                `rounded-lg px-3 py-2 text-left text-sm font-medium whitespace-nowrap focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-brand ${
                  isActive ? 'bg-brand text-white' : 'text-ink hover:bg-brand/10'
                }`
              }
            >
              {item.label}
            </NavLink>
          ))}
          <NavLink
            to="/tenants"
            className="rounded-lg px-3 py-2 text-left text-sm font-medium whitespace-nowrap text-ink no-underline hover:bg-brand/10 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-brand"
          >
            테넌트 선택하기
          </NavLink>
          <button
            type="button"
            disabled={loggingOut}
            onClick={() => {
              setLoggingOut(true)
              logout()
                .then(() => navigate('/', { replace: true }))
                .catch(() => setLoggingOut(false))
            }}
            className="rounded-lg px-3 py-2 text-left text-sm font-medium whitespace-nowrap text-ink hover:bg-brand/10 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-brand disabled:opacity-60"
          >
            로그아웃
          </button>
        </div>
      )}
    </div>
  )
}

/** 손님에게 가입과 로그인을 보여 준다. 로그인은 지금 경로를 복귀 경로로 넘긴다. */
function AuthButtons() {
  const location = useLocation()

  return (
    <>
      <NavLink to="/signup" className={({ isActive }) => `${linkClass(isActive)} whitespace-nowrap`}>
        회원가입
      </NavLink>
      <NavLink
        to="/login"
        state={{ from: `${location.pathname}${location.search}` }}
        className="rounded-lg bg-brand px-2 py-1.5 text-sm font-semibold whitespace-nowrap text-white hover:bg-brand-dark focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-brand sm:px-3"
      >
        로그인
      </NavLink>
    </>
  )
}

/** 상단 메뉴. 세션이 확정되기 전에는 로그인 버튼을 그리지 않는다. */
function Header() {
  const session = useSession()
  const location = useLocation()
  const home = location.pathname === '/'

  return (
    <header className={`bg-label ${home ? '' : 'border-b border-line'}`}>
      <div className="flex items-center justify-between gap-3 px-4 py-3 sm:px-8 md:px-12">
        <div className="flex min-w-0 items-center gap-2">
          <NavLink
            to="/"
            end
            className="focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-brand"
          >
            <span className="font-logo text-lg font-bold tracking-wide text-brand">GROUPWARE</span>
          </NavLink>
          {home && <SectionLinks className="ml-2 hidden items-center gap-1 md:flex" />}
        </div>
        <nav aria-label="메뉴" className="flex items-center gap-1">
          {session.status === 'ready' && (session.authenticated ? <MyMenu /> : <AuthButtons />)}
        </nav>
      </div>
      {home && <SectionLinks className="flex gap-1 overflow-x-auto px-4 pb-3 md:hidden" />}
    </header>
  )
}

export default Header
