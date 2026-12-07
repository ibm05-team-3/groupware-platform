/** 근태 관리 영역 공통 레이아웃. 좌측 하위 메뉴 + 본문(<Outlet />) */
import { NavLink, Outlet } from 'react-router'

const MENUS = [
  ['내 근태', [['/attendance/me', '내 근태 달력'], ['/attendance/leaves', '내 연차']]],
  ['관리', [['/attendance/calendar', '근태 달력'], ['/attendance/holidays', '휴일 관리']]],
]

const menuClass = ({ isActive }) =>
  `block rounded-lg px-3 py-2 text-sm font-medium transition-colors ${isActive ? 'bg-brand text-white' : 'text-ink hover:bg-brand/10'}`

export default function AttendanceLayout() {
  return (
    <div className="mx-auto flex w-full max-w-7xl flex-col gap-6 px-4 py-6 sm:px-8 md:flex-row">
      <aside className="w-full shrink-0 md:w-52">
        <nav aria-label="근태 메뉴" className="grid gap-3 rounded-lg border border-line bg-label p-3">
          {MENUS.map(([group, items]) => (
            <div key={group} className="grid gap-1">
              <p className="px-3 pb-1 text-xs font-semibold tracking-wide text-tool">{group}</p>
              {items.map(([to, label]) => <NavLink key={to} to={to} className={menuClass}>{label}</NavLink>)}
            </div>
          ))}
        </nav>
      </aside>
      <section className="min-w-0 flex-1"><Outlet /></section>
    </div>
  )
}
