/**
 * 전자결재 영역 공통 레이아웃.
 * 좌측에 전자결재 하위 메뉴(결재함·새 결재 작성·결재선 관리·양식 관리)를 두고
 * 우측 본문에 각 화면(<Outlet />)을 렌더링한다.
 * 사이드바 스타일은 index.css 의 side-menu 를 쓴다(근태·멤버십과 같음).
 *
 * @author 문경완
 */

import { NavLink, Outlet } from 'react-router'
import { sectionByKey, visibleGroups } from '../../menuAccess'
import { useSessionPermissions } from '../../sessionPermissions'

const menuClass = ({ isActive }) => (isActive ? 'menu-item active' : 'menu-item')

function ApprovalLayout() {
    const { permissions } = useSessionPermissions()
    // 권한이 없는 메뉴는 넣지 않는다. 권한을 읽는 동안에도 보이지 않는다.
    const menus = visibleGroups(permissions, sectionByKey('approvals').groups)

    return (
        <div className="flex min-h-full flex-1">
            <aside className="side-menu">
                <nav aria-label="전자결재 메뉴">
                    {menus.map((group) => (
                        <div key={group.label} className="menu-section">
                            <div className="menu-group">{group.label}</div>
                            {group.items.map((item) => (
                                <NavLink key={item.to} to={item.to} className={menuClass}>
                                    {item.label}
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