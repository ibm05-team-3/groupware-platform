/** 직원 내 근태 달력: GET /attendance/records/me?month= */
import { useState } from 'react'
import { STATUS, fetchMyMonth, useLoad } from './attendanceApi'
import { Badge, Loading, MonthGrid, MonthNav, PageHead, hm, thisMonth } from './CalendarParts'

export default function MyCalendarPage() {
  const [month, setMonth] = useState(thisMonth())
  const { data: days, error } = useLoad(() => fetchMyMonth(month), [month])
  const byDate = Object.fromEntries((days ?? []).map((d) => [d.date, d]))
  const count = (days ?? []).reduce((c, d) => { const k = d.leaveType ? 'LEAVE' : d.record?.status; if (k) c[k] = (c[k] ?? 0) + 1; return c }, {})

  return (
    <div>
      <PageHead title="내 근태" desc="한 달 동안의 내 출퇴근 기록을 확인합니다." />

      <div className="mb-3 flex flex-wrap items-center gap-2 rounded-lg border border-line bg-label px-4 py-3">
        {Object.keys(STATUS).filter((k) => count[k]).map((k) => (
          <span key={k} className="flex items-center gap-1"><Badge status={k} /><b>{count[k]}</b>일</span>
        ))}
        <div className="ml-auto"><MonthNav month={month} setMonth={setMonth} /></div>
      </div>

      {!days ? <Loading error={error} /> : (
        <MonthGrid
          month={month}
          render={(date) => {
            const d = byDate[date]
            if (!d) return null
            return (
              <>
                {d.holidayName && <span className="text-[11px] font-medium text-red-500">{d.holidayName}</span>}
                {d.leaveType && <span className="w-fit rounded bg-sky-100 px-1.5 py-0.5 text-[11px] text-sky-700">{d.leaveType}</span>}
                {d.record && (
                  <>
                    <Badge status={d.record.status} />
                    {d.record.clockInAt && <span className="text-[11px] text-tool">{hm(d.record.clockInAt)} ~ {hm(d.record.clockOutAt)}</span>}
                  </>
                )}
              </>
            )
          }}
        />
      )}
    </div>
  )
}
