import { useEffect, useRef, useState } from 'react'
import { NavLink } from 'react-router'
import { appUrl } from '../tenantHost'
import { canSeeMembership } from '../tenantMenu'

const BACKEND_API_BASE_URL = import.meta.env.VITE_BACKEND_API_BASE_URL

const MENUS = [
  // 화면은 /hr 아래다. /members 는 인사정보로 보내는 예전 주소라 여기 두면 헤더가 꺼진다.
  { to: '/hr', label: '인사관리' },
  { to: '/payroll', label: '급여관리' },
  { to: '/attendance', label: '근태관리' },
  { to: '/approvals', label: '전자결재' },
  { to: '/iam', label: '멤버십' },
]

/** 선택한 메뉴와 그 외 메뉴의 글자색과 배경을 가른다. */
function linkClass(isActive) {
  return `rounded-lg px-2 py-1.5 text-sm font-medium whitespace-nowrap focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-brand sm:px-3 ${
      isActive ? 'bg-brand text-white' : 'text-ink hover:bg-brand/10'
  }`
}

/** 테넌트 안 프로필. 직원 이름의 첫 글자를 보여주고, 이름을 읽지 못하면 MY 를 보여 준다. */
function TenantProfile() {
  const [label, setLabel] = useState('MY')
  const [open, setOpen] = useState(false)
  const [busy, setBusy] = useState(false)
  const rootRef = useRef(null)

  useEffect(() => {
    const controller = new AbortController()

    async function loadName() {
      try {
        const response = await fetch(`${BACKEND_API_BASE_URL}/hr-service/hr/employees/me/name`, {
          credentials: 'include',
          signal: controller.signal,
        })
        if (!response.ok) {
          setLabel('MY')
          return
        }
        const body = await response.json().catch(() => null)
        const name = typeof body?.name === 'string' ? body.name.trim() : ''
        setLabel(name ? name.slice(0, 1) : 'MY')
      } catch (error) {
        if (error instanceof DOMException && error.name === 'AbortError') return
        setLabel('MY')
      }
    }

    loadName()
    return () => controller.abort()
  }, [])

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
            aria-controls="tenant-my-menu"
            aria-label={label}
            onClick={() => setOpen((value) => !value)}
            className="inline-flex h-8 min-w-8 items-center justify-center rounded-full bg-brand px-2 text-xs font-semibold text-white focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-brand"
        >
          {label}
        </button>
        {open && (
            <div
                id="tenant-my-menu"
                className="absolute top-full right-0 z-20 mt-2 grid min-w-max gap-1 rounded-lg border border-line bg-white p-2"
            >
              <button
                  type="button"
                  disabled={busy}
                  onClick={() => {
                    setBusy(true)
                    window.location.assign(appUrl('/my/settings', window.location))
                  }}
                  className="rounded-lg px-3 py-2 text-left text-sm font-medium whitespace-nowrap text-ink hover:bg-brand/10 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-brand disabled:opacity-60"
              >
                계정 설정
              </button>
              <button
                  type="button"
                  disabled={busy}
                  onClick={() => {
                    setBusy(true)
                    // 서브도메인에서 바로 회사를 해제하면 세션 쿠키가 빠지고 401 이 된다.
                    window.location.assign(appUrl('/tenants', window.location))
                  }}
                  className="rounded-lg px-3 py-2 text-left text-sm font-medium whitespace-nowrap text-ink hover:bg-brand/10 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-brand disabled:opacity-60"
              >
                테넌트 선택하기
              </button>
              <button
                  type="button"
                  disabled={busy}
                  onClick={() => {
                    setBusy(true)
                    window.location.assign(appUrl('/logout', window.location))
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

/** 테넌트 서브도메인 상단 메뉴. 멤버십은 관리자 권한이 있을 때만 보여 준다. 프로필은 항상 둔다. */
function SubdomainHeader() {
  const [showMembership, setShowMembership] = useState(false)

  useEffect(() => {
    const controller = new AbortController()

    async function loadPermissions() {
      try {
        const response = await fetch(`${BACKEND_API_BASE_URL}/user-service/user/permissions`, {
          credentials: 'include',
          signal: controller.signal,
        })
        if (!response.ok) return
        const body = await response.json().catch(() => null)
        setShowMembership(canSeeMembership(body?.permissions))
      } catch (error) {
        if (error instanceof DOMException && error.name === 'AbortError') return
      }
    }

    loadPermissions()
    return () => controller.abort()
  }, [])

  const menus = showMembership ? MENUS : MENUS.filter((item) => item.to !== '/iam')

  return (
      <header className="border-b border-line bg-label px-4 py-3 sm:px-8 md:px-12">
        <div className="flex items-center justify-between gap-3">
          <div className="flex min-w-0 flex-wrap items-center gap-3">
            <NavLink
                to="/"
                end
                className="focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-brand"
            >
              <span className="font-logo text-lg font-bold tracking-wide text-brand">GROUPWARE</span>
            </NavLink>
            <nav className="flex flex-wrap gap-1" aria-label="테넌트 메뉴">
              {menus.map((item) => (
                  <NavLink key={item.to} to={item.to} className={({ isActive }) => linkClass(isActive)}>
                    {item.label}
                  </NavLink>
              ))}
            </nav>
          </div>
          <TenantProfile />
        </div>
      </header>
  )
}

export default SubdomainHeader