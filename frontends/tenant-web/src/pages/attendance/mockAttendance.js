/** 백엔드 없이 근태 화면을 보기 위한 목업. tenant-web/.env.local 에 VITE_ATTENDANCE_MOCK=true */
const pad = (n) => String(n).padStart(2, '0')
const EMPS = [[1, '김민수', '개발팀'], [2, '이서연', '개발팀'], [3, '박지훈', '인사팀'], [4, '최유진', '영업팀']]
const STATUSES = ['NORMAL', 'NORMAL', 'LATE', 'NORMAL', 'NORMAL', 'EARLY_LEAVE', 'NORMAL', 'ABSENT', 'NORMAL', 'MISSING_OUT', 'NORMAL']
const TIMES = { NORMAL: ['08:55', '18:05'], LATE: ['09:20', '18:00'], EARLY_LEAVE: ['09:00', '16:30'], MISSING_OUT: ['08:55', null], ABSENT: [null, null] }
const holidays = [
  { id: 1, holidayDate: '2026-12-25', name: '성탄절', holidayType: 'PUBLIC' },
  { id: 2, holidayDate: '2026-12-31', name: '종무식', holidayType: 'COMPANY' },
  { id: 3, holidayDate: '2027-01-01', name: '신정', holidayType: 'PUBLIC' },
]
const edits = {}
let clock = null // 오늘 내 출퇴근(목업)
const LEAVE = {
  from: '2026-03-02', to: '2027-03-01', granted: 15, used: 3.5, remaining: 11.5,
  history: [
    { startDate: '2026-05-04', endDate: '2026-05-06', leaveType: '연차', days: 3 },
    { startDate: '2026-08-14', endDate: '2026-08-14', leaveType: '오전 반차', days: 0.5 },
    { startDate: '2026-10-20', endDate: '2026-10-21', leaveType: '병가', days: 2 },
  ],
}

function monthDays(month, seed) {
  const [y, m] = month.split('-').map(Number)
  const today = new Date().toLocaleDateString('sv')
  return Array.from({ length: new Date(y, m, 0).getDate() }, (_, i) => {
    const date = `${month}-${pad(i + 1)}`
    const dow = new Date(y, m - 1, i + 1).getDay()
    const day = { date, holidayName: holidays.find((h) => h.holidayDate === date)?.name }
    if (date === today && seed === 1) return clock ? { ...day, record: { id: 0, workDate: date, status: 'NORMAL', ...clock } } : day
    if (date > today || dow === 0 || dow === 6 || day.holidayName) return day
    if ((i + seed) % 13 === 4) return { ...day, leaveType: '연차' }
    const id = seed * 100 + i + 1
    const status = STATUSES[(i + seed * 3) % STATUSES.length]
    const [a, b] = TIMES[status].map((t) => t && `${date}T${t}:00+09:00`)
    return { ...day, record: { id, workDate: date, status, clockInAt: a, clockOutAt: b, ...edits[id] } }
  })
}

export function mockCall(path, init = {}) {
  const [p, q] = path.split('?')
  const v = new URLSearchParams(q)
  const body = init.body && JSON.parse(init.body)
  if (p === '/records/me') return monthDays(v.get('month'), 1)
  if (p === '/records') return EMPS.map(([empId, name, departmentName]) => ({ empId, name, departmentName, days: monthDays(v.get('month'), empId) }))
  if (p === '/leaves/me') return LEAVE
  if (p === '/holidays/import') return { added: 0 }
  if (p === '/holidays' && body) return holidays.push({ id: holidays.length + 1, holidayDate: body.date, name: body.name, holidayType: body.type }) && null
  if (p === '/holidays') return holidays.filter((h) => h.holidayDate.startsWith(v.get('year'))).sort((a, b) => a.holidayDate.localeCompare(b.holidayDate))
  if (p === '/clock-in') { if (clock) throw new Error('이미 출근했습니다'); return (clock = { clockInAt: new Date().toISOString(), clockOutAt: null }) }
  if (p === '/clock-out') { if (!clock) throw new Error('오늘 출근 기록이 없습니다'); if (clock.clockOutAt) throw new Error('이미 퇴근했습니다'); clock.clockOutAt = new Date().toISOString(); return clock }
  if (p.startsWith('/records/')) edits[p.split('/')[2]] = { clockInAt: body.clockInAt, clockOutAt: body.clockOutAt }
  return null
}
