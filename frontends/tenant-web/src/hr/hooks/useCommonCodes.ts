import { useCallback, useEffect, useMemo, useState } from 'react'
import { showError } from '../api/client'
import { hrApi } from '../api/hrApi'
import type { CommonCode } from '../api/types'
import type { Option } from '../grid/columns'

/**
 * 화면에서 쓰는 공통코드 그룹들을 한 번에 읽는다.
 *  options(group) : 선택 목록. 미사용 코드도 '이름(미사용)' + disabled 로 넣는다 (콤보에서는 숨김)
 *                   → 이미 저장된 값이면 그 항목만 이름이 보이고, 새로 고를 수는 없다 (Select·selectCol 이 숨김)
 *  name(group, code) : 코드 → 이름 (미사용 코드도 이름 표시 — 과거 데이터용)
 */
export function useCommonCodes(groupCodes: string[]) {
  const [codes, setCodes] = useState<CommonCode[]>([])
  const key = groupCodes.join(',')

  useEffect(() => {
    if (!key) return
    hrApi.commonCodes(key.split(','), 'ALL').then(setCodes).catch(showError)
  }, [key])

  const byGroup = useMemo(() => {
    const map = new Map<string, CommonCode[]>()
    for (const code of codes) {
      map.set(code.groupCode, [...(map.get(code.groupCode) ?? []), code])
    }
    return map
  }, [codes])

  const options = useCallback(
    (group: string): Option[] =>
      (byGroup.get(group) ?? []).map((c) =>
        c.useYn ? { value: c.code, label: c.name } : { value: c.code, label: `${c.name}(미사용)`, disabled: true },
      ),
    [byGroup],
  )

  const name = useCallback(
    (group: string, code: string | null | undefined) =>
      code ? ((byGroup.get(group) ?? []).find((c) => c.code === code)?.name ?? code) : '',
    [byGroup],
  )

  return { codes, byGroup, options, name }
}

export const GROUPS = {
  APPOINTMENT_TYPE: 'APPOINTMENT_TYPE',
  WORK_LOCATION: 'WORK_LOCATION',
  RESEARCH_ADMIN: 'RESEARCH_ADMIN',
  EMPLOYMENT_TYPE: 'EMPLOYMENT_TYPE',
  JOB_FAMILY: 'JOB_FAMILY',
  RECRUIT_TYPE: 'RECRUIT_TYPE',
  WORKPLACE: 'WORKPLACE',
  EDUCATION_LEVEL: 'EDUCATION_LEVEL',
  FAMILY_RELATION: 'FAMILY_RELATION',
  DEGREE: 'DEGREE',
  LANGUAGE: 'LANGUAGE',
  WORK_STATUS: 'WORK_STATUS',
} as const
