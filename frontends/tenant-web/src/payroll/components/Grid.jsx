import { useLayoutEffect, useMemo, useRef, useState } from 'react'
import { AllCommunityModule, ModuleRegistry } from 'ag-grid-community'
import DataGrid from '../../hr/grid/DataGrid'

/** 인사 DataGrid 안에만 있는 급여 행·칸 상태. 칸 안 점(::after)은 컴포넌트 스타일로 못 그린다. */
const GRID_STATE_STYLE = `
.payroll-grid .ag-cell-value,
.payroll-grid .ag-cell-wrapper { vertical-align: middle; }
.payroll-grid .payroll-cell-center > .ag-cell-wrapper { justify-content: center; align-items: center; }
.payroll-grid .payroll-cell-center input[type="checkbox"] { vertical-align: middle; }
.payroll-grid .ag-row-pinned .ag-cell { background: var(--color-label); font-weight: 700; }
.payroll-grid .row-warning .ag-cell { background: color-mix(in srgb, var(--color-check) 11%, var(--color-white)); }
.payroll-grid .ag-cell.cell-invalid { box-shadow: inset 0 0 0 2px var(--color-check); }
.payroll-grid .ag-cell.cell-edited { font-weight: 700; }
.payroll-grid .ag-cell.cell-edited::after {
  content: '';
  position: absolute;
  top: 4px;
  right: 4px;
  width: 5px;
  height: 5px;
  border-radius: 50%;
  background: var(--color-brand);
}
.payroll-grid .row-excluded { color: var(--color-tool); }
`
const GRID_STATE_STYLE_ID = 'payroll-grid-state'
let gridStateUsers = 0

function useGridStateStyle() {
  useLayoutEffect(() => {
    gridStateUsers += 1
    let node = document.getElementById(GRID_STATE_STYLE_ID)
    if (!node) {
      node = document.createElement('style')
      node.id = GRID_STATE_STYLE_ID
      node.textContent = GRID_STATE_STYLE
      document.head.appendChild(node)
    }
    return () => {
      gridStateUsers -= 1
      if (gridStateUsers === 0) node.remove()
    }
  }, [])
}

// 급여 화면은 인사 라우트를 거치지 않으므로, 인사관리와 같이 커뮤니티 모듈을 여기서 등록한다.
ModuleRegistry.registerModules([AllCommunityModule])

const defaultColumn = { resizable: true, sortable: false, suppressMovable: true, minWidth: 50, cellClass: 'cell-readonly' }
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
const rowKey = ({ data }) => String(
  data.payslipId ?? data.lineId ?? data.runId ?? data.elementId ?? data.employeeId ?? data.id ?? data.key ?? 'total',
)
const fitGridWidth = { type: 'fitGridWidth' }

/** 12행을 넘으면 내용 높이와 화면 아래 여백 중 작은 값으로 스크롤한다. */
function useGridHeight(wrapper, contentHeight, scroll) {
  const [measured, setMeasured] = useState(contentHeight)
  useLayoutEffect(() => {
    if (!scroll) return undefined
    const node = wrapper.current
    if (!node) return undefined
    function measure() {
      const top = Math.max(node.getBoundingClientRect().top, 0)
      const available = Math.max(256, window.innerHeight - top - 56)
      const next = Math.round(Math.min(contentHeight, available))
      setMeasured((current) => current === next ? current : next)
    }
    measure()
    const observer = new ResizeObserver(measure)
    if (node.parentElement) observer.observe(node.parentElement)
    window.addEventListener('resize', measure)
    return () => {
      observer.disconnect()
      window.removeEventListener('resize', measure)
    }
  }, [wrapper, contentHeight, scroll])
  return scroll ? measured : contentHeight
}

/**
 * [그리드] 급여 행·열과 합계를 인사관리 DataGrid 에 넘긴다.
 * @param {object} props AG Grid 옵션 및 label·rows·columns·totals
 */
export function Grid({ label, rows, columns, totals, ref, height: fixedHeight, ...props }) {
  const wrapper = useRef(null)
  useGridStateStyle()
  const columnDefs = useMemo(() => columns.map(sizeColumn), [columns])
  const grouped = columns.some((column) => column.children)
  const chrome = 34 + (grouped ? 34 : 0) + (rows.length && totals ? 32 : 0) + 2
  const contentHeight = chrome + Math.max(rows.length, 2) * 32
  const measured = useGridHeight(wrapper, contentHeight, fixedHeight == null && rows.length > 12)
  const height = fixedHeight ?? measured
  return (
    <section ref={wrapper} aria-label={label} className="payroll-grid min-w-0">
      <DataGrid
        height={height}
        rowData={rows}
        columnDefs={columnDefs}
        defaultColDef={defaultColumn}
        columnTypes={columnTypes}
        autoSizeStrategy={fitGridWidth}
        pinnedBottomRowData={rows.length && totals ? [totals] : undefined}
        getRowId={rowKey}
        gridRef={ref}
        {...props}
      />
    </section>
  )
}
