/**
 * 결재선 직원 선택용 hr-service 조회 API.
 *
 * 세션 쿠키(credentials: 'include')를 api-gateway 로 보내면 게이트웨이가 JWT 로 바꿔 hr-service 로 넘긴다.
 * - 직원 찾기: GET /hr/employees/directory (권한 hr:listEmployeeDirectory). 사번·이름·부서·직위·내선만 준다.
 * - 부서 목록: GET /hr/departments (권한 hr:listDepartments).
 *
 * @author 문경완
 */

const BACKEND_API_BASE_URL = import.meta.env.VITE_BACKEND_API_BASE_URL
const HR_API_BASE = `${BACKEND_API_BASE_URL}/hr-service/hr`

/** hr-service 호출 실패. status 로 권한 없음(403)·연결 불가(503)를 구분한다. */
export class EmployeeApiError extends Error {
    constructor(status) {
        super(`hr-service 요청에 실패했습니다. (${status})`)
        this.name = 'EmployeeApiError'
        this.status = status
    }
}

/** 화면에 보여 줄 실패 안내 문구. */
export function employeeErrorMessage(error) {
    if (error instanceof EmployeeApiError) {
        if (error.status === 403) return '직원 목록을 볼 권한이 없습니다. 관리자에게 문의해 주세요.'
        if (error.status === 503) return '인사 서비스에 연결할 수 없습니다. 잠시 후 다시 시도해 주세요.'
        if (error.status === 401) return '로그인이 만료되었습니다. 다시 로그인해 주세요.'
    }
    return '직원 목록을 불러오지 못했습니다.'
}

async function hrGet(path, query, signal) {
    const params = new URLSearchParams()
    for (const [key, value] of Object.entries(query ?? {})) {
        if (value !== undefined && value !== null && value !== '') params.set(key, String(value))
    }
    const queryString = params.toString()
    const response = await fetch(`${HR_API_BASE}${path}${queryString ? `?${queryString}` : ''}`, {
        credentials: 'include',
        signal,
    })
    if (!response.ok) {
        throw new EmployeeApiError(response.status)
    }
    return response.json()
}

/**
 * 직원 찾기. keyword 는 hr-service 가 사번·이름 등에 맞춘다.
 * @returns {Promise<{content: Array<{id:number, empNo:string, name:string, departmentId:number, departmentName:string, positionName:string, extensionNo:string}>, page:number, size:number, totalElements:number, totalPages:number}>}
 */
export function listEmployeeDirectory({ keyword, departmentId, page = 0, size = 30 } = {}, signal) {
    return hrGet('/employees/directory', { keyword: keyword?.trim(), departmentId, page, size }, signal)
}

/** 전체 조회 때 한 번에 읽는 건수. hr-service 의 최대 쪽 크기(200)와 맞춘다. */
const BULK_PAGE_SIZE = 200
/** 전체 조회가 끝없이 이어지지 않게 막는 쪽 수 상한. */
const BULK_MAX_PAGES = 50

/**
 * 조건에 맞는 직원을 모든 쪽에 걸쳐 이어 읽어 한 배열로 돌려준다. ('현재 부서 전체 선택'에 쓴다)
 * @returns {Promise<Array<{id:number, empNo:string, name:string, departmentId:number, departmentName:string, positionName:string, extensionNo:string}>>}
 */
export async function listAllEmployeeDirectory({ keyword, departmentId } = {}, signal) {
    const all = []
    for (let page = 0; page < BULK_MAX_PAGES; page += 1) {
        const result = await listEmployeeDirectory({ keyword, departmentId, page, size: BULK_PAGE_SIZE }, signal)
        all.push(...(result.content ?? []))
        if (page + 1 >= (result.totalPages ?? 0)) break
    }
    return all
}

/** 사용 중인 부서 평면 목록. */
export function listDepartments(signal) {
    return hrGet('/departments', { useYn: 'Y' }, signal)
}