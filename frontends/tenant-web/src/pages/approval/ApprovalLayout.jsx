/**
 * 전자결재 영역 공통 레이아웃.
 * 좌측에 전자결재 하위 메뉴(결재함·새 결재 작성·결재선 관리·양식 관리)를 두고
 * 우측 본문에 각 화면(<Outlet />)을 렌더링한다.
 *
 * @author 문경완
 */

import { NavLink, Outlet } from 'react-router'

const SIDEBAR_MENUS = [
    { to: '/approvals/inbox', label: '결재함' },
    { to: '/approvals/new', label: '새 결재 작성' },
    { to: '/approvals/lines', label: '결재선 관리' },
    { to: '/approvals/forms', label: '양식 관리' },
]

function menuClass(isActive) {
    return `block rounded-lg px-3 py-2 text-sm font-medium transition-colors ${
        isActive
            ? 'bg-brand text-white'
            : 'text-ink hover:bg-brand/10'
    }`
}

function ApprovalLayout() {
    return (
        <div className="mx-auto flex w-full max-w-7xl flex-col gap-6 px-4 py-6 sm:px-8 md:flex-row">
            <aside className="w-full shrink-0 md:w-52">
                <div className="rounded-lg border border-line bg-label p-3">
                    <p className="px-3 pb-2 text-xs font-semibold tracking-wide text-tool">전자결재</p>
                    <nav aria-label="전자결재 메뉴" className="grid gap-1">
                        {SIDEBAR_MENUS.map((item) => (
                            <NavLink
                                key={item.to}
                                to={item.to}
                                className={({ isActive }) => menuClass(isActive)}
                            >
                                {item.label}
                            </NavLink>
                        ))}
                    </nav>
                </div>
            </aside>

            <section className="min-w-0 flex-1">
                <Outlet />
            </section>
        </div>
    )
}

export default ApprovalLayout