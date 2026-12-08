import type { ColDef, GridApi } from 'ag-grid-community'
import { useCallback, useEffect, useMemo, useState } from 'react'
import { showError } from '../api/client'
import type { BatchSaveRequest, UseYnFilter } from '../api/types'
import { ActionButton, inputClass, PageHeader, RadioGroup, SearchField, SearchPanel, SectionHeader, ToolButton, USE_YN_OPTIONS } from '../components/ui'
import { rowNoCol, stateCol } from '../grid/columns'
import DataGrid from '../grid/DataGrid'
import { confirmDiscard, useEditableRows, type EditRow, finishEditing } from '../grid/editableRows'
import { condParams, gridRows, printReport } from '../report/report'
import { exportCsv } from '../utils/excel'

interface CodeGridPageProps<T extends { id?: number | null }> {
  title: string
  path: string[]
  keywordLabel: string
  listTitle: string
  load: (useYn: UseYnFilter, keyword: string) => Promise<T[]>
  save: (body: BatchSaveRequest<Record<string, unknown>>) => Promise<unknown>
  columns: ColDef[]
  /** 출력 서식 (public/report 아래 경로) */
  report: string
  newRow: (rows: EditRow<T>[]) => Partial<T>
}

/**
 * 직급코드·직위코드·직무코드 화면 공통 틀.
 * [조회] 조건으로 읽기 → 그리드에서 행추가·수정·행삭제 → [저장] 한 번에 일괄저장 → 다시 조회
 */
export default function CodeGridPage<T extends { id?: number | null }>({
  title,
  path,
  keywordLabel,
  listTitle,
  load,
  save,
  columns,
  report,
  newRow,
}: CodeGridPageProps<T>) {
  const [keyword, setKeyword] = useState('')
  const [useYn, setUseYn] = useState<UseYnFilter>('ALL')
  const [api, setApi] = useState<GridApi | null>(null)
  const grid = useEditableRows<T>()
  const { load: loadRows } = grid
  // 셀을 고칠 때마다 화면이 다시 그려지므로, 컬럼 정의는 고정해 둔다 (새 배열이면 그리드가 컬럼을 다시 적용)
  const columnDefs = useMemo(() => [rowNoCol(), stateCol(), ...columns], [columns])

  const search = useCallback(
    async (nextUseYn: UseYnFilter = useYn, nextKeyword: string = keyword) => {
      try {
        loadRows(await load(nextUseYn, nextKeyword))
      } catch (e) {
        showError(e)
      }
    },
    [load, loadRows, useYn, keyword],
  )

  useEffect(() => {
    search('ALL', '')
    // 처음 한 번만 조회
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [])

  const onSearch = () => confirmDiscard(grid.hasChanges) && search()

  const onReset = () => {
    if (!confirmDiscard(grid.hasChanges)) return
    setKeyword('')
    setUseYn('ALL')
    search('ALL', '')
  }

  const onSave = async () => {
    await finishEditing(api)
    if (!grid.hasChanges) {
      window.alert('변경된 내용이 없습니다.')
      return
    }
    try {
      await save(grid.toBatch())
      window.alert('저장되었습니다.')
      await search()
    } catch (e) {
      showError(e)
    }
  }

  const onAddRow = () => {
    const row = grid.add(newRow(grid.rows))
    setTimeout(() => api?.ensureNodeVisible(api.getRowNode(row._key), 'bottom'))
  }

  const onRemoveRows = () => {
    const selected = (api?.getSelectedRows() ?? []) as EditRow<T>[]
    if (selected.length === 0) {
      window.alert('삭제할 행을 선택하세요.')
      return
    }
    grid.removeRows(selected)
    api?.deselectAll()
  }

  return (
    <div>
      <PageHeader title={title} path={path}>
        <ActionButton
          icon="print"
          onClick={() =>
            printReport(report, listTitle, { grdR01: gridRows(api) }, condParams([
              `${keywordLabel} : ${keyword.trim() || '전체'}`,
              `사용여부 : ${USE_YN_OPTIONS.find((o) => o.value === useYn)?.label}`,
            ]))
          }
        >
          출력
        </ActionButton>
        <ActionButton icon="save" onClick={onSave}>저장</ActionButton>
        <ActionButton icon="search" onClick={onSearch}>조회</ActionButton>
        <ActionButton icon="reset" onClick={onReset}>초기화</ActionButton>
      </PageHeader>

      <SearchPanel>
        <SearchField label={keywordLabel} grow>
          <input
            className={`${inputClass} w-52`}
            value={keyword}
            onChange={(e) => setKeyword(e.target.value)}
            onKeyDown={(e) => e.key === 'Enter' && onSearch()}
          />
        </SearchField>
        <SearchField label="사용여부" grow>
          <RadioGroup
            name="useYn"
            value={useYn}
            options={USE_YN_OPTIONS}
            onChange={(v) => {
              if (!confirmDiscard(grid.hasChanges)) return
              setUseYn(v)
              search(v, keyword)
            }}
          />
        </SearchField>
      </SearchPanel>

      <SectionHeader title={listTitle} count={grid.rows.length}>
        <ToolButton icon="plus" onClick={onAddRow}>행추가</ToolButton>
        <ToolButton icon="minus" onClick={onRemoveRows}>행삭제</ToolButton>
        <ToolButton icon="excel" onClick={() => exportCsv(api, title)}>엑셀</ToolButton>
      </SectionHeader>

      <DataGrid<EditRow<T>>
        height="calc(100vh - 290px)"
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
