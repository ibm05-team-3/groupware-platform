/**
 * @author 조휘재
 * 작성일: 2026-12-08
 */

import { useEffect, useState } from 'react'
import AdminScreen from './AdminScreen.jsx'

const BACKEND_API_BASE_URL = import.meta.env.VITE_BACKEND_API_BASE_URL

/** 응답 JSON의 code. 본문이 없거나 형식이 아니면 빈 문자열이다. */
async function readCode(response) {
  const text = await response.text()
  if (!text) return ''
  try {
    const body = JSON.parse(text)
    return typeof body.code === 'string' ? body.code : ''
  } catch {
    return ''
  }
}

/** 추가 실패를 화면에 적을 문장으로 바꾼다. */
function addFailureMessage(status, code) {
  if (code === 'TENANT_NOT_FOUND') return '테넌트를 찾지 못했습니다.'
  if (code === 'ACCOUNT_NOT_FOUND') return '가입된 이메일이 없습니다.'
  if (code === 'ALREADY_MEMBER') return '이미 이 테넌트의 가입자입니다.'
  if (code === 'TENANT_SUSPENDED') return '입장이 막힌 테넌트입니다.'
  if (code === 'ACCOUNT_DISABLED') return '로그인할 수 없는 계정입니다.'
  if (status === 401 || status === 403) return '관리자 권한이 없습니다.'
  return '가입자를 추가하지 못했습니다.'
}

/** 테넌트를 만든 시각. 없거나 해석할 수 없으면 - 이다. */
function formatCreatedAt(value) {
  if (!value) return '-'
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return '-'
  return new Intl.DateTimeFormat('ko-KR', { dateStyle: 'medium', timeStyle: 'short' }).format(date)
}

/** 활성은 입장 가능, 비활성은 입장이 막힌 테넌트다. */
function statusLabel(status) {
  if (status === 'ACTIVE') return '활성'
  if (status === 'SUSPENDED') return '비활성'
  return '-'
}

/** 테넌트 관리. 제목을 문서 제목으로 쓴다. */
function CustomersPage({ title, sections = [] }) {
  const [tenants, setTenants] = useState([])
  const [loading, setLoading] = useState(true)
  const [loadError, setLoadError] = useState('')
  const [selectedTenant, setSelectedTenant] = useState(null)
  const [email, setEmail] = useState('')
  const [formResult, setFormResult] = useState('')
  const [submitting, setSubmitting] = useState(false)

  function openTenant(tenant) {
    setSelectedTenant(tenant)
    setEmail('')
    setFormResult('')
  }

  function closeDialog() {
    setSelectedTenant(null)
    setEmail('')
    setFormResult('')
    setSubmitting(false)
  }

  async function handleSubmit(event) {
    event.preventDefault()
    setFormResult('')
    setSubmitting(true)
    try {
      const response = await fetch(
        `${BACKEND_API_BASE_URL}/user-service/platform/tenants/${encodeURIComponent(selectedTenant.slug)}/members`,
        {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          credentials: 'include',
          body: JSON.stringify({ email }),
        },
      )
      if (response.status === 201) {
        closeDialog()
        return
      }
      const code = await readCode(response)
      setFormResult(addFailureMessage(response.status, code))
    } catch {
      setFormResult('가입자를 추가하지 못했습니다.')
    } finally {
      setSubmitting(false)
    }
  }

  useEffect(() => {
    document.title = title
  }, [title])

  useEffect(() => {
    let cancelled = false
    async function load() {
      setLoading(true)
      setLoadError('')
      try {
        const response = await fetch(`${BACKEND_API_BASE_URL}/user-service/platform/tenants`, {
          credentials: 'include',
        })
        if (!response.ok) {
          if (!cancelled) setLoadError('테넌트 목록을 불러오지 못했습니다.')
          return
        }
        const body = await response.json()
        if (!cancelled) setTenants(Array.isArray(body) ? body : [])
      } catch {
        if (!cancelled) setLoadError('테넌트 목록을 불러오지 못했습니다.')
      } finally {
        if (!cancelled) setLoading(false)
      }
    }
    load()
    return () => {
      cancelled = true
    }
  }, [])

  useEffect(() => {
    if (!selectedTenant) return undefined
    function closeOnEscape(event) {
      if (event.key === 'Escape') closeDialog()
    }
    document.addEventListener('keydown', closeOnEscape)
    return () => document.removeEventListener('keydown', closeOnEscape)
  }, [selectedTenant])

  return (
    <AdminScreen sections={sections}>
      <div className="mb-4">
        <h1 className="text-base font-bold text-ink">{title}</h1>
      </div>
      {loading && <p className="mt-4 text-[13px] text-tool">불러오는 중</p>}
      {loadError !== '' && <p className="mt-4 text-[13px] text-ink">{loadError}</p>}
      {!loading && loadError === '' && tenants.length === 0 && (
        <p className="mt-4 text-[13px] text-tool">등록된 테넌트가 없습니다.</p>
      )}
      {!loading && loadError === '' && tenants.length > 0 && (
        <div className="mt-4 overflow-x-auto rounded-lg border border-line bg-white">
          <table className="w-full min-w-[40rem] text-left text-[13px]">
            <thead className="border-b border-line bg-label text-tool">
              <tr>
                <th className="px-4 py-2 font-medium">이름</th>
                <th className="px-4 py-2 font-medium">주소 이름</th>
                <th className="px-4 py-2 font-medium">상태</th>
                <th className="px-4 py-2 font-medium">만든 날짜</th>
                <th className="px-4 py-2 font-medium">액션</th>
              </tr>
            </thead>
            <tbody>
              {tenants.map((tenant) => (
                <tr key={tenant.slug} className="border-b border-line last:border-b-0">
                  <td className="px-4 py-3">{tenant.name}</td>
                  <td className="px-4 py-3">{tenant.slug}</td>
                  <td className="px-4 py-3">{statusLabel(tenant.status)}</td>
                  <td className="px-4 py-3 whitespace-nowrap">{formatCreatedAt(tenant.createdAt)}</td>
                  <td className="px-4 py-3 whitespace-nowrap">
                    <button
                      type="button"
                      className="rounded-lg bg-brand px-3 py-1.5 text-[13px] font-semibold text-white hover:bg-brand-dark"
                      onClick={() => openTenant(tenant)}
                    >
                      가입자 추가
                    </button>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      {selectedTenant && (
        <div
          className="fixed inset-0 z-40 flex items-center justify-center bg-ink/40 px-4"
          onClick={closeDialog}
        >
          <form
            role="dialog"
            aria-modal="true"
            aria-labelledby="add-member-title"
            className="grid w-full max-w-md gap-4 rounded-lg border border-line bg-label p-5 sm:p-6"
            onClick={(event) => event.stopPropagation()}
            onSubmit={handleSubmit}
          >
            <h2 id="add-member-title" className="text-base font-bold text-ink">{selectedTenant.name} 가입자 추가</h2>
            <label htmlFor="add-member-email" className="grid gap-1.5 text-[13px] font-medium text-ink">
              로그인 이메일
              <input
                id="add-member-email"
                name="add-member-email"
                type="email"
                value={email}
                autoComplete="off"
                autoFocus
                required
                onChange={(event) => setEmail(event.target.value)}
                className="rounded-lg border border-line bg-white px-3 py-2 text-[13px] font-normal text-ink outline-none focus:border-brand focus:ring-2 focus:ring-brand"
              />
            </label>
            {formResult !== '' && <p className="text-[13px] text-ink">{formResult}</p>}
            <div className="flex justify-end gap-2">
              <button
                type="button"
                onClick={closeDialog}
                className="rounded-lg border border-line bg-white px-3 py-1.5 text-[13px] font-semibold text-brand hover:bg-label"
              >
                취소
              </button>
              <button
                type="submit"
                disabled={submitting}
                className="rounded-lg bg-brand px-3 py-1.5 text-[13px] font-semibold text-white hover:bg-brand-dark disabled:opacity-60"
              >
                {submitting ? '추가하는 중' : '추가'}
              </button>
            </div>
          </form>
        </div>
      )}
    </AdminScreen>
  )
}

export default CustomersPage
