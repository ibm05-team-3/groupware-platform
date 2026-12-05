import type { ColDef } from 'ag-grid-community'
import { useCallback, useEffect, useRef, useState } from 'react'
import { showError } from '../api/client'
import { hrApi } from '../api/hrApi'
import type { EmployeeSummary } from '../api/types'
import DataGrid from '../grid/DataGrid'
import Icon from './Icon'
import { ActionButton, inputClass } from './ui'

const STATUS_LABEL: Record<string, string> = { ACTIVE: '재직', ON_LEAVE: '휴직', RESIGNED: '퇴직' }

const columns: ColDef<EmployeeSummary>[] = [
  { field: 'empNo', headerName: '사번', width: 90, cellStyle: { textAlign: 'center' } },
  { field: 'name', headerName: '성명', width: 90, cellStyle: { textAlign: 'center' } },
  { field: 'departmentName', headerName: '부서', flex: 1 },
  { field: 'positionName', headerName: '직위', width: 80 },
  { field: 'gradeName', headerName: '직급', width: 80 },
  { field: 'status', headerName: '재직상태', width: 80, valueFormatter: (p) => STATUS_LABEL[p.value] ?? '' },
]

/**
 * 사번 팝업. 사번 또는 성명으로 찾고, 더블클릭(또는 [선택])으로 고른다.
 * 퇴직자는 기본으로 제외 (발령·부서장 지정 대상이 아니므로).
 */
export default function EmployeePopup({
  open,
  initialKeyword = '',
  onClose,
  onSelect,
}: {
  open: boolean
  initialKeyword?: string
  onClose: () => void
  onSelect: (employee: EmployeeSummary) => void
}) {
  const [keyword, setKeyword] = useState(initialKeyword)
  const [rows, setRows] = useState<EmployeeSummary[]>([])
  const [selected, setSelected] = useState<EmployeeSummary | null>(null)

  const search = useCallback(async (text: string) => {
    try {
      const page = await hrApi.employees({ keyword: text, size: 200 })
      setRows(page.content)
      setSelected(page.content.length === 1 ? page.content[0] : null)
    } catch (e) {
      showError(e)
    }
  }, [])

  useEffect(() => {
    if (open) {
      setKeyword(initialKeyword)
      search(initialKeyword)
    }
  }, [open, initialKeyword, search])

  if (!open) return null

  const choose = (employee: EmployeeSummary | null) => {
    if (!employee) {
      window.alert('직원을 선택하세요.')
      return
    }
    onSelect(employee)
    onClose()
  }

  return (
    <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/30" onMouseDown={onClose}>
      <div className="w-[640px] rounded bg-white shadow-xl" onMouseDown={(e) => e.stopPropagation()}>
        <div className="flex items-center justify-between rounded-t bg-brand px-4 py-2.5 text-white">
          <span className="font-bold">사원 검색</span>
          <button type="button" onClick={onClose} className="text-lg leading-none">
            ×
          </button>
        </div>
        <div className="p-4">
          <div className="flex items-center gap-2 border-y border-line bg-label px-3 py-2">
            <span className="text-[12.5px] font-bold">사번/성명</span>
            <input
              autoFocus
              className={`${inputClass} w-56`}
              value={keyword}
              onChange={(e) => setKeyword(e.target.value)}
              onKeyDown={(e) => e.key === 'Enter' && search(keyword)}
            />
            <ActionButton icon="search" onClick={() => search(keyword)}>
              조회
            </ActionButton>
            <span className="ml-auto text-[12px] text-ink/60">{rows.length}건</span>
          </div>
          <div className="mt-2">
            <DataGrid<EmployeeSummary>
              height={320}
              rowData={rows}
              columnDefs={columns}
              rowSelection={{ mode: 'singleRow', checkboxes: false, enableClickSelection: true }}
              // 다시 조회하면 맨 위부터 (스크롤 위치가 남으면 결과 1건이 목록 중간에 그려짐)
              onRowDataUpdated={(e) => e.api.getDisplayedRowCount() > 0 && e.api.ensureIndexVisible(0, 'top')}
              onSelectionChanged={(e) => setSelected(e.api.getSelectedRows()[0] ?? null)}
              onRowDoubleClicked={(e) => choose(e.data ?? null)}
            />
          </div>
          <div className="mt-3 flex justify-end gap-1">
            <ActionButton icon="check" onClick={() => choose(selected)}>
              선택
            </ActionButton>
            <button type="button" onClick={onClose} className="h-7 rounded-[3px] border border-line px-3 text-[12.5px]">
              닫기
            </button>
          </div>
          <p className="mt-2 flex items-center gap-1 text-[11.5px] text-ink/50">
            <Icon name="help" size={12} /> 행을 더블클릭하면 바로 선택됩니다.
          </p>
        </div>
      </div>
    </div>
  )
}

/**
 * 그리드 셀 안의 🔍 버튼.
 * 셀 클릭은 AG Grid 가 React 보다 먼저 받아 편집을 시작하므로, 브라우저 이벤트를 버튼에서 직접 받아
 * 셀까지 올라가지 않게 막고 팝업을 연다.
 */
export function CellSearchButton({ onOpen, title = '사원 검색' }: { onOpen: () => void; title?: string }) {
  const ref = useRef<HTMLButtonElement>(null)
  const openRef = useRef(onOpen)
  useEffect(() => {
    openRef.current = onOpen
  })
  useEffect(() => {
    const button = ref.current
    if (!button) return
    const stop = (e: Event) => e.stopPropagation()
    const open = (e: Event) => {
      e.stopPropagation()
      e.preventDefault()
      openRef.current()
    }
    button.addEventListener('mousedown', stop)
    button.addEventListener('dblclick', stop)
    button.addEventListener('click', open)
    return () => {
      button.removeEventListener('mousedown', stop)
      button.removeEventListener('dblclick', stop)
      button.removeEventListener('click', open)
    }
  }, [])
  return (
    <button ref={ref} type="button" title={title} className="cell-search text-ink/50 hover:text-brand">
      <Icon name="search" size={13} />
    </button>
  )
}

/** 사번 셀에 직접 입력했을 때: 정확히 1명이면 바로 채우고, 아니면 팝업을 연다 */
export async function findSingleEmployee(keyword: string): Promise<EmployeeSummary | null> {
  if (!keyword.trim()) return null
  const page = await hrApi.employees({ keyword: keyword.trim(), size: 2 })
  return page.totalElements === 1 ? page.content[0] : null
}
