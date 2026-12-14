/** 백엔드 응답·요청 타입 (Java record 와 같은 이름) */

export type UseYnFilter = 'ALL' | 'Y' | 'N'

export interface BatchSaveRequest<T> {
  rows: T[]
  deletedIds: number[]
}

export interface PageResponse<T> {
  content: T[]
  page: number
  size: number
  totalElements: number
  totalPages: number
}

export interface CommonCodeGroup {
  id: number
  groupCode: string
  name: string
  sortOrder: number
  remark: string | null
  useYn: boolean
}

export interface CommonCode {
  id: number
  groupCode: string
  code: string
  name: string
  nameEn: string | null
  abbrName: string | null
  abbrNameEn: string | null
  sortOrder: number
  ref1: string | null
  ref2: string | null
  remark: string | null
  useYn: boolean
}

export interface Grade {
  id: number
  code: string
  name: string
  nameEn: string | null
  promotionYn: boolean
  sortOrder: number
  remark: string | null
  useYn: boolean
}

export interface Position {
  id: number
  code: string
  name: string
  nameEn: string | null
  sortOrder: number
  remark: string | null
  useYn: boolean
}

export type Job = Position

export interface Department {
  id: number
  parentDepartmentId: number | null
  code: string
  name: string
  nameEn: string | null
  abbrName: string | null
  workLocationCode: string | null
  researchAdminCode: string | null
  delegatedDepartmentId: number | null
  headEmployeeId: number | null
  sortOrder: number
  remark: string | null
  useYn: boolean
}

export type EmployeeStatus = 'ACTIVE' | 'ON_LEAVE' | 'RESIGNED'

export interface EmployeeSummary {
  id: number
  empNo: string
  name: string
  status: EmployeeStatus
  hireDate: string
  resignDate: string | null
  departmentId: number | null
  departmentName: string | null
  positionId: number | null
  positionName: string | null
  gradeId: number | null
  gradeName: string | null
  jobId: number | null
  jobName: string | null
  employmentTypeCode: string | null
  jobFamilyCode: string | null
  recruitTypeCode: string | null
  workplaceCode: string | null
  mobile: string | null
  email: string | null
  extensionNo: string | null
  profileImageKey: string | null
}

export interface EmployeeDetail extends Omit<EmployeeSummary, 'mobile' | 'email' | 'extensionNo'> {
  nameEn: string | null
  nameHanja: string | null
  extensionNo: string | null
  duty: string | null
  remark: string | null
  gender: 'M' | 'F' | null
  birthDate: string | null
  calendarType: 'SOLAR' | 'LUNAR' | null
  educationLevelCode: string | null
  schoolDept: string | null
  major: string | null
  mobile: string | null
  emergencyPhone: string | null
  email: string | null
  zipCode: string | null
  address: string | null
  addressDetail: string | null
  addressEn: string | null
  marriedYn: boolean | null
  nationality: string | null
}

export interface EmployeeHistory {
  id: number
  historyType: string
  beforeId: number | null
  beforeName: string | null
  afterId: number | null
  afterName: string | null
  effectiveDate: string
  appointmentId: number | null
  appointmentTypeCode: string | null
  appointmentTypeName: string | null
  memo: string | null
}

export interface EmployeeAppointment {
  appointmentId: number
  itemId: number
  docNo: string
  appointmentDate: string
  appointmentTypeCode: string
  appointmentTypeName: string
  title: string
  beforeDepartmentName: string | null
  targetDepartmentName: string | null
  targetPositionName: string | null
  targetGradeName: string | null
  endDate: string | null
  remark: string | null
}

export type AppointmentStatus = 'DRAFT' | 'CONFIRMED'

export interface Appointment {
  id: number
  docNo: string
  appointmentDate: string
  appointmentTypeCode: string
  appointmentTypeName: string
  title: string
  status: AppointmentStatus
  confirmedAt: string | null
  /** 확정 때 쓴 처리 방식 (확정취소는 이 방식대로). 작성중이면 null */
  confirmedKind: 'GENERAL' | 'HIRE' | 'LEAVE' | 'RETURN' | 'RESIGN' | null
  itemCount: number
}

/** 채용 발령의 확정 전 대상자는 employeeId 가 없고, 사번·성명·입사일자·채용구분은 행에 적은 값 */
export interface AppointmentItem {
  id: number
  employeeId: number | null
  empNo: string
  employeeName: string
  hireDate: string | null
  recruitTypeCode: string | null
  currentStatus: EmployeeStatus | null
  currentDepartmentId: number | null
  currentDepartmentName: string | null
  currentPositionId: number | null
  currentPositionName: string | null
  currentGradeId: number | null
  currentGradeName: string | null
  currentJobId: number | null
  currentJobName: string | null
  currentEmploymentTypeCode: string | null
  currentJobFamilyCode: string | null
  currentWorkplaceCode: string | null
  targetDepartmentId: number | null
  targetPositionId: number | null
  targetGradeId: number | null
  targetJobId: number | null
  targetEmploymentTypeCode: string | null
  targetJobFamilyCode: string | null
  targetWorkplaceCode: string | null
  endDate: string | null
  expectedEndDate: string | null
  payRate: number | null
  excludeServiceYn: boolean | null
  contractEndDate: string | null
  remark: string | null
  confirmed: boolean
}

export interface OrgChart {
  id: number
  revisionDate: string
  name: string
  confirmedYn: boolean
  confirmedAt: string | null
}

export interface OrgChartItem {
  departmentId: number
  departmentCode: string
  departmentName: string
  parentDepartmentId: number | null
  sortOrder: number
  depth: number
  headEmployeeId: number | null
  headEmpNo: string | null
  headName: string | null
  headPositionName: string | null
  useYn: boolean
}

export interface Family {
  id: number
  relationCode: string
  name: string
  birthDate: string | null
  livingTogetherYn: boolean
  dependentYn: boolean
  remark: string | null
}

export interface Education {
  id: number
  schoolName: string
  degreeCode: string | null
  major: string | null
  admissionDate: string | null
  graduationDate: string | null
  graduationStatus: string | null
  remark: string | null
}

export interface Career {
  id: number
  companyName: string
  departmentName: string | null
  positionName: string | null
  duty: string | null
  startDate: string | null
  endDate: string | null
  remark: string | null
}

export interface License {
  id: number
  licenseName: string
  licenseGrade: string | null
  licenseNo: string | null
  issuer: string | null
  acquiredDate: string | null
  remark: string | null
}

export interface Language {
  id: number
  languageCode: string
  testName: string
  score: string | null
  testGrade: string | null
  testDate: string | null
  expiryDate: string | null
  remark: string | null
}
