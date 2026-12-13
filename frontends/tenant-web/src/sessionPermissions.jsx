import { createContext, useContext, useEffect, useState } from 'react'

const BACKEND_API_BASE_URL = import.meta.env.VITE_BACKEND_API_BASE_URL

const SessionPermissionsContext = createContext({ ready: false, permissions: [] })

/** 테넌트 세션의 권한 목록. 읽기 전과 실패는 빈 목록이라 권한 메뉴가 먼저 보이지 않는다. */
export function SessionPermissionsProvider({ children }) {
  const [state, setState] = useState({ ready: false, permissions: [] })

  useEffect(() => {
    const controller = new AbortController()

    async function load() {
      try {
        const response = await fetch(`${BACKEND_API_BASE_URL}/user-service/user/permissions`, {
          credentials: 'include',
          signal: controller.signal,
        })
        const body = response.ok ? await response.json().catch(() => null) : null
        setState({
          ready: true,
          permissions: Array.isArray(body?.permissions) ? body.permissions : [],
        })
      } catch (error) {
        if (error instanceof DOMException && error.name === 'AbortError') return
        setState({ ready: true, permissions: [] })
      }
    }

    load()
    return () => controller.abort()
  }, [])

  return <SessionPermissionsContext.Provider value={state}>{children}</SessionPermissionsContext.Provider>
}

export function useSessionPermissions() {
  return useContext(SessionPermissionsContext)
}
