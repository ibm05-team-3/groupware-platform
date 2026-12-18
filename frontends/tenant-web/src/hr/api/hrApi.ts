import { api } from './client'
import type {
  Appointment,
  AppointmentItem,
  AppointmentStatus,
  BatchSaveRequest,
  Career,
  CommonCode,
  CommonCodeGroup,
  Department,
  Education,
  EmployeeAppointment,
  EmployeeDetail,
  EmployeeHistory,
  EmployeeStatus,
  EmployeeSummary,
  Family,
  Grade,
  Job,
  Language,
  License,
  OrgChart,
  OrgChartItem,
  PageResponse,
  Position,
  UseYnFilter,
} from './types'

/**
 * hr-service 엔드포인트 모음. 조회·저장 모두 /hr-service/hr/** (관리자 기능은 경로가 아니라 권한으로 가른다).
 * 앞 /hr-service 는 게이트웨이(로컬은 Vite)가 hr 서버로 보낼 때 떼고, 서버는 /hr/** 로 받는다 (팀 URL 규칙).
 * 배포 화면은 테넌트 호스트이고 API 는 다른 호스트다. 상대 경로로 부르면 nginx 가 index.html 을 돌려 JSON 파싱이 실패한다.
 */
const gateway = (import.meta.env.VITE_BACKEND_API_BASE_URL || '').replace(/\/+$/, '')
export const HR_API_BASE = `${gateway}/hr-service/hr`
const BASE = HR_API_BASE

type Row = Record<string, unknown>

export const hrApi = {
  // 공통코드
  commonCodeGroups: (useYn: UseYnFilter = 'ALL', keyword?: string) =>
    api.get<CommonCodeGroup[]>(`${BASE}/common-code-groups`, { useYn, keyword }),
  commonCodes: (groupCodes: string[], useYn: UseYnFilter = 'Y') =>
    api.get<CommonCode[]>(`${BASE}/common-codes`, { groupCodes: groupCodes.join(','), useYn }),
  saveCommonCodeGroups: (body: BatchSaveRequest<Row>) =>
    api.post<void>(`${BASE}/common-code-groups/batch`, body),
  saveCommonCodes: (groupCode: string, body: BatchSaveRequest<Row>) =>
    api.post<void>(`${BASE}/common-code-groups/${groupCode}/codes/batch`, body),

  // 직급·직위·직무·부서
  grades: (useYn: UseYnFilter = 'Y', keyword?: string) => api.get<Grade[]>(`${BASE}/grades`, { useYn, keyword }),
  saveGrades: (body: BatchSaveRequest<Row>) => api.post<void>(`${BASE}/grades/batch`, body),
  positions: (useYn: UseYnFilter = 'Y', keyword?: string) => api.get<Position[]>(`${BASE}/positions`, { useYn, keyword }),
  savePositions: (body: BatchSaveRequest<Row>) => api.post<void>(`${BASE}/positions/batch`, body),
  jobs: (useYn: UseYnFilter = 'Y', keyword?: string) => api.get<Job[]>(`${BASE}/jobs`, { useYn, keyword }),
  saveJobs: (body: BatchSaveRequest<Row>) => api.post<void>(`${BASE}/jobs/batch`, body),
  departments: (query: { useYn?: UseYnFilter; keyword?: string; workLocationCode?: string; researchAdminCode?: string } = {}) =>
    api.get<Department[]>(`${BASE}/departments`, { useYn: 'Y', ...query }),
  saveDepartments: (body: BatchSaveRequest<Row>) => api.post<void>(`${BASE}/departments/batch`, body),

  // 내 즐겨찾기 (화면 주소 목록). 추가 응답 = 바뀐 뒤 전체 목록, 삭제는 204
  favorites: () => api.get<string[]>(`${BASE}/favorites`),
  addFavorite: (path: string) => api.post<string[]>(`${BASE}/favorites`, { path }),
  removeFavorite: (path: string) => api.delete(`${BASE}/favorites?path=${encodeURIComponent(path)}`),

  // 직원
  employees: (query: {
    status?: EmployeeStatus
    includeResigned?: boolean // status 없이 퇴사자까지 (기본은 퇴사자 제외)
    employmentTypeCode?: string
    departmentId?: number
    keyword?: string
    page?: number
    size?: number
  }) => api.get<PageResponse<EmployeeSummary>>(`${BASE}/employees`, query),
  employee: (id: number) => api.get<EmployeeDetail>(`${BASE}/employees/${id}`),
  myEmployee: () => api.get<EmployeeDetail>(`${BASE}/employees/me`), // 로그인 계정에 연결된 직원 (비고 없음)
  saveEmployeePersonal: (id: number, body: Row) => api.put<EmployeeDetail>(`${BASE}/employees/${id}/personal`, body),
  uploadEmployeePhoto: (id: number, file: File) => {
    const form = new FormData()
    form.append('file', file)
    return api.post<EmployeeDetail>(`${BASE}/employees/${id}/profile-image`, form)
  },
  employeeHistories: (id: number) => api.get<EmployeeHistory[]>(`${BASE}/employees/${id}/histories`),
  employeeAppointments: (id: number) => api.get<EmployeeAppointment[]>(`${BASE}/employees/${id}/appointments`),

  // 인사정보 하단 탭
  families: (id: number) => api.get<Family[]>(`${BASE}/employees/${id}/families`),
  saveFamilies: (id: number, body: BatchSaveRequest<Row>) => api.post<void>(`${BASE}/employees/${id}/families/batch`, body),
  educations: (id: number) => api.get<Education[]>(`${BASE}/employees/${id}/educations`),
  saveEducations: (id: number, body: BatchSaveRequest<Row>) => api.post<void>(`${BASE}/employees/${id}/educations/batch`, body),
  careers: (id: number) => api.get<Career[]>(`${BASE}/employees/${id}/careers`),
  saveCareers: (id: number, body: BatchSaveRequest<Row>) => api.post<void>(`${BASE}/employees/${id}/careers/batch`, body),
  licenses: (id: number) => api.get<License[]>(`${BASE}/employees/${id}/licenses`),
  saveLicenses: (id: number, body: BatchSaveRequest<Row>) => api.post<void>(`${BASE}/employees/${id}/licenses/batch`, body),
  languages: (id: number) => api.get<Language[]>(`${BASE}/employees/${id}/languages`),
  saveLanguages: (id: number, body: BatchSaveRequest<Row>) => api.post<void>(`${BASE}/employees/${id}/languages/batch`, body),

  // 발령
  appointments: (query: { from: string; to: string; typeCode?: string; status?: AppointmentStatus }) =>
    api.get<Appointment[]>(`${BASE}/appointments`, query),
  saveAppointments: (body: BatchSaveRequest<Row>) => api.post<Appointment[]>(`${BASE}/appointments/batch`, body),
  /** 채용 대상자 행추가 때 넣을 다음 사번 */
  nextEmpNo: () => api.get<{ empNo: string }>(`${BASE}/appointments/next-emp-no`),
  appointmentItems: (id: number) => api.get<AppointmentItem[]>(`${BASE}/appointments/${id}/items`),
  saveAppointmentItems: (id: number, body: BatchSaveRequest<Row>) =>
    api.post<AppointmentItem[]>(`${BASE}/appointments/${id}/items/batch`, body),
  confirmAppointment: (id: number) => api.post<Appointment>(`${BASE}/appointments/${id}/confirmation`),
  cancelAppointment: (id: number) => api.delete(`${BASE}/appointments/${id}/confirmation`),

  // 조직도
  orgCharts: (keyword?: string) => api.get<OrgChart[]>(`${BASE}/org-charts`, { keyword }),
  saveOrgCharts: (body: BatchSaveRequest<Row>) => api.post<OrgChart[]>(`${BASE}/org-charts/batch`, body),
  orgChartItems: (id: number) => api.get<OrgChartItem[]>(`${BASE}/org-charts/${id}/items`),
  saveOrgChartItems: (id: number, items: Row[]) => api.put<OrgChartItem[]>(`${BASE}/org-charts/${id}/items`, items),
  /** 확정된 조직도(sourceId)의 트리로 id 조직도의 트리를 바꾼다 */
  copyOrgChart: (id: number, sourceId: number) =>
    api.post<OrgChartItem[]>(`${BASE}/org-charts/${id}/copy?sourceId=${sourceId}`),
  confirmOrgChart: (id: number) => api.post<OrgChart>(`${BASE}/org-charts/${id}/confirmation`),
  cancelOrgChart: (id: number) => api.delete(`${BASE}/org-charts/${id}/confirmation`),
}
