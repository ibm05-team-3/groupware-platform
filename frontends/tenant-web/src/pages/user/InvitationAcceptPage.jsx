/**
 * @author 조휘재
 * 작성일: 2026-12-03
 */

import { useEffect, useState } from 'react'
import { Link } from 'react-router'
import '../../assets/auth/google-sign-in.css'
import { logout, refreshSession } from '../../session'
import { GoogleLogo, NaverLogo } from './SocialLogos'
import { socialErrorText } from './socialError'

const BACKEND_API_BASE_URL = import.meta.env.VITE_BACKEND_API_BASE_URL

/** 소셜 로그인 뒤 이 초대 수락 주소로 돌아온다. */
function socialLoginUrl(registrationId, token) {
  const params = new URLSearchParams({
    invitation_token: token,
    return_to: `/invitations/accept?token=${token}`,
  })
  return `${BACKEND_API_BASE_URL}/user-service/user/oauth2/authorization/${registrationId}?${params}`
}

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

/** 수락 응답의 회사 이름. 없으면 빈 문자열이다. */
async function readTenantName(response) {
  const body = await response.json().catch(() => null)
  return typeof body?.name === 'string' ? body.name : ''
}

/** 수락 실패 코드를 화면 문장으로 바꾼다. 이미 소속이면 already 를 돌려준다. */
function acceptMessage(code, status) {
  if (code === 'INVALID_TOKEN' || code === 'INVALID_REQUEST') return '초대 링크가 유효하지 않습니다.'
  if (code === 'EMAIL_MISMATCH') return '로그인한 계정이 초대 메일과 다릅니다.'
  if (code === 'TENANT_SUSPENDED') return '지금은 이 회사에 들어갈 수 없습니다.'
  if (code === 'ALREADY_MEMBER' || status === 409) return 'already'
  if (code === 'HR_UNAVAILABLE' || code === 'EMPLOYEE_LINK_FAILED') return '직원에 계정을 연결하지 못했습니다.'
  if (status === 401) return 'session'
  return '초대 수락에 실패했습니다.'
}

/**
 * 초대 메일 링크의 수락 화면.
 * 계정이 있으면 이 화면에서 로그인하고, 없으면 이 화면에서 비밀번호를 정한다.
 */
function InvitationAcceptPage() {
  const [token] = useState(() => new URLSearchParams(window.location.search).get('token')?.trim() ?? '')
  const [phase, setPhase] = useState(token ? 'loading' : 'invalid')
  const [email, setEmail] = useState('')
  const [mode, setMode] = useState('signup')
  const [password, setPassword] = useState('')
  const [passwordConfirm, setPasswordConfirm] = useState('')
  const socialFailure = socialErrorText(window.location.search)
  const [result, setResult] = useState(socialFailure)
  const [tenantName, setTenantName] = useState('')
  const [submitting, setSubmitting] = useState(false)

  useEffect(() => {
    document.title = phase === 'done' ? '초대 수락 완료' : '초대 수락'
  }, [phase])

  async function acceptInvitation(rawToken, signal) {
    const response = await fetch(`${BACKEND_API_BASE_URL}/user-service/user/invitations/accept`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      credentials: 'include',
      signal,
      body: JSON.stringify({ token: rawToken }),
    })
    if (response.ok) {
      setTenantName(await readTenantName(response))
      setPhase('done')
      refreshSession()
      return 'done'
    }
    const code = await readCode(response)
    const message = acceptMessage(code, response.status)
    if (message === 'already') {
      setPhase('already')
      return 'already'
    }
    if (message !== 'session') setResult(message)
    return message
  }

  useEffect(() => {
    if (!token) return undefined
    const controller = new AbortController()

    async function load() {
      try {
        const emailResponse = await fetch(
          `${BACKEND_API_BASE_URL}/user-service/user/invitations/signup?token=${encodeURIComponent(token)}`,
          { signal: controller.signal },
        )
        if (!emailResponse.ok) {
          setPhase('invalid')
          return
        }
        const emailBody = await emailResponse.json().catch(() => null)
        const invitedEmail = typeof emailBody?.email === 'string' ? emailBody.email : ''
        if (!invitedEmail) {
          setPhase('invalid')
          return
        }
        setEmail(invitedEmail)
        setMode(emailBody?.registered === true ? 'login' : 'signup')
        const sessionResponse = await fetch(`${BACKEND_API_BASE_URL}/user-service/user/session`, {
          credentials: 'include',
          signal: controller.signal,
        })
        if (sessionResponse.ok) {
          const session = await sessionResponse.json().catch(() => null)
          if (session?.authenticated === true) {
            const accepted = await acceptInvitation(token, controller.signal)
            if (accepted === 'done' || accepted === 'already') return
            if (accepted === '로그인한 계정이 초대 메일과 다릅니다.') {
              try {
                await logout()
              } catch {
                if (!controller.signal.aborted) setPhase('error')
                return
              }
              if (controller.signal.aborted) return
              setResult(socialFailure || accepted)
              setPhase('form')
              return
            }
            if (accepted !== 'session') {
              setPhase('error')
              return
            }
          }
        }
        setPhase('form')
      } catch (error) {
        if (error instanceof DOMException && error.name === 'AbortError') return
        setPhase('invalid')
      }
    }

    load()
    return () => controller.abort()
  }, [token])

  async function handleSubmit(event) {
    event.preventDefault()
    setResult('')
    if (mode === 'signup' && password !== passwordConfirm) {
      setResult('비밀번호가 일치하지 않습니다.')
      return
    }
    setSubmitting(true)
    try {
      if (mode === 'signup') {
        const response = await fetch(`${BACKEND_API_BASE_URL}/user-service/user/invitations/signup`, {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          credentials: 'include',
          body: JSON.stringify({ token, password }),
        })
        if (response.status === 409) {
          setMode('login')
          setPassword('')
          setPasswordConfirm('')
          setResult('이미 가입된 이메일입니다. 비밀번호로 로그인해 주세요.')
          return
        }
        const code = await readCode(response)
        if (response.status !== 201) {
          setResult(code === 'INVALID_TOKEN' ? '초대 링크가 유효하지 않습니다.' : '계정 만들기에 실패했습니다.')
          if (code === 'INVALID_TOKEN') setPhase('invalid')
          return
        }
      } else {
        const response = await fetch(`${BACKEND_API_BASE_URL}/user-service/user/login`, {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          credentials: 'include',
          body: JSON.stringify({ email, password }),
        })
        if (!response.ok) {
          setResult('이메일 또는 비밀번호가 올바르지 않습니다.')
          return
        }
      }
      const accepted = await acceptInvitation(token)
      if (accepted === 'done' || accepted === 'already') return
      if (accepted === 'session') setResult('로그인 뒤에 초대를 수락할 수 있습니다.')
    } catch {
      setResult('초대 수락에 실패했습니다.')
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <main className="flex min-h-dvh items-center justify-center bg-white px-4 py-8 text-ink sm:px-8">
      <div className="grid w-full max-w-md gap-6">
        <Link to="/" className="font-logo text-center text-2xl font-bold tracking-wide text-brand no-underline focus-visible:outline-2 focus-visible:outline-offset-4 focus-visible:outline-brand sm:text-3xl">
          GROUPWARE
        </Link>
        {phase === 'loading' && (
          <p className="text-center text-sm text-tool sm:text-base">초대를 확인하고 있습니다.</p>
        )}
        {phase === 'invalid' && (
          <div className="grid w-full gap-4 rounded-lg border border-line bg-label p-6 shadow-sm sm:gap-5 sm:p-8">
            <h2 className="text-xl font-semibold text-brand sm:text-2xl">초대를 열 수 없습니다</h2>
            <p className="text-sm text-ink sm:text-base">초대 링크가 유효하지 않습니다.</p>
          </div>
        )}
        {phase === 'done' && (
          <div className="grid w-full gap-4 rounded-lg border border-line bg-label p-6 shadow-sm sm:gap-5 sm:p-8">
            <h2 className="text-xl font-semibold text-brand sm:text-2xl">초대를 수락했습니다</h2>
            <p className="text-sm text-ink sm:text-base">
              {tenantName ? `${tenantName} 소속이 되었습니다.` : '회사 소속이 되었습니다.'}
            </p>
            <Link
              to="/tenants"
              className="rounded-lg bg-brand px-4 py-3 text-center text-sm font-semibold text-white no-underline hover:bg-brand-dark focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-brand sm:text-base"
            >
              테넌트 선택
            </Link>
          </div>
        )}
        {phase === 'already' && (
          <div className="grid w-full gap-4 rounded-lg border border-line bg-label p-6 shadow-sm sm:gap-5 sm:p-8">
            <h2 className="text-xl font-semibold text-brand sm:text-2xl">이미 소속입니다</h2>
            <p className="text-sm text-ink sm:text-base">이 회사 소속이 이미 있습니다.</p>
            <Link
              to="/tenants"
              className="rounded-lg bg-brand px-4 py-3 text-center text-sm font-semibold text-white no-underline hover:bg-brand-dark focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-brand sm:text-base"
            >
              테넌트 선택
            </Link>
          </div>
        )}
        {phase === 'error' && (
          <div className="grid w-full gap-4 rounded-lg border border-line bg-label p-6 shadow-sm sm:gap-5 sm:p-8">
            <h2 className="text-xl font-semibold text-brand sm:text-2xl">초대를 수락할 수 없습니다</h2>
            <p className="text-sm text-ink sm:text-base">{result || '초대 수락에 실패했습니다.'}</p>
          </div>
        )}
        {phase === 'form' && (
          <form onSubmit={handleSubmit} className="grid w-full gap-4 rounded-lg border border-line bg-label p-6 shadow-sm sm:gap-5 sm:p-8">
            <h2 className="text-xl font-semibold text-brand sm:text-2xl">{mode === 'signup' ? '비밀번호 설정' : '로그인'}</h2>
            <p className="text-sm text-ink sm:text-base">{email}</p>
            <label htmlFor="password" className="grid gap-1.5 text-sm font-medium text-ink sm:text-base">
              비밀번호
              <input
                id="password"
                name="password"
                type="password"
                value={password}
                autoComplete={mode === 'signup' ? 'new-password' : 'current-password'}
                required
                onChange={(event) => setPassword(event.target.value)}
                className="rounded-lg border border-line bg-white px-3 py-2.5 text-base font-normal outline-none focus:border-brand focus:ring-2 focus:ring-brand sm:px-4 sm:py-3"
              />
            </label>
            {mode === 'signup' && (
              <label htmlFor="passwordConfirm" className="grid gap-1.5 text-sm font-medium text-ink sm:text-base">
                비밀번호 확인
                <input
                  id="passwordConfirm"
                  name="passwordConfirm"
                  type="password"
                  value={passwordConfirm}
                  autoComplete="new-password"
                  required
                  onChange={(event) => setPasswordConfirm(event.target.value)}
                  className="rounded-lg border border-line bg-white px-3 py-2.5 text-base font-normal outline-none focus:border-brand focus:ring-2 focus:ring-brand sm:px-4 sm:py-3"
                />
              </label>
            )}
            <button
              type="submit"
              disabled={submitting}
              className="rounded-lg bg-brand px-4 py-3 text-sm font-semibold text-white hover:bg-brand-dark disabled:opacity-60 sm:text-base"
            >
              {submitting ? '처리 중' : mode === 'signup' ? '가입하고 수락' : '로그인하고 수락'}
            </button>
            <div className="flex items-center gap-3">
              <span className="h-px flex-1 bg-line" />
              <span className="text-sm text-tool">또는</span>
              <span className="h-px flex-1 bg-line" />
            </div>
            <a
              className="gsi-material-button block no-underline"
              style={{ width: '100%', maxWidth: 'none' }}
              href={socialLoginUrl('google', token)}
            >
              <span className="gsi-material-button-content-wrapper">
                <GoogleLogo />
                <span className="gsi-material-button-contents">{mode === 'signup' ? 'Google로 가입' : 'Google로 로그인'}</span>
              </span>
            </a>
            <a
              className="relative flex h-10 w-full items-center justify-center rounded-md no-underline"
              style={{ backgroundColor: '#03A94D' }}
              href={socialLoginUrl('naver', token)}
            >
              <span className="absolute left-1 flex">
                <NaverLogo />
              </span>
              <span className="text-sm font-medium text-white">{mode === 'signup' ? '네이버로 가입' : '네이버 로그인'}</span>
            </a>
            {result !== '' && (
              <div className="min-w-0 rounded-lg border border-line bg-white p-3 text-sm">
                <p>{result}</p>
              </div>
            )}
          </form>
        )}
      </div>
    </main>
  )
}

export default InvitationAcceptPage
