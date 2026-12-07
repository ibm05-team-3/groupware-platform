/**
 * @author 조휘재
 * 작성일: 2026-12-04
 */

import { useEffect, useState } from 'react'
import { useNavigate, useSearchParams } from 'react-router'
import '../../assets/auth/google-sign-in.css'
import { refreshSession, useSession } from '../../session'
import { GoogleLogo, NaverLogo } from './SocialLogos'
import { socialErrorText } from './socialError'

const BACKEND_API_BASE_URL = import.meta.env.VITE_BACKEND_API_BASE_URL

/** 지금 계정에 소셜 로그인을 붙이는 주소. 끝나면 계정 설정으로 돌아온다. */
function socialLinkUrl(registrationId) {
  const params = new URLSearchParams({
    account_link: '1',
    return_to: `/my/settings?linked=${registrationId}`,
  })
  return `${BACKEND_API_BASE_URL}/user-service/user/oauth2/authorization/${registrationId}?${params}`
}

/** 주소에 실린 연결 결과. 실패가 있으면 그 문장이고, 성공이면 제공자 문장이다. */
function linkNotice(search) {
  const failure = socialErrorText(search)
  if (failure) return failure
  const params = search instanceof URLSearchParams ? search : new URLSearchParams(search ?? '')
  const linked = params.get('linked')
  if (linked === 'google') return 'Google 계정을 연결했습니다.'
  if (linked === 'naver') return '네이버 계정을 연결했습니다.'
  return ''
}

/** 응답 JSON. 본문이 없거나 형식이 아니면 null. */
async function readJson(response) {
  const text = await response.text()
  if (!text) return null
  try {
    return JSON.parse(text)
  } catch {
    return null
  }
}

/** 응답 본문의 code. 본문이 없거나 JSON 이 아니면 빈 문자열. */
function codeOf(body) {
  return typeof body?.code === 'string' ? body.code : ''
}

/** 계정 설정의 입력 칸. */
function Field({ id, label, type, value, onChange, autoComplete }) {
  return (
    <label htmlFor={id} className="grid gap-1.5 text-sm font-medium text-ink">
      {label}
      <input
        id={id}
        name={id}
        type={type}
        value={value}
        autoComplete={autoComplete}
        required
        spellCheck={type === 'text' ? false : undefined}
        onChange={onChange}
        className="rounded-lg border border-line bg-white px-3 py-2.5 text-base font-normal outline-none focus:border-brand focus:ring-2 focus:ring-brand"
      />
    </label>
  )
}

/** 안내 문구. */
function Notice({ children }) {
  if (!children) return null
  return <p className="min-w-0 rounded-lg border border-line bg-white p-3 text-sm break-all">{children}</p>
}

/** 확인 메일 오류를 안내 문구로 바꾼다. */
function emailSendError(code) {
  if (code === 'INVALID_REQUEST') return '이메일 주소를 확인해 주세요.'
  if (code === 'SAME_EMAIL') return '지금 이메일과 같습니다.'
  if (code === 'EMAIL_TAKEN') return '이미 사용 중인 이메일입니다.'
  if (code === 'MAIL_DISABLED') return '지금은 확인 메일을 보낼 수 없습니다.'
  if (code === 'MAIL_SEND_FAILED') return '확인 메일을 보내지 못했습니다. 잠시 후 다시 시도해 주세요.'
  if (code === 'TOO_MANY_REQUESTS') return '요청이 많습니다. 잠시 후 다시 시도해 주세요.'
  return '확인 메일을 보내지 못했습니다.'
}

/** 확인 코드 오류를 안내 문구로 바꾼다. */
function emailConfirmError(code) {
  if (code === 'INVALID_TOKEN') return '코드가 맞지 않거나 만료되었습니다.'
  if (code === 'TOO_MANY_ATTEMPTS') return '확인 횟수를 넘겼습니다. 확인 메일을 다시 보내 주세요.'
  if (code === 'EMAIL_TAKEN') return '이미 사용 중인 이메일입니다.'
  if (code === 'SAME_EMAIL') return '지금 이메일과 같습니다.'
  if (code === 'INVALID_REQUEST') return '이메일 주소를 확인해 주세요.'
  return '이메일을 바꾸지 못했습니다.'
}

/** 구글 로그인 버튼. 누르는 동작은 오른쪽 연동·해제 버튼이 맡는다. */
function GoogleLoginButton() {
  return (
    <div className="gsi-material-button block" style={{ width: '100%', maxWidth: 'none', cursor: 'default' }}>
      <span className="gsi-material-button-content-wrapper">
        <GoogleLogo />
        <span className="gsi-material-button-contents">Google로 로그인</span>
      </span>
    </div>
  )
}

/** 네이버 로그인 버튼. 녹색 #03A94D, 흰 글자, 로고는 왼쪽 20px. */
function NaverLoginButton() {
  return (
    <div
      className="flex h-10 w-full items-center rounded-md text-white"
      style={{ backgroundColor: '#03A94D' }}
    >
      <span className="flex shrink-0 pl-5">
        <NaverLogo />
      </span>
      <span className="flex flex-1 justify-center pr-5 text-sm font-medium whitespace-nowrap">네이버 로그인</span>
    </div>
  )
}

/** 소셜 제공자 한 줄. 로그인 버튼은 왼쪽, 연동 또는 해제는 오른쪽. */
function SocialLoginRow({ name, linked, busy, unlinkDisabled, href, onUnlink, brand }) {
  const actionClass =
    'inline-flex h-10 shrink-0 items-center justify-center rounded-lg px-3 text-sm font-semibold no-underline disabled:opacity-60'
  return (
    <div className="flex items-center gap-2">
      <div className="min-w-0 flex-1">{brand}</div>
      {linked ? (
        <button
          type="button"
          aria-label={`${name} 해제`}
          disabled={busy || unlinkDisabled}
          onClick={onUnlink}
          className={`${actionClass} border border-line bg-white text-ink hover:bg-label`}
        >
          {busy ? '해제 중' : '해제'}
        </button>
      ) : (
        <a aria-label={`${name} 연동`} href={href} className={`${actionClass} bg-brand text-white hover:bg-brand-dark`}>
          연동
        </a>
      )}
    </div>
  )
}

/** 소셜 연결 해제 오류를 안내 문구로 바꾼다. */
function unlinkError(code) {
  if (code === 'LAST_LOGIN') return '마지막 로그인 방법은 해제할 수 없습니다.'
  if (code === 'NOT_LINKED') return '연결되어 있지 않습니다.'
  return '소셜 연결을 해제하지 못했습니다.'
}

/** 비밀번호 재설정 메일 오류를 안내 문구로 바꾼다. */
function passwordError(code) {
  if (code === 'MAIL_DISABLED') return '지금은 재설정 메일을 보낼 수 없습니다.'
  if (code === 'MAIL_SEND_FAILED') return '메일을 보내지 못했습니다. 잠시 후 다시 시도해 주세요.'
  if (code === 'TOO_MANY_REQUESTS') return '요청이 많습니다. 잠시 후 다시 시도해 주세요.'
  if (code === 'INVALID_REQUEST') return '이메일이 없어 비밀번호를 재설정할 수 없습니다.'
  return '비밀번호 재설정에 실패했습니다.'
}

/** 로그인 회원의 계정 설정. 이메일 변경, 이메일이 있을 때의 비밀번호 재설정, 소셜 연동, 탈퇴. */
function AccountSettingsPage() {
  const navigate = useNavigate()
  const session = useSession()
  const [searchParams, setSearchParams] = useSearchParams()
  const [email, setEmail] = useState(null)
  const [hasPassword, setHasPassword] = useState(false)
  const [google, setGoogle] = useState(false)
  const [naver, setNaver] = useState(false)
  const [loadError, setLoadError] = useState('')
  const [nextEmail, setNextEmail] = useState('')
  const [codeEmail, setCodeEmail] = useState('')
  const [code, setCode] = useState('')
  const [emailNotice, setEmailNotice] = useState('')
  const [sendingCode, setSendingCode] = useState(false)
  const [confirmingEmail, setConfirmingEmail] = useState(false)
  const [passwordNotice, setPasswordNotice] = useState('')
  const [socialNotice, setSocialNotice] = useState(() => linkNotice(window.location.search))
  const [unlinking, setUnlinking] = useState('')
  const [sendingReset, setSendingReset] = useState(false)
  const [confirming, setConfirming] = useState(false)
  const [submitting, setSubmitting] = useState(false)
  const [result, setResult] = useState('')

  useEffect(() => {
    document.title = '계정 설정'
  }, [])

  useEffect(() => {
    if (!searchParams.has('social_error') && !searchParams.has('linked')) return
    const next = new URLSearchParams(searchParams)
    next.delete('social_error')
    next.delete('linked')
    setSearchParams(next, { replace: true })
  }, [searchParams, setSearchParams])

  useEffect(() => {
    if (session.status === 'ready' && !session.authenticated) {
      navigate('/login', { replace: true })
    }
  }, [session, navigate])

  useEffect(() => {
    if (session.status !== 'ready' || !session.authenticated) return undefined
    const controller = new AbortController()

    async function load() {
      try {
        const response = await fetch(`${BACKEND_API_BASE_URL}/user-service/user/account`, {
          credentials: 'include',
          signal: controller.signal,
        })
        if (response.status === 401) {
          navigate('/login', { replace: true })
          return
        }
        if (!response.ok) {
          setLoadError('계정을 불러오지 못했습니다.')
          return
        }
        const body = await readJson(response)
        setEmail(typeof body?.email === 'string' ? body.email.trim() : '')
        setHasPassword(body?.hasPassword === true)
        setGoogle(body?.google === true)
        setNaver(body?.naver === true)
      } catch (error) {
        if (error instanceof DOMException && error.name === 'AbortError') return
        setLoadError('계정을 불러오지 못했습니다.')
      }
    }

    load()
    return () => controller.abort()
  }, [session, navigate])

  async function sendCode(event) {
    event.preventDefault()
    setEmailNotice('')
    setSendingCode(true)
    const address = nextEmail.trim()
    try {
      const response = await fetch(`${BACKEND_API_BASE_URL}/user-service/user/account/email/verification`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        credentials: 'include',
        body: JSON.stringify({ email: address }),
      })
      if (response.status === 401) {
        navigate('/login', { replace: true })
        return
      }
      if (response.status === 204) {
        setCodeEmail(address)
        setCode('')
        setEmailNotice(`${address}로 확인 메일을 보냈습니다. 코드는 10분 동안만 쓸 수 있습니다.`)
        return
      }
      setEmailNotice(emailSendError(codeOf(await readJson(response))))
    } catch {
      setEmailNotice('확인 메일을 보내지 못했습니다.')
    } finally {
      setSendingCode(false)
    }
  }

  async function confirmEmail(event) {
    event.preventDefault()
    setEmailNotice('')
    setConfirmingEmail(true)
    try {
      const response = await fetch(`${BACKEND_API_BASE_URL}/user-service/user/account/email`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        credentials: 'include',
        body: JSON.stringify({ email: codeEmail, code: code.trim() }),
      })
      if (response.status === 401) {
        navigate('/login', { replace: true })
        return
      }
      if (response.status === 204) {
        setEmail(codeEmail)
        setNextEmail('')
        setCode('')
        setCodeEmail('')
        setEmailNotice('이메일을 바꿨습니다.')
        return
      }
      setEmailNotice(emailConfirmError(codeOf(await readJson(response))))
    } catch {
      setEmailNotice('이메일을 바꾸지 못했습니다.')
    } finally {
      setConfirmingEmail(false)
    }
  }

  async function sendPasswordReset() {
    setPasswordNotice('')
    setSendingReset(true)
    try {
      const response = await fetch(`${BACKEND_API_BASE_URL}/user-service/user/account/password-reset`, {
        method: 'POST',
        credentials: 'include',
      })
      if (response.status === 401) {
        navigate('/login', { replace: true })
        return
      }
      if (response.status === 204) {
        setPasswordNotice(
          `${email}로 재설정 메일을 보냈습니다. 메일이 보이지 않으면 스팸함도 확인해 주세요. 링크는 30분 동안만 사용할 수 있습니다. 비밀번호를 바꾸면 로그아웃됩니다.`,
        )
        return
      }
      setPasswordNotice(passwordError(codeOf(await readJson(response))))
    } catch {
      setPasswordNotice('비밀번호 재설정에 실패했습니다.')
    } finally {
      setSendingReset(false)
    }
  }

  async function unlink(provider) {
    setSocialNotice('')
    setUnlinking(provider)
    try {
      const response = await fetch(`${BACKEND_API_BASE_URL}/user-service/user/account/social/${provider}`, {
        method: 'DELETE',
        credentials: 'include',
      })
      if (response.status === 401) {
        navigate('/login', { replace: true })
        return
      }
      if (response.status === 204) {
        if (provider === 'google') setGoogle(false)
        if (provider === 'naver') setNaver(false)
        setSocialNotice(provider === 'google' ? 'Google 연결을 해제했습니다.' : '네이버 연결을 해제했습니다.')
        return
      }
      setSocialNotice(unlinkError(codeOf(await readJson(response))))
    } catch {
      setSocialNotice('소셜 연결을 해제하지 못했습니다.')
    } finally {
      setUnlinking('')
    }
  }

  async function withdraw() {
    setResult('')
    setSubmitting(true)
    try {
      const response = await fetch(`${BACKEND_API_BASE_URL}/user-service/user/account/withdraw`, {
        method: 'POST',
        credentials: 'include',
      })
      if (response.status === 204) {
        refreshSession({ signedOut: true })
        navigate('/', { replace: true })
        return
      }
      if (response.status === 401) {
        navigate('/login', { replace: true })
        return
      }
      setResult('회원 탈퇴에 실패했습니다.')
    } catch {
      setResult('회원 탈퇴에 실패했습니다.')
    } finally {
      setSubmitting(false)
    }
  }

  if (session.status !== 'ready' || !session.authenticated) return null

  const emailBusy = sendingCode || confirmingEmail

  return (
    <article className="px-4 py-6 sm:px-8 sm:py-8 md:px-12 md:py-10">
      <div className="mx-auto grid w-full max-w-md gap-4">
        <h1 className="text-2xl font-semibold text-brand sm:text-3xl">계정 설정</h1>
        <section className="grid gap-4 rounded-lg border border-line bg-label p-6 shadow-sm sm:p-8">
          <h2 className="text-lg font-semibold text-ink">이메일</h2>
          {email === null && loadError === '' ? (
            <p className="text-sm leading-6 text-tool">계정을 불러오는 중</p>
          ) : email === null ? (
            <Notice>{loadError}</Notice>
          ) : (
            <>
              <p className="min-w-0 text-sm leading-6 break-all text-ink">
                {email ? email : '등록된 이메일이 없습니다.'}
              </p>
              {loadError === '' && (
                <>
                  <form onSubmit={sendCode} className="grid gap-3">
                    <Field
                      id="next-email"
                      label="새 이메일"
                      type="email"
                      autoComplete="email"
                      value={nextEmail}
                      onChange={(event) => setNextEmail(event.target.value)}
                    />
                    <button
                      type="submit"
                      disabled={emailBusy}
                      className="rounded-lg bg-brand px-4 py-3 text-sm font-semibold text-white hover:bg-brand-dark disabled:opacity-60"
                    >
                      {sendingCode ? '보내는 중' : '확인 메일 보내기'}
                    </button>
                  </form>
                  {codeEmail !== '' && (
                    <form onSubmit={confirmEmail} className="grid gap-3">
                      <p className="min-w-0 text-sm leading-6 break-all text-tool">
                        {codeEmail}로 받은 확인 코드를 입력해 주세요.
                      </p>
                      <Field
                        id="email-code"
                        label="확인 코드"
                        type="text"
                        autoComplete="one-time-code"
                        value={code}
                        onChange={(event) => setCode(event.target.value)}
                      />
                      <button
                        type="submit"
                        disabled={emailBusy}
                        className="rounded-lg bg-brand px-4 py-3 text-sm font-semibold text-white hover:bg-brand-dark disabled:opacity-60"
                      >
                        {confirmingEmail ? '변경 중' : '이메일 변경'}
                      </button>
                    </form>
                  )}
                </>
              )}
              <Notice>{loadError || emailNotice}</Notice>
            </>
          )}
        </section>
        {email ? (
          <section className="grid gap-4 rounded-lg border border-line bg-label p-6 shadow-sm sm:p-8">
            <h2 className="text-lg font-semibold text-ink">비밀번호 재설정</h2>
            <p className="text-sm leading-6 text-tool">
              등록된 이메일로 재설정 링크를 보냅니다. 새 비밀번호를 정하면 로그아웃됩니다.
            </p>
            <button
              type="button"
              disabled={sendingReset}
              onClick={sendPasswordReset}
              className="rounded-lg bg-brand px-4 py-3 text-sm font-semibold text-white hover:bg-brand-dark disabled:opacity-60"
            >
              {sendingReset ? '보내는 중' : '재설정 메일 보내기'}
            </button>
            <Notice>{passwordNotice}</Notice>
          </section>
        ) : null}
        {email !== null && (
          <section className="grid gap-4 rounded-lg border border-line bg-label p-6 shadow-sm sm:p-8">
            <h2 className="text-lg font-semibold text-ink">소셜 로그인</h2>
            <p className="text-sm leading-6 text-tool">
              Google 또는 네이버 계정을 이 로그인에 연결하거나 해제합니다.
            </p>
            <SocialLoginRow
              name="Google"
              linked={google}
              busy={unlinking === 'google'}
              unlinkDisabled={unlinking !== '' || (!hasPassword && !naver)}
              href={socialLinkUrl('google')}
              onUnlink={() => unlink('google')}
              brand={<GoogleLoginButton />}
            />
            <SocialLoginRow
              name="네이버"
              linked={naver}
              busy={unlinking === 'naver'}
              unlinkDisabled={unlinking !== '' || (!hasPassword && !google)}
              href={socialLinkUrl('naver')}
              onUnlink={() => unlink('naver')}
              brand={<NaverLoginButton />}
            />
            {((google && !naver && !hasPassword) || (naver && !google && !hasPassword)) && (
              <p className="text-sm leading-6 text-tool">
                비밀번호나 다른 소셜 로그인이 없으면 마지막 연결은 해제할 수 없습니다.
              </p>
            )}
            <Notice>{socialNotice}</Notice>
          </section>
        )}
        <section className="grid gap-4 rounded-lg border border-line bg-label p-6 shadow-sm sm:p-8">
          <h2 className="text-lg font-semibold text-ink">회원 탈퇴</h2>
          <p className="text-sm leading-6 text-tool">
            이메일, 비밀번호, Google 또는 네이버 연결을 지우고 로그아웃합니다. 이 계정으로 다시 로그인할 수 없습니다.
          </p>
          {confirming ? (
            <div className="grid gap-2">
              <button
                type="button"
                disabled={submitting}
                onClick={withdraw}
                className="rounded-lg border border-rose-300 bg-rose-50 px-4 py-3 text-sm font-semibold text-rose-700 hover:bg-rose-100 disabled:opacity-60"
              >
                {submitting ? '탈퇴 중' : '회원 탈퇴'}
              </button>
              <button
                type="button"
                disabled={submitting}
                onClick={() => setConfirming(false)}
                className="rounded-lg px-4 py-3 text-sm font-semibold text-brand hover:bg-white disabled:opacity-60"
              >
                취소
              </button>
            </div>
          ) : (
            <button
              type="button"
              onClick={() => {
                setResult('')
                setConfirming(true)
              }}
              className="rounded-lg border border-rose-300 bg-rose-50 px-4 py-3 text-sm font-semibold text-rose-700 hover:bg-rose-100"
            >
              회원 탈퇴
            </button>
          )}
          <Notice>{result}</Notice>
        </section>
      </div>
    </article>
  )
}

export default AccountSettingsPage
