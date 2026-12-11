/** 내 연차: GET /attendance/leaves/me (입사일 기준 1년) */
import { fetchLeaveBalance, useLoad } from './attendanceApi'
import { Loading, PageHead } from './CalendarParts'

export default function LeavePage() {
  const { data: b, error } = useLoad(fetchLeaveBalance, [])
  if (!b) return <><PageHead title="내 연차" desc="" /><Loading error={error} /></>
  const cards = [['부여', b.granted, 'text-ink'], ['사용', b.used, 'text-check'], ['잔여', b.remaining, 'text-brand']]

  return (
    <div>
      <PageHead title="내 연차" desc={`연차 기간 ${b.from} ~ ${b.to} (입사일 기준)`} />

      <div className="mb-6 grid grid-cols-3 gap-3">
        {cards.map(([label, n, color]) => (
          <div key={label} className="rounded-lg border border-line p-4">
            <p className="text-tool">{label}</p>
            <p className={`mt-1 text-2xl font-bold ${color}`}>{n}<span className="ml-1 text-sm font-normal text-tool">일</span></p>
          </div>
        ))}
      </div>

      <h2 className="mb-2 font-bold">사용 내역</h2>
      <div className="overflow-hidden rounded-lg border border-line"><table className="w-full text-left">
        <thead className="bg-label text-xs text-tool">
          <tr><th className="px-4 py-2">기간</th><th>유형</th><th className="pr-4 text-right">일수</th></tr>
        </thead>
        <tbody>
          {b.history.map((h, i) => (
            <tr key={i} className="border-t border-line">
              <td className="px-4 py-2">{h.startDate}{h.endDate !== h.startDate && ` ~ ${h.endDate}`}</td>
              <td>{h.leaveType}</td>
              <td className="pr-4 text-right">{h.days}일</td>
            </tr>
          ))}
          {!b.history.length && <tr><td colSpan={3} className="px-4 py-8 text-center text-tool">사용 내역이 없습니다.</td></tr>}
        </tbody>
      </table></div>
      <p className="mt-2 text-xs text-tool">병가·경조사는 내역에만 표시되고 연차에서 차감되지 않습니다. 휴가 신청은 전자결재에서 합니다.</p>
    </div>
  )
}
