import { NavLink, Outlet } from 'react-router'
import { sectionByKey, visibleGroups } from '../../menuAccess'
import { useSessionPermissions } from '../../sessionPermissions'

/** 멤버십 화면의 왼쪽 메뉴. 스타일은 index.css 의 side-menu 를 쓴다. */
function MembershipLayout() {
  const { permissions } = useSessionPermissions()
  const groups = visibleGroups(permissions, sectionByKey('membership').groups)

  return (
    <div className="flex min-h-full flex-1">
      <aside className="side-menu">
        <nav aria-label="멤버십">
          {groups.map((group) => (
            <div key={group.label} className="menu-section">
              <div className="menu-group">{group.label}</div>
              {group.items.map((item) => (
                <NavLink
                  key={item.to}
                  to={item.to}
                  end={item.to === '/iam'}
                  className={({ isActive }) => (isActive ? 'menu-item active' : 'menu-item')}
                >
                  {item.label}
                </NavLink>
              ))}
            </div>
          ))}
        </nav>
      </aside>
      <section aria-label="멤버십 업무" className="min-w-0 flex-1 overflow-auto px-5 pb-6">
        <Outlet />
      </section>
    </div>
  )
}

export default MembershipLayout
