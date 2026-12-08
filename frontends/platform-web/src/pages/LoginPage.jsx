/**
 * @author 조휘재
 * 작성일: 2026-12-07
 */

import { useEffect, useState } from 'react'
import { useLocation, useNavigate } from 'react-router'

const BACKEND_API_BASE_URL = import.meta.env.VITE_BACKEND_API_BASE_URL

/** 로그인 폼의 필수 입력 칸. */
function TextField({ id, label, type, value, onChange, autoComplete }) {
  return (
    <label htmlFor={id} className="grid gap-1.5 text-sm font-medium text-ink sm:text-base">
      {label}
      <input
        id={id}
        name={id}
        type={type}
        value={value}
        autoComplete={autoComplete}
        required
        onChange={onChange}
        className="rounded-lg border border-line bg-white px-3 py-2.5 text-base font-normal outline-none focus:border-brand focus:ring-2 focus:ring-brand sm:px-4 sm:py-3"
      />
    </label>
  )
}

/** 이메일로 로그인한다. 성공하면 시스템 모니터링으로 가고, 관리자 권한이 없으면 안내만 보여 준다. */
function LoginPage() {
  const navigate = useNavigate()
  const location = useLocation()
  const adminRequired = location.state?.adminRequired === true
  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
  const [result, setResult] = useState('')
  const [noPlatform, setNoPlatform] = useState(false)
  const [submitting, setSubmitting] = useState(false)

  useEffect(() => {
    document.title = '로그인'
  }, [])

  async function handleSubmit(event) {
    event.preventDefault()
    setSubmitting(true)
    try {
      const response = await fetch(`${BACKEND_API_BASE_URL}/user-service/platform/login`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        credentials: 'include',
        body: JSON.stringify({ email, password }),
      })
      const body = await response.text()
      if (response.ok) {
        navigate('/monitoring', { replace: true })
        return
      }
      // 본사 역할이 없으면 세션을 열지 않고 빈 401 을 돌려준다.
      if (response.status === 401 && body.trim() === '') {
        setNoPlatform(true)
        setResult('')
        return
      }
      setNoPlatform(false)
      setResult(body ? `${response.status}\n${body}` : String(response.status))
    } catch (error) {
      setResult(error instanceof Error ? error.message : String(error))
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <main className="flex min-h-dvh items-center justify-center bg-white px-4 py-8 text-ink sm:px-8">
      <div className="grid w-full max-w-md gap-6">
        <p className="font-logo text-center text-2xl font-bold tracking-wide text-brand sm:text-3xl">
          GROUPWARE
        </p>
        <form onSubmit={handleSubmit} className="grid w-full gap-4 rounded-lg border border-line bg-label p-6 shadow-sm sm:gap-5 sm:p-8">
          <h2 className="text-xl font-semibold text-brand sm:text-2xl">로그인</h2>
          {(adminRequired || noPlatform) && <p className="text-sm text-ink">관리자 권한이 없습니다.</p>}
          <TextField
            id="email"
            label="이메일"
            type="email"
            autoComplete="email"
            value={email}
            onChange={(event) => setEmail(event.target.value)}
          />
          <TextField
            id="password"
            label="비밀번호"
            type="password"
            autoComplete="current-password"
            value={password}
            onChange={(event) => setPassword(event.target.value)}
          />
          <button
            type="submit"
            disabled={submitting}
            className="mt-1 rounded-lg bg-brand px-4 py-3 text-sm font-semibold text-white hover:bg-brand-dark disabled:opacity-60 sm:text-base"
          >
            {submitting ? '로그인 중' : '로그인'}
          </button>
          {result !== '' && (
            <p className="max-h-[40dvh] min-w-0 overflow-auto whitespace-pre-wrap break-all rounded-lg border border-line bg-white p-3 text-sm">
              {result}
            </p>
          )}
        </form>
      </div>
    </main>
  )
}

export default LoginPage
