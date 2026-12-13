import { useState } from 'react'
import { NavLink, useNavigate } from 'react-router'

import { logout } from '../session'

/** 관리자 화면 틀. 왼쪽 메뉴는 index.css 의 side-menu 를 쓴다. */
function AdminScreen({ sections = [], children }) {
  const navigate = useNavigate()
  const [loggingOut, setLoggingOut] = useState(false)

  function handleLogout() {
    setLoggingOut(true)
    logout()
      .then(() => navigate('/login', { replace: true }))
      .catch(() => setLoggingOut(false))
  }

  return (
    <div className="relative flex h-dvh overflow-hidden bg-white text-ink">
      <aside className="side-menu">
        <nav aria-label="관리자">
          {sections.map((section) => (
            <div key={section.label} className="menu-section">
              <div className="menu-group">{section.label}</div>
              {section.items.map((item) => (
                <NavLink
                  key={item.to}
                  to={item.to}
                  className={({ isActive }) => (isActive ? 'menu-item active' : 'menu-item')}
                >
                  {item.label}
                </NavLink>
              ))}
            </div>
          ))}
        </nav>
        <button type="button" className="menu-item menu-logout" disabled={loggingOut} onClick={handleLogout}>
          로그아웃
        </button>
      </aside>
      <main className="min-w-0 flex-1 overflow-auto px-5 py-4">
        {children}
      </main>
    </div>
  )
}

export default AdminScreen
