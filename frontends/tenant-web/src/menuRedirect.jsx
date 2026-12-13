import { Navigate } from 'react-router'
import { firstVisiblePath } from './menuAccess'
import { useSessionPermissions } from './sessionPermissions'

/** 섹션 루트를 열면, 권한이 있는 첫 메뉴로 보낸다. */
export default function SectionIndex({ section }) {
  const { ready, permissions } = useSessionPermissions()
  if (!ready) return <p role="status" className="p-4">메뉴를 불러오는 중…</p>
  const to = firstVisiblePath(permissions, section)
  return <Navigate to={to || '/'} replace />
}
