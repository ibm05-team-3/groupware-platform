import type { GridApi } from 'ag-grid-community'
import { useCallback, useEffect, useState } from 'react'
import type { BatchSaveRequest } from '../api/types'

/**
 * 그리드 행 상태 (화면의 '상태' 컬럼)
 *  C = 행추가로 새로 만든 행, U = 기존 행을 수정, D = 행삭제 표시(저장 시 삭제)
 */
export type RowState = 'C' | 'U' | 'D'

export type EditRow<T> = T & { _key: string; _state?: RowState }

let keySeq = 0
const nextKey = () => `new-${++keySeq}`

/** 저장 안 한 변경이 있는 그리드 (화면을 떠나면 빠진다) */
const dirtyGrids = new Set<symbol>()
/** 지금 화면에 저장 안 한 그리드 변경이 있는지 (헤더 새로고침 버튼이 확인창에 씀) */
export const hasUnsavedGrid = () => dirtyGrids.size > 0

/**
 * 편집 그리드의 행 목록 + 변경 추적.
 * AG Grid 는 셀을 고치면 행 객체를 직접 바꾸므로, 변경 이벤트에서 상태만 'U' 로 표시하고
 * [저장] 때 상태가 있는 행만 골라 일괄저장 요청(BatchSaveRequest)으로 만든다.
 */
export function useEditableRows<T extends { id?: number | null }>() {
  const [rows, setRows] = useState<EditRow<T>[]>([])

  /** 서버에서 읽은 목록으로 교체 (변경 표시 초기화) */
  const load = useCallback((items: T[]) => {
    setRows(items.map((item) => ({ ...item, _key: `id-${item.id}`, _state: undefined }) as EditRow<T>))
  }, [])

  /** 행추가: 맨 아래에 새 행 */
  /** 새 행. atTop: 최신순 목록(예: 조직도)은 맨 위에 넣는다 */
  const add = useCallback((defaults: Partial<T>, atTop = false) => {
    const row = { ...defaults, id: null, _key: nextKey(), _state: 'C' } as unknown as EditRow<T>
    setRows((prev) => (atTop ? [row, ...prev] : [...prev, row]))
    return row
  }, [])

  /** 셀 값이 바뀐 행 → 수정 표시 (새 행·삭제 표시 행은 그대로) */
  const markChanged = useCallback((row: EditRow<T>) => {
    if (!row._state) row._state = 'U'
    setRows((prev) => [...prev])
  }, [])

  /** 행삭제: 새 행은 바로 빼고, 기존 행은 삭제 표시를 켰다 껐다 */
  const removeRows = useCallback((targets: EditRow<T>[]) => {
    const keys = new Set(targets.map((t) => t._key))
    // 행 객체를 직접 고치지 않고 새 객체로 바꾼다: 개발 모드(StrictMode)는 이 함수를 두 번 실행하는데,
    // 직접 고치면 켰다→껐다가 되어 아무 변화가 없다. 새 객체여야 그리드도 바뀐 행으로 보고 다시 그린다
    setRows((prev) =>
      prev
        .filter((r) => !(keys.has(r._key) && r._state === 'C'))
        .map((r) => (keys.has(r._key) ? { ...r, _state: r._state === 'D' ? undefined : 'D' } : r)),
    )
  }, [])

  const changed = rows.some((r) => r._state) // 이번 렌더 기준 (아래 저장 안 한 그리드 등록용)
  const [gridId] = useState(() => Symbol())
  useEffect(() => {
    if (!changed) return
    dirtyGrids.add(gridId)
    return () => void dirtyGrids.delete(gridId)
  }, [gridId, changed])

  /** 일괄저장 요청 만들기. 화면 전용 필드(_key, _state)는 빼고, 빈 문자열은 null 로 */
  const toBatch = useCallback(
    (pick?: (row: EditRow<T>) => Record<string, unknown>): BatchSaveRequest<Record<string, unknown>> => ({
      rows: rows.filter((r) => r._state === 'C' || r._state === 'U').map((r) => clean(pick ? pick(r) : r)),
      deletedIds: rows.filter((r) => r._state === 'D' && r.id != null).map((r) => r.id as number),
    }),
    [rows],
  )

  return {
    rows, setRows, load, add, markChanged, removeRows, toBatch,
    /**
     * 저장 안 한 변경이 있는지. 읽을 때마다 행을 다시 본다: 셀 편집 중 [저장]을 누르면 stopEditing() 으로 막 끝난 편집은
     * markChanged 가 행 객체에만 바로 표시하고 화면은 아직 다시 그려지기 전이라, 렌더 때 계산한 값이면 '변경 없음' 이 된다
     */
    get hasChanges() {
      return rows.some((r) => r._state)
    },
  }
}

export function clean(row: Record<string, unknown>): Record<string, unknown> {
  const result: Record<string, unknown> = {}
  for (const [key, value] of Object.entries(row)) {
    if (key.startsWith('_')) continue
    result[key] = value === '' ? null : value
  }
  return result
}

/** 저장하지 않은 변경이 있을 때 다른 데이터로 넘어가기 전 확인 */
export function confirmDiscard(hasChanges: boolean): boolean {
  return !hasChanges || window.confirm('저장하지 않은 변경 내용이 있습니다. 무시하고 진행할까요?')
}

/**
 * [저장] 전에 셀 편집을 끝내고, 그 편집이 '수정' 으로 표시될 때까지 기다린다.
 * AG Grid 는 편집한 값은 바로 행에 넣지만 cellValueChanged(→ markChanged)는 조금 뒤에 보내서,
 * 바로 hasChanges 를 보면 셀 편집 중 [저장]이 '변경된 내용이 없습니다' 가 된다
 */
export async function finishEditing(...apis: (GridApi | null | undefined)[]) {
  apis.forEach((api) => api?.stopEditing())
  await new Promise((resolve) => setTimeout(resolve))
}
