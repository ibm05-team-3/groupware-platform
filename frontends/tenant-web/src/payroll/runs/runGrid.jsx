
import { downloadBlob } from '../api'
import { Badge } from '../components/Controls'
import { number, percent, quantity } from '../format'
import { runTypeConfig } from './runTypeConfig'

const person = [
  { field: 'empNo', headerName: '사번', width: 91 },
  { field: 'employeeName', headerName: '이름', width: 104 },
]
const department = { field: 'departmentName', headerName: '부서', width: 114 }
export const attendanceFields = [
  ['workDays', '근무일'], ['workHours', '근무시간'], ['overtimeHours', '연장'],
  ['nightHours', '야간'], ['holidayHours', '휴일'],
]
export const amountMissingColumn = {
  colId: 'amountMissing', headerName: '금액 미입력', minWidth: 122,
  valueGetter: ({ data }) => data?.included && data.totalPayment === 0 ? '금액 미입력' : '',
  cellRenderer: ({ value }) => value ? <Badge tone="warning">{value}</Badge> : null,
}
const findItem = (row, id) => row?.items?.find((item) => item.elementId === id)

function amountColumn(field, headerName, width = 110) {
  return { field, headerName, width, type: 'numericColumn', valueFormatter: ({ value }) => number(value) }
}

function editClass(editable, errors, field, edited = () => false) {
  return ({ data, node }) => [
    (!editable || node.rowPinned) && 'cell-readonly',
    errors[data?.lineId]?.some((key) => key === field || (key.startsWith('items') && field.startsWith('item-'))) && 'cell-invalid',
    !node.rowPinned && edited(data) && 'cell-edited',
  ].filter(Boolean)
}

/** [단계별 열] 5-4 응답 → 단계별 그리드. 편집 가능 여부와 오류 칸은 현재 보기와 변경 상태를 반영한다. */
export function runColumns({ step, elements, editable, errors, onToggle, config }) {
  if (step === 'TARGET') return [
    { field: 'included', headerName: '포함', width: 72, cellClass: editClass(editable, errors, 'included'),
      cellRenderer: ({ data, value }) => <input type="checkbox" className="accent-check"
        aria-label={data.employeeName + ' 포함'} disabled={!editable} checked={value}
        onChange={(event) => onToggle(data, event.target.checked)} /> },
    ...person, department,
    { field: 'excludeReason', headerName: '제외 사유', minWidth: 180, flex: 1, editable,
      cellEditor: 'agTextCellEditor', cellEditorParams: { maxLength: 500 }, cellClass: editClass(editable, errors, 'excludeReason') },
    { colId: 'warning', headerName: '경고', minWidth: 115,
      cellRenderer: ({ data }) => data.assignmentId == null
        ? <Badge tone="warning">미배정</Badge> : data.excludeReason === '휴직' ? <Badge tone="neutral">휴직</Badge> : null },
  ]
  if (step === 'ATTENDANCE') return [
    ...person, department,
    ...attendanceFields.map(([field, headerName]) => ({
      field, headerName, minWidth: 92, flex: 1, type: 'numericColumn',
      headerTooltip: field === 'nightHours' ? '직접 입력' : undefined,
      editable: ({ data }) => editable && data.included,
      cellEditor: 'agNumberCellEditor', cellDataType: 'number',
      cellEditorParams: { min: 0, max: field === 'workDays' ? 31 : 744, precision: 2 },
      valueFormatter: ({ value }) => quantity(value),
      cellClass: ({ data, ...params }) => ['ag-right-aligned-cell',
        ...editClass(editable && data.included, errors, field)({ data, ...params })],
    })),
    { colId: 'attendanceWarning', headerName: '경고', width: 122,
      cellRenderer: ({ data }) => data.included && data.attendanceMissing ? <Badge tone="warning">근태 누락</Badge> : null },
  ]
  const itemColumn = ({ elementId, name }) => ({
    colId: 'item-' + elementId, headerName: name, width: 102, type: 'numericColumn',
    valueGetter: ({ data }) => findItem(data, elementId)?.amount,
    valueFormatter: ({ value }) => number(value),
    editable: ({ data, node }) => editable && !node.rowPinned && data.included && Boolean(findItem(data, elementId)),
    cellEditor: 'agNumberCellEditor', cellDataType: 'number',
    cellEditorParams: { min: 0, max: 999_999_999_999_999, precision: 0 },
    cellClass: ({ data, ...params }) => ['ag-right-aligned-cell',
      ...editClass(editable && data.included && Boolean(findItem(data, elementId)),
        errors, 'item-' + elementId, (row) => findItem(row, elementId)?.edited)({ data, ...params })],
  })
  const group = (kind, title, sumField, sumTitle) => ({
    headerName: title, marryChildren: true,
    children: [...elements.filter((element) => element.kind === kind).map(itemColumn), amountColumn(sumField, sumTitle)],
  })
  return [
    { headerName: '인적 사항', children: person },
    group('PAYMENT', '지급', 'totalPayment', '지급 합계'),
    group('DEDUCTION', '공제', 'totalDeduction', '공제 합계'),
    { headerName: '합계', children: [
      amountColumn('totalNet', '실지급', 117),
      ...(config.variance ? [{ field: 'changeRate', headerName: '전월 대비', width: 102, type: 'numericColumn',
        valueFormatter: ({ value }) => percent(value),
        cellClass: ({ value }) => ['cell-readonly', 'ag-right-aligned-cell', Math.abs(value ?? 0) >= 5 && 'font-semibold'].filter(Boolean) }] : []),
      ...(config.reviewWarning ? [amountMissingColumn] : []),
    ] },
  ]
}

export const basisColumns = [
  { field: 'name', headerName: '항목', minWidth: 132, flex: 1 },
  amountColumn('calculatedAmount', '계산값'), amountColumn('amount', '최종 금액'),
  { field: 'calcDetail', headerName: '계산식', flex: 2, minWidth: 185 },
  { field: 'editReason', headerName: '수정 사유', flex: 2, minWidth: 155 },
]

/** [합계 행] 서버가 저장한 포함 줄 항목과 정산 요약을 하나의 고정 행으로 만든다. */
export function reviewTotal(lines, summary) {
  const amounts = new Map()
  for (const row of lines) {
    if (!row.included) continue
    for (const item of row.items ?? []) amounts.set(item.elementId, (amounts.get(item.elementId) ?? 0) + item.amount)
  }
  return { ...summary, empNo: '합계', employeeName: number(summary.headcount) + '명',
    items: [...amounts].map(([elementId, amount]) => ({ elementId, amount })) }
}

/** [엑셀] 검토 그리드와 같은 열을 CSV로 내보낸다. 문자 셀의 수식 시작 문자를 이스케이프한다. */
export function exportReview(run, lines) {
  const columns = runColumns({ step: 'REVIEW', elements: run.elements, editable: false, errors: {},
    config: runTypeConfig(run.runType) }).flatMap((group) => group.children)
  function csv(value) {
    if (value == null) return ''
    if (typeof value === 'number') return String(value)
    const safe = /^[=+@-]/.test(value.trimStart()) || value.charCodeAt(0) < 32 ? "'" + value : value
    return '"' + safe.replaceAll('"', '""') + '"'
  }
  const rows = [
    columns.map((column) => column.headerName),
    ...[...lines, reviewTotal(lines, run.summary)].map((row) =>
      columns.map((column) => column.valueGetter ? column.valueGetter({ data: row }) : row[column.field])),
  ]
  downloadBlob(new Blob(['\uFEFF' + rows.map((row) => row.map(csv).join(',')).join('\r\n')], { type: 'text/csv;charset=utf-8' }),
    'payroll-review-' + run.payMonth + '.csv')
}
