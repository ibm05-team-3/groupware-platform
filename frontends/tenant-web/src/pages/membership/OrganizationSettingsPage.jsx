import { useEffect, useState } from 'react'
import { appUrl, tenantSlug } from '../../tenantHost'
import { deleteTenant, listTenants, MembershipApiError } from './membershipApi'

/**
 * 멤버쉽의 테넌트 설정.
 * 기본 정보는 현재 주소의 테넌트를 GET /user/tenants 에서 고른다.
 *
 * @author 조휘재
 * 작성일: 2026-12-07
 */

function formatCreatedAt(value) {
  if (!value) return ''
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return ''
  const month = String(date.getMonth() + 1).padStart(2, '0')
  const day = String(date.getDate()).padStart(2, '0')
  return `${date.getFullYear()}-${month}-${day}`
}

const labelClass = 'flex items-center justify-center border-b border-r border-line bg-label px-2 py-1 text-center text-[12.5px] font-bold'
const valueClass = 'flex min-w-0 items-center border-b border-r border-line px-1.5 py-1'

function OrganizationSettingsPage() {
  const [tenant, setTenant] = useState(null)
  const [loadError, setLoadError] = useState('')
  const [slugConfirm, setSlugConfirm] = useState('')
  const [deleteNotice, setDeleteNotice] = useState('')
  const [deleting, setDeleting] = useState(false)
  const slugMatches = Boolean(tenant?.slug) && slugConfirm === tenant.slug
  const fields = [
    ['이름', tenant?.name ?? ''],
    ['주소 이름', tenant?.slug ?? ''],
    ['만든 날짜', tenant?.createdAt ?? ''],
  ]

  useEffect(() => {
    document.title = '테넌트 설정'
    const slug = tenantSlug(window.location.hostname)
    let cancel = false
    listTenants()
      .then((body) => {
        if (cancel) return
        const current = (Array.isArray(body) ? body : []).find((item) => item?.slug === slug)
        if (!current || typeof current.name !== 'string') {
          setLoadError('이 테넌트를 찾지 못했습니다.')
          return
        }
        setTenant({
          name: current.name,
          slug: current.slug,
          createdAt: formatCreatedAt(current.createdAt),
        })
      })
      .catch((error) => {
        if (cancel) return
        setLoadError(error instanceof MembershipApiError ? error.message : '테넌트 정보를 불러오지 못했습니다.')
      })
    return () => {
      cancel = true
    }
  }, [])

  async function removeTenant() {
    if (!tenant || deleting) return
    setDeleting(true)
    setDeleteNotice('')
    try {
      await deleteTenant(slugConfirm)
      window.location.assign(appUrl('/tenants', window.location))
    } catch (error) {
      setDeleteNotice(error instanceof MembershipApiError ? error.message : '테넌트를 삭제하지 못했습니다.')
      setDeleting(false)
    }
  }

  return (
    <div className="flex min-h-full flex-col bg-white text-ink">
      <div className="flex flex-wrap items-start justify-between gap-3 border-b border-line px-4 py-3">
        <h1 className="text-base font-bold">테넌트 설정</h1>
        <p className="text-[11px] text-tool">테넌트 &gt; 테넌트 설정</p>
      </div>

      <section className="px-4 pb-6">
        <h2 className="mb-1.5 mt-4 text-base font-extrabold">테넌트 기본 정보</h2>
        {tenant ? null : (
          <p className={`mb-1.5 text-[11px] ${loadError ? 'text-rose-700' : 'text-tool'}`}>{loadError || '불러오는 중'}</p>
        )}
        <dl className="grid min-w-0 grid-cols-[5.5rem_1fr] border-t border-ink/70 xl:grid-cols-[7.5rem_1fr_7.5rem_1fr]">
          {fields.map(([label, value], index) => (
            <div key={label} className="contents">
              <dt className={labelClass}>{label}</dt>
              <dd className={index === fields.length - 1 && fields.length % 2 === 1 ? `${valueClass} xl:col-span-3` : valueClass}>
                <input className="h-7 w-full min-w-0 rounded-[3px] border border-line bg-slate-100 px-2 text-[12.5px] text-ink/60" value={value} disabled readOnly />
              </dd>
            </div>
          ))}
        </dl>
      </section>

      <section className="px-4 pb-6">
        <h2 className="mb-1.5 mt-2 text-base font-extrabold">테넌트 삭제</h2>
        <p className="mb-1.5 text-[11px] text-tool">주소 이름을 다시 입력하면 삭제할 수 있습니다. 테넌트 행과 주소 이름은 남고, 입장만 막힙니다.</p>
        <div className="grid min-w-0 grid-cols-[5.5rem_1fr] border-t border-ink/70 xl:grid-cols-[7.5rem_1fr]">
          <div className={labelClass}>주소 이름</div>
          <div className={`${valueClass} gap-1.5`}>
            <input
              className="h-7 min-w-0 flex-1 rounded-[3px] border border-line bg-white px-2 text-[12.5px] outline-none placeholder:text-tool focus:border-brand"
              value={slugConfirm}
              placeholder={tenant?.slug ?? ''}
              aria-label="삭제 확인용 주소 이름"
              onChange={(event) => {
                setSlugConfirm(event.target.value)
                setDeleteNotice('')
              }}
            />
            <button
              type="button"
              disabled={!slugMatches || deleting}
              className="h-7 shrink-0 rounded border border-rose-300 bg-rose-50 px-2 text-[12.5px] font-semibold text-rose-700 hover:bg-rose-100 disabled:opacity-50"
              onClick={removeTenant}
            >
              테넌트 삭제
            </button>
          </div>
        </div>
        {deleteNotice ? <p className="mt-1.5 text-[11px] text-rose-700">{deleteNotice}</p> : null}
      </section>
    </div>
  )
}

export default OrganizationSettingsPage
