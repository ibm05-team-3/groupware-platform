/**
 * admin 테넌트 초대하기 화면의 직원 Mock.
 * hr-service 직원 목록 대신 쓴다. userId 는 예시 가입자 계정과 같다.
 *
 * @author 조휘재
 * 작성일: 2026-12-03
 */

export const MOCK_ADMIN_EMPLOYEES = [
  {
    id: 101,
    empNo: '000101',
    name: '김민준',
    department: '대표이사실',
    userId: '11111111-1111-4111-8111-111111111101',
  },
  {
    id: 102,
    empNo: '000102',
    name: '이서연',
    department: '경영지원실',
    userId: null,
  },
  {
    id: 103,
    empNo: '000103',
    name: '박도윤',
    department: '인사팀',
    userId: null,
  },
  {
    id: 104,
    empNo: '000104',
    name: '최지우',
    department: '영업팀',
    userId: '11111111-1111-4111-8111-111111111102',
  },
  {
    id: 105,
    empNo: '000105',
    name: '정하준',
    department: '재무팀',
    userId: null,
  },
  {
    id: 106,
    empNo: '000106',
    name: '강서윤',
    department: '기획실',
    userId: null,
  },
]

/** 주소의 첫 마디가 admin 이면 admin 테넌트 화면이다. */
export function isAdminTenantHost(hostname = window.location.hostname) {
  return hostname.split('.')[0] === 'admin'
}
