/**
 * 새 대화창에 쓸 부서 목록. 한 번만 읽는다.
 * status: 'loading' | 'ready' | 'unavailable'. 읽지 못했거나 부서가 하나도 없으면 unavailable 이고,
 * 이때 새 대화창은 조직도 대신 직원 검색 목록을 그대로 보여 준다.
 */

import { useEffect, useState } from 'react'
import { listDepartments } from '../pages/approval/employeeApi'

export function useOrgTree() {
  const [state, setState] = useState({ status: 'loading', departments: [] })

  useEffect(() => {
    const controller = new AbortController()
    listDepartments(controller.signal)
      .then((list) => {
        if (Array.isArray(list) && list.length > 0) setState({ status: 'ready', departments: list })
        else setState({ status: 'unavailable', departments: [] })
      })
      .catch(() => {
        if (controller.signal.aborted) return
        setState({ status: 'unavailable', departments: [] })
      })
    return () => controller.abort()
  }, [])

  return state
}
