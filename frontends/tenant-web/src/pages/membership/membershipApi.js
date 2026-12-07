/**
 * 초대하기 화면이 부르는 user-service, hr-service API.
 * 세션 쿠키를 게이트웨이로 보내고, 게이트웨이가 Bearer 로 바꾼다.
 *
 * @author 조휘재
 * 작성일: 2026-12-03
 */

const BACKEND_API_BASE_URL = import.meta.env.VITE_BACKEND_API_BASE_URL

export class MembershipApiError extends Error {
  constructor(status, code) {
    super(messageFor(status, code))
    this.name = 'MembershipApiError'
    this.status = status
    this.code = code || ''
  }
}

function messageFor(status, code) {
  if (status === 0) return '서버에 연결하지 못했습니다.'
  if (status === 401) return '로그인이 필요합니다.'
  if (code === 'FORBIDDEN' || status === 403) return '이 작업을 할 권한이 없습니다.'
  if (code === 'INVALID_REQUEST') return '입력 내용을 확인해 주세요.'
  if (code === 'INVALID_USER_ID') return '가입자 계정을 확인해 주세요.'
  if (code === 'INVALID_EMPLOYEE_ID') return '직원을 확인해 주세요.'
  if (code === 'MEMBERSHIP_NOT_FOUND') return '가입자를 찾지 못했습니다.'
  if (code === 'INVITATION_NOT_FOUND') return '초대를 찾지 못했습니다.'
  if (code === 'EMPLOYEE_NOT_FOUND') return '직원을 찾지 못했습니다.'
  if (code === 'ROOT_MEMBER') return '테넌트를 만든 가입자는 제거할 수 없습니다.'
  if (code === 'NOT_ROOT') return '테넌트를 만든 가입자만 삭제할 수 있습니다.'
  if (code === 'SLUG_MISMATCH') return '주소 이름이 이 테넌트와 다릅니다.'
  if (code === 'ROOT_ADMIN') return '테넌트를 만든 가입자의 관리자 역할은 뺄 수 없습니다.'
  if (code === 'INVALID_ROLE') return '부여할 수 없는 역할입니다.'
  if (code === 'MAIL_DISABLED') return '지금은 초대 메일을 보낼 수 없습니다.'
  if (code === 'MAIL_SEND_FAILED') return '초대 메일을 보내지 못했습니다. 잠시 후 다시 시도해 주세요.'
  if (code === 'HR_UNAVAILABLE') return '인사 서비스에 연결하지 못했습니다. 가입은 그대로 두었습니다.'
  if (status === 409) return '이미 다른 직원에 연결된 계정이거나 처리할 수 없습니다.'
  if (status === 404) return '대상을 찾지 못했습니다.'
  if (status === 503) return '잠시 후 다시 시도해 주세요.'
  return `요청을 처리하지 못했습니다. (${status})`
}

async function request(path, { method = 'GET', body } = {}) {
  let response
  try {
    response = await fetch(`${BACKEND_API_BASE_URL}${path}`, {
      method,
      credentials: 'include',
      headers: body === undefined ? {} : { 'Content-Type': 'application/json' },
      body: body === undefined ? undefined : JSON.stringify(body),
    })
  } catch {
    throw new MembershipApiError(0, 'NETWORK')
  }

  if (response.status === 204) return null

  const text = await response.text()
  let parsed = null
  if (text) {
    try {
      parsed = JSON.parse(text)
    } catch {
      parsed = null
    }
  }
  if (!response.ok) {
    const code = parsed && typeof parsed.code === 'string' ? parsed.code : ''
    throw new MembershipApiError(response.status, code)
  }
  return parsed
}

function asList(body) {
  if (Array.isArray(body)) return body
  if (body && Array.isArray(body.content)) return body.content
  if (body && Array.isArray(body.employees)) return body.employees
  if (body && Array.isArray(body.items)) return body.items
  return []
}

function textOf(...values) {
  for (const value of values) {
    if (typeof value === 'string' && value.trim()) return value.trim()
    if (typeof value === 'number' && Number.isFinite(value)) return String(value)
  }
  return ''
}

function departmentOf(raw) {
  if (typeof raw.departmentName === 'string') return raw.departmentName.trim()
  if (typeof raw.department === 'string') return raw.department.trim()
  if (raw.department && typeof raw.department.name === 'string') return raw.department.name.trim()
  if (typeof raw.deptName === 'string') return raw.deptName.trim()
  return ''
}

function positiveId(value) {
  const number = Number(value)
  return Number.isFinite(number) && number > 0 ? number : null
}

function normalizeEmployees(body) {
  const rows = []
  let sawUserLink = false
  for (const raw of asList(body)) {
    if (!raw || typeof raw !== 'object') continue
    if ('userId' in raw || 'user_id' in raw) sawUserLink = true
    const id = positiveId(raw.id ?? raw.employeeId ?? raw.employee_id)
    if (id == null) continue
    const userId = raw.userId ?? raw.user_id ?? null
    rows.push({
      id,
      empNo: textOf(raw.empNo, raw.emp_no, raw.employeeNumber),
      name: textOf(raw.name),
      department: departmentOf(raw),
      userId: userId == null || userId === '' ? null : String(userId),
    })
  }
  return { employees: rows, missingUserLink: rows.length > 0 && !sawUserLink }
}

function normalizeInvitations(body) {
  const rows = []
  for (const raw of asList(body)) {
    if (!raw || typeof raw !== 'object') continue
    const email = textOf(raw.email)
    if (!email) continue
    rows.push({ email, employeeId: positiveId(raw.employeeId ?? raw.employee_id) })
  }
  return rows
}

function normalizeMembers(body) {
  const rows = []
  for (const raw of asList(body)) {
    if (!raw || typeof raw !== 'object') continue
    const email = textOf(raw.email)
    const userId = textOf(raw.userId, raw.user_id)
    if (!userId) continue
    const roles = Array.isArray(raw.roles)
      ? raw.roles.filter((code) => typeof code === 'string' && code.trim()).map((code) => code.trim())
      : []
    rows.push({
      email,
      userId,
      root: raw.root === true,
      roles,
      createdAt: textOf(raw.createdAt, raw.created_at),
    })
  }
  return rows
}

export const EMPLOYEE_PAGE_SIZE = 200

function pageNumber(value, fallback) {
  const number = Number(value)
  return Number.isFinite(number) && number >= 0 ? number : fallback
}

/** 직원 한 페이지, 초대 중, 가입자 목록을 받는다. 직원은 200명씩이다. */
export async function loadInvitationScreen(page = 0) {
  const safePage = pageNumber(page, 0)
  const [employeesBody, invitationsBody, membersBody] = await Promise.all([
    request(`/user-service/user/employees?page=${safePage}`),
    request('/user-service/user/invitations'),
    request('/user-service/user/memberships'),
  ])
  const { employees, missingUserLink } = normalizeEmployees(employeesBody)
  const totalElements = pageNumber(employeesBody?.totalElements, employees.length)
  const totalPages = pageNumber(employeesBody?.totalPages, totalElements === 0 ? 0 : 1)
  return {
    employees,
    invitations: normalizeInvitations(invitationsBody),
    members: normalizeMembers(membersBody),
    missingUserLink,
    page: pageNumber(employeesBody?.page, safePage),
    totalElements,
    totalPages,
  }
}

/** 초대 메일을 보낸다. employeeId 가 없으면 미배정 초대다. */
export function sendInvitation({ email, employeeId }) {
  return request('/user-service/user/invitations', {
    method: 'POST',
    body: { email, employeeId: employeeId ?? null },
  })
}

/** 수락 전 초대를 메일 주소로 취소한다. */
export function cancelInvitation(email) {
  return request(`/user-service/user/invitations?email=${encodeURIComponent(email)}`, { method: 'DELETE' })
}

/** 미배정 직원에 가입자 계정을 연결한다. 그 테넌트의 직원 역할을 붙인다. */
export function assignEmployee({ employeeId, userId }) {
  return request(`/user-service/user/employees/${employeeId}/user-id`, {
    method: 'PUT',
    body: { userId },
  })
}

/** 직원에 연결된 계정을 끊는다. 가입은 남기고 그 테넌트의 직원 역할만 뺀다. */
export function unassignEmployee(employeeId) {
  return request(`/user-service/user/employees/${employeeId}/user-id`, { method: 'DELETE' })
}

/** 가입자와 직원 이름을 받아 역할 배정 화면을 채운다. 직원은 이름 매칭을 위해 페이지를 이어서 받는다. */
export async function loadRoleAssignments() {
  const membersBody = await request('/user-service/user/memberships')
  const members = normalizeMembers(membersBody)
  const employees = []
  let missingUserLink = false
  let page = 0
  let totalPages = 1
  do {
    const body = await request(`/user-service/user/employees?page=${page}`)
    const normalized = normalizeEmployees(body)
    employees.push(...normalized.employees)
    missingUserLink = missingUserLink || normalized.missingUserLink
    totalPages = pageNumber(body?.totalPages, employees.length === 0 ? 0 : 1)
    page += 1
  } while (page < totalPages && page < 20)
  return { members, employees, missingUserLink }
}

/** 로그인한 회원이 들어갈 수 있는 테넌트. */
export function listTenants() {
  return request('/user-service/user/tenants')
}

/** 현재 테넌트의 입장을 막는다. 주소 이름이 같아야 하고, 만든 가입자만 할 수 있다. */
export function deleteTenant(slug) {
  return request('/user-service/user/tenant-deletion', {
    method: 'POST',
    body: { slug },
  })
}

/** 가입자에게 테넌트 역할을 붙인다. 이미 있으면 그대로 둔다. */
export function grantTenantRole(userId, roleCode) {
  return request(`/user-service/user/memberships/${encodeURIComponent(userId)}/roles/${encodeURIComponent(roleCode)}`, {
    method: 'PUT',
  })
}

/** 가입자에게서 테넌트 역할을 뺀다. 루트의 관리자 역할은 거절된다. */
export function revokeTenantRole(userId, roleCode) {
  return request(`/user-service/user/memberships/${encodeURIComponent(userId)}/roles/${encodeURIComponent(roleCode)}`, {
    method: 'DELETE',
  })
}

/** 가입자를 테넌트에서 뺀다. 배정된 경우에는 직원 번호를 함께 보낸다. */
export function removeMember({ userId, employeeId }) {
  const query = employeeId ? `?employeeId=${encodeURIComponent(employeeId)}` : ''
  return request(`/user-service/user/memberships/${encodeURIComponent(userId)}${query}`, { method: 'DELETE' })
}
