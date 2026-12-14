/**
 * 사이트맵과 메뉴 버튼을 권한으로 거른다.
 * 요구 권한은 OR 이다. 같은 서비스의 서비스:* 도 통과한다.
 * 여기서 숨기는 것은 노출만 막는다. 실제 차단은 서버가 한다.
 */

/** 권한 목록이 요구 권한과 같거나, 그 서비스의 와일드카드를 가지면 true. */
export function allows(permissions, permission) {
  if (!Array.isArray(permissions) || typeof permission !== 'string') return false
  const colon = permission.indexOf(':')
  if (colon <= 0 || colon === permission.length - 1 || permission.slice(0, colon) === '*') return false
  const service = permission.slice(0, colon)
  return permissions.includes(permission) || permissions.includes(`${service}:*`)
}

/** 요구 목록이 비어 있으면 보인다. 하나라도 있으면 그 권한으로 본다. 목록을 못 읽으면 안 보인다. */
export function canSeeMenu(permissions, required) {
  if (!Array.isArray(required) || required.length === 0) return true
  return required.some((permission) => allows(permissions, permission))
}

const EMPLOYEE = ['hr:getMyEmployee']
const ORG_CHART_EDIT = [
  'hr:saveOrgCharts',
  'hr:saveOrgChartItems',
  'hr:copyOrgChart',
  'hr:confirmOrgChart',
  'hr:cancelOrgChartConfirmation',
]
const FORM_ADMIN = [
  'approval:listTemplates',
  'approval:importTemplates',
  'approval:createForm',
  'approval:updateForm',
  'approval:changeStatus',
]
const MEMBERSHIP = ['user:*', 'user:assignTenantRole']

/** 헤더·사이트맵·왼쪽 메뉴가 함께 쓰는 목록. 위에 있는 항목이 섹션의 첫 화면이다. */
export const MENU_SECTIONS = [
  {
    key: 'hr',
    to: '/hr',
    label: '인사관리',
    groups: [
      {
        label: '기초자료',
        items: [
          { to: '/hr/grades', label: '직급코드', permissions: ['hr:saveGrades'] },
          { to: '/hr/positions', label: '직위코드', permissions: ['hr:savePositions'] },
          { to: '/hr/jobs', label: '직무코드', permissions: ['hr:saveJobs'] },
          { to: '/hr/departments', label: '부서코드', permissions: ['hr:saveDepartments'] },
          { to: '/hr/common-codes', label: '공통코드', permissions: ['hr:saveCommonCodes'] },
        ],
      },
      { label: '조직관리', items: [{ to: '/hr/org-charts', label: '조직도', permissions: ORG_CHART_EDIT }] },
      {
        label: '인사정보관리',
        items: [
          { to: '/hr/employees', label: '인사정보', permissions: ['hr:listEmployees'] },
          { to: '/hr/my-info', label: '내 인사정보', permissions: ['hr:getMyEmployeeDetail'] },
        ],
      },
      { label: '발령관리', items: [{ to: '/hr/appointments', label: '발령등록', permissions: ['hr:listAppointments'] }] },
    ],
  },
  {
    key: 'payroll',
    to: '/payroll',
    label: '급여관리',
    groups: [
      {
        label: '급여',
        items: [
          { to: '/payroll', label: '급여 대시보드', permissions: ['payroll:getDashboard'] },
          { to: '/payroll/runs', label: '급여 정산', permissions: ['payroll:getRuns'] },
          { to: '/payroll/extra-runs', label: '추가 급여', permissions: ['payroll:getRuns'] },
          { to: '/payroll/payslips', label: '급여 명세서', permissions: ['payroll:getPayslips'] },
          { to: '/payroll/reports', label: '급여 조회', permissions: ['payroll:getReports'] },
          { to: '/payroll/assignments', label: '직원별 급여', permissions: ['payroll:getAssignments'] },
        ],
      },
      {
        label: '급여 설정',
        items: [
          { to: '/payroll/elements', label: '급여 항목', permissions: ['payroll:getElements'] },
          { to: '/payroll/structures', label: '급여 체계', permissions: ['payroll:getStructures'] },
          { to: '/payroll/withholding', label: '원천징수·4대보험', permissions: ['payroll:getTaxTables'] },
        ],
      },
      { label: '', items: [{ to: '/payroll/my-payslips', label: '내 급여명세서', permissions: ['payroll:getMyPayslips'] }] },
    ],
  },
  {
    key: 'attendance',
    to: '/attendance',
    label: '근태관리',
    groups: [
      { label: '홈', items: [{ to: '/attendance/dashboard', label: '대시보드', permissions: ['attendance:getDashboard'] }] },
      {
        label: '내 근태',
        items: [
          { to: '/attendance/me', label: '내 근태 달력', permissions: ['attendance:getMyCalendar'] },
          { to: '/attendance/leaves', label: '내 연차', permissions: ['attendance:getMyLeave'] },
        ],
      },
      {
        label: '관리',
        items: [
          { to: '/attendance/calendar', label: '근태 달력', permissions: ['attendance:getCalendar'] },
          { to: '/attendance/holidays', label: '휴일 관리', permissions: ['attendance:saveHolidays'] },
        ],
      },
    ],
  },
  {
    key: 'approvals',
    to: '/approvals',
    label: '전자결재',
    groups: [
      {
        label: '전자결재',
        items: [
          { to: '/approvals/inbox', label: '결재함', permissions: EMPLOYEE },
          { to: '/approvals/new', label: '새 결재 작성', permissions: EMPLOYEE },
        ],
      },
      {
        label: '관리',
        items: [
          { to: '/approvals/lines', label: '결재선 관리', permissions: [...EMPLOYEE, 'approval:listLines'] },
          { to: '/approvals/forms', label: '양식 관리', permissions: FORM_ADMIN },
        ],
      },
    ],
  },
  {
    key: 'membership',
    to: '/iam',
    label: '멤버십',
    groups: [
      {
        label: '멤버십',
        items: [
          { to: '/iam', label: '초대하기', permissions: MEMBERSHIP },
          { to: '/iam/permissions', label: '역할 배정', permissions: MEMBERSHIP },
        ],
      },
      { label: '테넌트', items: [{ to: '/iam/organization', label: '테넌트 설정', permissions: MEMBERSHIP }] },
    ],
  },
]

export function sectionByKey(key) {
  return MENU_SECTIONS.find((section) => section.key === key) ?? { key, to: '/', label: '', groups: [] }
}

/** 권한이 없는 항목과, 항목이 남지 않은 묶음을 뺀다. */
export function visibleGroups(permissions, groups) {
  return groups
    .map((group) => ({
      ...group,
      items: group.items.filter((item) => canSeeMenu(permissions, item.permissions)),
    }))
    .filter((group) => group.items.length > 0)
}

/** 보이는 하위 메뉴가 하나라도 있는 섹션만 남긴다. */
export function visibleSections(permissions) {
  return MENU_SECTIONS
    .map((section) => ({ ...section, groups: visibleGroups(permissions, section.groups) }))
    .filter((section) => section.groups.length > 0)
}

/** 헤더 버튼. 주소는 섹션 루트다. 그 안의 첫 화면은 각 레이아웃이 고른다. */
export function headerMenus(permissions) {
  return visibleSections(permissions).map((section) => ({ to: section.to, label: section.label }))
}

/** 섹션에서 볼 수 있는 첫 화면. 없으면 빈 문자열. */
export function firstVisiblePath(permissions, key) {
  const section = sectionByKey(key)
  if (!section) return ''
  const groups = visibleGroups(permissions, section.groups)
  return groups[0]?.items[0]?.to ?? ''
}
