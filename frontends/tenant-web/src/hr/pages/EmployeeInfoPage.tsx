import type { ColDef, GridApi } from 'ag-grid-community'
import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { showError } from '../api/client'
import { HR_API_BASE, hrApi } from '../api/hrApi'
import type {
  Department,
  EmployeeAppointment,
  EmployeeDetail,
  EmployeeHistory,
  EmployeeStatus,
  EmployeeSummary,
  Grade,
  Job,
  Position,
} from '../api/types'
import { Cell, Label, nullIfEmpty, Select, Text } from '../components/form'
import Icon from '../components/Icon'
import { ActionButton, inputClass, PageHeader, RadioGroup, SearchField, SearchPanel, SectionHeader, ToolButton } from '../components/ui'
import { checkCol, dateCol, rowNoCol, selectCol, textCol } from '../grid/columns'
import DataGrid from '../grid/DataGrid'
import { GROUPS, useCommonCodes } from '../hooks/useCommonCodes'
import { printReport } from '../report/report'
import { exportCsv } from '../utils/excel'
import RecordTab from './employee/RecordTab'

type WorkStatus = 'ALL' | EmployeeStatus
// 값은 직원 상태(EmployeeStatus) 그대로 고정, 이름은 공통코드 '근무상태'(WORK_STATUS)에서 읽는다. 공통코드가 없으면 아래 기본 이름
const WORK_STATUS: { value: EmployeeStatus; label: string }[] = [
  { value: 'ACTIVE', label: '근무' },
  { value: 'ON_LEAVE', label: '휴직' },
  { value: 'RESIGNED', label: '퇴직' },
]

const TABS = ['인적사항', '승진/승급', '발령사항', '가족사항', '학력사항', '경력사항', '자격면허', '어학성적'] as const
type Tab = (typeof TABS)[number]

/** 기본사항/재직정보 표시값 (인사정보에서는 보기만. 등록은 채용 발령, 변경은 발령으로) */
interface BasicForm {
  empNo: string
  name: string
  hireDate: string
  departmentId: number | null
  positionId: number | null
  gradeId: number | null
  jobId: number | null
  employmentTypeCode: string | null
  jobFamilyCode: string | null
  recruitTypeCode: string | null
  workplaceCode: string | null
}

type PersonalForm = Pick<
  EmployeeDetail,
  | 'nameEn' | 'nameHanja' | 'extensionNo' | 'duty' | 'remark' | 'gender' | 'birthDate' | 'calendarType'
  | 'educationLevelCode' | 'schoolDept' | 'major' | 'mobile' | 'emergencyPhone' | 'email' | 'zipCode'
  | 'address' | 'addressDetail' | 'addressEn' | 'marriedYn' | 'nationality'
>

const EMPTY_BASIC: BasicForm = {
  empNo: '', name: '', hireDate: '', departmentId: null, positionId: null, gradeId: null,
  jobId: null, employmentTypeCode: null, jobFamilyCode: null, recruitTypeCode: null, workplaceCode: null,
}

const EMPTY_PERSONAL: PersonalForm = {
  nameEn: null, nameHanja: null, extensionNo: null, duty: null, remark: null, gender: null, birthDate: null,
  calendarType: 'SOLAR', educationLevelCode: null, schoolDept: null, major: null, mobile: null, emergencyPhone: null,
  email: null, zipCode: null, address: null, addressDetail: null, addressEn: null, marriedYn: null, nationality: null,
}

const toBasic = (d: EmployeeDetail): BasicForm => ({
  empNo: d.empNo, name: d.name, hireDate: d.hireDate, departmentId: d.departmentId, positionId: d.positionId,
  gradeId: d.gradeId, jobId: d.jobId, employmentTypeCode: d.employmentTypeCode, jobFamilyCode: d.jobFamilyCode,
  recruitTypeCode: d.recruitTypeCode, workplaceCode: d.workplaceCode,
})

const toPersonal = (d: EmployeeDetail): PersonalForm => {
  const result = { ...EMPTY_PERSONAL }
  for (const key of Object.keys(EMPTY_PERSONAL) as (keyof PersonalForm)[]) {
    ;(result as Record<string, unknown>)[key] = d[key]
  }
  return result
}

/**
 * 인사정보.
 *  왼쪽: 사원 목록 (재직상태·근무형태·사번/성명으로 조회)
 *  가운데: 기본사항 (사진·사번·성명·구분·직종·직위)
 *  오른쪽: 재직정보 + 탭 (인적사항, 승진/승급·발령사항 이력, 가족·학력·경력·자격·어학 그리드)
 * 기본사항·재직정보는 읽기 전용: 직원 등록은 채용 발령 확정으로, 부서·직위·직급·근무상태 등은 발령으로만 바뀐다.
 */
// 그리드 행 식별 함수: 처음 한 번만 쓰이는 설정이라 렌더마다 새로 만들지 않게 모듈에 둔다
const employeeRowId = (p: { data: EmployeeSummary }) => String(p.data.id)
const appointmentRowId = (p: { data: EmployeeAppointment }) => String(p.data.itemId)

export default function EmployeeInfoPage() {
  const codes = useCommonCodes([
    GROUPS.EMPLOYMENT_TYPE, GROUPS.JOB_FAMILY, GROUPS.RECRUIT_TYPE, GROUPS.WORKPLACE,
    GROUPS.EDUCATION_LEVEL, GROUPS.FAMILY_RELATION, GROUPS.DEGREE, GROUPS.LANGUAGE, GROUPS.WORK_STATUS,
  ])
  const codeName = codes.name // useCallback 으로 고정된 함수 (공통코드가 도착할 때만 바뀜)
  const workStatusName = useCallback((code: WorkStatus) => {
    const name = codeName(GROUPS.WORK_STATUS, code)
    return name !== code ? name : (WORK_STATUS.find((s) => s.value === code)?.label ?? code)
  }, [codeName])
  const workStatusOptions = useMemo(() => WORK_STATUS.map((s) => ({ value: s.value, label: workStatusName(s.value) })), [workStatusName])
  const [workStatus, setWorkStatus] = useState<WorkStatus>('ACTIVE')
  const [employmentType, setEmploymentType] = useState('ALL')
  const [keyword, setKeyword] = useState('')
  const [list, setList] = useState<EmployeeSummary[]>([])
  const [listApi, setListApi] = useState<GridApi | null>(null)
  const [detail, setDetail] = useState<EmployeeDetail | null>(null)
  const [brokenPhotoKey, setBrokenPhotoKey] = useState<string | null>(null) // 파일이 없어(404) 못 그린 사진 키 → 기본 아이콘
  const openSeq = useRef(0) // 직원 상세 요청 순번
  // 마지막 사진 업로드 결과. seq = 업로드가 끝난 순간의 openSeq. 그 전에 보낸 상세 요청은 옛 사진 키를 들고 올 수 있다
  const lastUpload = useRef<{ id: number; key: string | null; seq: number } | null>(null)
  const [personal, setPersonal] = useState<PersonalForm>(EMPTY_PERSONAL)
  const [tab, setTab] = useState<Tab>('인적사항')
  const [histories, setHistories] = useState<EmployeeHistory[]>([])
  const [appointments, setAppointments] = useState<EmployeeAppointment[]>([])
  const [org, setOrg] = useState<{ departments: Department[]; positions: Position[]; grades: Grade[]; jobs: Job[] }>({
    departments: [], positions: [], grades: [], jobs: [],
  })

  useEffect(() => {
    Promise.all([hrApi.departments(), hrApi.positions(), hrApi.grades(), hrApi.jobs()])
      .then(([departments, positions, grades, jobs]) => setOrg({ departments, positions, grades, jobs }))
      .catch(showError)
  }, [])

  const options = useMemo(
    () => ({
      // 최상위 부서(상위부서 없음)는 회사 자체라 소속 부서로 고르지 않는다. 이미 저장된 값이면 이름만 보임
      departments: org.departments.map((d) => ({ value: d.id, label: d.name, disabled: d.parentDepartmentId === null })),
      positions: org.positions.map((p) => ({ value: p.id, label: p.name })),
      grades: org.grades.map((g) => ({ value: g.id, label: g.name })),
      jobs: org.jobs.map((j) => ({ value: j.id, label: j.name })),
    }),
    [org],
  )

  const openEmployee = useCallback(async (id: number) => {
    const seq = ++openSeq.current
    try {
      const [d, h, a] = await Promise.all([
        hrApi.employee(id),
        hrApi.employeeHistories(id),
        hrApi.employeeAppointments(id),
      ])
      if (seq !== openSeq.current) return // 그사이 다른 직원을 골랐으면 늦게 온 응답은 버린다
      setBrokenPhotoKey(null) // 직원을 다시 열면 사진을 한 번 더 받아 본다 (잠깐의 서버·네트워크 오류로 계속 아이콘만 보이지 않게)
      // 업로드가 끝나기 전에 보낸 요청이면 업로드한 사진 키로 바꿔 둔다 (옛 키의 파일은 이미 지워져 깨진 이미지가 됨)
      const u = lastUpload.current
      setDetail(u && u.id === d.id && seq <= u.seq ? { ...d, profileImageKey: u.key } : d)
      setPersonal(toPersonal(d))
      setHistories(h)
      setAppointments(a)
    } catch (e) {
      if (seq === openSeq.current) showError(e) // 이미 버린 요청의 오류는 띄우지 않는다
    }
  }, [])

  const search = useCallback(
    /** keepId: 목록에 있으면 그 직원을 연다 */
    async (keepId?: number, filter = { workStatus, employmentType, keyword }) => {
      // 목록 응답도 같은 순번으로: 기다리는 사이 다른 조회·직원 선택이 있으면 늦은 목록은 버린다
      const seq = ++openSeq.current
      try {
        const page = await hrApi.employees({
          status: filter.workStatus === 'ALL' ? undefined : filter.workStatus,
          includeResigned: filter.workStatus === 'ALL', // '전체'는 퇴직자까지
          employmentTypeCode: filter.employmentType === 'ALL' ? undefined : filter.employmentType,
          keyword: filter.keyword,
          size: 200,
        })
        if (seq !== openSeq.current) return
        setList(page.content)
        const target = page.content.find((e) => e.id === keepId)?.id ?? page.content[0]?.id
        if (target) await openEmployee(target)
        else {
          setDetail(null)
          setPersonal(EMPTY_PERSONAL)
          setHistories([]) // 앞 직원의 승진·발령 이력이 남지 않게
          setAppointments([])
        }
      } catch (e) {
        if (seq === openSeq.current) showError(e)
      }
    },
    [workStatus, employmentType, keyword, openEmployee],
  )

  useEffect(() => {
    search()
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [])

  const resigned = detail?.status === 'RESIGNED'
  const employeeId = detail?.id ?? null
  const basic = detail ? toBasic(detail) : EMPTY_BASIC
  const setP = <K extends keyof PersonalForm>(key: K, value: PersonalForm[K]) => setPersonal((p) => ({ ...p, [key]: value }))

  // 사진등록: 숨겨 둔 파일 선택창을 버튼으로 연다.
  // 고르면 바로 업로드한다 (인적사항 저장과 별개)
  const photoInput = useRef<HTMLInputElement>(null)
  // 사진 업로드·기본사항 저장·인적사항 저장 중 (서로 막는다: 업로드 전에 읽은 직원 행을 저장하면 옛 사진 키로 되돌아감)
  const [busy, setBusy] = useState(false)
  const onPhotoSelected = async (file: File | undefined) => {
    if (photoInput.current) photoInput.current.value = '' // 같은 파일을 다시 골라도 onChange 가 오게
    if (!file) return
    if (file.size > 5 * 1024 * 1024) return window.alert('사진은 5MB 이하만 등록할 수 있습니다.')
    if (!detail) return
    setBusy(true)
    try {
      const saved = await hrApi.uploadEmployeePhoto(detail.id, file)
      lastUpload.current = { id: saved.id, key: saved.profileImageKey, seq: openSeq.current }
      // 사진 키만 바꾼다: 입력 중인 기본사항·인적사항은 그대로. 그사이 다른 직원을 골랐으면 화면은 건드리지 않는다
      setDetail((d) => (d?.id === saved.id ? { ...d, profileImageKey: saved.profileImageKey } : d))
      window.alert(`${detail.name} 사진이 저장되었습니다.`)
    } catch (e) {
      showError(e)
    } finally {
      setBusy(false)
    }
  }
  const onSavePersonal = async () => {
    if (!detail) return
    setBusy(true)
    try {
      await hrApi.saveEmployeePersonal(detail.id, { ...personal })
      window.alert('저장되었습니다.')
      await openEmployee(detail.id)
    } catch (e) {
      showError(e)
    } finally {
      setBusy(false)
    }
  }

  const statusText = (d: EmployeeDetail | null) => (d ? workStatusName(d.status) : '')

  /** 인사카드 한 명분 행 (서식 EMP 데이터셋). 저장된 상세 기준 */
  const toCardRow = (d: EmployeeDetail) =>
    ({
      employeeId: d.id,
      photoUrl: d.profileImageKey ? `${HR_API_BASE}/employees/${d.id}/profile-image?v=${encodeURIComponent(d.profileImageKey)}` : '',
      empNo: d.empNo,
      name: d.name,
      recruitTypeNm: codes.name(GROUPS.RECRUIT_TYPE, d.recruitTypeCode),
      employmentTypeNm: codes.name(GROUPS.EMPLOYMENT_TYPE, d.employmentTypeCode),
      hireDate: d.hireDate,
      resignDate: d.resignDate,
      statusNm: statusText(d),
      workplaceNm: codes.name(GROUPS.WORKPLACE, d.workplaceCode),
      jobFamilyNm: codes.name(GROUPS.JOB_FAMILY, d.jobFamilyCode),
      gradeNm: d.gradeName,
      positionNm: d.positionName,
      jobNm: d.jobName,
      departmentNm: d.departmentName,
      nameEn: d.nameEn,
      nameHanja: d.nameHanja,
      birthDate: d.birthDate,
      calendarNm: d.calendarType === 'SOLAR' ? '양력' : d.calendarType === 'LUNAR' ? '음력' : '',
      genderNm: d.gender === 'M' ? '남자' : d.gender === 'F' ? '여자' : '',
      educationLevelNm: codes.name(GROUPS.EDUCATION_LEVEL, d.educationLevelCode),
      schoolDept: d.schoolDept,
      major: d.major,
      mobile: d.mobile,
      emergencyPhone: d.emergencyPhone,
      extensionNo: d.extensionNo,
      email: d.email,
      address: [d.zipCode && `(${d.zipCode})`, d.address, d.addressDetail].filter(Boolean).join(' '),
      addressEn: d.addressEn,
      marriedNm: d.marriedYn === true ? '기혼' : d.marriedYn === false ? '미혼' : '',
      nationality: d.nationality,
      duty: d.duty,
      remark: d.remark,
    })

  /**
   * 인사카드 출력 (서식 public/report/hr/EmployeeCard.rpt, 직원 한 명 = 한 쪽).
   * 목록에서 체크한 직원만 (머리글 체크 = 조회된 전체). 체크가 없으면 안내만.
   * 직원마다 상세·발령 이력을 읽는다 → 팝업은 바로 열고 데이터는 다 모이면 넘긴다
   */
  const onPrintCard = () => {
    const targets = (listApi?.getSelectedRows() ?? []) as EmployeeSummary[]
    if (targets.length === 0) return window.alert('출력할 직원을 체크하세요.')
    const load = async () => {
      const emp: Record<string, unknown>[] = []
      const appt: Record<string, unknown>[] = []
      for (let i = 0; i < targets.length; i += 6) { // 한 번에 6명씩 (요청을 한꺼번에 수백 개 보내지 않게)
        const chunk = await Promise.all(
          targets.slice(i, i + 6).map((t) => Promise.all([hrApi.employee(t.id), hrApi.employeeAppointments(t.id)])),
        )
        for (const [d, list] of chunk) {
          emp.push(toCardRow(d))
          appt.push(...list.map((a) => ({
            employeeId: d.id,
            typeNm: a.appointmentTypeName,
            appointmentDate: a.appointmentDate,
            departmentNm: a.targetDepartmentName,
            gradeNm: a.targetGradeName,
            positionNm: a.targetPositionName,
            remark: a.remark,
          })))
        }
      }
      return { EMP: emp, APPT: appt }
    }
    printReport('hr/EmployeeCard.rpt', targets.length === 1 ? `인사카드 - ${targets[0].name}` : `인사카드 (${targets.length}명)`, load())
  }

  // ---------------- 탭 그리드 컬럼 ----------------
  // 입력할 때마다 화면이 다시 그려지므로 컬럼 정의는 useMemo 로 고정한다 (새 배열이면 그리드가 컬럼을 다시 적용해 넓힌 폭이 풀림)

  const promotionColumns = useMemo<ColDef<EmployeeHistory>[]>(() => [
    rowNoCol() as ColDef<EmployeeHistory>,
    { field: 'effectiveDate', headerName: '발령일자', width: 110, cellStyle: { textAlign: 'center' } },
    { field: 'appointmentTypeName', headerName: '발령구분', width: 100 },
    { field: 'beforeName', headerName: '이전 직급', width: 120 },
    { field: 'afterName', headerName: '변경 직급', width: 120 },
    { field: 'memo', headerName: '비고', flex: 1 },
  ], [])
  const appointmentColumns = useMemo<ColDef<EmployeeAppointment>[]>(() => [
    rowNoCol() as ColDef<EmployeeAppointment>,
    { field: 'appointmentDate', headerName: '발령일자', width: 110, cellStyle: { textAlign: 'center' } },
    { field: 'docNo', headerName: '문서번호', width: 100 },
    { field: 'appointmentTypeName', headerName: '발령구분', width: 90 },
    { field: 'title', headerName: '발령명', width: 160 },
    { field: 'beforeDepartmentName', headerName: '이전부서', width: 120 },
    { field: 'targetDepartmentName', headerName: '발령부서', width: 120 },
    { field: 'targetPositionName', headerName: '발령직위', width: 90 },
    { field: 'targetGradeName', headerName: '발령직급', width: 90 },
    { field: 'endDate', headerName: '종료일자', width: 110 },
    { field: 'remark', headerName: '발령사항', flex: 1, minWidth: 200 },
  ], [])

  const listColumns = useMemo<ColDef<EmployeeSummary>[]>(() => [
    rowNoCol() as ColDef<EmployeeSummary>,
    { field: 'empNo', headerName: '사번', width: 70, cellStyle: { textAlign: 'center' } },
    { field: 'name', headerName: '성명', width: 64, cellStyle: { textAlign: 'center' } },
    { field: 'departmentName', headerName: '부서', flex: 1 },
    // '전체'에서는 재직·휴직·퇴직이 섞이므로 상태를 보여 준다 (퇴직자는 부서도 비어 있어 구분이 안 됨)
    {
      colId: 'status',
      headerName: '상태',
      width: 76,
      hide: true, // '전체' 일 때만 보임 (아래 effect 가 켜고 끔)
      cellStyle: { textAlign: 'center' },
      valueGetter: (p) => (p.data ? workStatusName(p.data.status) : ''), // 재직상태 필터 라벨과 같게
    },
  ], [workStatusName])
  // 컬럼 정의를 다시 만들면 넓힌 열 폭이 풀리므로, 상태 열은 보이기만 켜고 끈다
  useEffect(() => {
    listApi?.setColumnsVisible(['status'], workStatus === 'ALL')
  }, [listApi, workStatus, listColumns]) // 공통코드가 도착해 컬럼이 다시 만들어지면 hide 가 처음 값으로 돌아가므로 다시 적용

  // 하단 기록 탭(가족·학력·경력·자격·어학) 컬럼. 공통코드 선택 목록이 도착하면(codes.options 변경) 다시 만든다
  const codeOptions = codes.options // useCallback 으로 고정된 함수 (codes 객체 자체는 렌더마다 새로 만들어짐)
  const recordColumns = useMemo(() => ({
    family: [
      selectCol('relationCode', '관계', codeOptions(GROUPS.FAMILY_RELATION), { required: true, width: 100 }),
      textCol('name', '성명', { required: true, width: 110, align: 'center' }),
      dateCol('birthDate', '생년월일'),
      checkCol('livingTogetherYn', '동거', { width: 70 }),
      checkCol('dependentYn', '부양', { width: 70 }),
      textCol('remark', '비고', { flex: 1 }),
    ],
    education: [
      textCol('schoolName', '학교명', { required: true, width: 160 }),
      selectCol('degreeCode', '학위', codeOptions(GROUPS.DEGREE), { width: 90 }),
      textCol('major', '전공', { width: 140 }),
      dateCol('admissionDate', '입학일자'),
      dateCol('graduationDate', '졸업일자'),
      selectCol('graduationStatus', '졸업구분', ['졸업', '수료', '중퇴', '재학'].map((v) => ({ value: v, label: v })), { width: 90 }),
      textCol('remark', '비고', { flex: 1 }),
    ],
    career: [
      textCol('companyName', '회사명', { required: true, width: 160 }),
      textCol('departmentName', '부서', { width: 120 }),
      textCol('positionName', '직위', { width: 90 }),
      textCol('duty', '담당업무', { width: 160 }),
      dateCol('startDate', '입사일자'),
      dateCol('endDate', '퇴사일자'),
      textCol('remark', '비고', { flex: 1 }),
    ],
    license: [
      textCol('licenseName', '자격명', { required: true, width: 170 }),
      textCol('licenseGrade', '등급', { width: 80 }),
      textCol('licenseNo', '자격번호', { width: 130 }),
      textCol('issuer', '발급기관', { width: 150 }),
      dateCol('acquiredDate', '취득일자'),
      textCol('remark', '비고', { flex: 1 }),
    ],
    language: [
      selectCol('languageCode', '외국어', codeOptions(GROUPS.LANGUAGE), { required: true, width: 100 }),
      textCol('testName', '시험명', { required: true, width: 120 }),
      textCol('score', '점수', { width: 80 }),
      textCol('testGrade', '등급', { width: 80 }),
      dateCol('testDate', '응시일자'),
      dateCol('expiryDate', '만료일자'),
      textCol('remark', '비고', { flex: 1 }),
    ],
  }), [codeOptions])

  const readOnlyBox = (text: string | null | undefined) => <input className={`${inputClass} w-full`} value={text ?? ''} disabled readOnly />

  return (
    <div>
      <PageHeader title="인사정보" path={['경영정보', '인사관리', '인사정보관리', '인사정보']}>
        <ActionButton icon="print" onClick={onPrintCard}>인사기록카드</ActionButton>
        <ActionButton icon="search" onClick={() => search(detail?.id)}>조회</ActionButton>
        <ActionButton
          icon="reset"
          onClick={() => {
            const initial = { workStatus: 'ACTIVE' as WorkStatus, employmentType: 'ALL', keyword: '' }
            setWorkStatus('ACTIVE')
            setEmploymentType('ALL')
            setKeyword('')
            search(undefined, initial)
          }}
        >
          초기화
        </ActionButton>
      </PageHeader>

      <SearchPanel>
        <SearchField label="재직상태" grow>
          <RadioGroup name="workStatus" value={workStatus} options={[{ value: 'ALL' as WorkStatus, label: '전체' }, ...workStatusOptions]} onChange={(v) => { setWorkStatus(v); search(undefined, { workStatus: v, employmentType, keyword }) }} />
        </SearchField>
        <SearchField label="근무형태" grow>
          <RadioGroup
            name="employmentType"
            value={employmentType}
            options={[{ value: 'ALL', label: '전체' }, ...codes.options(GROUPS.EMPLOYMENT_TYPE).filter((o) => !o.disabled).map((o) => ({ value: String(o.value), label: o.label }))]}
            onChange={(v) => { setEmploymentType(v); search(undefined, { workStatus, employmentType: v, keyword }) }}
          />
        </SearchField>
        <SearchField label="사번/성명">
          <input className={`${inputClass} w-48`} value={keyword} onChange={(e) => setKeyword(e.target.value)} onKeyDown={(e) => e.key === 'Enter' && search()} />
        </SearchField>
      </SearchPanel>

      <div className="flex gap-4">
        {/* 사원 목록 */}
        <div className="w-[340px] shrink-0">
          <SectionHeader title="사원정보" count={list.length}>
            <ToolButton icon="excel" onClick={() => exportCsv(listApi, '사원목록')}>엑셀</ToolButton>
          </SectionHeader>
          <DataGrid<EmployeeSummary>
            height="calc(100vh - 290px)"
            rowData={list}
            columnDefs={listColumns}
            getRowId={employeeRowId}
            // 체크 = 인사카드 출력 대상 (머리글 체크 = 조회된 전체)
            rowSelection={{ mode: 'multiRow', checkboxes: true, headerCheckbox: true, enableClickSelection: false }}
            rowClassRules={{ 'row-current': (p) => p.data?.id === detail?.id }}
            onRowClicked={(e) => e.data && openEmployee(e.data.id)}
            onApi={setListApi}
          />
        </div>

        {/* 기본사항 */}
        <div className="w-[230px] shrink-0">
          <SectionHeader title="기본사항" />
          <div className="flex flex-col items-center border-t border-ink/70 pt-3 pb-2">
            <div className="flex h-36 w-28 items-center justify-center overflow-hidden rounded bg-slate-100 text-slate-300">
              {detail?.profileImageKey && detail.profileImageKey !== brokenPhotoKey ? (
                // ?v=키: 사진을 바꾸면 키가 바뀌어 브라우저가 새로 받는다
                <img
                  src={`${HR_API_BASE}/employees/${detail.id}/profile-image?v=${encodeURIComponent(detail.profileImageKey)}`}
                  alt={`${detail.name} 사진`}
                  className="h-full w-full object-cover"
                  onError={() => setBrokenPhotoKey(detail.profileImageKey)}
                />
              ) : (
                <Icon name="user" size={56} />
              )}
            </div>
            <input
              ref={photoInput}
              type="file"
              accept="image/jpeg,image/png,image/gif"
              className="hidden"
              onChange={(e) => onPhotoSelected(e.target.files?.[0])}
            />
            <button
              type="button"
              disabled={!detail || resigned || busy}
              title="JPG·PNG·GIF, 5MB 이하. 고르면 바로 저장됩니다"
              onClick={() => photoInput.current?.click()}
              className="mt-2 flex h-6 items-center gap-1 rounded-[3px] border border-line px-2 text-[12px] text-ink/80 hover:bg-slate-50 disabled:text-ink/40 disabled:hover:bg-transparent"
            >
              <Icon name="upload" size={12} /> 사진등록
            </button>
          </div>
          <div className="grid grid-cols-[64px_1fr] border-t border-line">
            <Label>사번</Label>
            <Cell>{readOnlyBox(basic.empNo)}</Cell>
            <Label required>성명</Label>
            <Cell>{readOnlyBox(basic.name)}</Cell>
            <Label>구분</Label>
            <Cell><Select value={basic.employmentTypeCode} options={codes.options(GROUPS.EMPLOYMENT_TYPE)} disabled onChange={() => {}} /></Cell>
            <Label>직종</Label>
            <Cell><Select value={basic.jobFamilyCode} options={codes.options(GROUPS.JOB_FAMILY)} disabled onChange={() => {}} /></Cell>
            <Label>직위</Label>
            <Cell>{readOnlyBox(detail?.positionName)}</Cell>
          </div>
        </div>

        {/* 재직정보 + 탭 */}
        <div className="min-w-0 flex-1">
          <SectionHeader title="재직정보" />
          <div className="grid grid-cols-[90px_1fr_90px_1fr_80px_1fr_80px_1fr] border-t border-ink/70">
            <Label>채용방법</Label>
            <Cell><Select value={basic.recruitTypeCode} options={codes.options(GROUPS.RECRUIT_TYPE)} disabled onChange={() => {}} /></Cell>
            <Label required>근무상태</Label>
            {/* 발령으로만 바뀌므로 콤보는 보기 전용 */}
            <Cell><Select value={detail?.status ?? null} options={workStatusOptions} disabled onChange={() => {}} /></Cell>
            <Label required>직급</Label>
            {/* 발령으로만 바뀌므로 보기 전용. 지금 직급이 미사용이라 목록에 없으면 그 항목만 붙여 이름이 보이게 */}
            <Cell>
              <Select
                value={basic.gradeId}
                options={detail?.gradeId != null && !options.grades.some((g) => g.value === detail.gradeId)
                  ? [...options.grades, { value: detail.gradeId, label: `${detail.gradeName ?? ''}(미사용)`, disabled: true }]
                  : options.grades}
                disabled
                onChange={() => {}}
              />
            </Cell>
            <Label>사업장</Label>
            <Cell><Select value={basic.workplaceCode} options={codes.options(GROUPS.WORKPLACE)} disabled onChange={() => {}} /></Cell>

            <Label>입사일자</Label>
            <Cell>{readOnlyBox(basic.hireDate)}</Cell>
            <Label>퇴사일자</Label>
            <Cell>{readOnlyBox(detail?.resignDate)}</Cell>
            <Label>부서</Label>
            <Cell span={3}>{readOnlyBox(detail?.departmentName)}</Cell>

            <Label>직무</Label>
            <Cell span={3}><Select
              value={basic.jobId}
              options={detail?.jobId != null && !options.jobs.some((j) => j.value === detail.jobId)
                ? [...options.jobs, { value: detail.jobId, label: `${detail.jobName ?? ''}(미사용)`, disabled: true }]
                : options.jobs}
              disabled
              onChange={() => {}} /></Cell>
            <div className="col-span-4 flex items-center border-b border-line px-2 text-[11.5px] text-ink/50">
              직원 등록은 발령등록의 채용 발령으로 합니다. 부서·직위·직급·근무상태 등은 발령등록에서 변경합니다.
            </div>
          </div>

          {/* 탭 */}
          {/* 탭 버튼이 줄 전체를 같은 폭으로 나눠 채운다 */}
          <div className="mt-4 flex gap-1">
            {TABS.map((t) => (
              <button
                key={t}
                type="button"
                onClick={() => setTab(t)}
                className={`h-9 flex-1 whitespace-nowrap rounded-[3px] px-2 text-[13px] font-semibold ${tab === t ? 'bg-brand text-white' : 'bg-slate-100 text-ink/70 hover:bg-slate-200'}`}
              >
                {t}
              </button>
            ))}
          </div>

          {tab === '인적사항' && (
            <div>
              <SectionHeader title="인적사항">
                <ActionButton small icon="save" disabled={!employeeId || resigned || busy} onClick={onSavePersonal}>저장</ActionButton>
              </SectionHeader>
              <div className="grid grid-cols-[90px_1fr_90px_1fr_90px_1fr_90px_1fr] border-t border-ink/70">
                <Label>성명(영문)</Label>
                <Cell><Text value={personal.nameEn} disabled={resigned} onChange={(v) => setP('nameEn', v)} /></Cell>
                <Label>성명(한자)</Label>
                <Cell><Text value={personal.nameHanja} disabled={resigned} onChange={(v) => setP('nameHanja', v)} /></Cell>
                <Label>생년월일</Label>
                <Cell><Text type="date" value={personal.birthDate} disabled={resigned} onChange={(v) => setP('birthDate', v)} /></Cell>
                <Label>양음구분</Label>
                <Cell>
                  <RadioGroup name="calendarType" value={personal.calendarType ?? 'SOLAR'} options={[{ value: 'SOLAR', label: '양력' }, { value: 'LUNAR', label: '음력' }]} disabled={resigned} onChange={(v) => setP('calendarType', v)} />
                </Cell>

                <Label>성별</Label>
                <Cell>
                  <RadioGroup name="gender" value={personal.gender ?? ''} options={[{ value: 'M', label: '남자' }, { value: 'F', label: '여자' }]} disabled={resigned} onChange={(v) => setP('gender', v as 'M' | 'F')} />
                </Cell>
                <Label>최종학력</Label>
                <Cell><Select value={personal.educationLevelCode} options={codes.options(GROUPS.EDUCATION_LEVEL)} disabled={resigned} onChange={(v) => setP('educationLevelCode', v)} /></Cell>
                <Label>학과</Label>
                <Cell><Text value={personal.schoolDept} disabled={resigned} onChange={(v) => setP('schoolDept', v)} /></Cell>
                <Label>전공</Label>
                <Cell><Text value={personal.major} disabled={resigned} onChange={(v) => setP('major', v)} /></Cell>

                <Label>휴대전화</Label>
                <Cell><Text value={personal.mobile} disabled={resigned} onChange={(v) => setP('mobile', v)} /></Cell>
                <Label>비상연락처</Label>
                <Cell><Text value={personal.emergencyPhone} disabled={resigned} onChange={(v) => setP('emergencyPhone', v)} /></Cell>
                <Label>사내번호</Label>
                <Cell><Text value={personal.extensionNo} disabled={resigned} onChange={(v) => setP('extensionNo', v)} /></Cell>
                <Label>외국국적</Label>
                <Cell><Text value={personal.nationality} disabled={resigned} onChange={(v) => setP('nationality', v)} /></Cell>

                <Label>현주소</Label>
                {/* 입력칸은 기본 최소 폭이 있어 좁은 화면에서 상세주소가 옆 칸(E-mail) 밑으로 밀려 가려졌다 → 폭이 모자라면 상세주소를 다음 줄로 */}
                <Cell spanClass="col-span-3 flex-wrap">
                  <input className={`${inputClass} w-20 shrink-0`} placeholder="우편번호" value={personal.zipCode ?? ''} disabled={resigned} onChange={(e) => setP('zipCode', nullIfEmpty(e.target.value))} />
                  <input className={`${inputClass} min-w-0 flex-[3]`} placeholder="주소" value={personal.address ?? ''} disabled={resigned} onChange={(e) => setP('address', nullIfEmpty(e.target.value))} />
                  <input className={`${inputClass} min-w-28 flex-[2]`} placeholder="상세주소" value={personal.addressDetail ?? ''} disabled={resigned} onChange={(e) => setP('addressDetail', nullIfEmpty(e.target.value))} />
                </Cell>
                <Label>E-mail</Label>
                <Cell span={3}><Text value={personal.email} disabled={resigned} onChange={(v) => setP('email', v)} /></Cell>

                <Label>영문주소</Label>
                <Cell span={3}><Text value={personal.addressEn} disabled={resigned} onChange={(v) => setP('addressEn', v)} /></Cell>
                <Label>담당업무</Label>
                <Cell span={3}><Text value={personal.duty} disabled={resigned} onChange={(v) => setP('duty', v)} /></Cell>

                <Label>혼인여부</Label>
                <Cell>
                  <RadioGroup
                    name="married"
                    value={personal.marriedYn === null ? '' : personal.marriedYn ? 'Y' : 'N'}
                    options={[{ value: 'Y', label: '기혼' }, { value: 'N', label: '미혼' }]}
                    disabled={resigned}
                    onChange={(v) => setP('marriedYn', v === 'Y')}
                  />
                </Cell>
                <Label>비고</Label>
                <Cell span={5}><Text value={personal.remark} disabled={resigned} onChange={(v) => setP('remark', v)} /></Cell>
              </div>
            </div>
          )}

          {tab === '승진/승급' && (
            <div>
              <SectionHeader title="승진/승급" count={histories.filter((h) => h.historyType === 'PROMOTION').length} />
              <DataGrid<EmployeeHistory> fillBottom={80} rowData={histories.filter((h) => h.historyType === 'PROMOTION')} columnDefs={promotionColumns} />
            </div>
          )}
          {tab === '발령사항' && (
            <div>
              <SectionHeader title="발령사항" count={appointments.length} />
              <DataGrid<EmployeeAppointment> fillBottom={80} rowData={appointments} columnDefs={appointmentColumns} getRowId={appointmentRowId} />
            </div>
          )}
          {tab === '가족사항' && (
            <RecordTab
              title="가족사항"
              employeeId={employeeId}
              readOnly={resigned}
              load={hrApi.families}
              save={hrApi.saveFamilies}
              newRow={() => ({ livingTogetherYn: false, dependentYn: false })}
              columns={recordColumns.family}
            />
          )}
          {tab === '학력사항' && (
            <RecordTab
              title="학력사항"
              employeeId={employeeId}
              readOnly={resigned}
              load={hrApi.educations}
              save={hrApi.saveEducations}
              newRow={() => ({ graduationStatus: '졸업' })}
              columns={recordColumns.education}
            />
          )}
          {tab === '경력사항' && (
            <RecordTab
              title="경력사항"
              employeeId={employeeId}
              readOnly={resigned}
              load={hrApi.careers}
              save={hrApi.saveCareers}
              newRow={() => ({})}
              columns={recordColumns.career}
            />
          )}
          {tab === '자격면허' && (
            <RecordTab
              title="자격면허"
              employeeId={employeeId}
              readOnly={resigned}
              load={hrApi.licenses}
              save={hrApi.saveLicenses}
              newRow={() => ({})}
              columns={recordColumns.license}
            />
          )}
          {tab === '어학성적' && (
            <RecordTab
              title="어학성적"
              employeeId={employeeId}
              readOnly={resigned}
              load={hrApi.languages}
              save={hrApi.saveLanguages}
              newRow={() => ({})}
              columns={recordColumns.language}
            />
          )}
        </div>
      </div>
    </div>
  )
}
