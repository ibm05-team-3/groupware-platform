import type { ColDef, EditableCallbackParams, ValueFormatterParams } from 'ag-grid-community'
import type { EditRow } from './editableRows'

/** 선택 목록 한 칸 (공통코드·부서 등) */
export interface Option {
  value: string | number
  label: string
  /** 미사용 코드: 이미 저장된 값의 이름 표시에만 쓰고 새로 고를 수는 없다 */
  disabled?: boolean
}

type AnyRow = EditRow<Record<string, unknown>>

/** 삭제 표시된 행·읽기 전용 화면에서는 편집 불가 */
const editableUnlessDeleted = (extra?: (row: AnyRow) => boolean) => (p: EditableCallbackParams) => {
  const row = p.data as AnyRow | undefined
  if (!row || row._state === 'D') return false
  return extra ? extra(row) : true
}

export interface ColOptions {
  width?: number
  flex?: number
  required?: boolean
  /** false = 읽기 전용, 함수 = 행마다 판단 */
  editable?: boolean | ((row: AnyRow) => boolean)
  pinned?: 'left' | 'right'
  align?: 'left' | 'center' | 'right'
}

function base(field: string, headerName: string, o: ColOptions = {}): ColDef {
  const editable =
    o.editable === false ? false : editableUnlessDeleted(typeof o.editable === 'function' ? o.editable : undefined)
  return {
    field,
    headerName,
    width: o.width,
    flex: o.flex,
    pinned: o.pinned,
    editable,
    headerClass: o.required ? 'required-header' : undefined,
    cellStyle: o.align ? { textAlign: o.align } : undefined,
    cellClass: o.editable === false ? 'cell-readonly' : undefined,
  }
}

/** 앞쪽 고정 컬럼(순번·상태)은 화면마다 같은 너비로, 끌어서 바꿀 수 없게 */
export const fixedWidth = (width: number): ColDef =>({ width, minWidth: width, maxWidth: width, resizable: false, suppressSizeToFit: true })

/** 순번 (50px 고정) */
export const rowNoCol = (): ColDef => ({
  headerName: '순번',
  colId: '_rowNo',
  ...fixedWidth(50),
  pinned: 'left',
  valueGetter: (p) => (p.node?.rowIndex ?? 0) + 1,
  cellStyle: { textAlign: 'center' },
})

const STATE_LABEL: Record<string, string> = { C: '추가', U: '수정', D: '삭제' }

/** 상태 (추가/수정/삭제, 50px 고정) */
export const stateCol = (): ColDef => ({
  headerName: '상태',
  colId: '_state',
  ...fixedWidth(50),
  pinned: 'left',
  valueGetter: (p) => STATE_LABEL[(p.data as AnyRow)?._state ?? ''] ?? '',
  cellStyle: (p) => ({
    textAlign: 'center',
    fontWeight: 600,
    color: p.value === '추가' ? '#2d5bd7' : p.value === '삭제' ? '#e5484d' : '#d97706',
  }),
})

export const textCol = (field: string, headerName: string, o: ColOptions = {}): ColDef => ({
  ...base(field, headerName, o),
  cellDataType: 'text',
})

export const numberCol = (field: string, headerName: string, o: ColOptions = {}): ColDef => ({
  ...base(field, headerName, { align: 'right', ...o }),
  cellDataType: 'number',
})

/** 체크박스 (사용·승진대상 등). 셀을 누르면 바로 토글 */
export const checkCol = (field: string, headerName: string, o: ColOptions = {}): ColDef => ({
  ...base(field, headerName, { width: 70, ...o }),
  cellDataType: 'boolean',
  cellStyle: { display: 'flex', justifyContent: 'center' },
})

/** 날짜 (yyyy-MM-dd 문자열) */
export const dateCol = (field: string, headerName: string, o: ColOptions = {}): ColDef => ({
  ...base(field, headerName, { width: 120, align: 'center', ...o }),
  cellDataType: 'dateString',
  cellEditor: 'agDateStringCellEditor',
})

/** 선택 목록. 값은 코드/ID 를 저장하고 화면에는 이름을 보여준다 */
export const selectCol = (field: string, headerName: string, options: Option[], o: ColOptions = {}): ColDef => {
  // 고를 수 있는 값은 맨 위 빈 값 + 사용 중인 것만 (빈 값이 없으면 빈 칸을 열 때 첫 값이 골라진다). 이름 표시(label)는 미사용 포함 전체에서 찾는다
  const values = ['', ...options.filter((x) => !x.disabled).map((x) => x.value)]
  const label = (value: unknown) =>
    value === null || value === undefined || value === '' ? '' : (options.find((x) => x.value === value)?.label ?? String(value))
  return {
    ...base(field, headerName, o),
    cellDataType: false,
    cellEditor: 'agSelectCellEditor',
    cellEditorParams: { values },
    valueFormatter: (p: ValueFormatterParams) => label(p.value),
    // 선택한 값이 '' 이면 null 로 저장
    valueParser: (p) => (p.newValue === '' ? null : p.newValue),
  }
}
