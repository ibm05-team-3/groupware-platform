/**
 * 직원, 초대 중, 가입자 목록을 화면 상태로 가른다.
 *
 * @author 조휘재
 * 작성일: 2026-12-03
 */

function byText(left, right) {
  return left.localeCompare(right, 'ko')
}

/** @returns {{ employeeRows: object[], memberRows: object[] }} */
export function buildRows(employees, invitations, members) {
  const memberByUserId = new Map(members.map((member) => [member.userId, member]))
  const employeeByUserId = new Map()
  const inviteByEmployeeId = new Map()
  for (const employee of employees) {
    if (employee.userId) employeeByUserId.set(employee.userId, employee)
  }
  for (const invitation of invitations) {
    if (invitation.employeeId != null) inviteByEmployeeId.set(String(invitation.employeeId), invitation)
  }

  const employeeRows = employees.map((employee) => {
    const member = employee.userId ? memberByUserId.get(employee.userId) : null
    const invitation = employee.userId ? null : inviteByEmployeeId.get(String(employee.id))
    if (member) {
      return { ...employee, status: 'assigned', email: member.email }
    }
    if (invitation) {
      return { ...employee, status: 'invite', email: invitation.email }
    }
    return { ...employee, status: 'unassigned', email: '' }
  })
  employeeRows.sort((left, right) => byText(left.empNo, right.empNo) || byText(left.name, right.name))

  const memberRows = [
    ...invitations.map((invitation) => {
      const employee = invitation.employeeId == null
        ? null
        : employees.find((row) => String(row.id) === String(invitation.employeeId))
      return {
        key: `invite:${invitation.email}`,
        email: invitation.email,
        employeeName: employee?.name ?? '',
        employeeId: employee?.id ?? null,
        userId: null,
        status: employee ? 'invite-assigned' : 'unassigned-invite',
      }
    }),
    ...members.map((member) => {
      const employee = employeeByUserId.get(member.userId) ?? null
      return {
        key: `member:${member.userId}`,
        email: member.email,
        employeeName: employee?.name ?? '',
        employeeId: employee?.id ?? null,
        userId: member.userId,
        status: employee ? 'assigned' : 'unassigned-member',
      }
    }),
  ]
  memberRows.sort((left, right) => byText(left.email, right.email))
  return { employeeRows, memberRows }
}
