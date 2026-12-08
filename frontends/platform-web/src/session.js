/**
 * @author 조휘재
 * 작성일: 2026-12-07
 */

import { useEffect, useState } from 'react'

const BACKEND_API_BASE_URL = import.meta.env.VITE_BACKEND_API_BASE_URL

/** 본사 세션이 아니다. authenticated 는 다른 입구의 로그인 세션이 있을 때 true 다. */
const EMPTY_SESSION = { status: 'ready', platform: false, authenticated: false }

/** 현재 브라우저 세션만 끝낸다. 204 가 아니면 상태 코드를 던진다. */
export async function logout() {
  const response = await fetch(`${BACKEND_API_BASE_URL}/user-service/user/logout`, {
    method: 'POST',
    credentials: 'include',
  })
  if (response.status !== 204) {
    throw new Error(String(response.status))
  }
}

/**
 * GET /platform/session. 204 면 본사 세션, 403 이면 다른 로그인, 그 외는 비로그인이다.
 * 요청이 취소되면 상태를 바꾸지 않는다.
 */
export function usePlatformSession() {
  const [session, setSession] = useState({ ...EMPTY_SESSION, status: 'loading' })

  useEffect(() => {
    const controller = new AbortController()

    async function load() {
      try {
        const response = await fetch(`${BACKEND_API_BASE_URL}/user-service/platform/session`, {
          credentials: 'include',
          signal: controller.signal,
        })
        if (response.status === 204) {
          setSession({ status: 'ready', platform: true, authenticated: true })
          return
        }
        if (response.status === 403) {
          setSession({ status: 'ready', platform: false, authenticated: true })
          return
        }
        setSession(EMPTY_SESSION)
      } catch (error) {
        if (error instanceof DOMException && error.name === 'AbortError') return
        setSession(EMPTY_SESSION)
      }
    }

    load()
    return () => controller.abort()
  }, [])

  return session
}
