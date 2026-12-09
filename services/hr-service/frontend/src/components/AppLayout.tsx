import { NavLink, Outlet } from 'react-router'
import { useFavorites } from '../hooks/useFavorites'
import { confirmDiscard, hasUnsavedGrid } from '../grid/editableRows'
import Icon from './Icon'

/** 좌측 메뉴 (인사관리) */
const MENU = [
  {
    group: '기초자료',
    items: [
      { to: '/hr/grades', label: '직급코드' },
      { to: '/hr/positions', label: '직위코드' },
      { to: '/hr/jobs', label: '직무코드' },
      { to: '/hr/departments', label: '부서코드' },
      { to: '/hr/common-codes', label: '공통코드' },
    ],
  },
  { group: '조직관리', items: [{ to: '/hr/org-charts', label: '조직도' }] },
  {
    group: '인사정보관리',
    items: [
      { to: '/hr/employees', label: '인사정보' },
      { to: '/hr/my-info', label: '내 인사정보' },
    ],
  },
  { group: '발령관리', items: [{ to: '/hr/appointments', label: '발령등록' }] },
]

const TOP_MENU = ['근태관리', '인사관리', '예산관리', '회계관리']

/** 좌측 메뉴. 팀 화면(tenant-web)에서는 팀 헤더 아래 이것만 쓴다 */
export function SideMenu() {
  // 제목 옆 ☆ 로 고른 화면을 메뉴 맨 위에 모은다 (고른 순서대로)
  const allItems = MENU.flatMap((section) => section.items)
  const favoriteItems = useFavorites().flatMap((path) => allItems.filter((item) => item.to === path))
  const menu = favoriteItems.length > 0 ? [{ group: '즐겨찾기', items: favoriteItems }, ...MENU] : MENU

  return (
    <aside className="w-48 shrink-0 overflow-y-auto border-r border-line bg-[#f7f9fc] py-3">
      {menu.map((section) => (
        <div key={section.group} className="mb-3">
          <div className="px-4 py-1.5 text-[11px] font-bold tracking-wide text-ink/45">{section.group}</div>
          {section.items.map((item) => (
            <NavLink
              key={item.to}
              to={item.to}
              className={({ isActive }) =>
                `block px-6 py-1.5 text-[13px] ${
                  isActive ? 'bg-brand/10 font-bold text-brand' : 'text-ink/80 hover:bg-black/[0.03]'
                }`
              }
            >
              {item.label}
            </NavLink>
          ))}
        </div>
      ))}
    </aside>
  )
}

export default function AppLayout() {
  return (
    <div className="flex h-full flex-col">
      <header className="flex h-14 shrink-0 items-center border-b border-line bg-white px-5 shadow-[0_1px_3px_rgba(0,0,0,0.04)]">
        <div className="mr-10 text-lg font-extrabold tracking-tight text-brand">GROUPWARE</div>
        <nav className="flex h-full gap-8">
          {TOP_MENU.map((menu) => (
            <span
              key={menu}
              className={`flex h-full items-center border-b-[3px] px-1 text-[15px] font-bold ${
                menu === '인사관리' ? 'border-brand text-brand' : 'border-transparent text-ink/80'
              }`}
            >
              {menu}
            </span>
          ))}
        </nav>
        <div className="ml-auto flex items-center gap-5 text-ink/70">
          {['calendar', 'org', 'bell', 'chat', 'mail', 'refresh'].map((icon) =>
            icon === 'org' ? (
              <NavLink key={icon} to="/hr/org-charts" title="조직도" aria-label="조직도" className="hover:text-brand">
                <Icon name={icon} size={20} />
              </NavLink>
            ) : icon === 'refresh' ? (
              // 지금 화면을 처음부터 다시 불러온다 (브라우저 F5 와 같음). 저장 안 한 그리드 변경이 있으면 먼저 확인
              <button key={icon} type="button" title="새로고침" aria-label="새로고침" className="hover:text-brand active:[box-shadow:none] active:[filter:none]" onClick={() => confirmDiscard(hasUnsavedGrid()) && window.location.reload()}>
                <Icon name={icon} size={20} />
              </button>
            ) : (
              <Icon key={icon} name={icon} size={20} />
            ),
          )}
          <div className="ml-2 flex items-center gap-2 border-l border-line pl-4">
            <span className="flex h-8 w-8 items-center justify-center rounded-full bg-sky-100 text-sky-500">
              <Icon name="user" size={18} />
            </span>
            <span className="text-xs text-ink/60">인사담당자</span>
          </div>
        </div>
      </header>

      <div className="flex min-h-0 flex-1">
        <SideMenu />
        <main className="min-w-0 flex-1 overflow-auto px-5 pb-6">
          <Outlet />
        </main>
      </div>
    </div>
  )
}
