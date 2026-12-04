/**
 * @author 조휘재
 * 작성일: 2026-12-04
 */

import { useEffect, useState } from 'react'
import { useNavigate } from 'react-router'
import { refreshSession, useSession } from '../../session'

const BACKEND_API_BASE_URL = import.meta.env.VITE_BACKEND_API_BASE_URL

/** 로그인 회원의 계정 설정. 탈퇴는 한 번 더 확인한 뒤에 처리한다. */
function AccountSettingsPage() {
  const navigate = useNavigate()
  const session = useSession()
  const [confirming, setConfirming] = useState(false)
  const [submitting, setSubmitting] = useState(false)
  const [result, setResult] = useState('')

  useEffect(() => {
    document.title = '계정 설정'
  }, [])

  useEffect(() => {
    if (session.status === 'ready' && !session.authenticated) {
      navigate('/login', { replace: true })
    }
  }, [session, navigate])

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

  return (
    <article className="px-4 py-6 sm:px-8 sm:py-8 md:px-12 md:py-10">
      <div className="mx-auto grid w-full max-w-md gap-4">
        <h1 className="text-2xl font-semibold text-brand sm:text-3xl">계정 설정</h1>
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
          {result !== '' && (
            <p className="min-w-0 rounded-lg border border-line bg-white p-3 text-sm">{result}</p>
          )}
        </section>
      </div>
    </article>
  )
}

export default AccountSettingsPage
