
import { useLayoutEffect, useMemo, useRef } from 'react'
import {
  CellStyleModule, CheckboxEditorModule, ClientSideRowModelModule, ColumnAutoSizeModule, LocaleModule,
  ModuleRegistry, NumberEditorModule, PinnedRowModule, RowStyleModule, SelectEditorModule, TextEditorModule, TooltipModule,
} from 'ag-grid-community'
import { AgGridReact } from 'ag-grid-react'
import 'ag-grid-community/styles/ag-grid.css'
import 'ag-grid-community/styles/ag-theme-quartz.css'
import '../payroll.css'

ModuleRegistry.registerModules([
  ClientSideRowModelModule, TextEditorModule, NumberEditorModule, CheckboxEditorModule,
  CellStyleModule, RowStyleModule, PinnedRowModule, LocaleModule, SelectEditorModule, ColumnAutoSizeModule, TooltipModule,
])

const defaultColumn = { resizable: true, sortable: false, cellClass: 'cell-readonly' }
const columnTypes = {
  number: { cellStyle: { textAlign: 'right' } },
  center: { cellStyle: { textAlign: 'center' } },
  text: { cellStyle: { textAlign: 'left' } },
}
const centerFields = new Set(['empNo', 'code', 'slipNo', 'payMonth', 'payDate', 'confirmedAt', 'sentAt', 'readAt',
  'effectiveDate', 'startDate', 'endDate', 'gradeName', 'status', 'rowStatus', 'use', 'kind', 'extraKind', 'payType', 'inputMode',
  'category', 'required', 'taxable', 'nontaxCode', 'ordinaryWage', 'check', 'selection', 'included', 'exclude',
  'warning', 'attendanceMissing', 'attendanceWarning', 'amountMissing', 'source', 'insuranceType'])

/** 기존 열 선언의 기본값을 정하고, 텍스트 열만 최소 폭 이후의 여유를 나눈다. */
function sizeColumn(column) {
  if (column.children) return { ...column, children: column.children.map(sizeColumn) }
  const type = column.type === 'numericColumn' ? 'number'
    : column.type ?? (centerFields.has(column.field ?? column.colId) ? 'center' : 'text')
  const { flex, ...definition } = column
  const spread = type === 'text' && !column.pinned
  return {
    ...definition, type, minWidth: column.minWidth ?? column.width,
    ...(type === 'center' ? { cellClass: (params) => ['payroll-cell-center',
      typeof column.cellClass === 'function' ? column.cellClass(params) : column.cellClass ?? 'cell-readonly'].flat().filter(Boolean) } : {}),
    ...(spread ? { flex: flex ?? 1 } : { suppressSizeToFit: true }),
  }
}
const rowKey = ({ data }) => String(data.payslipId ?? data.lineId ?? data.runId ?? data.elementId ?? 'total')
const fitGridWidth = { type: 'fitGridWidth' }

/**
 * [그리드] 급여 행·열과 합계 → AG Grid. 화면의 편집 이벤트·선택을 전달하고, 빈 결과를 표시한다.
 * @param {object} props AG Grid 옵션 및 label·rows·columns·totals
 */
export function Grid({ label, rows, columns, totals, ...props }) {
  const wrapper = useRef(null)
  const columnDefs = useMemo(() => columns.map(sizeColumn), [columns])
  const scroll = rows.length > 12
  const height = scroll ? ' payroll-grid-scroll' : rows.length === 0 ? ' payroll-grid-empty' : ''
  useLayoutEffect(() => {
    if (!scroll) return undefined
    const node = wrapper.current
    function measure() {
      const top = Math.max(node.getBoundingClientRect().top, 0)
      node.style.setProperty('--payroll-grid-top', top + 'px')
    }
    measure()
    const observer = new ResizeObserver(measure)
    observer.observe(node.parentElement)
    window.addEventListener('resize', measure)
    return () => {
      observer.disconnect()
      window.removeEventListener('resize', measure)
    }
  }, [scroll])
  return (
    <section ref={wrapper} aria-label={label} className={'ag-theme-quartz ag-theme-hr payroll-grid min-h-0 min-w-0' + height}
      style={scroll ? { '--payroll-grid-content': (rows.length * 36 + 90) + 'px' } : undefined}>
      <AgGridReact
        theme="legacy"
        domLayout={scroll ? 'normal' : 'autoHeight'}
        headerHeight={38}
        groupHeaderHeight={31}
        rowHeight={36}
        rowData={rows}
        columnDefs={columnDefs}
        defaultColDef={defaultColumn}
        columnTypes={columnTypes}
        autoSizeStrategy={fitGridWidth}
        pinnedBottomRowData={rows.length && totals ? [totals] : undefined}
        getRowId={rowKey}
        localeText={{ noRowsToShow: '조회된 자료가 없습니다' }}
        {...props}
      />
    </section>
  )
}
