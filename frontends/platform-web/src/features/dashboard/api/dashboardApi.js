// user-service 본사 모니터링 API 호출.
const BASE = `${import.meta.env.VITE_BACKEND_API_BASE_URL}/user-service/platform`

async function get(path, params) {
    const query = new URLSearchParams(params).toString()
    const res = await fetch(`${BASE}${path}?${query}`, { credentials: 'include' })
    if (!res.ok) {
        const error = new Error(`요청 실패 (${res.status})`)
        error.status = res.status // 상태 코드 구분
        throw error
    }
    return res.json()
}

export const fetchMonitoringSummary = () => get('/monitoring/summary')
export const fetchMonitoringCharts = () => get('/monitoring/charts')