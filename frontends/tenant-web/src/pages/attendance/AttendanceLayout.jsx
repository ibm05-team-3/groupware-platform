/** 근태 관리 영역 공통 레이아웃. 스타일은 index.css 의 side-menu 를 쓴다(멤버십과 같음). */
import { NavLink, Outlet } from 'react-router'
import { sectionByKey, visibleGroups } from '../../menuAccess'
import { useSessionPermissions } from '../../sessionPermissions'

const menuClass = ({ isActive }) => (isActive ? 'menu-item active' : 'menu-item')

export default function AttendanceLayout() {
  const { permissions } = useSessionPermissions()
  const menus = visibleGroups(permissions, sectionByKey('attendance').groups)

  return (
    <div className="flex min-h-full flex-1">
      <aside className="side-menu">
        <nav aria-label="근태 메뉴">
          {menus.map((group) => (
            <div key={group.label} className="menu-section">
              <div className="menu-group">{group.label}</div>
              {group.items.map((item) => <NavLink key={item.to} to={item.to} className={menuClass}>{item.label}</NavLink>)}
            </div>
          ))}
        </nav>
      </aside>
      <section className="min-w-0 flex-1 px-4 pb-6"><Outlet /></section>
    </div>
  )
}
