/**
 * 근태 서비스(attendance-service) API. 게이트웨이가 /attendance-service 를 떼고 넘긴다.
 * 세션 쿠키(credentials: 'include')를 게이트웨이가 JWT 로 바꿔 준다.
 */
import { useEffect, useState } from 'react'
import { mockCall } from './mockAttendance'

const BASE = `${import.meta.env.VITE_BACKEND_API_BASE_URL ?? ''}/attendance-service/attendance`

/** 상태 라벨·색. LEAVE 는 화면 전용(휴가 승인된 날) */
export const STATUS = {
  NORMAL: ['정상', 'bg-emerald-100 text-emerald-700'],
  LATE: ['지각', 'bg-amber-100 text-amber-700'],
  EARLY_LEAVE: ['조퇴', 'bg-yellow-100 text-yellow-700'],
  LATE_AND_EARLY: ['지각·조퇴', 'bg-orange-100 text-orange-700'],
  ABSENT: ['결근', 'bg-red-100 text-red-700'],
  MISSING_OUT: ['미퇴근', 'bg-purple-100 text-purple-700'],
  HOLIDAY: ['휴일근무', 'bg-slate-200 text-slate-700'],
  LEAVE: ['휴가', 'bg-sky-100 text-sky-700'],
}

export const HOLIDAY_TYPES = { PUBLIC: '공휴일', SUBSTITUTE: '대체공휴일', COMPANY: '회사휴일' }

const MOCK = import.meta.env.VITE_ATTENDANCE_MOCK === 'true'

async function call(path, init = {}) {
  if (MOCK) return mockCall(path, init)
  const res = await fetch(BASE + path, { ...init, credentials: 'include', headers: { 'Content-Type': 'application/json' } })
  if (res.ok) return res.status === 204 ? null : res.json()
  const body = await res.json().catch(() => ({}))
  if (res.status === 401) throw new Error('로그인이 필요합니다.')
  if (res.status === 403) throw new Error('이 화면을 볼 권한이 없습니다.')
  throw new Error(body.detail || body.message || `요청에 실패했습니다. (${res.status})`)
}
const send = (method, body) => ({ method, body: JSON.stringify(body) })

export const fetchMyMonth = (month) => call(`/records/me?month=${month}`)
export const fetchAllMonth = (month) => call(`/records?month=${month}`)
export const fetchLeaveBalance = () => call('/leaves/me')
export const fetchHolidays = (year) => call(`/holidays?year=${year}`)
export const createHoliday = (req) => call('/holidays', send('POST', req))
/** 공휴일 불러오기 → { added } */
export const importHolidays = (year) => call(`/holidays/import?year=${year}`, { method: 'POST' })
/** CorrectRequest(clockInAt, clockOutAt, reason) */
export const correctRecord = (id, req) => call(`/records/${id}`, send('PATCH', req))
export const clockIn = () => call('/clock-in', { method: 'POST' })
export const clockOut = () => call('/clock-out', { method: 'POST' })

/** load() 결과를 data/error 로 돌려준다. reload() 로 다시 부른다. */
export function useLoad(load, deps) {
  const [state, setState] = useState({ data: null, error: '' })
  const [tick, setTick] = useState(0)
  useEffect(() => {
    let alive = true
    setState({ data: null, error: '' })
    load().then((data) => alive && setState({ data, error: '' }), (e) => alive && setState({ data: null, error: e.message }))
    return () => { alive = false }
  }, [...deps, tick]) // eslint-disable-line react-hooks/exhaustive-deps
  return { ...state, reload: () => setTick((t) => t + 1) }
}
