/** 근태 관리 영역 공통 레이아웃. 스타일은 index.css 의 side-menu 를 쓴다(멤버십과 같음). */
import { NavLink, Outlet } from 'react-router'

const MENUS = [
  ['홈', [['/attendance/dashboard', '대시보드']]],
  ['내 근태', [['/attendance/me', '내 근태 달력'], ['/attendance/leaves', '내 연차']]],
  ['관리', [['/attendance/calendar', '근태 달력'], ['/attendance/holidays', '휴일 관리']]],
]

const menuClass = ({ isActive }) => (isActive ? 'menu-item active' : 'menu-item')

export default function AttendanceLayout() {
  return (
    <div className="flex min-h-full flex-1">
      <aside className="side-menu">
        <nav aria-label="근태 메뉴">
          {MENUS.map(([group, items]) => (
            <div key={group} className="menu-section">
              <div className="menu-group">{group}</div>
              {items.map(([to, label]) => <NavLink key={to} to={to} className={menuClass}>{label}</NavLink>)}
            </div>
          ))}
        </nav>
      </aside>
      <section className="min-w-0 flex-1 px-4 pb-6"><Outlet /></section>
    </div>
  )
}
