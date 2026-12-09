import { themeQuartz } from 'ag-grid-community'
import type { GridApi, GridReadyEvent, RowClickedEvent } from 'ag-grid-community'
import { AgGridReact, type AgGridReactProps } from 'ag-grid-react'
import { useEffect, useLayoutEffect, useMemo, useRef, useState, type CSSProperties, type Ref } from 'react'
import { fixedWidth } from './columns'

/** 업무 화면 톤의 그리드 테마: 촘촘한 행, 세로 구분선, 주황 체크박스 */
export const hrTheme = themeQuartz.withParams({
  fontFamily: 'inherit',
  fontSize: 12,
  rowHeight: 32,
  headerHeight: 34,
  spacing: 5,
  cellHorizontalPadding: 8,
  accentColor: '#2d5bd7',
  borderColor: '#d7dce5',
  columnBorder: true,
  headerColumnBorder: true,
  // 너비 조절 손잡이의 회색 짧은 선은 칸 구분선과 겹쳐 보여 숨긴다 (경계를 끌어 너비 조절하는 기능은 그대로)
  headerColumnResizeHandleColor: 'transparent',
  headerFontWeight: 600,
  headerTextColor: '#2b3242',
  oddRowBackgroundColor: '#f7f8fb',
  rowHoverColor: '#eef3ff',
  selectedRowBackgroundColor: '#fff4ec',
  checkboxCheckedBackgroundColor: '#f2703d',
  checkboxCheckedBorderColor: '#f2703d',
  wrapperBorderRadius: 0,
  listItemHeight: 29, // 칸 콤보 목록 항목 높이: 폼 콤보 항목(index.css select option)과 같게
})

/** 가장 가까운 세로 스크롤 영역. 없으면(창 자체가 스크롤) null */
function findScrollParent(el: HTMLElement): HTMLElement | null {
  for (let node = el.parentElement; node; node = node.parentElement) {
    const { overflowY } = getComputedStyle(node)
    if (overflowY === 'auto' || overflowY === 'scroll') return node
  }
  return null
}

// 아래 값들은 렌더마다 새 객체·함수가 되면 AG Grid 가 '옵션이 바뀌었다'고 보고 컬럼을 다시 적용한다 → 모듈 상수로 둔다
const DEFAULT_COL_DEF = { resizable: true, sortable: false, suppressMovable: true, minWidth: 50 }
const NO_ROWS = '<span style="color:#8a93a3">조회된 데이터가 없습니다.</span>'
function defaultRowId(p: { data: unknown }): string {
  const data = p.data as { _key?: string; id?: number }
  return data._key ?? String(data.id)
}
// 체크박스 컬럼은 모든 화면에서 40px 고정 (화면에서 넘긴 값보다 우선)
const SELECTION_FIXED = fixedWidth(40)

interface DataGridProps<T> extends AgGridReactProps<T> {
  height?: CSSProperties['height']
  /** 값이 있으면 height 대신, 그리드 아래가 창 하단에서 이 만큼(px) 떨어지도록 높이를 채운다 */
  fillBottom?: number
  gridRef?: Ref<AgGridReact<T>>
  onApi?: (api: GridApi<T>) => void
}

/**
 * 모든 화면이 쓰는 그리드. 행 식별은 _key(편집 그리드) 또는 id.
 * 조회 결과가 없을 때 문구, 셀 하나 클릭으로 편집 시작 등 공통 동작을 한 곳에 둔다.
 */
export default function DataGrid<T>({ height = 400, fillBottom, gridRef, onApi, onGridReady, ...props }: DataGridProps<T>) {
  const apiRef = useRef<GridApi<T> | null>(null)
  const boxRef = useRef<HTMLDivElement>(null)
  const [fillHeight, setFillHeight] = useState<number>()
  const selectionColumnDef = useMemo(
    () => ({ pinned: 'left' as const, ...props.selectionColumnDef, ...SELECTION_FIXED }),
    [props.selectionColumnDef],
  )

  // 그리드 위쪽 화면(입력 영역 등) 높이가 화면마다 달라 calc(100vh - N) 으로는 하단 여백을 맞출 수 없다.
  // 그리드가 실제로 시작하는 위치를 재서 높이를 정하고, 창 크기·위쪽 배치가 바뀌면 다시 잰다.
  useLayoutEffect(() => {
    if (fillBottom === undefined || !boxRef.current) return
    const box = boxRef.current
    // 화면을 내린 상태에서 재도 같은 값이 나오도록, 스크롤 영역(<main> 등)이 스크롤된 만큼을 더해
    // "맨 위로 올렸을 때의 위치"로 계산한다
    const scroller = findScrollParent(box)
    const measure = () => {
      const top = box.getBoundingClientRect().top + (scroller ? scroller.scrollTop : window.scrollY)
      const next = Math.max(150, Math.floor(window.innerHeight - top - fillBottom))
      setFillHeight((prev) => (prev === next ? prev : next))
    }
    measure()
    window.addEventListener('resize', measure)
    // 화면 높이가 고정이고 <main> 이 스크롤되는 구조라, 그리드 위 입력 영역이 커지거나 줄어도 body 크기는 그대로다.
    // 그리드에서 스크롤 영역까지의 상위 요소를 모두 지켜본다 (위쪽 내용이 바뀌면 그중 하나의 크기가 바뀜)
    const observer = new ResizeObserver(measure)
    observer.observe(document.body)
    for (let node = box.parentElement; node && node !== scroller; node = node.parentElement) observer.observe(node)
    return () => {
      window.removeEventListener('resize', measure)
      observer.disconnect()
    }
  }, [fillBottom])

  // 선택 목록(공통코드 등)이 행보다 늦게 도착하면 이미 그려진 셀이 코드 값으로 남는다.
  // 컬럼 정의가 바뀌면(= 이름표가 새로 들어오면) 셀을 다시 그린다.
  useEffect(() => {
    apiRef.current?.refreshCells({ force: true })
  }, [props.columnDefs])

  return (
    <div ref={boxRef} className="ag-theme-hr" style={{ height: fillBottom === undefined ? height : (fillHeight ?? height), width: '100%' }}>
      <AgGridReact<T>
        ref={gridRef}
        theme={hrTheme}
        getRowId={defaultRowId}
        singleClickEdit
        stopEditingWhenCellsLoseFocus
        overlayNoRowsTemplate={NO_ROWS}
        defaultColDef={DEFAULT_COL_DEF}
        // 콤보 목록 등 팝업을 그리드 박스 안에 가두면 낮은 그리드에서 목록이 위로 밀려 칸을 가린다 → 화면 기준으로
        popupParent={document.body}
        onGridReady={(e: GridReadyEvent<T>) => {
          apiRef.current = e.api
          onApi?.(e.api)
          onGridReady?.(e)
        }}
        {...props}
        selectionColumnDef={selectionColumnDef}
        // 행이 추가·삭제·재조회되면 순번이 바뀌므로 순번 칸만 다시 그린다 (행은 _key 로 재사용되어 자동 갱신 안 됨)
        onModelUpdated={(e) => {
          e.api.refreshCells({ columns: ['_rowNo'], force: true })
          props.onModelUpdated?.(e)
        }}
        // 셀 값이 바뀌면 화면의 markChanged 가 행 객체의 _state 만 바꾼다 (같은 객체라 그리드가 다시 그리지 않음)
        // → 그 행의 상태 칸을 직접 다시 그려 '수정' 표시가 바로 보이게 한다
        onCellValueChanged={(e) => {
          props.onCellValueChanged?.(e)
          e.api.refreshCells({ rowNodes: [e.node], columns: ['_state'], force: true })
        }}
        // 체크박스 클릭은 rowClicked 가 나지 않는다 → 체크할 때 그 행을 클릭한 것처럼 처리 (현재 행 이동·상세 조회)
        onRowSelected={(e) => {
          if (e.source === 'checkboxSelected' && e.node.isSelected()) props.onRowClicked?.(e as unknown as RowClickedEvent<T>)
          props.onRowSelected?.(e)
        }}
      />
    </div>
  )
}
