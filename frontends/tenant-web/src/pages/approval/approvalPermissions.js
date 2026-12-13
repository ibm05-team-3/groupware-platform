/**
 * 전자결재 화면에서 관리자 권한을 보고 메뉴를 가리는 도구.
 * 서버(PermissionChecker)와 같이 정확히 같은 권한이거나 approval:* 이면 통과시킨다.
 * 화면에서 숨기는 것은 노출을 막는 용도이고, 실제 차단은 서버가 한다.
 */

import { useEffect, useState } from 'react'

const BACKEND_API_BASE_URL = import.meta.env.VITE_BACKEND_API_BASE_URL

/** 전체 문서 탭을 여는 권한 (서버 PERM_READ_ALL_DOCUMENTS 와 같다) */
export const PERM_READ_ALL_DOCUMENTS = 'approval:readAllDocuments'
/** 회사 공용 결재선 생성·수정·삭제. 서버 API 권한과 같다. */
export const PERM_CREATE_LINE = 'approval:createLine'
export const PERM_UPDATE_LINE = 'approval:updateLine'
export const PERM_DELETE_LINE = 'approval:deleteLine'
/** 양식 관리 화면. 직원용 조회(listForms, getForm)는 넣지 않는다. */
export const FORM_ADMIN_PERMISSIONS = [
  'approval:listTemplates',
  'approval:importTemplates',
  'approval:createForm',
  'approval:updateForm',
  'approval:changeStatus',
]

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
    canCreateCommonLine: hasApprovalPermission(state.permissions, PERM_CREATE_LINE),
    canUpdateCommonLine: hasApprovalPermission(state.permissions, PERM_UPDATE_LINE),
    canDeleteCommonLine: hasApprovalPermission(state.permissions, PERM_DELETE_LINE),
    canManageForms: FORM_ADMIN_PERMISSIONS.some((permission) => hasApprovalPermission(state.permissions, permission)),
  }
}
