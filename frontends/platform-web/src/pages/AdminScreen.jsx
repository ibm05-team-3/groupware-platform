import { NavLink } from 'react-router'

/** 관리자 화면 틀. 왼쪽 메뉴는 index.css 의 side-menu 를 쓴다. */
function AdminScreen({ sections = [], children }) {
  return (
    <div className="flex min-h-dvh bg-white text-ink">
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
      </aside>
      <main className="min-w-0 flex-1 overflow-auto px-5 py-4">
        {children}
      </main>
    </div>
  )
}

export default AdminScreen
