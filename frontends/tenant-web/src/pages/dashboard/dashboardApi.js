/** 대시보드 데이터. 모두 각 서비스에 이미 있는 API만 쓴다 (명세서 원칙 1). */
import { useEffect, useState } from 'react'
import { allows } from '../../menuAccess'
import { useSessionPermissions } from '../../sessionPermissions'
import { HOLIDAY_TYPES, STATUS, fetchHolidays, fetchLeaveBalance, fetchMyMonth } from '../attendance/attendanceApi'
import { labels as RUN_STEP } from '../../payroll/format'

const BASE = import.meta.env.VITE_BACKEND_API_BASE_URL ?? ''
const A = '/attendance-service/attendance'
const get = (path) => fetch(BASE + path, { credentials: 'include' }).then((r) => (r.ok ? r.json() : Promise.reject(new Error(r.status))))
const safe = (p) => p.catch(() => null) // 위젯 하나가 실패해도 나머지는 보인다

const pad = (n) => String(n).padStart(2, '0')
const ymd = (d) => `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`
export const md = (s) => `${+s.slice(5, 7)}/${+s.slice(8, 10)} ${'일월화수목금토'[new Date(s).getDay()]}`
export const hm = (m) => `${Math.floor(m / 60)}시간 ${m % 60}분`
const DONE = { APPROVED: '승인', REJECTED: '반려', WITHDRAWN: '회수' }

async function load(perms) {
  const now = new Date()
  const today = ymd(now)
  const mon = new Date(now)
  mon.setDate(now.getDate() - ((now.getDay() + 6) % 7)) // 이번 주 월요일
  const months = [...new Set([ymd(mon).slice(0, 7), today.slice(0, 7)])]
  const y = now.getFullYear()

  const has = (p) => allows(perms, p)
  const calendar = has('attendance:getMyCalendar')
  const myLeave = has('attendance:getMyLeave')
  const company = has('attendance:getDashboard')
  const holidays = has('attendance:listHolidays')
  const approval = has('hr:getMyEmployee')
  const [days, leave, leavesToday, hol, dash, inbox, drafts, pay, slips] = await Promise.all([
    calendar ? safe(Promise.all(months.map(fetchMyMonth)).then((a) => a.flat())) : null,
    myLeave ? safe(fetchLeaveBalance()) : null,
    myLeave || company ? safe(get(`${A}/leaves/today`)) : null,
    holidays ? safe(Promise.all([y, y + 1].map(fetchHolidays)).then((a) => a.flat())) : null,
    company ? safe(get(`${A}/dashboard/today`)) : null,
    approval ? safe(get('/approval-service/approval/documents?box=PENDING&size=5')) : null,
    approval ? safe(get('/approval-service/approval/documents?box=DRAFT&size=20')) : null,
    has('payroll:getDashboard') ? safe(get(`/payroll-service/payroll/dashboard?month=${today.slice(0, 7)}`)) : null,
    has('payroll:getMyPayslips') ? safe(get(`/payroll-service/payroll/my-payslips?year=${y}`)) : null,
  ])
  const sent = (drafts?.content ?? []).filter((d) => d.status !== 'DRAFT')

  const mine = days ?? []
  const rec = mine.find((d) => d.date === today)
  const weekMinutes = mine.filter((d) => d.date >= ymd(mon) && d.date <= today).reduce((s, d) => s + (d.record?.workedMinutes ?? 0), 0)
  // 내 최근 활동: [시각, 종류, 내용] 을 모아 최신 5건
  const at = (t) => { const s = ymd(t); return `${s === today ? '오늘' : md(s).slice(0, -2)} ${t.toTimeString().slice(0, 5)}` }
  const activity = [
    ...mine.filter((d) => d.clockInAt).flatMap((d) => [
      [new Date(`${d.date}T${d.clockInAt}`), '근태', `출근했습니다 (${STATUS[d.status]?.[0] ?? d.status})`],
      d.clockOutAt && [new Date(`${d.date}T${d.clockOutAt}`), '근태', `퇴근했습니다${d.record?.workedMinutes ? ` · ${hm(d.record.workedMinutes)} 근무` : ''}`],
    ]),
    ...sent.flatMap((d) => [
      d.submittedAt && [new Date(d.submittedAt), '결재', `${d.title}을(를) 상신했습니다`],
      d.completedAt && DONE[d.status] && [new Date(d.completedAt), '결재', `${d.title} 문서가 ${DONE[d.status]}되었습니다`],
    ]),
  ].filter(Boolean).sort((a, b) => b[0] - a[0]).slice(0, 5).map(([t, kind, text]) => [at(t), kind, text])
  const run = pay?.currentRun

  return {
    now, perms,
    pendingCount: inbox?.totalElements ?? inbox?.content?.length ?? 0,
    pending: (inbox?.content ?? []).map((d) => ({
      id: d.id, title: d.title, drafterName: d.drafterName, submitted: d.submittedAt ? md(ymd(new Date(d.submittedAt))) : '',
      days: d.submittedAt ? Math.floor((now - new Date(d.submittedAt)) / 86400000) : 0,
    })),
    mine: sent.slice(0, 3).map((d) => ({
      id: d.id, title: d.title, status: d.status,
      sub: d.status === 'IN_PROGRESS' ? `${md(ymd(new Date(d.submittedAt)))} 상신 · ${d.currentStep}/${d.totalSteps}단계`
        : `${md(ymd(new Date(d.completedAt ?? d.submittedAt)))} ${DONE[d.status] ?? ''}`,
    })),
    payroll: pay && { month: now.getMonth() + 1, todo: pay.todo, currentRun: run && { runId: run.runId, status: RUN_STEP[run.status] ?? run.status } },
    payslip: slips?.content?.[0] && (({ payslipId, payMonth, payDate, isNew }) => ({
      id: payslipId, title: `${payMonth.slice(0, 4)}년 ${+payMonth.slice(5, 7)}월분`, payDate: md(payDate), isNew,
    }))(slips.content[0]), today: dash, leavesToday, activity,
    clock: { clockInAt: rec?.clockInAt, clockOutAt: rec?.clockOutAt, status: rec?.status, workedMinutes: rec?.record?.workedMinutes, weekMinutes },
    leave: leave && { remain: Number(leave.remaining), granted: leave.granted },
    holidays: (hol ?? []).filter((h) => h.holidayDate >= today).slice(0, 3)
      .map((h) => ({ date: md(h.holidayDate), name: h.name, type: HOLIDAY_TYPES[h.holidayType] ?? h.holidayType })),
  }
}

/** [data, reload]. 권한이 오기 전에는 null. reload 중에는 이전 값을 유지한다. */
export function useDashboard() {
  const { ready, permissions } = useSessionPermissions()
  const [data, setData] = useState(null)
  const [tick, setTick] = useState(0)
  useEffect(() => {
    if (!ready) return undefined
    let cancel = false
    load(permissions).then((next) => { if (!cancel) setData(next) })
    return () => { cancel = true }
  }, [tick, ready, permissions])
  return [ready ? data : null, () => setTick((t) => t + 1)]
}
