import type { ColDef, GridApi } from 'ag-grid-community'
import { useCallback, useEffect, useMemo, useState } from 'react'
import { showError } from '../../api/client'
import type { BatchSaveRequest } from '../../api/types'
import { ActionButton, SectionHeader, ToolButton } from '../../components/ui'
import { rowNoCol, stateCol } from '../../grid/columns'
import DataGrid from '../../grid/DataGrid'
import { useEditableRows, type EditRow, finishEditing } from '../../grid/editableRows'
import { exportCsv } from '../../utils/excel'

/**
 * 인사정보 하단 편집 탭 공통 (가족사항·학력사항·경력사항·자격면허·어학성적).
 * 직원을 바꾸면 다시 읽고, 행추가·행삭제 후 [저장] 으로 일괄저장한다.
 */
export default function RecordTab<T extends { id?: number | null }>({
  title,
  employeeId,
  readOnly,
  load,
  save,
  columns,
  newRow,
}: {
  title: string
  employeeId: number | null
  readOnly: boolean
  load: (employeeId: number) => Promise<T[]>
  save: (employeeId: number, body: BatchSaveRequest<Record<string, unknown>>) => Promise<unknown>
  columns: ColDef[]
  newRow: () => Partial<T>
}) {
  const [api, setApi] = useState<GridApi | null>(null)
  const grid = useEditableRows<T>()
  const { load: loadRows } = grid
  // 셀을 고칠 때마다 화면이 다시 그려지므로, 컬럼 정의는 고정해 둔다 (새 배열이면 그리드가 컬럼을 다시 적용)
  const columnDefs = useMemo(
    () => [rowNoCol(), stateCol(), ...columns.map((c) => (readOnly ? { ...c, editable: false } : c))],
    [columns, readOnly],
  )

  const reload = useCallback(async () => {
    if (!employeeId) return loadRows([])
    try {
      loadRows(await load(employeeId))
    } catch (e) {
      showError(e)
    }
  }, [employeeId, load, loadRows])

  useEffect(() => {
    reload()
  }, [reload])

  const onSave = async () => {
    await finishEditing(api)
    if (!employeeId) return
    if (!grid.hasChanges) return window.alert('변경된 내용이 없습니다.')
    try {
      await save(employeeId, grid.toBatch())
      window.alert('저장되었습니다.')
      await reload()
    } catch (e) {
      showError(e)
    }
  }

  const editable = !readOnly && !!employeeId
  return (
    <div>
      <SectionHeader title={title} count={grid.rows.length}>
        <ToolButton icon="plus" disabled={!editable} onClick={() => grid.add(newRow())}>행추가</ToolButton>
        <ToolButton
          icon="minus"
          disabled={!editable}
          onClick={() => {
            const rows = (api?.getSelectedRows() ?? []) as EditRow<T>[]
            if (rows.length === 0) return window.alert('삭제할 행을 선택하세요.')
            grid.removeRows(rows)
            api?.deselectAll()
          }}
        >
          행삭제
        </ToolButton>
        <ToolButton icon="excel" onClick={() => exportCsv(api, title)}>엑셀</ToolButton>
        <ActionButton small icon="save" disabled={!editable} onClick={onSave}>저장</ActionButton>
      </SectionHeader>
      <DataGrid<EditRow<T>>
        fillBottom={80}
        rowData={grid.rows}
        columnDefs={columnDefs}
        rowSelection={{ mode: 'multiRow', checkboxes: true, headerCheckbox: true, enableClickSelection: false }}
        rowClassRules={{ 'row-deleted': (p) => p.data?._state === 'D' }}
        onCellValueChanged={(e) => e.data && grid.markChanged(e.data)}
        onApi={setApi}
      />
    </div>
  )
}
