/** 근태 화면 공통 조각: 월 이동, 월 달력, 상태 배지, 제목 */
import { STATUS } from './attendanceApi'

const pad = (n) => String(n).padStart(2, '0')
const DOW = ['일', '월', '화', '수', '목', '금', '토']
const dowColor = (i) => (i === 0 ? 'text-red-500' : i === 6 ? 'text-brand' : '')

export const thisMonth = () => { const d = new Date(); return `${d.getFullYear()}-${pad(d.getMonth() + 1)}` }
const HM = new Intl.DateTimeFormat('ko-KR', { hour: '2-digit', minute: '2-digit', hourCycle: 'h23', timeZone: 'Asia/Seoul' })
/** 시각 문자열(오프셋 포함) → 서울 기준 HH:mm */
export const hm = (t) => (t ? HM.format(new Date(t)) : '--:--')

/** 불러오는 중·에러 표시. 데이터가 있으면 null */
export function Loading({ error }) {
  if (error) return <p className="rounded border border-red-200 bg-red-50 px-4 py-3 text-red-600">{error}</p>
  return <p className="py-10 text-center text-tool">불러오는 중…</p>
}

function shift(month, n) {
  const [y, m] = month.split('-').map(Number)
  const d = new Date(y, m - 1 + n, 1)
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}`
}

export function PageHead({ title, desc, children }) {
  return (
    <div className="-mx-4 mb-4 flex flex-wrap items-start justify-between gap-3 border-b border-line px-4 py-3">
      <div>
        <h1 className="text-base font-bold">{title}</h1>
        {desc && <p className="mt-0.5 text-[11px] text-tool">{desc}</p>}
      </div>
      <div className="grid justify-items-end gap-2">
        <p className="text-[11px] text-tool">근태 관리 &gt; {title}</p>
        {children}
      </div>
    </div>
  )
}

export function Badge({ status }) {
  const [label, color] = STATUS[status]
  return <span className={`w-fit whitespace-nowrap rounded px-1.5 py-0.5 text-[11px] font-medium ${color}`}>{label}</span>
}

export function MonthNav({ month, setMonth }) {
  const btn = 'rounded border border-line px-2.5 py-1 hover:bg-label'
  const [y, m] = month.split('-')
  return (
    <div className="flex items-center gap-2">
      <button type="button" className={btn} onClick={() => setMonth(shift(month, -1))} aria-label="이전 달">‹</button>
      <span className="w-28 text-center text-base font-bold">{y}년 {Number(m)}월</span>
      <button type="button" className={btn} onClick={() => setMonth(shift(month, 1))} aria-label="다음 달">›</button>
      <button type="button" className={btn} onClick={() => setMonth(thisMonth())}>오늘</button>
    </div>
  )
}

/** render(date) 로 칸 내용을 그리는 월 달력 */
export function MonthGrid({ month, render, picked, onPick }) {
  const [y, m] = month.split('-').map(Number)
  const blanks = new Date(y, m - 1, 1).getDay()
  const cells = [...Array(blanks).fill(0), ...Array.from({ length: new Date(y, m, 0).getDate() }, (_, i) => i + 1)]
  while (cells.length % 7) cells.push(0) // 마지막 줄 빈칸도 채워 테두리를 닫는다
  return (
    <div className="grid grid-cols-7 overflow-hidden rounded-lg border-l border-t border-line">
      {DOW.map((d, i) => (
        <div key={d} className={`border-b border-r border-line bg-label py-2 text-center text-xs font-semibold ${dowColor(i) || 'text-tool'}`}>{d}</div>
      ))}
      {cells.map((d, i) => {
        if (!d) return <div key={`b${i}`} className="min-h-24 border-b border-r border-line bg-gray-50" />
        const date = `${month}-${pad(d)}`
        return (
          <button
            key={date}
            type="button"
            onClick={() => onPick?.(date)}
            className={`flex min-h-24 flex-col gap-0.5 border-b border-r border-line p-1.5 text-left hover:bg-brand/5 ${picked === date ? 'bg-brand/5 ring-2 ring-inset ring-brand' : ''}`}
          >
            <span className={`text-xs font-semibold ${dowColor(i % 7)}`}>{d}</span>
            {render(date)}
          </button>
        )
      })}
    </div>
  )
}
