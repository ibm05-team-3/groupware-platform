
import {
  CellStyleModule, CheckboxEditorModule, ClientSideRowModelModule, LocaleModule,
  ModuleRegistry, NumberEditorModule, PinnedRowModule, RowStyleModule, SelectEditorModule, TextEditorModule,
} from 'ag-grid-community'
import { AgGridReact } from 'ag-grid-react'
import 'ag-grid-community/styles/ag-grid.css'
import 'ag-grid-community/styles/ag-theme-quartz.css'
import '../payroll.css'

ModuleRegistry.registerModules([
  ClientSideRowModelModule, TextEditorModule, NumberEditorModule, CheckboxEditorModule,
  CellStyleModule, RowStyleModule, PinnedRowModule, LocaleModule, SelectEditorModule,
])

const defaultColumn = { resizable: true, sortable: false, cellClass: 'cell-readonly' }
const rowKey = ({ data }) => String(data.payslipId ?? data.lineId ?? data.runId ?? data.elementId ?? 'total')

/**
 * [그리드] 급여 행·열과 합계 → AG Grid. 화면의 편집 이벤트·선택을 전달하고, 빈 결과를 표시한다.
 * @param {object} props AG Grid 옵션 및 label·rows·columns·totals
 */
export function Grid({ label, rows, columns, totals, ...props }) {
  const scroll = rows.length > 12
  const height = scroll ? ' h-[34rem]' : rows.length === 0 ? ' payroll-grid-empty' : ''
  return (
    <section aria-label={label} className={'ag-theme-quartz ag-theme-hr payroll-grid min-w-0' + height}>
      <AgGridReact
        theme="legacy"
        domLayout={scroll ? 'normal' : 'autoHeight'}
        headerHeight={38}
        groupHeaderHeight={31}
        rowHeight={36}
        rowData={rows}
        columnDefs={columns}
        defaultColDef={defaultColumn}
        pinnedBottomRowData={rows.length && totals ? [totals] : undefined}
        getRowId={rowKey}
        localeText={{ noRowsToShow: '조회된 자료가 없습니다' }}
        {...props}
      />
    </section>
  )
}
