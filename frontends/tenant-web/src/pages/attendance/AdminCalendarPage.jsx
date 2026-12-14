/** 관리자 근태 달력: 날짜별 상태 인원 집계, 날짜 클릭 시 직원별 출퇴근, 기록 수정 */
import { useState } from 'react'
import { allows } from '../../menuAccess'
import { useSessionPermissions } from '../../sessionPermissions'
import { STATUS, correctRecord, fetchAllMonth, useLoad } from './attendanceApi'
import { Badge, Loading, MonthGrid, MonthNav, PageHead, hm, thisMonth } from './CalendarParts'

const ORDER = Object.keys(STATUS)
const keyOf = (d) => (d?.leaveType ? 'LEAVE' : d?.record?.status)

export default function AdminCalendarPage() {
  const { permissions } = useSessionPermissions()
  const canEdit = allows(permissions, 'attendance:editRecord')
  const [month, setMonth] = useState(thisMonth())
  const [dept, setDept] = useState('')
  const [picked, setPicked] = useState(null)
  const [editing, setEditing] = useState(null)
  const [notice, setNotice] = useState('')

  const { data: all, error, reload } = useLoad(() => fetchAllMonth(month), [month])
  const depts = [...new Set((all ?? []).map((e) => e.departmentName).filter(Boolean))]
  const emps = (all ?? []).filter((e) => !dept || e.departmentName === dept)
  const holidayName = (date) => all?.[0]?.days.find((d) => d.date === date)?.holidayName
  const rowsOf = (date) => emps.map((e) => ({ ...e, day: e.days.find((d) => d.date === date) }))
  const countOf = (date) => rowsOf(date).reduce((c, r) => { const k = keyOf(r.day); if (k) c[k] = (c[k] ?? 0) + 1; return c }, {})

  return (
    <div>
      <PageHead title="근태 달력" desc="직원들의 월별 출퇴근 현황을 확인하고, 잘못된 기록을 수정합니다." />

      <div className="mb-3 flex flex-wrap items-center gap-3 rounded-lg border border-line bg-label px-4 py-3">
        <label className="flex items-center gap-2">부서
          <select className="rounded border border-line bg-white px-2 py-1 pr-6" value={dept} onChange={(e) => setDept(e.target.value)}>
            <option value="">전체</option>
            {depts.map((d) => <option key={d}>{d}</option>)}
          </select>
        </label>
        <div className="ml-auto"><MonthNav month={month} setMonth={(m) => { setMonth(m); setPicked(null) }} /></div>
      </div>

      <div className="mb-3 flex flex-wrap gap-3 text-xs text-tool">
        {Object.keys(STATUS).map((k) => <Badge key={k} status={k} />)}
      </div>

      {notice && <p className="mb-3 rounded border border-emerald-200 bg-emerald-50 px-3 py-2 text-emerald-700">{notice}</p>}

      {!all ? <Loading error={error} /> : (
      <div className="flex flex-col gap-4 lg:flex-row">
        <div className="min-w-0 flex-1">
          <MonthGrid
            month={month}
            picked={picked}
            onPick={setPicked}
            render={(date) => (
              <>
                {holidayName(date) && <span className="text-[11px] font-medium text-red-500">{holidayName(date)}</span>}
                {Object.entries(countOf(date)).sort(([a], [b]) => ORDER.indexOf(a) - ORDER.indexOf(b)).map(([k, n]) => (
                  <span key={k} className="flex items-center justify-between text-[11px]">
                    <Badge status={k} /><b>{n}</b>
                  </span>
                ))}
              </>
            )}
          />
        </div>

        {picked && (
          <aside className="w-full shrink-0 rounded-lg border border-line lg:w-96">
            <div className="flex items-center justify-between border-b border-line bg-label px-4 py-2.5">
              <b>{picked} 출퇴근</b>
              <button type="button" className="text-tool" onClick={() => setPicked(null)} aria-label="닫기">✕</button>
            </div>
            <table className="w-full text-left">
              <thead className="text-xs text-tool">
                <tr><th className="px-3 py-2">직원</th><th>출근</th><th>퇴근</th><th>상태</th><th /></tr>
              </thead>
              <tbody>
                {rowsOf(picked).map((r) => (
                  <tr key={r.empId} className="border-t border-line">
                    <td className="px-3 py-2"><b>{r.name}</b> <span className="text-xs text-tool">{r.departmentName}</span></td>
                    <td>{hm(r.day?.record?.clockInAt)}</td>
                    <td>{hm(r.day?.record?.clockOutAt)}</td>
                    <td>{keyOf(r.day) ? <Badge status={keyOf(r.day)} /> : <span className="text-tool">-</span>}</td>
                    <td className="pr-3 text-right">
                      {canEdit && r.day?.record && (
                        <button type="button" className="rounded border border-line px-2 py-0.5 text-xs hover:bg-label" onClick={() => setEditing(r)}>수정</button>
                      )}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </aside>
        )}
      </div>
      )}

      {editing && (
        <EditModal
          row={editing}
          onClose={() => setEditing(null)}
          onSaved={() => { setEditing(null); setNotice(`${editing.name} ${picked} 기록을 수정했습니다.`); reload() }}
        />
      )}
    </div>
  )
}

/** PATCH /attendance/records/{id} — CorrectRequest(clockInAt, clockOutAt, reason) */
function EditModal({ row, onClose, onSaved }) {
  const r = row.day.record
  const [form, setForm] = useState({ clockIn: hm(r.clockInAt).replace('--:--', ''), clockOut: hm(r.clockOutAt).replace('--:--', ''), reason: '' })
  const set = (k) => (e) => setForm({ ...form, [k]: e.target.value })
  const input = 'w-full rounded border border-line px-2 py-1.5'
  const [error, setError] = useState('')
  const ok = form.clockIn && form.clockOut && form.reason.trim()
  const at = (t) => `${r.workDate}T${t}:00+09:00`
  const save = () => correctRecord(r.id, { clockInAt: at(form.clockIn), clockOutAt: at(form.clockOut), reason: form.reason.trim() })
    .then(onSaved, (e) => setError(e.message))

  return (
    <div className="fixed inset-0 z-50 grid place-items-center bg-black/30" onClick={onClose}>
      <div className="w-full max-w-md rounded-lg bg-white p-5 shadow-xl" onClick={(e) => e.stopPropagation()}>
        <h2 className="text-lg font-bold">출퇴근 기록 수정</h2>
        <p className="mb-4 text-tool">{row.name} · {row.departmentName} · {r.workDate} <Badge status={r.status} /></p>
        <div className="grid grid-cols-2 gap-3">
          <label>출근<input type="time" className={input} value={form.clockIn} onChange={set('clockIn')} /></label>
          <label>퇴근<input type="time" className={input} value={form.clockOut} onChange={set('clockOut')} /></label>
        </div>
        <label className="mt-3 block">수정 사유 <span className="text-red-500">*</span>
          <textarea className={`${input} h-20`} maxLength={500} value={form.reason} onChange={set('reason')} placeholder="예) 출근 태깅 누락, 본인 확인 후 수정" />
        </label>
        {error && <p className="mt-3 text-red-500">{error}</p>}
        <div className="mt-4 flex justify-end gap-2">
          <button type="button" className="rounded border border-line px-4 py-1.5" onClick={onClose}>취소</button>
          <button type="button" disabled={!ok} className="rounded bg-brand px-4 py-1.5 text-white disabled:opacity-40" onClick={save}>저장</button>
        </div>
      </div>
    </div>
  )
}
