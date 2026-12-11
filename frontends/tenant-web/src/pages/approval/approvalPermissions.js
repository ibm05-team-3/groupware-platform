/**
 * 전자결재 화면에서 관리자 권한을 보고 메뉴를 가리는 도구.
 * 서버(PermissionChecker)와 같이 정확히 같은 권한이거나 approval:* 이면 통과시킨다.
 * 화면에서 숨기는 것은 노출을 막는 용도이고, 실제 차단은 서버가 한다.
 */

import { useEffect, useState } from 'react'

const BACKEND_API_BASE_URL = import.meta.env.VITE_BACKEND_API_BASE_URL

/** 전체 문서 탭을 여는 권한 (서버 PERM_READ_ALL_DOCUMENTS 와 같다) */
export const PERM_READ_ALL_DOCUMENTS = 'approval:readAllDocuments'
/** 회사 공용 결재선을 만드는 권한 (서버 PERM_MANAGE_COMMON_LINE 과 같다) */
export const PERM_MANAGE_COMMON_LINE = 'approval:manage'
/** 양식 관리 화면을 여는 권한 (양식 생성·수정·상태 전환 API 권한과 같다) */
export const PERM_MANAGE_FORMS = 'approval:manage'

/** 권한 목록이 요구 권한을 갖는지 본다. 목록을 읽지 못했으면 false 다. */
export function hasApprovalPermission(permissions, required) {
  if (!Array.isArray(permissions)) return false
  return permissions.some((granted) => granted === required || granted === 'approval:*')
}

/**
 * 내 권한 목록을 읽어 온다.
 * 읽는 동안(ready=false)과 읽지 못했을 때는 권한이 없는 것으로 본다. 그래서 관리자 전용 항목이 잠깐이라도 보이지 않는다.
 */
export function useApprovalPermissions() {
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

  return {
    ready: state.ready,
    canReadAllDocuments: hasApprovalPermission(state.permissions, PERM_READ_ALL_DOCUMENTS),
    canManageCommonLine: hasApprovalPermission(state.permissions, PERM_MANAGE_COMMON_LINE),
    canManageForms: hasApprovalPermission(state.permissions, PERM_MANAGE_FORMS),
  }
}
