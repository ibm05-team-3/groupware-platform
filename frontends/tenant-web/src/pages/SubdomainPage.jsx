/**
 * 테넌트 루트. 들어온 테넌트 이름과 직원 이름으로 환영하고,
 * 그 아래에는 권한 있는 대시보드 카드를 두고, 이어서 사이트맵을 둔다.
 *
 * @author 조휘재
 * 작성일: 2026-12-08
 */

import { useEffect, useState } from 'react'
import { Link } from 'react-router'
import { visibleSections } from '../menuAccess'
import { useSessionPermissions } from '../sessionPermissions'
import { tenantSlug } from '../tenantHost'
import DashboardPage from './dashboard/DashboardPage'

const BACKEND_API_BASE_URL = import.meta.env.VITE_BACKEND_API_BASE_URL

function welcomeHeading(tenantName, employeeName) {
  if (tenantName && employeeName) return `${tenantName}의 ${employeeName}님, 환영합니다.`
  if (employeeName) return `${employeeName}님, 환영합니다.`
  if (tenantName) return `${tenantName}에 오신 것을 환영합니다.`
  return '환영합니다.'
}

async function readJson(response) {
  return response.json().catch(() => null)
}

async function loadTenantName(slug, signal) {
  if (!slug) return ''
  try {
    const response = await fetch(`${BACKEND_API_BASE_URL}/user-service/user/tenants`, {
      credentials: 'include',
      signal,
    })
    if (!response.ok) return ''
    const body = await readJson(response)
    const current = (Array.isArray(body) ? body : []).find((item) => item?.slug === slug)
    return typeof current?.name === 'string' ? current.name.trim() : ''
  } catch (error) {
    if (error instanceof DOMException && error.name === 'AbortError') return ''
    return ''
  }
}

async function loadEmployeeName(signal) {
  try {
    const response = await fetch(`${BACKEND_API_BASE_URL}/hr-service/hr/employees/me/name`, {
      credentials: 'include',
      signal,
    })
    if (!response.ok) return ''
    const body = await readJson(response)
    return typeof body?.name === 'string' ? body.name.trim() : ''
  } catch (error) {
    if (error instanceof DOMException && error.name === 'AbortError') return ''
    return ''
  }
}

function MenuColumn({ section }) {
  return (
    <section className="side-menu" aria-label={section.label}>
      <h3 className="px-4 pb-2 text-[13px] font-extrabold text-ink">{section.label}</h3>
      {section.groups.map((group) => (
        <div key={group.label || group.items[0].to} className="menu-section">
          {group.label ? <div className="menu-group">{group.label}</div> : null}
          {group.items.map((item) => (
            <Link key={item.to} to={item.to} className="menu-item">
              {item.label}
            </Link>
          ))}
        </div>
      ))}
    </section>
  )
}

function SubdomainPage() {
  const { ready: permissionsReady, permissions } = useSessionPermissions()
  const [ready, setReady] = useState(false)
  const [tenantName, setTenantName] = useState('')
  const [employeeName, setEmployeeName] = useState('')
  const sections = permissionsReady ? visibleSections(permissions) : []

  useEffect(() => {
    const controller = new AbortController()
    let cancel = false
    document.title = '홈'

    async function load() {
      const slug = tenantSlug(window.location.hostname)
      const [nextTenant, nextEmployee] = await Promise.all([
        loadTenantName(slug, controller.signal),
        loadEmployeeName(controller.signal),
      ])
      if (cancel) return
      setTenantName(nextTenant)
      setEmployeeName(nextEmployee)
      setReady(true)
      document.title = nextTenant || '홈'
    }

    load()
    return () => {
      cancel = true
      controller.abort()
    }
  }, [])

  return (
    <div className="flex min-h-full flex-1 flex-col bg-white text-ink">
      <div className="px-5 pt-6 pb-5">
        {ready ? (
          <h1 className="text-[22px] font-extrabold tracking-tight">{welcomeHeading(tenantName, employeeName)}</h1>
        ) : (
          <p role="status" className="text-[13px] text-tool">불러오는 중</p>
        )}
      </div>
      <DashboardPage embedded />
      <section className="border-t border-line">
        <nav aria-label="사이트맵" className="flex flex-wrap items-stretch">
          {permissionsReady ? sections.map((section) => (
            <MenuColumn key={section.key} section={section} />
          )) : (
            <p role="status" className="px-5 py-4 text-[13px] text-tool">메뉴를 불러오는 중…</p>
          )}
        </nav>
      </section>
    </div>
  )
}

export default SubdomainPage
