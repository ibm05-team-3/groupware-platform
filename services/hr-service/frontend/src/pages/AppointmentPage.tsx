import type { ColDef, GridApi, ICellRendererParams } from 'ag-grid-community'
import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { showError } from '../api/client'
import { hrApi } from '../api/hrApi'
import type { Appointment, AppointmentItem, AppointmentStatus, Department, EmployeeSummary, Grade, Job, Position } from '../api/types'
import EmployeePopup, { CellSearchButton } from '../components/EmployeePopup'
import { Cell, Label, ReadOnly, Select, Text } from '../components/form'
import { ActionButton, inputClass, PageHeader, SearchField, SearchPanel, SectionHeader, ToolButton } from '../components/ui'
import { dateCol, numberCol, rowNoCol, selectCol, stateCol, textCol } from '../grid/columns'
import DataGrid from '../grid/DataGrid'
import { confirmDiscard, useEditableRows, type EditRow, finishEditing } from '../grid/editableRows'
import { GROUPS, useCommonCodes } from '../hooks/useCommonCodes'
import { condParams, printReport } from '../report/report'
import { todayText } from '../utils/date'
import { exportCsv } from '../utils/excel'

/** 대상자 그리드 행 (행추가한 행은 id 가 없다) */
type ItemRow = Omit<AppointmentItem, 'id'> & { id: number | null }
type HeaderRow = Appointment

const STATUS_LABEL: Record<AppointmentStatus, string> = { DRAFT: '작성중', CONFIRMED: '확정처리' }

const monthText = (d: Date) => `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}`
const lastDay = (month: string) => {
  const [y, m] = month.split('-').map(Number)
  return `${month}-${String(new Date(y, m, 0).getDate()).padStart(2, '0')}`
}

function defaultPeriod() {
  const now = new Date()
  return {
    from: monthText(new Date(now.getFullYear(), now.getMonth() - 6, 1)),
    to: monthText(new Date(now.getFullYear(), now.getMonth() + 2, 1)),
  }
}

/** 발령목록 오른쪽 폼: 넓은 화면은 한 줄에 4항목, 좁은 화면(2xl 미만)은 2항목 (값 칸이 너무 좁아지지 않게) */
const FORM_GRID = 'grid grid-cols-[100px_1fr_100px_1fr] border-t border-ink/70 2xl:grid-cols-[100px_1fr_100px_1fr_100px_1fr_100px_1fr]'

/** 기준정보 → 선택 목록. 미사용은 콤보에서 숨기고, 저장된 값이면 이름(미사용)으로 표시 */
const toOption = (o: { id: number; name: string; useYn: boolean }) =>
  o.useYn ? { value: o.id, label: o.name } : { value: o.id, label: `${o.name}(미사용)`, disabled: true }

/** 그리드 행 → 저장 요청 (AppointmentItemRequest) */
const toItemRequest = (r: EditRow<ItemRow>) => ({
  id: r.id,
  employeeId: r.employeeId,
  // 채용 발령에서만 쓰는 새 직원 정보 (다른 발령은 서버가 보지 않음)
  empNo: r.empNo,
  name: r.employeeName,
  recruitTypeCode: r.recruitTypeCode,
  hireDate: r.hireDate,
  targetDepartmentId: r.targetDepartmentId,
  targetPositionId: r.targetPositionId,
  targetGradeId: r.targetGradeId,
  targetJobId: r.targetJobId,
  targetEmploymentTypeCode: r.targetEmploymentTypeCode,
  targetJobFamilyCode: r.targetJobFamilyCode,
  targetWorkplaceCode: r.targetWorkplaceCode,
  endDate: r.endDate,
  expectedEndDate: r.expectedEndDate,
  payRate: r.payRate,
  excludeServiceYn: r.excludeServiceYn,
  contractEndDate: r.contractEndDate,
  remark: r.remark,
})

/** 서버가 준 다음 사번(base)이 아직 저장 안 한 채용 행 사번(taken)과 겹치지 않게, 그중 가장 큰 것 + 1 (자릿수 유지) */
const nextEmpNo = (base: string, taken: string[]) =>
  taken.reduce(
    (next, no) => (/^\d+$/.test(no) && Number(no) >= Number(next) ? String(Number(no) + 1).padStart(no.length, '0') : next),
    base,
  )

/** 사번 팝업에서 고른 직원 → 행의 "현재" 값 + 발령 값 기본(= 현재 값) */
function applyEmployee(row: EditRow<ItemRow>, e: EmployeeSummary) {
  Object.assign(row, {
    employeeId: e.id,
    empNo: e.empNo,
    employeeName: e.name,
    hireDate: e.hireDate,
    recruitTypeCode: e.recruitTypeCode,
    currentStatus: e.status,
    currentDepartmentId: e.departmentId,
    currentDepartmentName: e.departmentName,
    currentPositionId: e.positionId,
    currentPositionName: e.positionName,
    currentGradeId: e.gradeId,
    currentGradeName: e.gradeName,
    currentJobId: e.jobId,
    currentJobName: e.jobName,
    currentEmploymentTypeCode: e.employmentTypeCode,
    currentJobFamilyCode: e.jobFamilyCode,
    currentWorkplaceCode: e.workplaceCode,
    targetDepartmentId: e.departmentId,
    targetPositionId: e.positionId,
    targetGradeId: e.gradeId,
    targetJobId: e.jobId,
    targetEmploymentTypeCode: e.employmentTypeCode,
    targetJobFamilyCode: e.jobFamilyCode,
    targetWorkplaceCode: e.workplaceCode,
  })
}

/**
 * 발령등록.
 *  위: 발령 문서(문서번호·발령일자·발령구분·발령명 …) — 작성중 → [확정처리] 시 직원 정보에 반영
 *  아래: 선택한 발령의 대상자 그리드 — 사번(팝업)으로 직원을 넣고 발령부서·직위·직급 등을 셀에서 바로 입력
 */
export default function AppointmentPage() {
  const codes = useCommonCodes([GROUPS.APPOINTMENT_TYPE, GROUPS.EMPLOYMENT_TYPE, GROUPS.JOB_FAMILY, GROUPS.WORKPLACE, GROUPS.RECRUIT_TYPE])
  const [period, setPeriod] = useState(defaultPeriod)
  const [typeCode, setTypeCode] = useState('')
  const [status, setStatus] = useState<AppointmentStatus | ''>('')
  const [selected, setSelected] = useState<EditRow<HeaderRow> | null>(null)
  const [headerApi, setHeaderApi] = useState<GridApi | null>(null)
  const [itemApi, setItemApi] = useState<GridApi | null>(null)
  const [currentKey, setCurrentKey] = useState<string | null>(null) // 오른쪽 폼에 보이는 대상자 행
  const [popup, setPopup] = useState<{ open: boolean; keyword: string; rowKey: string | null }>({ open: false, keyword: '', rowKey: null })
  const [org, setOrg] = useState<{ departments: Department[]; positions: Position[]; grades: Grade[]; jobs: Job[] }>({
    departments: [],
    positions: [],
    grades: [],
    jobs: [],
  })
  const headers = useEditableRows<HeaderRow>()
  const items = useEditableRows<ItemRow>()
  const { load: loadHeaders } = headers
  const { load: loadItems } = items

  useEffect(() => {
    // 미사용도 읽는다: 저장된 발령부서 등이 미사용이면 빈칸·숫자 대신 '이름(미사용)' 으로 보이게 (새로 고를 수는 없음)
    Promise.all([hrApi.departments({ useYn: 'ALL' }), hrApi.positions('ALL'), hrApi.grades('ALL'), hrApi.jobs('ALL')])
      .then(([departments, positions, grades, jobs]) => setOrg({ departments, positions, grades, jobs }))
      .catch(showError)
  }, [])

  const itemsSeq = useRef(0) // 대상자 조회 순번: 발령을 빠르게 바꿔 누르면 늦게 온 앞 발령 대상자는 버린다
  const loadItemsOf = useCallback(
    /** keepItemId: 저장 후 다시 읽을 때 보고 있던 대상자를 계속 보여 준다 (없으면 첫 대상자) */
    async (appointment: HeaderRow | null, keepItemId?: number | null) => {
      const seq = ++itemsSeq.current
      setCurrentKey(null)
      if (!appointment?.id) return loadItems([])
      try {
        const list = await hrApi.appointmentItems(appointment.id)
        if (seq !== itemsSeq.current) return
        loadItems(list)
        const current = list.find((i) => i.id === keepItemId) ?? list[0]
        setCurrentKey(current ? `id-${current.id}` : null) // load() 가 붙이는 _key 와 같은 규칙
      } catch (e) {
        if (seq === itemsSeq.current) showError(e)
      }
    },
    [loadItems],
  )

  /** 조회조건대로 발령 목록을 읽어 위 그리드에 넣는다. p·f 를 주면 그 조건으로 (초기화처럼 화면 값이 아직 안 바뀐 때) */
  const loadHeaderList = useCallback(async (p = period, f = { typeCode, status }) => {
    const list = await hrApi.appointments({
      from: `${p.from}-01`,
      to: lastDay(p.to),
      typeCode: f.typeCode || undefined,
      status: f.status || undefined,
    })
    loadHeaders(list)
    return list
  }, [period, typeCode, status, loadHeaders])

  const search = useCallback(
    async (keepId?: number | null, keepItemId?: number | null, p?: typeof period, f?: { typeCode: string; status: AppointmentStatus | '' }) => {
      try {
        const list = await loadHeaderList(p, f)
        const current = list.find((a) => a.id === keepId) ?? list[0] ?? null
        setSelected(current ? ({ ...current, _key: `id-${current.id}` } as EditRow<HeaderRow>) : null)
        await loadItemsOf(current, keepItemId)
      } catch (e) {
        showError(e)
      }
    },
    [loadHeaderList, loadItemsOf],
  )

  useEffect(() => {
    search()
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [])

  const hasChanges = headers.hasChanges || items.hasChanges
  const isDraft = !!selected?.id && selected.status === 'DRAFT'
  /** 발령구분의 참조1 = 처리 방식 (HIRE 채용, LEAVE 휴직, RETURN 복직, RESIGN 퇴직, 그 밖은 일반) */
  const kindOf = useCallback(
    (typeCode: string | null | undefined) =>
      codes.byGroup.get(GROUPS.APPOINTMENT_TYPE)?.find((c) => c.code === typeCode)?.ref1?.trim().toUpperCase() ?? '',
    [codes.byGroup],
  )
  const isHireType = useCallback((typeCode: string | null | undefined) => kindOf(typeCode) === 'HIRE', [kindOf])
  // 위 그리드에서 고친(저장 전) 발령구분을 봐야 하므로 그리드 행에서 읽는다 (조회 때 자동 선택된 selected 는 복사본)
  const selectedRow = headers.rows.find((r) => r._key === selected?._key) ?? selected
  const isHire = isHireType(selectedRow?.appointmentTypeCode)
  // 휴직·복직·퇴직은 근무상태만 바뀌어 주발령정보(발령부서~발령직급)를 쓰지 않는다 → 잠그고 비워 둔다 (서버도 저장하지 않음)
  // 목록은 서버 AppointmentKind.statusOnly() 와 같아야 한다
  const statusOnly = ['LEAVE', 'RETURN', 'RESIGN'].includes(kindOf(selectedRow?.appointmentTypeCode))

  // ---------------- 저장 / 확정 ----------------

  const onSave = async () => {
    await finishEditing(headerApi, itemApi)
    if (!headers.hasChanges && !items.hasChanges) return window.alert('변경된 내용이 없습니다.') // 막 끝난 셀 편집까지 보려고 다시 읽음
    const noType = headers.rows.findIndex((r) => r._state !== 'D' && !r.appointmentTypeCode)
    if (noType >= 0) return window.alert(`발령등록 ${noType + 1}행: 발령구분을 고르세요.`)
    // 대상자를 저장할 때만 검사 (발령 문서만 고칠 때 다른 발령의 대상자 때문에 막히지 않게). 확정된 행은 수정 불가라 제외
    const live = items.hasChanges ? items.rows.filter((r) => r._state !== 'D') : []
    // 발령구분을 채용 ↔ 다른 구분으로 바꾼 채 대상자가 남아 있으면, 발령만 저장되고 대상자 저장이 실패해 대상자가 사라진다
    if (live.some((r) => (isHire ? r.employeeId !== null && !r.confirmed : r.employeeId === null && !!r.empNo))) {
      // 발령구분을 바꿨거나, 공통코드 참조1 이 바뀌어 채용 여부가 달라진 경우
      return window.alert('발령구분(처리 방식)이 채용 ↔ 다른 구분으로 바뀌어 발령목록 대상자와 맞지 않습니다. 대상자를 [행삭제]한 뒤 다시 입력하세요.')
    }
    for (const r of live) {
      if (r.confirmed) continue
      const problem = isHire
        ? !r.employeeName?.trim() ? '발령대상자의 성명을 입력하세요.'
          : !r.hireDate ? '발령대상자의 입사일자를 입력하세요.'
            : !r.targetDepartmentId ? '주발령정보의 발령부서를 고르세요.' : null
        : !r.employeeId ? '사원을 선택하세요. (성명 칸 🔍)' : null
      if (problem) {
        setCurrentKey(r._key)
        return window.alert(`발령목록 ${items.rows.indexOf(r) + 1}행: ${problem}`)
      }
    }
    let keepId = selected?.id ?? null
    let headersSaved = false
    let savedHeaders: Appointment[] = []
    const deletedHeaderIds = headers.toBatch().deletedIds
    try {
      const itemBatch = items.hasChanges && selected?.id ? items.toBatch(toItemRequest) : null
      if (headers.hasChanges) {
        const before = new Set(headers.rows.map((r) => r.id).filter((id) => id))
        const saved = (savedHeaders = await hrApi.saveAppointments(
          headers.toBatch((r) => ({
            id: r.id,
            appointmentDate: r.appointmentDate,
            appointmentTypeCode: r.appointmentTypeCode,
            title: r.title,
          })),
        ))
        // 새로 추가한 발령을 선택 중이었다면 저장 후에도 그 발령을 계속 보여준다 (대상자 입력으로 이어지도록)
        if (!keepId) keepId = saved.find((a) => !before.has(a.id))?.id ?? null
        headersSaved = true
      }
      // 대상자는 삭제·추가·수정을 한 번에 (서버가 한 트랜잭션에서 삭제 먼저 처리)
      if (selected?.id && itemBatch) {
        await hrApi.saveAppointmentItems(selected.id, itemBatch)
      }
      window.alert('저장되었습니다.')
      // 저장한 발령일자가 조회기간 밖이면 기간을 넓힌다 (목록에서 빠지면 다른 문서가 선택돼 이어서 [행추가]한 대상자가 엉뚱한 문서에 붙음)
      const month = savedHeaders.find((a) => a.id === keepId)?.appointmentDate?.slice(0, 7)
      const p = month && (month < period.from || month > period.to)
        ? { from: month < period.from ? month : period.from, to: month > period.to ? month : period.to }
        : period
      if (p !== period) setPeriod(p)
      await search(keepId, items.rows.find((r) => r._key === currentKey)?.id, p)
    } catch (e) {
      showError(e)
      // 발령은 저장됐는데 대상자 저장이 실패: 발령 목록만 서버 상태로 (다시 [저장] 때 새 발령이 또 생기거나 지운 발령을 또 보내지 않게).
      // 대상자 입력은 그대로 둬서 고쳐 다시 저장할 수 있게
      if (headersSaved) {
        try {
          // 조회 기간 밖으로 옮겼으면 목록엔 없지만 저장 응답에는 있다
          const current = (await loadHeaderList()).find((a) => a.id === keepId) ?? savedHeaders.find((a) => a.id === keepId)
          if (current) setSelected({ ...current, _key: `id-${current.id}` } as EditRow<HeaderRow>)
          // 선택한 발령을 같은 저장에서 지웠으면 대상자는 저장할 곳이 없다 → 처음처럼 다시 조회 (계속 404 나지 않게)
          else if (keepId && deletedHeaderIds.includes(keepId)) await search()
        } catch (reloadError) {
          showError(reloadError)
        }
      }
    }
  }

  /**
   * 체크한 발령(없으면 선택한 발령)을 차례로 확정/확정취소. [저장](발령 저장)과는 별개라 저장 안 한 변경이 있으면 막는다.
   * 확정처리: 서버가 저장된 주발령정보대로 인사정보를 바꾼다. 확정취소: 발령대상자(확정 직전) 값으로 되돌린다.
   */
  const runOnChecked = async (action: 'confirm' | 'cancel') => {
    if (hasChanges) return window.alert('저장하지 않은 변경 내용이 있습니다. 먼저 저장하세요.')
    const checked = (headerApi?.getSelectedRows() ?? []) as HeaderRow[]
    const targets = (checked.length > 0 ? checked : selected ? [selected] : []).filter((a) => a.id)
    if (targets.length === 0) return window.alert('발령을 선택하세요.')
    const label = action === 'confirm' ? '확정처리' : '확정취소'
    // 서버는 발령마다 발령목록의 대상자 전원을 처리한다
    const people = targets.reduce((sum, a) => sum + (a.itemCount ?? 0), 0)
    // 확정취소는 서버가 확정 때 저장한 처리 방식대로 하므로 안내도 그 값으로 (저장값이 없는 예전 발령만 지금 참조1)
    const hasHire = targets.some((a) =>
      action === 'cancel' && a.confirmedKind ? a.confirmedKind === 'HIRE' : isHireType(a.appointmentTypeCode),
    )
    // 확정처리 안내는 처리 방식(참조1)별로, 고른 발령에 있는 것만
    const kinds = new Set(targets.map((a) => kindOf(a.appointmentTypeCode)))
    const confirmLines = [
      [...kinds].some((k) => !['HIRE', 'LEAVE', 'RETURN', 'RESIGN'].includes(k)) &&
        '대상자의 인사정보가 주발령정보(부서·직위·직급·직무·직원구분·직종·사업장)대로 바뀝니다.',
      kinds.has('HIRE') && '채용 발령은 대상자를 인사정보에 새 직원으로 등록합니다.',
      kinds.has('LEAVE') && '휴직 발령은 대상자의 근무상태가 휴직으로 바뀝니다.',
      kinds.has('RETURN') && '복직 발령은 대상자의 근무상태가 근무로 바뀝니다.',
      kinds.has('RESIGN') && '퇴직 발령은 대상자의 근무상태가 퇴직으로 바뀌고 인적사항·사진·계정 연결이 지워집니다. 확정취소할 수 없습니다.',
    ].filter(Boolean)
    const message =
      action === 'confirm'
        ? `${targets.length}건(대상자 ${people}명)을 확정처리하시겠습니까?\n${confirmLines.join('\n')}`
        : `${targets.length}건(대상자 ${people}명)을 확정취소하시겠습니까?\n발령목록 대상자 전원의 인사정보가 발령대상자 정보(발령 전)로 되돌아갑니다.` +
          (hasHire
            ? '\n채용 발령은 등록한 직원을 인사정보에서 삭제합니다 (인적사항·사진 포함). 다른 발령이나 가족·학력 등 기록이 있으면 취소되지 않습니다.'
            : '')
    if (!window.confirm(message)) return
    const errors: string[] = []
    for (const a of targets) {
      try {
        if (action === 'confirm') await hrApi.confirmAppointment(a.id)
        else await hrApi.cancelAppointment(a.id)
      } catch (e) {
        errors.push(`[${a.docNo}] ${e instanceof Error ? e.message : e}`)
      }
    }
    window.alert(errors.length === 0 ? `${label}되었습니다.` : `${label} 실패:\n${errors.join('\n')}`)
    await search(selected?.id)
  }

  // ---------------- 대상자: 사번 입력·팝업 ----------------

  const fillEmployee = (rowKey: string, employee: EmployeeSummary) => {
    const row = items.rows.find((r) => r._key === rowKey)
    if (!row) return
    if (items.rows.some((r) => r._key !== rowKey && r._state !== 'D' && r.employeeId === employee.id)) {
      window.alert(`${employee.name}(${employee.empNo})은(는) 이미 발령목록에 있습니다.`)
      return
    }
    applyEmployee(row, employee)
    if (statusOnly) {
      Object.assign(row, {
        targetDepartmentId: null, targetPositionId: null, targetGradeId: null, targetJobId: null,
        targetEmploymentTypeCode: null, targetJobFamilyCode: null, targetWorkplaceCode: null,
      })
    }
    // 직원의 지금 코드가 미사용이면 발령 값으로 넘기지 않는다 (서버가 미사용 코드를 거부. 비우면 지금 값 유지)
    const unused = (group: string, code: string | null) =>
      !!code && codes.byGroup.get(group)?.find((c) => c.code === code)?.useYn === false
    if (unused(GROUPS.EMPLOYMENT_TYPE, row.targetEmploymentTypeCode)) row.targetEmploymentTypeCode = null
    if (unused(GROUPS.JOB_FAMILY, row.targetJobFamilyCode)) row.targetJobFamilyCode = null
    if (unused(GROUPS.WORKPLACE, row.targetWorkplaceCode)) row.targetWorkplaceCode = null
    items.markChanged(row)
    setCurrentKey(row._key)
    itemApi?.refreshCells({ force: true })
  }

  /** 선택한 발령의 대상자 명단 출력 (화면에 보이는 값 그대로, 저장 전 수정 포함 · 행삭제 표시 행 제외) */
  const onPrint = () => {
    if (!selectedRow) return window.alert('출력할 발령을 선택하세요.')
    const nameOf = (list: { id: number; name: string }[], id: number | null) => list.find((o) => o.id === id)?.name ?? ''
    const rows = items.rows
      .filter((r) => r._state !== 'D')
      .map((r) => ({
        empNo: r.empNo,
        employeeName: r.employeeName,
        currentDepartmentName: r.currentDepartmentName,
        currentPositionName: r.currentPositionName,
        currentGradeName: r.currentGradeName,
        targetDepartmentName: nameOf(org.departments, r.targetDepartmentId),
        targetPositionName: nameOf(org.positions, r.targetPositionId),
        targetGradeName: nameOf(org.grades, r.targetGradeId),
        remark: r.remark,
      }))
    printReport('hr/Appointment.rpt', '발령 명단', { grdR01: rows }, condParams([
        `문서번호 : ${selectedRow.docNo ?? ''}`,
        `발령일자 : ${selectedRow.appointmentDate ?? ''}`,
        `발령구분 : ${codes.name(GROUPS.APPOINTMENT_TYPE, selectedRow.appointmentTypeCode)}`,
        `발령명 : ${selectedRow.title ?? ''}`,
        `발령상태 : ${STATUS_LABEL[selectedRow.status] ?? '작성중'}`,
      ]),
    )
  }

  // ---------------- 컬럼 ----------------

  const typeOptions = codes.options(GROUPS.APPOINTMENT_TYPE)
  const headerColumns = useMemo<ColDef[]>(() => {
    const draftOnly = (r: { _state?: string; status?: string }) => r._state === 'C' || r.status === 'DRAFT'
    // 발령일자·발령구분은 등록(저장) 전 새 행에서만. 등록 후에는 작성중이어도 발령명만 고친다 (서버도 막음)
    const newOnly = (r: { _state?: string }) => r._state === 'C'
    return [
      rowNoCol(),
      stateCol(),
      textCol('docNo', '문서번호', { width: 110, editable: false, align: 'center' }),
      dateCol('appointmentDate', '발령일자', { required: true, editable: newOnly }),
      selectCol('appointmentTypeCode', '발령구분', typeOptions, { required: true, width: 110, editable: newOnly }),
      textCol('title', '발령명', { required: true, flex: 1, width: 220, editable: draftOnly }),
      numberCol('itemCount', '총건수', { width: 80, editable: false, align: 'center' }),
      {
        field: 'status',
        headerName: '발령상태',
        width: 100,
        valueFormatter: (p) => (p.value ? STATUS_LABEL[p.value as AppointmentStatus] : '작성중'),
        cellStyle: (p) => ({ textAlign: 'center', color: p.value === 'CONFIRMED' ? '#2d5bd7' : '#6b7280', fontWeight: 600 }),
      },
    ]
  }, [typeOptions])

  // 발령목록 = 왼쪽 그리드(대상자) + 오른쪽 폼(선택한 대상자의 현재 정보·발령 정보)
  const options = useMemo(
    () => ({
      // 최상위 부서(상위부서 없음)는 회사 자체라 발령부서로 고르지 않는다. 이미 저장된 값이면 이름만 보임 (Select 가 숨김 처리)
      departments: org.departments.map((d) => (d.parentDepartmentId === null ? { value: d.id, label: d.name, disabled: true } : toOption(d))),
      positions: org.positions.map(toOption),
      grades: org.grades.map(toOption),
      jobs: org.jobs.map(toOption),
    }),
    [org],
  )

  const itemColumns = useMemo<ColDef[]>(
    () => [
      rowNoCol(),
      stateCol(),
      // 사번은 읽기 전용. 직원은 성명 칸의 🔍 버튼(사원 팝업)으로만 고른다
      { field: 'empNo', headerName: '사번', headerClass: 'required-header', width: 90, cellClass: 'cell-readonly', cellStyle: { textAlign: 'center' } },
      {
        field: 'employeeName',
        headerName: '성명',
        width: 100,
        cellRenderer: (p: ICellRendererParams<EditRow<ItemRow>>) => (
          // 이름은 가운데, 🔍 버튼은 오른쪽 끝에 겹쳐 둔다 (버튼 유무와 상관없이 이름 위치가 같도록)
          <div className="relative flex h-full items-center justify-center">
            <span>{p.value}</span>
            {isDraft && !isHire && p.data?._state !== 'D' && (
              <span className="absolute right-0">
                <CellSearchButton onOpen={() => setPopup({ open: true, keyword: p.data?.empNo ?? '', rowKey: p.data!._key })} />
              </span>
            )}
          </div>
        ),
      },
      selectCol('targetDepartmentId', '발령부서', options.departments, { flex: 1, width: 140, editable: false }),
    ],
    [isDraft, isHire, options],
  )

  const current = items.rows.find((r) => r._key === currentKey) ?? null
  const formEditable = isDraft && !!current && current._state !== 'D'
  /** 폼에서 값을 바꾸면 행에 반영하고 수정 표시 (그리드의 발령부서도 다시 그림) */
  const setField = <K extends keyof ItemRow>(field: K, value: ItemRow[K]) => {
    if (!current) return
    ;(current as ItemRow)[field] = value
    items.markChanged(current)
    itemApi?.refreshCells({ force: true })
  }
  const toId = (v: string | null) => (v ? Number(v) : null)

  /**
   * 대상자 행추가. 채용이면 다음 사번을 받아 넣고(사번 최대값 + 1), 입사일자 기본값은 발령일자.
   * 성명·채용구분·입사일자는 오른쪽 발령대상자 칸에서, 부서·직위 등은 주발령정보에서 입력한다
   */
  const addingItem = useRef(false) // 행추가를 빠르게 두 번 눌러 같은 사번이 두 행에 들어가지 않게
  const onAddItem = async () => {
    if (!isHire) return setCurrentKey(items.add({ confirmed: false })._key)
    if (addingItem.current) return
    addingItem.current = true
    try {
      const { empNo } = await hrApi.nextEmpNo()
      const taken = items.rows.filter((r) => r._state === 'C' && r.empNo).map((r) => r.empNo)
      const row = items.add({
        confirmed: false,
        employeeId: null,
        empNo: nextEmpNo(empNo, taken),
        employeeName: '',
        hireDate: selectedRow?.appointmentDate ?? null,
        recruitTypeCode: null,
      })
      setCurrentKey(row._key)
    } catch (e) {
      showError(e)
    } finally {
      addingItem.current = false
    }
  }

  // ---------------- 화면 ----------------

  return (
    <div>
      <PageHeader title="발령등록" path={['경영정보', '인사관리', '발령관리', '발령등록']}>
        <ActionButton icon="print" onClick={onPrint}>출력</ActionButton>
        <ActionButton icon="save" onClick={onSave}>저장</ActionButton>
        <ActionButton icon="search" onClick={() => confirmDiscard(hasChanges) && search(selected?.id)}>조회</ActionButton>
        <ActionButton
          icon="reset"
          onClick={() => {
            if (!confirmDiscard(hasChanges)) return
            const initial = defaultPeriod()
            setPeriod(initial)
            setTypeCode('')
            setStatus('')
            search(undefined, undefined, initial, { typeCode: '', status: '' }) // 화면 조건은 다음 렌더에 바뀌므로 처음 조건을 직접 넘긴다
          }}
        >
          초기화
        </ActionButton>
      </PageHeader>

      <SearchPanel>
        <SearchField label="발령기간" grow>
          <input type="month" className={inputClass} value={period.from} onChange={(e) => setPeriod((p) => ({ ...p, from: e.target.value }))} />
          <span>~</span>
          <input type="month" className={inputClass} value={period.to} onChange={(e) => setPeriod((p) => ({ ...p, to: e.target.value }))} />
        </SearchField>
        <SearchField label="발령구분" grow>
          <select className={`${inputClass} w-32`} value={typeCode} onChange={(e) => setTypeCode(e.target.value)}>
            <option value="">:: 전체 ::</option>
            {typeOptions.filter((o) => !o.disabled).map((o) => (
              <option key={o.value} value={o.value}>{o.label}</option>
            ))}
          </select>
        </SearchField>
        <SearchField label="발령상태" grow>
          <select className={`${inputClass} w-32`} value={status} onChange={(e) => setStatus(e.target.value as AppointmentStatus | '')}>
            <option value="">:: 전체 ::</option>
            <option value="DRAFT">작성중</option>
            <option value="CONFIRMED">확정처리</option>
          </select>
        </SearchField>
      </SearchPanel>

      <SectionHeader title="발령등록" count={headers.rows.length}>
        <ActionButton small icon="check" onClick={() => runOnChecked('confirm')}>확정처리</ActionButton>
        <ActionButton small icon="cancel" onClick={() => runOnChecked('cancel')}>확정취소</ActionButton>
        <ToolButton
          icon="plus"
          onClick={() => {
            if (!confirmDiscard(items.hasChanges)) return
            const row = headers.add({
              appointmentDate: todayText(),
              // 발령구분은 사용자가 직접 고르게 비워 둔다 (저장 때 검사)
              status: 'DRAFT',
              itemCount: 0,
            })
            setSelected(row)
            loadItems([])
          }}
        >
          행추가
        </ToolButton>
        <ToolButton
          icon="minus"
          onClick={() => {
            const rows = (headerApi?.getSelectedRows() ?? []) as EditRow<HeaderRow>[]
            if (rows.some((r) => r.status === 'CONFIRMED')) return window.alert('확정된 발령은 삭제할 수 없습니다. 먼저 확정취소하세요.')
            if (rows.length === 0) return window.alert('삭제할 행을 선택하세요.')
            headers.removeRows(rows)
            headerApi?.deselectAll()
          }}
        >
          행삭제
        </ToolButton>
        <ToolButton icon="excel" onClick={() => exportCsv(headerApi, '발령등록')}>엑셀</ToolButton>
      </SectionHeader>
      <DataGrid<EditRow<HeaderRow>>
        height={210}
        rowData={headers.rows}
        columnDefs={headerColumns}
        rowSelection={{ mode: 'multiRow', checkboxes: true, headerCheckbox: true, enableClickSelection: false }}
        rowClassRules={{
          'row-deleted': (p) => p.data?._state === 'D',
          'row-current': (p) => !!p.data && p.data._key === selected?._key,
        }}
        onRowClicked={(e) => {
          if (!e.data || e.data._key === selected?._key) return
          if (!confirmDiscard(items.hasChanges)) return
          setSelected(e.data)
          loadItemsOf(e.data)
        }}
        onCellValueChanged={(e) => e.data && headers.markChanged(e.data)}
        onApi={setHeaderApi}
      />

      {/* 왼쪽 그리드는 오른쪽 폼과 위(섹션 제목)·아래 높이를 맞춘다 */}
      <div className="flex gap-4">
        <div className="flex w-[40%] min-w-[480px] flex-col">
          <SectionHeader title="발령목록" count={items.rows.length}>
            <ToolButton icon="plus" disabled={!isDraft} onClick={onAddItem}>
              행추가
            </ToolButton>
            <ToolButton
              icon="minus"
              disabled={!isDraft}
              onClick={() => {
                const rows = (itemApi?.getSelectedRows() ?? []) as EditRow<ItemRow>[]
                if (rows.length === 0) return window.alert('삭제할 행을 선택하세요.')
                items.removeRows(rows)
                itemApi?.deselectAll()
              }}
            >
              행삭제
            </ToolButton>
            <ToolButton icon="excel" onClick={() => exportCsv(itemApi, '발령목록')}>엑셀</ToolButton>
          </SectionHeader>
          <div className="min-h-[200px] flex-1">
            <DataGrid<EditRow<ItemRow>>
              height="100%"
              rowData={items.rows}
              columnDefs={itemColumns}
              rowSelection={{ mode: 'multiRow', checkboxes: true, headerCheckbox: true, enableClickSelection: false }}
              rowClassRules={{
                'row-deleted': (p) => p.data?._state === 'D',
                'row-current': (p) => !!p.data && p.data._key === currentKey,
              }}
              onRowClicked={(e) => e.data && setCurrentKey(e.data._key)}
              onApi={setItemApi}
            />
          </div>
        </div>

        {/* 선택한 대상자: 현재 정보(읽기 전용) + 발령 정보(작성중만 입력) */}
        <div className="min-w-0 flex-1">
          <SectionHeader title="발령대상자" />
          <div className={FORM_GRID}>
            {/* 채용: 사번은 자동(읽기 전용), 성명·채용구분·입사일자는 입력. 그 밖의 발령은 모두 읽기 전용 */}
            <Label required={isHire}>사번/성명</Label>
            <Cell span={3}>
              <ReadOnly value={current?.empNo} />
              {isHire ? (
                <Text value={current?.employeeName ?? null} disabled={!formEditable} onChange={(v) => setField('employeeName', v ?? '')} />
              ) : (
                <ReadOnly value={current?.employeeName} />
              )}
            </Cell>
            <Label>채용구분</Label>
            <Cell>
              {isHire ? (
                <Select value={current?.recruitTypeCode ?? null} options={codes.options(GROUPS.RECRUIT_TYPE)} disabled={!formEditable} onChange={(v) => setField('recruitTypeCode', v)} />
              ) : (
                <ReadOnly value={codes.name(GROUPS.RECRUIT_TYPE, current?.recruitTypeCode ?? '')} />
              )}
            </Cell>
            <Label>직원구분</Label>
            <Cell><ReadOnly value={codes.name(GROUPS.EMPLOYMENT_TYPE, current?.currentEmploymentTypeCode ?? '')} /></Cell>

            <Label>부서</Label>
            <Cell span={3}><ReadOnly value={current?.currentDepartmentName} /></Cell>
            <Label>직종</Label>
            <Cell><ReadOnly value={codes.name(GROUPS.JOB_FAMILY, current?.currentJobFamilyCode ?? '')} /></Cell>
            <Label>직위</Label>
            <Cell><ReadOnly value={current?.currentPositionName} /></Cell>

            <Label>직급</Label>
            <Cell><ReadOnly value={current?.currentGradeName} /></Cell>
            <Label>직무</Label>
            <Cell><ReadOnly value={current?.currentJobName} /></Cell>
            <Label required={isHire}>입사일자</Label>
            <Cell>
              {isHire ? (
                <Text type="date" value={current?.hireDate ?? null} disabled={!formEditable} onChange={(v) => setField('hireDate', v)} />
              ) : (
                <ReadOnly value={current?.hireDate} />
              )}
            </Cell>
            <div className="col-span-2 border-b border-line" />
          </div>

          <SectionHeader title="주발령정보" />
          <div className={FORM_GRID}>
            <Label>발령구분</Label>
            <Cell><ReadOnly value={codes.name(GROUPS.APPOINTMENT_TYPE, selectedRow?.appointmentTypeCode)} /></Cell>
            <Label>발령일자</Label>
            <Cell><ReadOnly value={selectedRow?.appointmentDate} /></Cell>
            <Label>종료일자</Label>
            <Cell><Text type="date" value={current?.endDate ?? null} disabled={!formEditable} onChange={(v) => setField('endDate', v)} /></Cell>
            <Label>종료예정일자</Label>
            <Cell><Text type="date" value={current?.expectedEndDate ?? null} disabled={!formEditable} onChange={(v) => setField('expectedEndDate', v)} /></Cell>

            <Label required={isHire}>발령부서</Label>
            <Cell span={3}>
              <Select value={current?.targetDepartmentId ?? null} options={options.departments} disabled={!formEditable || statusOnly} onChange={(v) => setField('targetDepartmentId', toId(v))} />
            </Cell>
            <Label>발령직무</Label>
            <Cell><Select value={current?.targetJobId ?? null} options={options.jobs} disabled={!formEditable || statusOnly} onChange={(v) => setField('targetJobId', toId(v))} /></Cell>
            <Label>사업장</Label>
            <Cell>
              <Select value={current?.targetWorkplaceCode ?? null} options={codes.options(GROUPS.WORKPLACE)} disabled={!formEditable || statusOnly} onChange={(v) => setField('targetWorkplaceCode', v)} />
            </Cell>

            <Label>발령직원구분</Label>
            <Cell>
              <Select value={current?.targetEmploymentTypeCode ?? null} options={codes.options(GROUPS.EMPLOYMENT_TYPE)} disabled={!formEditable || statusOnly} onChange={(v) => setField('targetEmploymentTypeCode', v)} />
            </Cell>
            <Label>발령직종</Label>
            <Cell>
              <Select value={current?.targetJobFamilyCode ?? null} options={codes.options(GROUPS.JOB_FAMILY)} disabled={!formEditable || statusOnly} onChange={(v) => setField('targetJobFamilyCode', v)} />
            </Cell>
            <Label>발령직위</Label>
            <Cell><Select value={current?.targetPositionId ?? null} options={options.positions} disabled={!formEditable || statusOnly} onChange={(v) => setField('targetPositionId', toId(v))} /></Cell>
            <Label>발령직급</Label>
            <Cell><Select value={current?.targetGradeId ?? null} options={options.grades} disabled={!formEditable || statusOnly} onChange={(v) => setField('targetGradeId', toId(v))} /></Cell>

            <Label>발령사항</Label>
            <Cell spanClass="col-span-3 2xl:col-span-7">
              <textarea
                className={`${inputClass} h-24 w-full resize-y py-1`}
                value={current?.remark ?? ''}
                disabled={!formEditable}
                onChange={(e) => setField('remark', e.target.value === '' ? null : e.target.value)}
              />
            </Cell>
          </div>
        </div>
      </div>

      <EmployeePopup
        open={popup.open}
        initialKeyword={popup.keyword}
        onClose={() => setPopup({ open: false, keyword: '', rowKey: null })}
        onSelect={(employee) => popup.rowKey && fillEmployee(popup.rowKey, employee)}
      />
    </div>
  )
}
