import { Grid } from './Grid'

/** [편집 그리드] 공통 C/U/D·체크 열을 붙이고 AG Grid 편집 요청을 화면 상태로 전달한다. */
export default function EditableGrid({ rows, columns, checked, onCheck, canCheck = () => true,
  errors = {}, onEdit, label, busy = false, height }) {
  const selectable = rows.filter(canCheck)
  const definitions = [
    ...(checked ? [{ colId: 'selection', headerName: '', width: 45, minWidth: 45,
      cellStyle: { paddingInline: 0, textAlign: 'center' },
      headerComponent: () => <input type="checkbox" aria-label="전체 선택" className="accent-check"
        checked={selectable.length > 0 && selectable.every((row) => checked.has(row.key))}
        disabled={busy || !selectable.length}
        onChange={(event) => onCheck(new Set(event.target.checked ? selectable.map((row) => row.key) : []))} />,
      cellRenderer: ({ data }) => <input type="checkbox" aria-label={(data.name || data.elementName || '새 행') + ' 선택'}
        className="accent-check" checked={checked.has(data.key)} disabled={busy || !canCheck(data)}
        onChange={(event) => {
          const next = new Set(checked)
          if (event.target.checked) next.add(data.key)
          else next.delete(data.key)
          onCheck(next)
        }} /> }] : []),
    { field: 'rowStatus', headerName: '상태', width: 70,
      valueFormatter: ({ value }) => ({ C: '추가', U: '수정', D: '삭제' })[value] ?? '' },
    ...columns.map((column) => ({ ...column,
      editable: (params) => !busy && params.data?.rowStatus !== 'D'
        && (typeof column.editable === 'function' ? column.editable(params) : !!column.editable),
      cellClass: (params) => [
        errors[params.data?.key]?.includes(column.field) && 'cell-invalid',
        params.data?.rowStatus !== 'D' && params.data?.rowStatus && 'cell-edited',
        typeof column.cellClass === 'function' ? column.cellClass(params) : column.cellClass,
      ].filter(Boolean),
    })),
  ]
  return <Grid label={label} rows={rows} columns={definitions} height={height} getRowId={({ data }) => data.key}
    readOnlyEdit stopEditingWhenCellsLoseFocus
    rowClassRules={{ 'row-deleted': ({ data }) => data?.rowStatus === 'D' }}
    onCellEditRequest={({ data, colDef, newValue }) => onEdit(data, colDef.field, newValue)} />
}
