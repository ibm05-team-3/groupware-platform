/** 멤버쉽 메뉴를 여는 관리자 권한. tenant_admin 에만 있고, user:* 도 포함한다. */
const MEMBERSHIP_PERMISSIONS = ['user:*', 'user:assignTenantRole']

/** 권한 목록에 관리자 권한이 있으면 헤더의 멤버쉽을 보여 준다. */
export function canSeeMembership(permissions) {
  if (!Array.isArray(permissions)) return false
  return permissions.some((permission) => MEMBERSHIP_PERMISSIONS.includes(permission))
}
