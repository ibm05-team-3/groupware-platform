import type { GridApi } from 'ag-grid-community'
import { todayText } from './date'

/**
 * 그리드 내용을 엑셀에서 열 수 있는 CSV 로 내려받는다.
 * (AG Grid 의 .xlsx 내보내기는 유료 기능이라 CSV 사용. 맨 앞 BOM 이 있어야 엑셀에서 한글이 깨지지 않는다)
 */
export function exportCsv(api: GridApi | null | undefined, fileName: string) {
  if (!api) return
  const csv = api.getDataAsCsv({
    columnKeys: api
      .getAllDisplayedColumns()
      .filter((c) => !c.getColId().startsWith('_') && !c.getColId().startsWith('ag-Grid'))
      .map((c) => c.getColId()),
    processCellCallback: (p) => {
      // 체크박스(boolean)를 먼저: AG Grid 가 boolean 컬럼에 'true'/'false' 포매터를 자동으로 붙여서, 뒤에 두면 Y/N 이 안 됨
      if (typeof p.value === 'boolean') return p.value ? 'Y' : 'N'
      const formatter = p.column.getColDef().valueFormatter
      if (typeof formatter === 'function') {
        return formatter({ ...p, data: p.node?.data, colDef: p.column.getColDef() } as never)
      }
      return p.value ?? ''
    },
  })
  if (!csv) return
  const blob = new Blob(['﻿' + csv], { type: 'text/csv;charset=utf-8' })
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = `${fileName}_${todayText()}.csv`
  link.click()
  URL.revokeObjectURL(url)
}
