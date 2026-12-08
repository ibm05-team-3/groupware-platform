import { NavLink, Outlet } from 'react-router'

/** 멤버쉽 화면의 왼쪽 메뉴. 스타일은 index.css 의 side-menu 를 쓴다. */
function MembershipLayout() {
  return (
    <div className="flex min-h-full flex-1">
      <aside className="side-menu">
        <nav aria-label="멤버쉽">
          <div className="menu-section">
            <div className="menu-group">멤버쉽</div>
            <NavLink
              to="/iam"
              end
              className={({ isActive }) => (isActive ? 'menu-item active' : 'menu-item')}
            >
              초대하기
            </NavLink>
            <NavLink
              to="/iam/permissions"
              className={({ isActive }) => (isActive ? 'menu-item active' : 'menu-item')}
            >
              역할 배정
            </NavLink>
          </div>
          <div className="menu-section">
            <div className="menu-group">테넌트</div>
            <NavLink
              to="/iam/organization"
              className={({ isActive }) => (isActive ? 'menu-item active' : 'menu-item')}
            >
              테넌트 설정
            </NavLink>
          </div>
        </nav>
      </aside>
      <section aria-label="멤버쉽 업무" className="min-w-0 flex-1 overflow-auto px-5 pb-6">
        <Outlet />
      </section>
    </div>
  )
}

export default MembershipLayout
