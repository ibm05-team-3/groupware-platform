/**
 * 테넌트 루트. 들어온 테넌트 이름과 직원 이름으로 환영하고, 아래에 사이트맵을 둔다.
 *
 * @author 조휘재
 * 작성일: 2026-12-08
 */

import { useEffect, useState } from 'react'
import { Link } from 'react-router'
import { canSeeMembership } from '../tenantMenu'
import { tenantSlug } from '../tenantHost'

const BACKEND_API_BASE_URL = import.meta.env.VITE_BACKEND_API_BASE_URL

const SITEMAP = [
  {
    title: '인사관리',
    groups: [
      {
        label: '기초자료',
        items: [
          ['/hr/grades', '직급코드'],
          ['/hr/positions', '직위코드'],
          ['/hr/jobs', '직무코드'],
          ['/hr/departments', '부서코드'],
          ['/hr/common-codes', '공통코드'],
        ],
      },
      { label: '조직관리', items: [['/hr/org-charts', '조직도']] },
      { label: '인사정보관리', items: [['/hr/employees', '인사정보']] },
      { label: '발령관리', items: [['/hr/appointments', '발령등록']] },
    ],
  },
  {
    title: '급여관리',
    groups: [
      {
        label: '급여',
        items: [
          ['/payroll', '급여 대시보드'],
          ['/payroll/runs', '급여 정산'],
          ['/payroll/extra-runs', '추가 급여'],
          ['/payroll/payslips', '급여 명세서'],
          ['/payroll/reports', '급여 조회'],
          ['/payroll/assignments', '직원별 급여'],
        ],
      },
      {
        label: '급여 설정',
        items: [
          ['/payroll/elements', '급여 항목'],
          ['/payroll/structures', '급여 체계'],
          ['/payroll/withholding', '원천징수·4대보험'],
        ],
      },
      { label: '', items: [['/payroll/my-payslips', '내 급여명세서']] },
    ],
  },
  {
    title: '근태관리',
    groups: [
      { label: '홈', items: [['/attendance/dashboard', '대시보드']] },
      {
        label: '내 근태',
        items: [
          ['/attendance/me', '내 근태 달력'],
          ['/attendance/leaves', '내 연차'],
        ],
      },
      {
        label: '관리',
        items: [
          ['/attendance/calendar', '근태 달력'],
          ['/attendance/holidays', '휴일 관리'],
        ],
      },
    ],
  },
  {
    title: '전자결재',
    groups: [
      {
        label: '전자결재',
        items: [
          ['/approvals/inbox', '결재함'],
          ['/approvals/new', '새 결재 작성'],
        ],
      },
      {
        label: '관리',
        items: [
          ['/approvals/lines', '결재선 관리'],
          ['/approvals/forms', '양식 관리'],
        ],
      },
    ],
  },
]

const MEMBERSHIP = {
  title: '멤버십',
  groups: [
    {
      label: '멤버십',
      items: [
        ['/iam', '초대하기'],
        ['/iam/permissions', '역할 배정'],
      ],
    },
    { label: '테넌트', items: [['/iam/organization', '테넌트 설정']] },
  ],
}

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

async function loadMembership(signal) {
  try {
    const response = await fetch(`${BACKEND_API_BASE_URL}/user-service/user/permissions`, {
      credentials: 'include',
      signal,
    })
    if (!response.ok) return false
    const body = await readJson(response)
    return canSeeMembership(body?.permissions)
  } catch (error) {
    if (error instanceof DOMException && error.name === 'AbortError') return false
    return false
  }
}

function MenuColumn({ section }) {
  return (
    <section className="side-menu" aria-label={section.title}>
      <h3 className="px-4 pb-2 text-[13px] font-extrabold text-ink">{section.title}</h3>
      {section.groups.map((group) => (
        <div key={group.label || group.items[0][0]} className="menu-section">
          {group.label ? <div className="menu-group">{group.label}</div> : null}
          {group.items.map(([to, label]) => (
            <Link key={to} to={to} className="menu-item">
              {label}
            </Link>
          ))}
        </div>
      ))}
    </section>
  )
}

function SubdomainPage() {
  const [ready, setReady] = useState(false)
  const [tenantName, setTenantName] = useState('')
  const [employeeName, setEmployeeName] = useState('')
  const [showMembership, setShowMembership] = useState(false)

  useEffect(() => {
    const controller = new AbortController()
    let cancel = false
    document.title = '홈'

    async function load() {
      const slug = tenantSlug(window.location.hostname)
      const [nextTenant, nextEmployee, nextMembership] = await Promise.all([
        loadTenantName(slug, controller.signal),
        loadEmployeeName(controller.signal),
        loadMembership(controller.signal),
      ])
      if (cancel) return
      setTenantName(nextTenant)
      setEmployeeName(nextEmployee)
      setShowMembership(nextMembership)
      setReady(true)
      document.title = nextTenant || '홈'
    }

    load()
    return () => {
      cancel = true
      controller.abort()
    }
  }, [])

  const sections = showMembership ? [...SITEMAP, MEMBERSHIP] : SITEMAP

  return (
    <div className="flex min-h-full flex-1 flex-col bg-white text-ink">
      <div className="px-5 pt-6 pb-5">
        {ready ? (
          <h1 className="text-[22px] font-extrabold tracking-tight">{welcomeHeading(tenantName, employeeName)}</h1>
        ) : (
          <p role="status" className="text-[13px] text-tool">불러오는 중</p>
        )}
      </div>
      <section className="border-t border-line">
        <nav aria-label="사이트맵" className="flex flex-wrap items-stretch">
          {sections.map((section) => (
            <MenuColumn key={section.title} section={section} />
          ))}
        </nav>
      </section>
    </div>
  )
}

export default SubdomainPage
