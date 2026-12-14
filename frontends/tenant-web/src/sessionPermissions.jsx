import { createContext, useCallback, useContext, useEffect, useState } from 'react'

const BACKEND_API_BASE_URL = import.meta.env.VITE_BACKEND_API_BASE_URL

const SessionPermissionsContext = createContext({
  ready: false,
  permissions: [],
  reload: async () => {},
})

async function readPermissions(signal) {
  const response = await fetch(`${BACKEND_API_BASE_URL}/user-service/user/permissions`, {
    credentials: 'include',
    signal,
  })
  const body = response.ok ? await response.json().catch(() => null) : null
  return Array.isArray(body?.permissions) ? body.permissions : []
}

/** 테넌트 세션의 권한 목록. 읽기 전과 실패는 빈 목록이라 권한 메뉴가 먼저 보이지 않는다. */
export function SessionPermissionsProvider({ children }) {
  const [state, setState] = useState({ ready: false, permissions: [] })

  const reload = useCallback(async () => {
    try {
      const permissions = await readPermissions()
      setState({ ready: true, permissions })
    } catch {
      // 역할 변경 직후 재조회가 실패하면 지금 메뉴를 유지한다.
    }
  }, [])

  useEffect(() => {
    const controller = new AbortController()
    readPermissions(controller.signal)
      .then((permissions) => setState({ ready: true, permissions }))
      .catch((error) => {
        if (error instanceof DOMException && error.name === 'AbortError') return
        setState({ ready: true, permissions: [] })
      })
    return () => controller.abort()
  }, [])

  return (
    <SessionPermissionsContext.Provider value={{ ...state, reload }}>
      {children}
    </SessionPermissionsContext.Provider>
  )
}

export function useSessionPermissions() {
  return useContext(SessionPermissionsContext)
}
