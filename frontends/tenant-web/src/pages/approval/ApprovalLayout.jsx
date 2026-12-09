/**
 * 전자결재 영역 공통 레이아웃.
 * 좌측에 전자결재 하위 메뉴(결재함·새 결재 작성·결재선 관리·양식 관리)를 두고
 * 우측 본문에 각 화면(<Outlet />)을 렌더링한다.
 * 사이드바 스타일은 index.css 의 side-menu 를 쓴다(근태·멤버쉽과 같음).
 *
 * @author 문경완
 */

import { NavLink, Outlet } from 'react-router'

const MENUS = [
    ['전자결재', [
        ['/approvals/inbox', '결재함'],
        ['/approvals/new', '새 결재 작성'],
    ]],
    ['관리', [
        ['/approvals/lines', '결재선 관리'],
        ['/approvals/forms', '양식 관리'],
    ]],
]

const menuClass = ({ isActive }) => (isActive ? 'menu-item active' : 'menu-item')

function ApprovalLayout() {
    return (
        <div className="flex min-h-full flex-1">
            <aside className="side-menu">
                <nav aria-label="전자결재 메뉴">
                    {MENUS.map(([group, items]) => (
                        <div key={group} className="menu-section">
                            <div className="menu-group">{group}</div>
                            {items.map(([to, label]) => (
                                <NavLink key={to} to={to} className={menuClass}>
                                    {label}
                                </NavLink>
                            ))}
                        </div>
                    ))}
                </nav>
            </aside>

            <section className="min-w-0 flex-1 px-4 py-6 sm:px-8">
                <Outlet />
            </section>
        </div>
    )
}

export default ApprovalLayout