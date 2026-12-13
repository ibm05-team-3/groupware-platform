/** 휴일 관리: GET /attendance/holidays?year=, POST /attendance/holidays */
import { useState } from 'react'
import { allows } from '../../menuAccess'
import { useSessionPermissions } from '../../sessionPermissions'
import { HOLIDAY_TYPES, createHoliday, fetchHolidays, importHolidays, useLoad } from './attendanceApi'
import { Loading, PageHead } from './CalendarParts'

const DOW = '일월화수목금토'
const input = 'rounded border border-line bg-white px-2 py-1.5'
const NOW = new Date().getFullYear()
const EMPTY = { date: '', name: '', type: 'COMPANY' }

export default function HolidayPage() {
  const { permissions } = useSessionPermissions()
  const canSave = allows(permissions, 'attendance:saveHolidays')
  const [year, setYear] = useState(NOW)
  const { data: rows, error, reload } = useLoad(() => fetchHolidays(year), [year])
  const [form, setForm] = useState(EMPTY)
  const [saveError, setSaveError] = useState('')
  const [notice, setNotice] = useState('')
  const set = (k) => (e) => setForm({ ...form, [k]: e.target.value })

  const add = async () => {
    try {
      await createHoliday({ ...form, name: form.name.trim() })
      setForm(EMPTY)
      setSaveError('')
      if (form.date.startsWith(String(year))) reload()
      else setYear(Number(form.date.slice(0, 4)))
    } catch (e) {
      setSaveError(e.message)
    }
  }

  const importPublic = () => importHolidays(year).then(
    ({ added }) => { setNotice(`${year}년 공휴일 ${added}건을 추가했습니다.`); setSaveError(''); reload() },
    (e) => { setNotice(''); setSaveError(e.message) },
  )

  return (
    <div>
      <PageHead title="휴일 관리" desc="공휴일과 회사 휴일을 등록합니다. 등록된 날은 근태 달력에 휴일로 표시됩니다.">
        <div className="flex gap-2"><select className={`${input} pr-6`} value={year} onChange={(e) => setYear(Number(e.target.value))}>
          {[NOW - 1, NOW, NOW + 1].map((y) => <option key={y} value={y}>{y}년</option>)}
        </select>
        {canSave && <button type="button" className="rounded border border-line bg-white px-3 py-1.5 hover:bg-label" onClick={importPublic}>공휴일 불러오기</button>}</div>
      </PageHead>

      {canSave && <div className="mb-4 flex flex-wrap items-end gap-2 rounded-lg border border-line bg-label px-4 py-3">
        <label className="grid gap-1">날짜<input type="date" className={input} value={form.date} onChange={set('date')} /></label>
        <label className="grid gap-1">이름<input className={input} value={form.name} onChange={set('name')} placeholder="예) 창립기념일" maxLength={50} /></label>
        <label className="grid gap-1">구분
          <select className={`${input} pr-6`} value={form.type} onChange={set('type')}>
            {Object.entries(HOLIDAY_TYPES).map(([k, v]) => <option key={k} value={k}>{v}</option>)}
          </select>
        </label>
        <button type="button" disabled={!form.date || !form.name.trim()} className="rounded border border-brand bg-brand px-4 py-1.5 text-white disabled:opacity-40" onClick={add}>추가</button>
        {saveError && <span className="text-red-500">{saveError}</span>}
      </div>}

      {notice && <p className="mb-3 rounded border border-emerald-200 bg-emerald-50 px-3 py-2 text-emerald-700">{notice}</p>}

      {!rows ? <Loading error={error} /> : (
        <div className="overflow-hidden rounded-lg border border-line"><table className="w-full text-left">
          <thead className="bg-label text-xs text-tool">
            <tr><th className="px-4 py-2">날짜</th><th>요일</th><th>이름</th><th>구분</th></tr>
          </thead>
          <tbody>
            {rows.map((h) => (
              <tr key={h.id} className="border-t border-line">
                <td className="px-4 py-2">{h.holidayDate}</td>
                <td>{DOW[new Date(h.holidayDate).getDay()]}</td>
                <td className="font-medium">{h.name}</td>
                <td><span className={`rounded px-1.5 py-0.5 text-[11px] ${h.holidayType === 'COMPANY' ? 'bg-brand/10 text-brand' : 'bg-red-50 text-red-600'}`}>{HOLIDAY_TYPES[h.holidayType]}</span></td>
              </tr>
            ))}
            {!rows.length && <tr><td colSpan={4} className="px-4 py-8 text-center text-tool">등록된 휴일이 없습니다.</td></tr>}
          </tbody>
        </table></div>
      )}
    </div>
  )
}
