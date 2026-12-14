/** 메인 대시보드. 카드는 그 데이터를 읽는 권한이 있을 때만 그린다. */
import { useState } from 'react'
import { STATUS as ATT, clockIn, clockOut } from '../attendance/attendanceApi'
import { dashboardCards, hasDashboardCards } from './dashboardCards'
import { hm, md, useDashboard } from './dashboardApi'

const card = 'rounded-lg border border-line bg-white p-4'
const tag = 'rounded border px-1.5 py-0.5 text-xs'
const btn = 'rounded-md px-3 py-1.5 text-sm'
const STATUS = { IN_PROGRESS: ['진행 중', 'border-brand text-brand'], REJECTED: ['반려', 'border-red-500 text-red-600'], APPROVED: ['승인', 'border-green-600 text-green-700'], WITHDRAWN: ['회수', 'border-line text-tool'] }

function Card({ title, right, children, className = '' }) {
  return (
    <section className={`${card} ${className}`}>
      <div className="mb-3 flex items-center justify-between"><h2 className="font-semibold">{title}</h2>{right}</div>
      {children}
    </section>
  )
}

function Row({ title, sub, children }) {
  return (
    <li className="flex items-center gap-2 border-t border-line py-2.5">
      <div className="min-w-0 flex-1"><div className="text-sm">{title}</div><div className="text-xs text-tool">{sub}</div></div>
      {children}
    </li>
  )
}

/** 최근 7일 출근 인원 막대 + 출근 대상 점선. 휴일은 회색 */
function DailyChart({ daily }) {
  const W = 440, H = 170, bw = (W - 40) / daily.length
  const max = Math.ceil(Math.max(4, ...daily.flatMap((d) => [d.present, d.target])) / 4) * 4
  const y = (v) => H - 20 - (v / max) * (H - 30)
  return (
    <svg viewBox={`0 0 ${W} ${H}`} className="w-full" role="img" aria-label="최근 7일 출근 인원">
      {[0, 1, 2, 3, 4].map((i) => max * i / 4).map((v) => <g key={v}><line x1={30} x2={W - 10} y1={y(v)} y2={y(v)} stroke="#e5e8ee" /><text x={24} y={y(v) + 4} fontSize={10} textAnchor="end" fill="#5d6b82">{v}</text></g>)}
      {daily.map((d, i) => {
        const x = 30 + i * bw
        return (
          <g key={d.date}>
            {d.holiday && <rect x={x + 2} y={10} width={bw - 4} height={H - 30} fill="#f1f3f6" />}
            <rect x={x + bw * 0.25} y={y(d.present)} width={bw * 0.5} height={H - 20 - y(d.present)} rx={2} fill={d.holiday ? '#9aa5b8' : '#2d5bd7'} />
            {!d.holiday && <line x1={x + bw * 0.15} x2={x + bw * 0.85} y1={y(d.target)} y2={y(d.target)} stroke="#f2703d" strokeDasharray="3 3" />}
            <text x={x + bw / 2} y={y(d.present) - 4} fontSize={10} textAnchor="middle" fill="#5d6b82">{d.present}</text>
            <text x={x + bw / 2} y={H - 4} fontSize={10} textAnchor="middle" fill="#5d6b82">{md(d.date)}</text>
          </g>
        )
      })}
    </svg>
  )
}

function DeptBars({ departments }) {
  return (
    <ul className="space-y-2.5 text-sm">
      {departments.map((d) => (
        <li key={d.name} className="flex items-center gap-3">
          <span className="w-20 shrink-0">{d.name}</span>
          <span className="flex h-3 flex-1 overflow-hidden rounded-sm bg-label">
            {[[d.present, 'bg-brand'], [d.onLeave, 'bg-blue-300'], [d.notIn, 'bg-check']].map(([n, c]) => <span key={c} className={c} style={{ width: `${d.total ? (n / d.total) * 100 : 0}%` }} />)}
          </span>
          <span className="w-6 text-right">{d.total}</span>
        </li>
      ))}
    </ul>
  )
}

export default function DashboardPage({ embedded = false }) {
  const [data, reload] = useDashboard()
  const [busy, setBusy] = useState(false)
  const [err, setErr] = useState('')
  if (!data) return <p className="p-6 text-sm text-tool">불러오는 중…</p>
  const { now, perms, clock, leave, leavesToday, holidays, today, pendingCount, pending, mine, payroll, payslip, activity } = data
  const cards = dashboardCards(perms, data)
  if (!hasDashboardCards(cards)) return null
  const punch = async () => {
    setBusy(true); setErr('')
    try { await (clock.clockInAt ? clockOut() : clockIn()); reload() } catch (e) { setErr(e.message) } finally { setBusy(false) }
  }
  const canPunch = !clock.clockInAt ? cards.punchIn : !clock.clockOutAt && cards.punchOut
  const kpis = [
    cards.attendanceKpi && ['오늘 출근', `${today.presentCount} / ${today.targetCount}명`, `지각 ${today.lateCount} · 미출근 ${today.notInCount}`],
    cards.attendanceKpi && ['오늘 휴가', `${today.onLeaveCount}명`],
    cards.attendanceKpi && ['재직 인원', `${today.headcount}명`],
    cards.payrollKpi && [`${payroll.month}월 급여 정산`, payroll.currentRun?.status ?? '정산 없음', `미배정 ${payroll.todo.unassigned ?? 0}명 · 정보 누락 ${payroll.todo.missingInfo ?? 0}명`],
  ].filter(Boolean)
  const main = cards.todo || cards.attendanceToday || cards.activity
  const side = cards.clock || cards.leave || cards.away || cards.holidays || cards.payslip
  const Heading = embedded ? 'h2' : 'h1'

  return (
    <div className={`mx-auto w-full max-w-[1340px] space-y-4 ${embedded ? 'px-5 pb-6' : 'p-6'}`}>
      <div className="flex items-start justify-between">
        <div><Heading className="text-xl font-bold">오늘의 업무</Heading><p className="text-sm text-tool">{now.toLocaleDateString('ko-KR', { dateStyle: 'full' })}</p></div>
      </div>

      {kpis.length > 0 && (
        <div className="grid divide-x divide-line rounded-lg border border-line bg-white" style={{ gridTemplateColumns: `repeat(${kpis.length}, 1fr)` }}>
          {kpis.map(([label, value, sub]) => <div key={label} className="p-4"><div className="text-sm text-tool">{label}</div><div className="text-2xl font-bold">{value}</div><div className="text-xs text-tool">{sub}</div></div>)}
        </div>
      )}

      {(main || side) && (
      <div className={main && side ? 'grid grid-cols-[1fr_320px] items-start gap-4' : ''}>
        {main && <div className="space-y-4">
          {cards.todo && (
            <Card title="내 할 일">
              {cards.approval && <>
                <h3 className="text-xs text-tool">결재할 문서 {pendingCount}건</h3>{pending.length === 0 && <p className="mb-3 text-sm text-tool">결재할 문서가 없어요</p>}
                <ul className="mb-3">{pending.map((d) => <Row key={d.id} title={d.title} sub={`${d.drafterName} 기안 · ${d.submitted} 상신`}>
                  <span className={`${tag} ${d.days ? 'border-red-500 text-red-600' : 'border-line text-tool'}`}>{d.days ? `${d.days}일` : '오늘'}</span>
                  <a href={`/approvals/documents/${d.id}`} className={`${btn} bg-brand text-white`}>결재하기</a></Row>)}</ul>
                <h3 className="text-xs text-tool">내가 올린 문서</h3>{mine.length === 0 && <p className="mb-3 text-sm text-tool">올린 문서가 없어요</p>}
                <ul className="mb-3">{mine.map((d) => <Row key={d.id} title={d.title} sub={d.sub}>
                  <span className={`${tag} ${STATUS[d.status]?.[1] ?? 'border-line'}`}>{STATUS[d.status]?.[0] ?? d.status}</span>
                  <a href={`/approvals/documents/${d.id}`} className={`${btn} border border-brand text-brand`}>보기</a></Row>)}</ul>
              </>}
              {cards.payrollKpi && <>
                <h3 className="text-xs text-tool">급여</h3>
                <ul>{payroll.currentRun
                  ? <Row title={`${now.getFullYear()}-${payroll.month} 정기 급여 정산 · ${payroll.currentRun.status}`} sub={`미배정 ${payroll.todo.unassigned ?? 0}명 · 정보 누락 ${payroll.todo.missingInfo ?? 0}명`}>
                    {(payroll.todo.unassigned || payroll.todo.missingInfo) > 0 && <span className={`${tag} border-red-500 text-red-600`}>처리 필요</span>}
                    <a href={`/payroll/runs/${payroll.currentRun.runId}`} className={`${btn} border border-brand text-brand`}>정산 열기</a></Row>
                  : <Row title={`${payroll.month}월 정산이 아직 없어요`} sub="정산을 만들어야 근태 반영·명세서 발송을 할 수 있어요">
                    <a href="/payroll/runs" className={`${btn} border border-brand text-brand`}>정산 만들기</a></Row>}</ul>
              </>}
            </Card>
          )}

          {cards.attendanceToday && (
            <Card title="오늘 근태 현황">
              <div className="grid grid-cols-2 gap-4">
                <div className={card}><h3 className="text-sm font-semibold">최근 7일 출근</h3><p className="mb-1 text-xs text-tool"><span className="text-brand">■ 출근</span> · <span className="text-check">┅ 출근 대상</span> · 회색 = 휴일</p><DailyChart daily={today.daily} /></div>
                <div className={card}><h3 className="text-sm font-semibold">부서별 오늘 근태</h3><p className="mb-3 text-xs text-tool"><span className="text-brand">■ 출근</span> <span className="text-blue-300">■ 휴가</span> <span className="text-check">■ 미출근</span></p><DeptBars departments={today.departments} /></div>
              </div>
            </Card>
          )}

          {cards.activity && (
          <Card title="내 최근 활동">
            {activity.filter(([, kind]) => (kind === '근태' && cards.attendanceActivity) || (kind === '결재' && cards.approval)).length === 0 && <p className="text-sm text-tool">최근 활동이 없어요</p>}
            <ul>{activity.filter(([, kind]) => (kind === '근태' && cards.attendanceActivity) || (kind === '결재' && cards.approval)).map(([at, kind, text]) => (
              <li key={`${at}-${kind}-${text}`} className="flex gap-4 border-t border-line py-2 text-sm"><span className="w-24 text-tool">{at}</span><span className={tag}>{kind}</span><span>{text}</span></li>
            ))}</ul>
          </Card>
          )}
        </div>}

        {side && <aside className={`space-y-4 ${main ? '' : 'max-w-[320px]'}`}>
          {cards.clock && (
          <Card title="출퇴근" right={clock.status && <span className={`${tag} border-brand text-brand`}>{ATT[clock.status]?.[0] ?? clock.status}</span>}>
            <p className="mb-3"><b>{!clock.clockInAt ? '출근 전' : clock.clockOutAt ? '퇴근 처리됨' : '근무 중'}</b> <span className="text-sm text-tool">
              {clock.clockInAt && `${clock.clockInAt} 출근`}{clock.clockOutAt && ` · ${clock.clockOutAt} 퇴근`}{clock.workedMinutes != null && ` · ${hm(clock.workedMinutes)} 근무`}</span></p>
            {(canPunch || clock.clockOutAt) && <button type="button" disabled={!canPunch || busy} onClick={punch} className={`${btn} w-full py-2.5 ${clock.clockOutAt ? 'border border-line text-tool' : 'bg-brand text-white'}`}>{!clock.clockInAt ? '출근하기' : clock.clockOutAt ? '퇴근 완료' : '퇴근하기'}</button>}
            {err && <p className="mt-2 text-xs text-red-600">{err}</p>}
            <p className="mt-3 text-xs text-tool">이번 주 누적 {hm(clock.weekMinutes)} / 40시간</p>
            <div className="mt-1 h-1.5 rounded bg-label"><div className="h-full rounded bg-brand" style={{ width: `${Math.min(100, (clock.weekMinutes / 2400) * 100)}%` }} /></div>
          </Card>
          )}

          {cards.leave && <Card title="내 연차" right={<a href="/attendance/leaves" className="text-sm text-brand">내역</a>}>
            <p className="text-xs text-tool">잔여 연차</p><p><b className="text-2xl">{leave.remain}</b>일</p><p className="text-xs text-tool">사용 {leave.granted - leave.remain}일 · 총 {leave.granted}일</p>
            <div className="my-3 h-1.5 rounded bg-label"><div className="h-full rounded bg-brand" style={{ width: `${leave.granted ? (leave.remain / leave.granted) * 100 : 0}%` }} /></div>
            <a href="/approvals/new" className={`${btn} block bg-brand text-center text-white`}>연차 신청서 작성</a>
          </Card>}

          {cards.away && <Card title="오늘 자리에 없는 사람" right={<span className={`${tag} border-line`}>휴가 {leavesToday.count}명</span>}>
            {leavesToday.count === 0 ? <p className="text-sm text-tool">오늘 휴가 중인 사람이 없어요</p>
              : leavesToday.people ? <ul>{leavesToday.people.slice(0, 5).map((p) => <li key={p.empId} className="flex justify-between border-t border-line py-2 text-sm"><span>{p.name}</span><span>{p.leaveType}</span></li>)}
                {leavesToday.count > 5 && <li className="pt-2 text-sm text-tool">외 {leavesToday.count - 5}명</li>}</ul>
              : <p className="text-sm text-tool">오늘 휴가 중인 동료가 {leavesToday.count}명 있어요</p>}
          </Card>}

          {cards.holidays && (
          <Card title="다가오는 일정" right={<span className="text-xs text-tool">휴일</span>}>
            {holidays.length === 0 && <p className="text-sm text-tool">등록된 휴일이 없어요</p>}
            <ul>{holidays.map((h) => <li key={h.date} className="flex items-center gap-4 border-t border-line py-2 text-sm"><span className="w-16 text-tool">{h.date}</span><span className="flex-1">{h.name}</span><span className={`${tag} border-line`}>{h.type}</span></li>)}</ul>
          </Card>
          )}

          {cards.payslip && (
            <Card title="내 급여명세서">
              <ul><Row title={payslip.title} sub={`${payslip.payDate} 지급`}>
                {payslip.isNew && <span className={`${tag} border-red-500 text-red-600`}>미열람</span>}
                <a href={`/payroll/my-payslips/${payslip.id}`} className={`${btn} border border-brand text-brand`}>열람</a></Row></ul>
            </Card>
          )}
        </aside>}
      </div>
      )}
    </div>
  )
}
