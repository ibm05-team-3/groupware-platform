import type { ColDef, GridApi, ICellRendererParams, RowDragEndEvent, RowDragMoveEvent } from 'ag-grid-community'
import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { showError } from '../api/client'
import { hrApi } from '../api/hrApi'
import type { Department, EmployeeSummary, OrgChart, OrgChartItem } from '../api/types'
import EmployeePopup, { CellSearchButton } from '../components/EmployeePopup'
import Icon from '../components/Icon'
import { ActionButton, inputClass, PageHeader, SearchField, SearchPanel, SectionHeader, ToolButton } from '../components/ui'
import { checkCol, dateCol, rowNoCol, stateCol, textCol } from '../grid/columns'
import DataGrid from '../grid/DataGrid'
import { confirmDiscard, useEditableRows, type EditRow, finishEditing } from '../grid/editableRows'
import { condParams, printReport } from '../report/report'
import { todayText } from '../utils/date'
import { exportCsv } from '../utils/excel'

type TreeRow = OrgChartItem & { hasChildren: boolean; collapsed: boolean }
type DropPosition = 'before' | 'after' | 'inside'

// 그리드 행 식별 함수: 처음 한 번만 쓰이는 설정이라 렌더마다 새로 만들지 않게 모듈에 둔다
const treeRowId = (p: { data: TreeRow }) => String(p.data.departmentId)

/**
 * 평평한 칸 목록 → 화면 순서(부모 다음 자식, 형제는 sortOrder) + 깊이.
 * 접힌 부서의 하위는 숨긴다. (AG Grid 트리 기능은 유료라 직접 만든다)
 */
function flatten(items: OrgChartItem[], collapsed: Set<number>): TreeRow[] {
  const ids = new Set(items.map((i) => i.departmentId))
  const children = new Map<number | null, OrgChartItem[]>()
  for (const item of items) {
    const parent = item.parentDepartmentId !== null && ids.has(item.parentDepartmentId) ? item.parentDepartmentId : null
    children.set(parent, [...(children.get(parent) ?? []), item])
  }
  const sorted = (list: OrgChartItem[] = []) =>
    [...list].sort((a, b) => a.sortOrder - b.sortOrder || a.departmentCode.localeCompare(b.departmentCode))
  const result: TreeRow[] = []
  const walk = (item: OrgChartItem, depth: number) => {
    const kids = children.get(item.departmentId) ?? []
    const isCollapsed = collapsed.has(item.departmentId)
    result.push({ ...item, depth, hasChildren: kids.length > 0, collapsed: isCollapsed })
    if (!isCollapsed) sorted(kids).forEach((kid) => walk(kid, depth + 1))
  }
  sorted(children.get(null)).forEach((root) => walk(root, 0))
  return result
}

function isDescendant(items: OrgChartItem[], ancestorId: number, nodeId: number): boolean {
  const parentOf = new Map(items.map((i) => [i.departmentId, i.parentDepartmentId]))
  let cursor = parentOf.get(nodeId) ?? null
  while (cursor !== null) {
    if (cursor === ancestorId) return true
    cursor = parentOf.get(cursor) ?? null
  }
  return false
}

/** 드래그 결과 반영: 형제 순서를 0,1,2… 로 다시 매긴다 */
function moveNode(items: OrgChartItem[], dragId: number, targetId: number, position: DropPosition): OrgChartItem[] {
  const target = items.find((i) => i.departmentId === targetId)!
  const newParent = position === 'inside' ? targetId : target.parentDepartmentId
  const siblings = items
    .filter((i) => i.parentDepartmentId === newParent && i.departmentId !== dragId)
    .sort((a, b) => a.sortOrder - b.sortOrder || a.departmentCode.localeCompare(b.departmentCode))
  const index =
    position === 'inside' ? siblings.length : siblings.findIndex((s) => s.departmentId === targetId) + (position === 'after' ? 1 : 0)
  const dragged = items.find((i) => i.departmentId === dragId)!
  siblings.splice(index, 0, dragged)
  const order = new Map(siblings.map((s, i) => [s.departmentId, i]))
  return items.map((i) =>
    i.departmentId === dragId
      ? { ...i, parentDepartmentId: newParent, sortOrder: order.get(i.departmentId)! }
      : order.has(i.departmentId)
        ? { ...i, sortOrder: order.get(i.departmentId)! }
        : i,
  )
}

/** 대기열이 빌 때까지 기다린다 (기다리는 사이 새로 줄 선 저장까지) */
async function drain(queue: { current: Promise<unknown> }) {
  let last: Promise<unknown>
  do {
    last = queue.current
    await last
  } while (last !== queue.current)
}

/** 목록에서 하나 고르는 팝업: 클릭으로 선택, 더블클릭 또는 [선택] 으로 확정 (사원 팝업과 같은 방식) */
function PickPopup<T>({
  title,
  rows,
  columns,
  emptyText,
  onPick,
  onClose,
}: {
  title: string
  rows: T[]
  columns: ColDef<T>[]
  emptyText: string
  onPick: (row: T) => void
  onClose: () => void
}) {
  const [picked, setPicked] = useState<T | null>(null)
  const choose = (row: T | null) => (row ? onPick(row) : window.alert('목록에서 선택하세요.'))
  return (
    <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/30" onMouseDown={onClose}>
      <div className="w-[480px] rounded bg-white shadow-xl" onMouseDown={(e) => e.stopPropagation()}>
        <div className="flex items-center justify-between rounded-t bg-brand px-4 py-2.5 text-white">
          <span className="font-bold">{title}</span>
          <button type="button" onClick={onClose} className="text-lg leading-none">
            ×
          </button>
        </div>
        <div className="p-4">
          {rows.length === 0 && <p className="mb-2 text-ink/60">{emptyText}</p>}
          <DataGrid<T>
            height={320}
            rowData={rows}
            columnDefs={columns}
            rowSelection={{ mode: 'singleRow', checkboxes: false, enableClickSelection: true }}
            onSelectionChanged={(e) => setPicked(e.api.getSelectedRows()[0] ?? null)}
            onRowDoubleClicked={(e) => choose(e.data ?? null)}
          />
          <div className="mt-3 flex justify-end gap-1">
            <ActionButton icon="check" onClick={() => choose(picked)}>
              선택
            </ActionButton>
            <button type="button" onClick={onClose} className="h-7 rounded-[3px] border border-line px-3 text-[12.5px]">
              닫기
            </button>
          </div>
          <p className="mt-2 flex items-center gap-1 text-[11.5px] text-ink/50">
            <Icon name="help" size={12} /> 행을 더블클릭하면 바로 선택됩니다.
          </p>
        </div>
      </div>
    </div>
  )
}

export default function OrgChartPage() {
  const [keyword, setKeyword] = useState('')
  const charts = useEditableRows<OrgChart>()
  const { load: loadCharts } = charts
  const [selected, setSelected] = useState<EditRow<OrgChart> | null>(null)
  const [items, setItems] = useState<OrgChartItem[]>([])
  const [collapsed, setCollapsed] = useState<Set<number>>(new Set())
  const [dropTarget, setDropTarget] = useState<{ id: number; position: DropPosition } | null>(null)
  const [menu, setMenu] = useState<{ x: number; y: number; row: TreeRow } | null>(null)
  const [addParent, setAddParent] = useState<TreeRow | null>(null)
  const [copySources, setCopySources] = useState<OrgChart[] | null>(null) // [조직도복사] 팝업의 확정 조직도 목록
  const [departments, setDepartments] = useState<Department[]>([])
  const [popup, setPopup] = useState<{ open: boolean; keyword: string; departmentId: number | null }>({ open: false, keyword: '', departmentId: null })
  const [chartApi, setChartApi] = useState<GridApi | null>(null)
  const [treeApi, setTreeApi] = useState<GridApi | null>(null)

  // 트리 구조(이동·하위부서 추가·삭제)는 바로 저장하고, [저장] 버튼은 부서장 변경만 저장한다.
  // 서버에 저장된 부서장 = savedHeads. 화면의 부서장이 이것과 다르면 '저장 안 한 변경'
  const savedHeads = useRef(new Map<number, number | null>())
  const saveQueue = useRef<Promise<unknown>>(Promise.resolve())
  // 조직도별 구조 저장 실패 횟수. 실패 전에 줄 선 같은 조직도의 구조 저장(실패한 변경을 포함한 트리)은 보내지 않는다
  const failCount = useRef(new Map<number, number>())
  // 저장이 끝났을 때 "지금" 선택된 조직도·트리를 보기 위해 (저장 중에 다른 조직도를 고를 수 있으므로)
  const selectedIdRef = useRef<number | null>(null)
  const itemsRef = useRef<OrgChartItem[]>([])
  useEffect(() => {
    selectedIdRef.current = selected?.id ?? null
    itemsRef.current = items
  })

  // 복사·[저장]·조직확정 처리 중에는 트리 편집을 막는다 (그 사이 만든 저장이 처리 결과를 덮어쓰거나 빠지지 않게)
  // 이벤트 처리에서 렌더 전에도 바로 보도록 ref 도 둔다
  const [working, setWorkingState] = useState(false)
  const workingRef = useRef(false)
  const setWorking = (busy: boolean) => {
    workingRef.current = busy
    setWorkingState(busy)
  }
  // 트리를 서버에서 다시 읽는 중에도 편집을 막는다 (화면 트리가 곧 바뀌므로)
  const [loading, setLoading] = useState(false)
  const loadingRef = useRef(false)
  const locked = () => loadingRef.current || workingRef.current
  // 트리를 통째로 바꿀 때(다시 읽기·복사)마다 1 씩 올린다. 바뀌기 전에 시작한 작업의 늦은 결과는 버린다
  const treeGen = useRef(0)
  const editable = !!selected?.id && !selected.confirmedYn && !working && !loading
  const editableRef = useRef(editable) // 부서장 칸 🔍 표시용 (컬럼 정의를 다시 만들지 않으려고 ref 로 읽음)
  const headDirty = items.some((i) => (i.headEmployeeId ?? null) !== (savedHeads.current.get(i.departmentId) ?? null))
  const hasChanges = charts.hasChanges || headDirty

  /** 조직도 트리를 서버에서 다시 읽는다. 화면에 반영했으면 true */
  const loadItems = useCallback(async (chart: OrgChart | null) => {
    const gen = ++treeGen.current
    const setBusy = (busy: boolean) => {
      loadingRef.current = busy
      setLoading(busy)
    }
    setCollapsed(new Set())
    if (!chart?.id) {
      savedHeads.current = new Map()
      setItems([])
      setBusy(false)
      return false
    }
    setBusy(true)
    try {
      // 줄 선 저장이 다 끝난 뒤 읽는다 (먼저 읽으면 저장 전 트리가 보이고, 그 위에서 한 편집이 앞 저장을 되돌린다)
      await drain(saveQueue)
      const loaded = await hrApi.orgChartItems(chart.id)
      if (gen !== treeGen.current) return false // 읽는 중에 다른 조직도를 골랐거나 다시 읽기 시작함
      savedHeads.current = new Map(loaded.map((i) => [i.departmentId, i.headEmployeeId ?? null]))
      setItems(loaded)
      return true
    } catch (e) {
      showError(e)
      if (gen === treeGen.current) {
        // 다른 조직도의 트리가 남아 그 위에서 편집·저장되지 않게 비운다
        savedHeads.current = new Map()
        setItems([])
      }
      return false
    } finally {
      if (gen === treeGen.current) setBusy(false)
    }
  }, [])

  const search = useCallback(
    async (keepId?: number | null, text: string = keyword) => {
      try {
        const [list, depts] = await Promise.all([hrApi.orgCharts(text), hrApi.departments()])
        loadCharts(list)
        setDepartments(depts)
        const current = list.find((c) => c.id === keepId) ?? list[0] ?? null
        setSelected(current ? ({ ...current, _key: `id-${current.id}` } as EditRow<OrgChart>) : null)
        await loadItems(current)
      } catch (e) {
        showError(e)
      }
    },
    [keyword, loadCharts, loadItems],
  )

  useEffect(() => {
    search()
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [])

  const rows = useMemo(() => flatten(items, collapsed), [items, collapsed])
  // ---------------- 저장·확정 ----------------

  /** 트리 통째로 저장 (미확정 조직도만). head: 각 부서에 보낼 부서장 */
  const saveTree = (chartId: number, list: OrgChartItem[], head: (i: OrgChartItem) => number | null) =>
    hrApi.saveOrgChartItems(
      chartId,
      flatten(list, new Set()).map((r) => ({
        departmentId: r.departmentId,
        parentDepartmentId: r.parentDepartmentId,
        sortOrder: r.sortOrder,
        headEmployeeId: head(r),
      })),
    )

  /**
   * 구조 변경(이동·하위부서 추가·삭제) 바로 저장. 부서장은 서버에 저장된 값을 보낸다 (부서장 변경은 [저장] 으로만).
   * 저장 요청은 앞 요청이 끝난 뒤 차례로 보낸다 (빨리 연달아 옮겨도 마지막 트리가 남게).
   * 실패하면 화면을 서버 상태로 다시 읽고, 저장 안 한 부서장 변경은 다시 적용한다 (화면과 DB 가 어긋나지 않게).
   * 저장 중에 다른 조직도를 골랐으면 결과 처리에서 화면 상태는 건드리지 않는다.
   */
  const saveStructure = (next: OrgChartItem[], message: string) => {
    // 다시 읽기·복사·저장·확정 중이면 곧 바뀔 화면 트리로 만든 저장이라 보내지 않는다
    if (!selected?.id || locked()) return
    const chart = selected
    const heads = new Map(savedHeads.current) // 이 조직도의 저장된 부서장 (요청 순간 기준. 실행 때 다른 조직도 값이 섞이지 않게)
    const fails = () => failCount.current.get(chart.id) ?? 0
    const failsAtRequest = fails()
    itemsRef.current = next // 화면이 다시 그려지기 전에 이어서 추가해도 이 트리 위에 쌓이게 (useEffect 반영은 렌더 뒤라 늦음)
    setItems(next)
    saveQueue.current = saveQueue.current
      // 앞 저장이 실패했으면 건너뜀: 이 트리는 실패한 변경 위에 만든 것이라 보내면 화면(다시 읽은 서버 상태)과 DB 가 어긋난다
      .then(() => (fails() === failsAtRequest ? saveTree(chart.id, next, (i) => heads.get(i.departmentId) ?? null) : null))
      .then(
        // savedHeads 는 그대로 둔다. 보낸 부서장이 곧 savedHeads 값이고, 그 뒤에 추가한 부서의 값도 지우지 않게
        // 저장이 끝났을 때 다른 조직도를 보고 있으면, 지금 보이는 조직도 일로 오해하지 않게 대상 이름을 붙인다
        (saved) => saved && window.alert(selectedIdRef.current === chart.id ? message : `[${chart.name}] ${message}`),
        (err) => {
          failCount.current.set(chart.id, fails() + 1)
          showError(err)
          if (selectedIdRef.current !== chart.id) return
          const pending = itemsRef.current.filter((i) => (i.headEmployeeId ?? null) !== (heads.get(i.departmentId) ?? null))
          // await 하지 않는다: loadItems 는 이 대기열이 끝나길 기다리므로 여기서 기다리면 서로 기다리게 된다.
          // loadItems 가 바로 편집을 잠그므로, 다시 읽는 동안 실패한 트리 위에서 한 편집은 보내지지 않는다
          void loadItems(chart).then(
            (loaded) =>
              loaded &&
              setItems((prev) =>
                prev.map((i) => {
                  const p = pending.find((x) => x.departmentId === i.departmentId)
                  return p
                    ? { ...i, headEmployeeId: p.headEmployeeId, headEmpNo: p.headEmpNo, headName: p.headName, headPositionName: p.headPositionName }
                    : i
                }),
              ),
          )
        },
      )
      .catch(() => undefined) // 결과 처리에서 예외가 나도 대기열은 다음 저장을 계속 받는다
  }

  const onSave = async () => {
    if (workingRef.current) return // 두 번 눌러 같은 새 조직도가 두 번 저장되지 않게
    await finishEditing(chartApi, treeApi)
    if (!charts.hasChanges && !headDirty) return window.alert('변경된 내용이 없습니다.') // 막 끝난 셀 편집까지 보려고 다시 읽음
    // 복사·다시 읽기 중에는 부서장을 저장할 수 없다. 건너뛰고 '저장되었습니다' 를 띄우면 변경이 조용히 사라진다
    if (headDirty && (!editable || locked())) {
      return window.alert('조직도 복사·조회가 끝난 뒤 다시 저장하세요.')
    }
    // 저장이 끝날 때까지 트리 편집을 막는다. 아래 부서장 저장은 지금 화면 트리(items)를 보내므로,
    // 그 사이 부서를 옮기면 그 이동이 이 저장으로 되돌아간다
    const failsAtClick = failCount.current.get(selected?.id ?? 0) ?? 0 // 조직도 목록 저장을 기다리는 사이 구조 저장이 실패할 수 있으므로 먼저 잡는다
    setWorking(true)
    let keepId = selected?.id ?? null
    let chartsSaved = false
    try {
      if (charts.hasChanges) {
        const before = new Set(charts.rows.map((r) => r.id).filter((id) => id))
        const saved = await hrApi.saveOrgCharts(
          charts.toBatch((r) => ({ id: r.id, revisionDate: r.revisionDate, name: r.name })),
        )
        // 새로 추가한 조직도를 선택 중이었다면 저장 후에도 그 조직도를 계속 보여준다
        if (!keepId) keepId = saved.find((c) => !before.has(c.id))?.id ?? null
        chartsSaved = true
      }
      if (headDirty && editable && selected) {
        // 부서장 변경 저장. 진행 중인 구조 저장이 끝난 뒤에 보낸다 (순서가 뒤바뀌어 옛 트리가 마지막에 저장되지 않게)
        // 앞의 구조 저장이 실패했으면 이 items 는 실패한 트리라 보내지 않는다 (화면은 이미 서버 상태로 다시 읽음)
        const chartId = selected.id
        const run = saveQueue.current.then(() => {
          if ((failCount.current.get(chartId) ?? 0) !== failsAtClick) {
            throw new Error('앞의 부서 이동·추가·삭제 저장이 실패해 부서장은 저장하지 않았습니다. 화면을 확인한 뒤 다시 저장하세요.')
          }
          return saveTree(chartId, items, (i) => i.headEmployeeId ?? null)
        })
        saveQueue.current = run.catch(() => undefined) // 실패해도 대기열은 다음 저장을 계속 받는다
        await run
      }
      window.alert('저장되었습니다.')
      await search(keepId)
    } catch (e) {
      showError(e)
      // 조직도 목록은 저장됐는데 부서장 저장이 실패했으면 목록을 서버 상태로 (그대로 두면 다시 [저장] 때 새 조직도가 또 생김)
      if (chartsSaved) await search(keepId)
    } finally {
      setWorking(false)
    }
  }

  const runOnSelected = async (action: 'confirm' | 'cancel') => {
    if (workingRef.current) return // 처리 중 다시 누르면 무시
    // 트리를 읽는 중이면 화면 트리가 아직 앞 조직도라, 아래 부서장 경고가 다른 조직도 기준으로 나온다
    if (loadingRef.current) return window.alert('처리 중입니다. 잠시 후 다시 하세요.')
    if (hasChanges) return window.alert('저장하지 않은 변경 내용이 있습니다. 먼저 저장하세요.')
    if (!selected?.id) return window.alert('조직도를 선택하세요.')
    const chart = selected
    // 하위부서 추가는 부서장을 비워 두므로, 확정하면 그 부서의 지금 부서장이 지워진다는 걸 미리 알린다.
    // 지금 부서장이 있는 사용 부서만 (원래 비어 있던 부서·사용 중지 부서는 확정해도 부서장이 바뀌지 않음)
    const currentHead = new Map(departments.map((d) => [d.id, d.headEmployeeId]))
    const losing = items
      .filter((i) => i.parentDepartmentId !== null && i.useYn && i.headEmployeeId === null && currentHead.get(i.departmentId) != null)
      .map((i) => i.departmentName)
    const noHeadText =
      losing.length === 0
        ? ''
        : `\n\n지금 부서장이 있는 부서 ${losing.length}개가 이 조직도에서 부서장이 비어 있어, 부서장이 지워집니다:\n${losing.slice(0, 10).join(', ')}${losing.length > 10 ? ' 외' : ''}`
    const message =
      action === 'confirm'
        ? `[${chart.name}] 을(를) 확정하시겠습니까?\n부서의 상위부서·순서·부서장이 이 조직도대로 바뀝니다.${noHeadText}`
        : `[${chart.name}] 확정을 취소하시겠습니까?\n직전에 확정한 조직도로 되돌아갑니다.`
    if (!window.confirm(message)) return
    const failsAtClick = failCount.current.get(chart.id) ?? 0
    setWorking(true) // 확정이 끝날 때까지 트리 편집을 막는다 (그 사이 옮긴 부서가 확정에서 빠지지 않게)
    try {
      // 줄 선 구조 저장(이동·추가·삭제)이 끝난 뒤 확정한다. 먼저 확정하면 옛 트리로 확정되고 그 저장은 거부된다
      await drain(saveQueue)
      if ((failCount.current.get(chart.id) ?? 0) !== failsAtClick) {
        throw new Error('앞의 부서 이동·추가·삭제 저장이 실패해 처리하지 않았습니다. 화면을 확인한 뒤 다시 하세요.')
      }
      if (action === 'confirm') await hrApi.confirmOrgChart(chart.id)
      else await hrApi.cancelOrgChart(chart.id)
      window.alert(action === 'confirm' ? '조직이 확정되었습니다.' : '조직확정이 취소되었습니다.')
      await search(chart.id)
    } catch (e) {
      showError(e)
    } finally {
      setWorking(false)
    }
  }

  /** [조직도복사] 확정된 조직도 목록을 띄운다 */
  const onOpenCopy = async () => {
    if (!confirmDiscard(headDirty)) return
    try {
      setCopySources((await hrApi.orgCharts()).filter((c) => c.confirmedYn))
    } catch (e) {
      showError(e)
    }
  }

  /** 고른 확정 조직도의 트리로 지금 조직도의 트리를 바꾼다. 진행 중인 구조 저장이 끝난 뒤에 보낸다 */
  const onCopyFrom = async (source: OrgChart) => {
    if (!selected?.id) return
    // 다시 읽는 중에 복사하면 treeGen 이 바뀌어 그 읽기가 잠금을 못 풀고 화면이 계속 잠긴다
    if (locked()) return window.alert('처리 중입니다. 잠시 후 다시 하세요.')
    const chart = selected
    if (!window.confirm(`[${chart.name}] 세부 목록을 [${source.name}] 조직도로 바꾸시겠습니까?`)) return
    setCopySources(null)
    setWorking(true)
    const gen = ++treeGen.current // 복사 전에 시작한 하위부서 추가가 복사 결과를 덮어쓰지 않게
    try {
      const run = saveQueue.current.then(() => hrApi.copyOrgChart(chart.id, source.id))
      saveQueue.current = run.catch(() => undefined)
      const copied = await run
      // 복사 중에 다른 조직도를 골랐거나 다시 읽었으면 그쪽 결과가 맞다 (다시 읽기는 복사가 끝난 뒤 읽음)
      if (gen === treeGen.current) {
        savedHeads.current = new Map(copied.map((i) => [i.departmentId, i.headEmployeeId ?? null]))
        setCollapsed(new Set())
        setItems(copied)
      }
      // 그사이 다른 조직도를 골랐으면 지금 보이는 조직도가 복사된 것처럼 보이지 않게 대상 이름을 밝힌다
      window.alert(gen === treeGen.current ? '복사되었습니다.' : `[${chart.name}] 에 복사되었습니다.`)
    } catch (e) {
      showError(e)
    } finally {
      setWorking(false)
    }
  }

  // ---------------- 트리 편집 ----------------

  const dropPosition = (e: RowDragMoveEvent | RowDragEndEvent): DropPosition | null => {
    const over = e.overNode
    if (!over?.data || over.rowTop == null) return null
    // 최상위 부서(회사)는 고정: 그 위·아래(= 최상위)로는 못 가고 하위로만 들어간다
    if (over.data.depth === 0) return 'inside'
    const height = over.rowHeight ?? 32
    const offset = e.y - over.rowTop
    // 행을 3등분: 위 1/3 = 위로(앞), 가운데 = 하위로, 아래 1/3 = 아래로(뒤). (1/4 로 하면 경계 폭이 8px 뿐이라 거의 하위로만 들어감)
    return offset < height / 3 ? 'before' : offset > (height * 2) / 3 ? 'after' : 'inside'
  }

  /** 드래그로 옮기면 바로 저장하고 '이동되었습니다.' 알림 */
  const onRowDragEnd = (e: RowDragEndEvent<TreeRow>) => {
    setDropTarget(null)
    if (!editable || !selected) return
    // 잠금 직후(화면이 다시 그려지기 전) 놓은 드래그는 저장하지 않으므로 알린다
    if (locked()) return window.alert('처리 중입니다. 잠시 후 다시 옮기세요.')
    const dragged = e.node.data
    const target = e.overNode?.data
    const position = dropPosition(e)
    if (!dragged || !target || !position || dragged.departmentId === target.departmentId) return
    if (isDescendant(items, dragged.departmentId, target.departmentId)) {
      window.alert('부서를 자기 하위 부서로 옮길 수 없습니다.')
      return
    }
    if (position === 'inside') setCollapsed((prev) => new Set([...prev].filter((id) => id !== target.departmentId)))
    const next = moveNode(items, dragged.departmentId, target.departmentId, position)
    // 제자리에 놓았으면(상위·순서 그대로) 저장하지 않는다
    // (순서 번호 값이 아니라 화면에 보이는 순서·상위로 비교: 번호가 비거나 겹쳐 있어도 moveNode 는 0,1,2… 로 다시 매기므로)
    const before = flatten(items, new Set())
    const after = flatten(next, new Set())
    if (after.every((r, i) => r.departmentId === before[i].departmentId && r.parentDepartmentId === before[i].parentDepartmentId)) return
    saveStructure(next, '이동되었습니다.')
  }

  /** 부서장 변경은 화면에만 반영하고 [저장] 으로 저장한다 */
  const setHead = (departmentId: number, employee: EmployeeSummary | null) => {
    // 다시 읽는 중에 바꾸면 읽기 결과가 덮어써 조용히 사라진다
    if (locked()) return window.alert('처리 중입니다. 잠시 후 다시 지정하세요.')
    setItems(
      items.map((i) =>
        i.departmentId === departmentId
          ? {
              ...i,
              headEmployeeId: employee?.id ?? null,
              headEmpNo: employee?.empNo ?? null,
              headName: employee?.name ?? null,
              headPositionName: employee?.positionName ?? null,
            }
          : i,
      ),
    )
  }

  /** 하위부서 추가. 부서장은 비워 두고, 부서장 칸 🔍 로 지정한 뒤 [저장] 한다 (자동 지정하면 사원이 부서장이 될 수 있음) */
  const addDepartment = (parent: TreeRow | null, department: Department) => {
    // 팝업을 띄운 사이 트리가 다시 읽히는 중이면, 곧 바뀔 트리에 추가하게 되므로 막는다
    if (locked()) return window.alert('처리 중입니다. 잠시 후 다시 추가하세요.')
    const current = itemsRef.current
    // 팝업을 연 사이 트리가 다시 읽혀 이미 들어온 부서면 중복 행이 생기므로 막는다
    if (current.some((i) => i.departmentId === department.id)) return window.alert(`[${department.name}] 은(는) 이미 조직도에 있습니다.`)
    savedHeads.current.set(department.id, null) // 부서장 없음 = 저장된 값과 같음 → '저장 안 한 변경' 아님
    const siblings = current.filter((i) => i.parentDepartmentId === (parent?.departmentId ?? null))
    saveStructure([
      ...current,
      {
        departmentId: department.id,
        departmentCode: department.code,
        departmentName: department.name,
        parentDepartmentId: parent?.departmentId ?? null,
        sortOrder: Math.max(-1, ...siblings.map((s) => s.sortOrder)) + 1, // 맨 뒤. 삭제로 번호가 비어 있어도 기존 부서와 겹치지 않게
        depth: 0,
        headEmployeeId: null,
        headEmpNo: null,
        headName: null,
        headPositionName: null,
        useYn: department.useYn,
      },
    ], '추가되었습니다.')
  }

  const removeDepartment = (row: TreeRow) => {
    if (locked()) return window.alert('처리 중입니다. 잠시 후 다시 삭제하세요.')
    if (items.some((i) => i.parentDepartmentId === row.departmentId)) {
      window.alert('하위 부서가 있는 부서는 삭제할 수 없습니다. 하위 부서를 먼저 옮기거나 삭제하세요.')
      return
    }
    saveStructure(items.filter((i) => i.departmentId !== row.departmentId), '삭제되었습니다.')
  }

  const notInChart = departments.filter((d) => d.useYn && !items.some((i) => i.departmentId === d.id))

  // ---------------- 컬럼 ----------------

  const chartColumns = useMemo<ColDef[]>(() => {
    const draft = (r: { _state?: string; confirmedYn?: unknown }) => r._state === 'C' || r.confirmedYn === false
    return [
      rowNoCol(),
      stateCol(),
      dateCol('revisionDate', '개정일자', { required: true, width: 120, editable: draft }),
      textCol('name', '조직도명', { required: true, flex: 1, editable: draft }),
      checkCol('confirmedYn', '확정', { width: 60, editable: false }),
    ]
  }, [])

  const treeColumns = useMemo<ColDef<TreeRow>[]>(
    () => [
      // 최상위 부서(회사)는 고정이라 끌 수 없다. 편집 가능 여부는 그리드의 suppressRowDrag 로 끈다
      // (rowDrag 함수는 행을 그릴 때만 판단해서, 읽는 중(잠김)에 그려진 행은 잠금이 풀려도 손잡이가 숨은 채로 남음)
      { colId: '_drag', headerName: '', width: 36, rowDrag: (p) => p.data?.depth !== 0, pinned: 'left' },
      { ...rowNoCol(), pinned: undefined } as ColDef<TreeRow>,
      { field: 'departmentCode', headerName: '부서코드', width: 100, headerClass: 'required-header', cellStyle: { textAlign: 'center' } },
      {
        field: 'departmentName',
        headerName: '부서명',
        headerClass: 'required-header',
        flex: 1,
        minWidth: 240,
        cellRenderer: (p: ICellRendererParams<TreeRow>) => {
          const row = p.data!
          return (
            <div className="flex items-center" style={{ paddingLeft: row.depth * 18 }}>
              {row.hasChildren ? (
                <button
                  type="button"
                  className="mr-1 text-ink/60"
                  onClick={() =>
                    setCollapsed((prev) => {
                      const next = new Set(prev)
                      if (next.has(row.departmentId)) next.delete(row.departmentId)
                      else next.add(row.departmentId)
                      return next
                    })
                  }
                >
                  <Icon name={row.collapsed ? 'chevron' : 'down'} size={12} />
                </button>
              ) : (
                <span className="mr-1 inline-block w-3" />
              )}
              <span className={row.depth === 0 ? 'font-bold' : ''}>{row.departmentName}</span>
            </div>
          )
        },
      },
      // 사번은 읽기 전용. 부서장은 부서장 칸의 🔍 버튼(사원 팝업)으로만 고른다
      { field: 'headEmpNo', headerName: '사번', width: 110, cellClass: 'cell-readonly', cellStyle: { textAlign: 'center' } },
      {
        field: 'headName',
        headerName: '부서장',
        width: 110,
        cellRenderer: (p: ICellRendererParams<TreeRow>) => (
          // 이름은 가운데, 🔍 버튼은 오른쪽 끝에 겹쳐 둔다 (버튼 유무와 상관없이 이름 위치가 같도록)
          <div className="relative flex h-full items-center justify-center">
            <span>{p.value}</span>
            {/* 최상위 부서(회사)는 부서장을 두지 않는다 */}
            {editableRef.current && p.data?.depth !== 0 && (
              <span className="absolute right-0">
                <CellSearchButton
                  title="부서장 검색"
                  onOpen={() => setPopup({ open: true, keyword: p.data?.headEmpNo ?? '', departmentId: p.data!.departmentId })}
                />
              </span>
            )}
          </div>
        ),
      },
      { field: 'headPositionName', headerName: '직위', width: 100, cellStyle: { textAlign: 'center' } },
      checkCol('useYn', '사용여부', { width: 80, editable: false }) as ColDef<TreeRow>,
    ],
    [],
  )
  // 컬럼 정의를 고정해 두고(바뀌면 넓힌 열 폭이 풀림) 편집 가능 여부가 바뀌면 부서장 칸만 다시 그린다
  useEffect(() => {
    editableRef.current = editable
    treeApi?.refreshCells({ columns: ['headName'], force: true })
  }, [editable, treeApi])

  return (
    <div onClick={() => setMenu(null)}>
      <PageHeader title="조직도" path={['경영정보', '인사관리', '조직관리', '조직도']}>
        <ActionButton icon="check" disabled={!selected?.id || selected.confirmedYn} onClick={() => runOnSelected('confirm')}>
          조직확정
        </ActionButton>
        <ActionButton icon="cancel" disabled={!selected?.confirmedYn} onClick={() => runOnSelected('cancel')}>
          조직확정취소
        </ActionButton>
        <ActionButton
          icon="print"
          onClick={() => {
            if (!selected) return window.alert('출력할 조직도를 선택하세요.')
            // 접힌 부서도 모두 펼쳐서 찍고, 단계는 부서명 앞 들여쓰기로 보인다
            const rows = flatten(items, new Set()).map((r) => ({
              departmentCode: r.departmentCode,
              departmentName: `${'　'.repeat(r.depth)}${r.departmentName}`,
              headEmpNo: r.headEmpNo,
              headName: r.headName,
              headPositionName: r.headPositionName,
              useYn: r.useYn ? 'Y' : 'N',
            }))
            printReport('hr/OrgChart.rpt', '조직도', { grdR01: rows }, condParams([
              `조직도 : ${selected.name ?? ''}`,
              `개정일자 : ${selected.revisionDate ?? ''}`,
              `확정 : ${selected.confirmedYn ? '확정' : '미확정'}`,
            ]))
          }}
        >
          출력
        </ActionButton>
        <ActionButton icon="save" onClick={onSave}>저장</ActionButton>
        <ActionButton icon="search" onClick={() => confirmDiscard(hasChanges) && search(selected?.id)}>조회</ActionButton>
        <ActionButton
          icon="reset"
          onClick={() => {
            if (!confirmDiscard(hasChanges)) return
            setKeyword('')
            search(null, '')
          }}
        >
          초기화
        </ActionButton>
      </PageHeader>

      <SearchPanel>
        <SearchField label="조직도명">
          <input
            className={`${inputClass} w-64`}
            value={keyword}
            onChange={(e) => setKeyword(e.target.value)}
            onKeyDown={(e) => e.key === 'Enter' && confirmDiscard(hasChanges) && search(selected?.id)}
          />
        </SearchField>
        <div className="flex flex-1 items-center justify-center px-4 text-center text-[12px] font-bold text-brand">
          ***마우스 선택. 이동부서의 중앙에 놓으면 하위부서, 위쪽 경계는 위로, 아래쪽 경계는 아래로 이동, 부서추가/삭제는 마우스 우클릭***
        </div>
      </SearchPanel>

      <div className="flex gap-4">
        <div className="w-[38%] min-w-[420px]">
          <SectionHeader title="조직도 목록" count={charts.rows.length}>
            <ToolButton
              icon="plus"
              onClick={() => {
                if (!confirmDiscard(headDirty)) return
                const today = todayText()
                const row = charts.add({ revisionDate: today, name: `${today} 조직도`, confirmedYn: false }, true)
                setSelected(row)
                loadItems(null)
              }}
            >
              조직추가
            </ToolButton>
            <ToolButton
              icon="minus"
              onClick={() => {
                const rows = (chartApi?.getSelectedRows() ?? []) as EditRow<OrgChart>[]
                if (rows.length === 0) return window.alert('삭제할 조직도를 선택하세요.')
                if (rows.some((r) => r.confirmedYn)) return window.alert('확정된 조직도는 삭제할 수 없습니다.')
                charts.removeRows(rows)
                chartApi?.deselectAll()
              }}
            >
              조직삭제
            </ToolButton>
            <ToolButton icon="excel" onClick={() => exportCsv(chartApi, '조직도목록')}>엑셀</ToolButton>
          </SectionHeader>
          <DataGrid<EditRow<OrgChart>>
            height="calc(100vh - 290px)"
            rowData={charts.rows}
            columnDefs={chartColumns}
            rowSelection={{ mode: 'multiRow', checkboxes: true, headerCheckbox: true, enableClickSelection: false }}
            rowClassRules={{
              'row-deleted': (p) => p.data?._state === 'D',
              'row-current': (p) => !!p.data && p.data._key === selected?._key,
            }}
            onRowClicked={(e) => {
              if (!e.data || e.data._key === selected?._key) return
              if (!confirmDiscard(headDirty)) return
              setSelected(e.data)
              loadItems(e.data)
            }}
            onCellValueChanged={(e) => e.data && charts.markChanged(e.data)}
            onApi={setChartApi}
          />
        </div>

        <div className="min-w-0 flex-1">
          <SectionHeader title="조직도 세부 목록" count={items.length}>
            {selected?.confirmedYn && <span className="mr-2 self-center text-[12px] text-brand">확정된 조직도는 수정할 수 없습니다.</span>}
            {selected && !selected.id && <span className="mr-2 self-center text-[12px] text-orange-500">저장하면 최상위 부서만 들어갑니다.</span>}
            <ToolButton icon="copy" disabled={!editable} onClick={onOpenCopy}>조직도복사</ToolButton>
            <ToolButton icon="excel" onClick={() => exportCsv(treeApi, '조직도')}>엑셀</ToolButton>
          </SectionHeader>
          <DataGrid<TreeRow>
            height="calc(100vh - 290px)"
            rowData={rows}
            columnDefs={treeColumns}
            getRowId={treeRowId}
            suppressRowDrag={!editable}
            suppressMoveWhenRowDragging
            preventDefaultOnContextMenu
            rowClassRules={{
              'drop-into': (p) => !!p.data && dropTarget?.id === p.data.departmentId && dropTarget.position === 'inside',
              'drop-before': (p) => !!p.data && dropTarget?.id === p.data.departmentId && dropTarget.position === 'before',
              'drop-after': (p) => !!p.data && dropTarget?.id === p.data.departmentId && dropTarget.position === 'after',
            }}
            onRowDragMove={(e) => {
              const position = dropPosition(e)
              const id = e.overNode?.data?.departmentId
              if (id !== undefined && position) setDropTarget({ id, position })
            }}
            onRowDragLeave={() => setDropTarget(null)}
            // 부서명 칸의 들여쓰기·펼침 화살표는 depth·하위 유무로 그리는데, 부서명 값이 같으면 AG Grid 가 칸을 다시 그리지 않는다
            // → 이동 후 예전 들여쓰기가 남는 문제. 데이터가 바뀔 때마다 부서명 칸을 강제로 다시 그린다
            onRowDataUpdated={(e) => e.api.refreshCells({ columns: ['departmentName'], force: true })}
            onRowDragEnd={onRowDragEnd}
            onCellContextMenu={(e) => {
              if (!editable || !e.data) return
              const mouse = e.event as MouseEvent
              setMenu({ x: mouse.clientX, y: mouse.clientY, row: e.data })
            }}
            onApi={setTreeApi}
          />
        </div>
      </div>

      {/* 우클릭 메뉴 */}
      {menu && (
        <div
          className="fixed z-40 w-40 overflow-hidden rounded border border-line bg-white text-[12.5px] shadow-lg"
          style={{ left: menu.x, top: menu.y }}
          onClick={(e) => e.stopPropagation()}
        >
          <button type="button" className="block w-full px-3 py-2 text-left hover:bg-brand/10" onClick={() => { setAddParent(menu.row); setMenu(null) }}>
            하위부서 추가
          </button>
          {/* 최상위 부서(회사)는 고정: 삭제하지 않는다 */}
          {menu.row.depth !== 0 && (
            <button type="button" className="block w-full px-3 py-2 text-left hover:bg-brand/10" onClick={() => { removeDepartment(menu.row); setMenu(null) }}>
              부서 삭제
            </button>
          )}
          {/* 회사는 부서장을 두지 않지만, 예전 데이터·복사로 들어온 부서장(퇴사자면 저장이 막힘)은 지울 수 있게 */}
          {(menu.row.depth !== 0 || menu.row.headEmployeeId) && (
            <button type="button" className="block w-full px-3 py-2 text-left hover:bg-brand/10" onClick={() => { setHead(menu.row.departmentId, null); setMenu(null) }}>
              부서장 지우기
            </button>
          )}
        </div>
      )}

      {/* 하위부서 추가: 아직 조직도에 없는 부서 중에서 고른다 */}
      {addParent && (
        <PickPopup<Department>
          title={`[${addParent.departmentName}] 하위부서 추가`}
          rows={notInChart}
          columns={[
            { field: 'code', headerName: '부서코드', width: 100, cellStyle: { textAlign: 'center' } },
            { field: 'name', headerName: '부서명', flex: 1 },
          ]}
          emptyText="추가할 부서가 없습니다. 부서코드 화면에서 먼저 등록하세요."
          onPick={(d) => {
            addDepartment(addParent, d)
            setAddParent(null)
          }}
          onClose={() => setAddParent(null)}
        />
      )}

      {/* 조직도복사: 이전에 확정한 조직도 중에서 고른다 */}
      {copySources && (
        <PickPopup<OrgChart>
          title="조직도복사 (확정된 조직도)"
          rows={copySources}
          columns={[
            { field: 'revisionDate', headerName: '개정일자', width: 110, cellStyle: { textAlign: 'center' } },
            { field: 'name', headerName: '조직도명', flex: 1 },
          ]}
          emptyText="확정된 조직도가 없습니다."
          onPick={onCopyFrom}
          onClose={() => setCopySources(null)}
        />
      )}

      <EmployeePopup
        open={popup.open}
        initialKeyword={popup.keyword}
        onClose={() => setPopup({ open: false, keyword: '', departmentId: null })}
        onSelect={(employee) => popup.departmentId !== null && setHead(popup.departmentId, employee)}
      />
    </div>
  )
}
