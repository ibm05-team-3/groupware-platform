import { useEffect, useId, useMemo, useRef, useState } from 'react'
import { refreshSession } from '../../session.js'
import {
  assignEmployee,
  cancelInvitation,
  EMPLOYEE_PAGE_SIZE,
  loadInvitationScreen,
  removeMember,
  sendInvitation,
  unassignEmployee,
} from './membershipApi.js'
import { buildRows } from './membershipRows.js'
import PageHeader from './PageHeader.jsx'

/**
 * 멤버쉽 초대하기.
 * 직원 목록, 초대 중 목록, 가입자 목록을 받아 화면에서 상태를 가른다.
 *
 * @author 조휘재
 * 작성일: 2026-12-03
 */

const EMPLOYEE_STATUS_LABEL = {
  unassigned: '미배정 직원',
  invite: '초대 배정',
  assigned: '배정됨',
}

const MEMBER_STATUS_LABEL = {
  'unassigned-invite': '미배정 초대',
  'invite-assigned': '초대 배정',
  'unassigned-member': '미배정 가입',
  assigned: '배정됨',
}

const EMPLOYEE_FILTERS = [
  { key: 'all', label: '전체' },
  { key: 'unassigned', label: '미배정 직원' },
  { key: 'invite', label: '초대 배정' },
  { key: 'assigned', label: '배정됨' },
]

const MEMBER_FILTERS = [
  { key: 'all', label: '전체' },
  { key: 'inviting', label: '초대 중' },
  { key: 'unassigned-member', label: '미배정 가입' },
  { key: 'assigned', label: '배정됨' },
]

const MISSING_USER_LINK = '직원 목록에 계정 연결 정보가 없어 배정 상태를 나누지 못했습니다.'

function countBy(rows, key) {
  return rows.filter((row) => row.status === key).length
}

function memberMatches(row, filter) {
  if (filter === 'all') return true
  if (filter === 'inviting') return row.status === 'unassigned-invite' || row.status === 'invite-assigned'
  return row.status === filter
}

function statusClass(status) {
  if (status === 'assigned') return 'bg-brand/10 text-brand'
  if (status === 'invite' || status === 'invite-assigned') return 'bg-orange-50 text-check'
  return 'bg-label text-tool'
}

function employeeLabel(employee) {
  return `${employee.empNo} ${employee.name} ${employee.department}`.trim()
}

const solidButton = 'inline-flex h-7 items-center rounded bg-brand px-2.5 text-xs font-semibold text-white hover:bg-brand-dark disabled:opacity-50'
const lineButton = 'inline-flex h-7 items-center rounded border border-line bg-white px-2.5 text-xs font-medium text-ink hover:bg-label disabled:opacity-50'
const cellButton = 'inline-flex h-6 items-center rounded border border-line bg-white px-1.5 text-[11px] font-medium text-ink hover:bg-label disabled:opacity-50'
/** 미배정 직원 상태와 같은 회색 계열 */
const cellUnassignedButton = 'inline-flex h-6 items-center rounded border border-tool/40 bg-label px-1.5 text-[11px] font-medium text-tool hover:bg-line disabled:opacity-50'
const cellBrandButton = 'inline-flex h-6 items-center rounded border border-brand/40 bg-brand/10 px-1.5 text-[11px] font-medium text-brand hover:bg-brand/20 disabled:opacity-50'
const cellOrangeButton = 'inline-flex h-6 items-center rounded border border-check/40 bg-orange-50 px-1.5 text-[11px] font-semibold text-check hover:bg-orange-100 disabled:opacity-50'

function FilterRadio({ checked, label, count, onSelect }) {
  return (
    <button type="button" onClick={onSelect} className="inline-flex items-center gap-1.5 text-xs text-ink">
      <span className={`grid size-3.5 place-items-center rounded-full border ${checked ? 'border-check' : 'border-[#b7c0ce]'}`}>
        {checked ? <span className="size-2 rounded-full bg-check" /> : null}
      </span>
      <span className={checked ? 'font-semibold' : ''}>{label}</span>
      <span className="text-tool">{count}</span>
    </button>
  )
}

function StatusText({ status, labels }) {
  return (
    <span className={`inline-flex rounded px-1.5 py-0.5 text-[11px] font-semibold ${statusClass(status)}`}>
      {labels[status]}
    </span>
  )
}

function SearchSelect({ label, required, options, value, onChange, placeholder }) {
  const listId = useId()
  const rootRef = useRef(null)
  const [query, setQuery] = useState('')
  const [open, setOpen] = useState(false)
  const selected = options.find((option) => option.id === value) ?? null
  const shown = query.trim().toLowerCase()
  const filtered = options.filter((option) => option.label.toLowerCase().includes(shown))

  useEffect(() => {
    function onPointerDown(event) {
      if (!rootRef.current?.contains(event.target)) setOpen(false)
    }
    document.addEventListener('pointerdown', onPointerDown)
    return () => document.removeEventListener('pointerdown', onPointerDown)
  }, [])

  return (
    <div ref={rootRef} className="relative grid gap-1">
      <span className="text-xs font-medium text-ink">
        {label}
        {required ? <span className="text-[#e5484d]"> *</span> : null}
      </span>
      <input
        value={open ? query : (selected?.label ?? '')}
        placeholder={placeholder}
        aria-expanded={open}
        aria-controls={listId}
        onFocus={() => {
          setQuery('')
          setOpen(true)
        }}
        onChange={(event) => {
          setQuery(event.target.value)
          setOpen(true)
        }}
        className="h-8 rounded border border-line bg-white px-2 text-xs text-ink outline-none focus:border-brand"
      />
      {open ? (
        <ul id={listId} className="absolute top-full z-10 mt-1 max-h-48 w-full overflow-auto rounded border border-line bg-white py-1 shadow-sm">
          {filtered.length === 0 ? (
            <li className="px-2 py-1.5 text-xs text-tool">해당하는 항목이 없습니다.</li>
          ) : filtered.map((option) => (
            <li key={option.id}>
              <button
                type="button"
                onClick={() => {
                  onChange(option.id)
                  setQuery('')
                  setOpen(false)
                }}
                className="block w-full px-2 py-1.5 text-left text-xs text-ink hover:bg-label"
              >
                {option.label}
              </button>
            </li>
          ))}
        </ul>
      ) : null}
    </div>
  )
}

function InvitePanel({ employees, employeeId, busy, onClose, onSubmit }) {
  const unassigned = employees.filter((row) => row.status === 'unassigned')
  const options = unassigned.map((row) => ({ id: row.id, label: employeeLabel(row) }))
  const [selectedId, setSelectedId] = useState(employeeId)
  const [email, setEmail] = useState('')
  const [error, setError] = useState('')

  async function submit(event) {
    event.preventDefault()
    const trimmed = email.trim()
    if (!trimmed.includes('@') || trimmed.startsWith('@')) {
      setError('이메일을 입력해 주세요.')
      return
    }
    const employee = unassigned.find((row) => row.id === selectedId)
    setError('')
    try {
      await onSubmit({
        email: trimmed,
        employeeId: employee?.id ?? null,
        employeeName: employee?.name ?? '',
      })
    } catch (submitError) {
      setError(submitError instanceof Error ? submitError.message : '초대 메일을 보내지 못했습니다.')
    }
  }

  return (
    <form onSubmit={submit} className="grid gap-3">
      <div className="flex items-end gap-2">
        <div className="min-w-0 flex-1">
          <SearchSelect
            label="직원"
            options={options}
            value={selectedId}
            onChange={setSelectedId}
            placeholder="사번, 성명, 부서"
          />
        </div>
        <button type="button" onClick={() => setSelectedId(null)} className={lineButton}>미배정</button>
      </div>
      <label className="grid gap-1">
        <span className="text-xs font-medium text-ink">이메일 <span className="text-[#e5484d]">*</span></span>
        <input
          type="email"
          value={email}
          onChange={(event) => setEmail(event.target.value)}
          placeholder="name@company.com"
          className="h-8 rounded border border-line bg-white px-2 text-xs text-ink outline-none focus:border-brand"
        />
      </label>
      {error ? <p className="text-xs text-[#e5484d]">{error}</p> : null}
      <div className="flex justify-end gap-1">
        <button type="button" onClick={onClose} className={lineButton}>취소</button>
        <button type="submit" disabled={busy} className={solidButton}>전송</button>
      </div>
    </form>
  )
}

function AssignPanel({ employees, members, employeeId, userId, busy, onClose, onSubmit }) {
  const unassignedEmployees = employees.filter((row) => row.status === 'unassigned')
  const unassignedMembers = members.filter((row) => row.status === 'unassigned-member')
  const [selectedEmployeeId, setSelectedEmployeeId] = useState(employeeId)
  const [selectedUserId, setSelectedUserId] = useState(userId)
  const [error, setError] = useState('')

  async function submit(event) {
    event.preventDefault()
    const employee = unassignedEmployees.find((row) => row.id === selectedEmployeeId)
    const member = unassignedMembers.find((row) => row.userId === selectedUserId)
    if (!employee || !member) {
      setError('직원과 가입자를 선택해 주세요.')
      return
    }
    setError('')
    try {
      await onSubmit({ employee, member })
    } catch (submitError) {
      setError(submitError instanceof Error ? submitError.message : '배정하지 못했습니다.')
    }
  }

  return (
    <form onSubmit={submit} className="grid gap-3">
      <SearchSelect
        label="직원"
        required
        options={unassignedEmployees.map((row) => ({ id: row.id, label: employeeLabel(row) }))}
        value={selectedEmployeeId}
        onChange={setSelectedEmployeeId}
        placeholder="미배정 직원"
      />
      <SearchSelect
        label="가입자"
        required
        options={unassignedMembers.map((row) => ({ id: row.userId, label: row.email }))}
        value={selectedUserId}
        onChange={setSelectedUserId}
        placeholder="미배정 가입자"
      />
      {error ? <p className="text-xs text-[#e5484d]">{error}</p> : null}
      <div className="flex justify-end gap-1">
        <button type="button" onClick={onClose} className={lineButton}>취소</button>
        <button type="submit" disabled={busy} className={solidButton}>배정</button>
      </div>
    </form>
  )
}

function InvitePage() {
  const [view, setView] = useState('employee')
  const [filter, setFilter] = useState('all')
  const [panel, setPanel] = useState(null)
  const [alert, setAlert] = useState(null)
  const [menu, setMenu] = useState(null)
  const [phase, setPhase] = useState('loading')
  const [loadKey, setLoadKey] = useState(0)
  const [busy, setBusy] = useState(false)
  const [employeePage, setEmployeePage] = useState(0)
  const [source, setSource] = useState({
    employees: [],
    invitations: [],
    members: [],
    missingUserLink: false,
    page: 0,
    totalElements: 0,
    totalPages: 0,
  })

  useEffect(() => {
    document.title = '초대하기'
  }, [])

  useEffect(() => {
    let ignore = false
    loadInvitationScreen(employeePage).then((data) => {
      if (ignore) return
      if (data.totalPages > 0 && employeePage >= data.totalPages) {
        setEmployeePage(data.totalPages - 1)
        return
      }
      setSource(data)
      setPhase('ready')
      if (data.missingUserLink) setAlert({ tone: 'bad', text: MISSING_USER_LINK })
    }).catch((error) => {
      if (ignore) return
      setPhase('error')
      setAlert({ tone: 'bad', text: error instanceof Error ? error.message : '목록을 불러오지 못했습니다.' })
    })
    return () => {
      ignore = true
    }
  }, [loadKey, employeePage])

  useEffect(() => {
    function onKey(event) {
      if (event.key !== 'Escape') return
      setPanel(null)
      setMenu(null)
    }
    document.addEventListener('keydown', onKey)
    return () => document.removeEventListener('keydown', onKey)
  }, [])

  useEffect(() => {
    if (!menu) return undefined
    function onPointerDown() {
      setMenu(null)
    }
    document.addEventListener('pointerdown', onPointerDown)
    return () => document.removeEventListener('pointerdown', onPointerDown)
  }, [menu])

  const { employeeRows, memberRows } = useMemo(
    () => buildRows(source.employees, source.invitations, source.members),
    [source],
  )

  const employeeCounts = useMemo(() => ({
    all: employeeRows.length,
    unassigned: countBy(employeeRows, 'unassigned'),
    invite: countBy(employeeRows, 'invite'),
    assigned: countBy(employeeRows, 'assigned'),
  }), [employeeRows])

  const memberCounts = useMemo(() => ({
    all: memberRows.length,
    inviting: memberRows.filter((row) => memberMatches(row, 'inviting')).length,
    'unassigned-member': countBy(memberRows, 'unassigned-member'),
    assigned: countBy(memberRows, 'assigned'),
  }), [memberRows])

  const employeeVisible = employeeRows.filter((row) => filter === 'all' || row.status === filter)
  const memberVisible = memberRows.filter((row) => memberMatches(row, filter))
  const filters = view === 'employee' ? EMPLOYEE_FILTERS : MEMBER_FILTERS
  const counts = view === 'employee' ? employeeCounts : memberCounts
  const visibleRows = view === 'employee' ? employeeVisible : memberVisible
  const ready = phase === 'ready'
  const employeeFrom = source.totalElements === 0 ? 0 : source.page * EMPLOYEE_PAGE_SIZE + 1
  const employeeTo = source.totalElements === 0 ? 0 : source.page * EMPLOYEE_PAGE_SIZE + source.employees.length
  const employeeRange = source.totalElements === 0
    ? '0명'
    : `${employeeFrom}–${employeeTo} / ${source.totalElements}명 · ${EMPLOYEE_PAGE_SIZE}명씩`

  function showView(next) {
    setView(next)
    setFilter('all')
    setMenu(null)
  }

  async function refresh(success) {
    const data = await loadInvitationScreen(employeePage)
    setSource(data)
    setPhase('ready')
    if (success) setAlert({ tone: 'ok', text: success })
    else if (data.missingUserLink) setAlert({ tone: 'bad', text: MISSING_USER_LINK })
  }

  async function runAction(action) {
    setBusy(true)
    setMenu(null)
    try {
      const message = await action()
      setPanel(null)
      try {
        await refresh(message)
      } catch (error) {
        setAlert({ tone: 'bad', text: error instanceof Error ? error.message : '목록을 불러오지 못했습니다.' })
      }
    } catch (error) {
      setAlert({ tone: 'bad', text: error instanceof Error ? error.message : '요청을 처리하지 못했습니다.' })
      throw error
    } finally {
      setBusy(false)
    }
  }

  function openMenu(key, event) {
    event.stopPropagation()
    const rect = event.currentTarget.getBoundingClientRect()
    setMenu({ key, top: rect.bottom + 4, right: window.innerWidth - rect.right })
  }

  return (
    <div className="flex min-h-full flex-col bg-white text-ink">
      <PageHeader title="초대하기" path={['멤버쉽', '초대하기']}>
        <button type="button" disabled={!ready || busy} onClick={() => setPanel({ kind: 'assign', employeeId: null, userId: null })} className="flex h-7 shrink-0 items-center whitespace-nowrap rounded-[3px] border border-brand/40 bg-brand/10 px-2.5 text-[12.5px] font-semibold text-brand hover:bg-brand/20 disabled:cursor-not-allowed disabled:opacity-50">
          가입자 배정
        </button>
        <button type="button" disabled={!ready || busy} onClick={() => setPanel({ kind: 'invite', employeeId: null })} className="flex h-7 shrink-0 items-center whitespace-nowrap rounded-[3px] border border-check/40 bg-orange-50 px-2.5 text-[12.5px] font-semibold text-check hover:bg-orange-100 disabled:cursor-not-allowed disabled:opacity-50">
          초대 메일 보내기
        </button>
      </PageHeader>

      {alert ? (
        <div className={`border-b py-2 text-xs ${alert.tone === 'ok' ? 'border-emerald-200 bg-emerald-50 text-emerald-800' : 'border-rose-200 bg-rose-50 text-rose-700'}`}>
          {alert.text}
        </div>
      ) : null}

      <div className="mt-1.5 border-y border-t-ink/70 border-b-line">
        <div className="flex min-h-9 flex-wrap border-b border-line">
          <div className="flex w-32 shrink-0 items-center justify-center border-r border-line bg-label text-[12.5px] font-bold">구분</div>
          <div className="flex flex-1 flex-wrap items-center gap-4 px-2 py-1">
            <FilterRadio checked={view === 'employee'} label="직원" count={source.totalElements} onSelect={() => showView('employee')} />
            <FilterRadio checked={view === 'member'} label="가입자" count={memberCounts.all} onSelect={() => showView('member')} />
          </div>
        </div>
        <div className="flex min-h-9 flex-wrap">
          <div className="flex w-32 shrink-0 items-center justify-center border-r border-line bg-label text-[12.5px] font-bold">상태</div>
          <div className="flex flex-1 flex-wrap items-center gap-4 px-2 py-1">
            {filters.map((item) => (
              <FilterRadio
                key={item.key}
                checked={filter === item.key}
                label={item.label}
                count={counts[item.key]}
                onSelect={() => setFilter(item.key)}
              />
            ))}
          </div>
        </div>
      </div>

      <div className="mt-4 mb-1.5 flex items-end">
        <h2 className="whitespace-nowrap text-[16px] font-extrabold">{view === 'employee' ? '직원 목록' : '가입자 목록'}</h2>
        <span className="ml-2 whitespace-nowrap rounded-full bg-orange-50 px-2 py-0.5 text-[12px] font-bold text-orange-500">{ready ? visibleRows.length : 0}건</span>
        <div className="ml-auto flex items-center gap-2">
          {view === 'employee' && ready ? (
            <>
              <button
                type="button"
                className={lineButton}
                disabled={busy || employeePage <= 0}
                onClick={() => setEmployeePage((current) => Math.max(0, current - 1))}
              >
                이전
              </button>
              <span className="text-xs text-tool">{employeeRange}</span>
              <button
                type="button"
                className={lineButton}
                disabled={busy || source.totalPages === 0 || employeePage + 1 >= source.totalPages}
                onClick={() => setEmployeePage((current) => current + 1)}
              >
                다음
              </button>
            </>
          ) : null}
          {phase === 'error' ? (
            <button type="button" className={lineButton} onClick={() => { setAlert(null); setPhase('loading'); setLoadKey((value) => value + 1) }}>
              다시 불러오기
            </button>
          ) : null}
        </div>
      </div>

      <div>
        <table className="w-full min-w-[760px] border-collapse text-xs">
          <thead>
            {view === 'employee' ? (
              <tr className="bg-[#f3f5f9] text-center text-[11px] font-semibold text-tool">
                <th className="border border-line px-2 py-1.5">사번</th>
                <th className="border border-line px-2 py-1.5">성명</th>
                <th className="border border-line px-2 py-1.5">부서</th>
                <th className="border border-line px-2 py-1.5">가입자id</th>
                <th className="border border-line px-2 py-1.5">액션</th>
                <th className="border border-line px-2 py-1.5">현재 상태</th>
              </tr>
            ) : (
              <tr className="bg-[#f3f5f9] text-center text-[11px] font-semibold text-tool">
                <th className="border border-line px-2 py-1.5">가입자id</th>
                <th className="border border-line px-2 py-1.5">직원</th>
                <th className="border border-line px-2 py-1.5">액션</th>
                <th className="border border-line px-2 py-1.5">현재 상태</th>
                <th className="w-10 border border-line px-2 py-1.5"> </th>
              </tr>
            )}
          </thead>
          <tbody>
            {phase === 'loading' ? (
              <tr>
                <td colSpan={view === 'employee' ? 6 : 5} className="border border-line px-2 py-8 text-center text-tool">
                  불러오는 중
                </td>
              </tr>
            ) : null}
            {phase !== 'loading' && visibleRows.length === 0 ? (
              <tr>
                <td colSpan={view === 'employee' ? 6 : 5} className="border border-line px-2 py-8 text-center text-tool">
                  표시할 항목이 없습니다.
                </td>
              </tr>
            ) : null}
            {ready && view === 'employee' ? employeeVisible.map((row) => (
              <tr key={row.id} className="hover:bg-[#fafbfc]">
                <td className="border border-line px-2 py-1.5 text-center">{row.empNo}</td>
                <td className="border border-line px-2 py-1.5">{row.name}</td>
                <td className="border border-line px-2 py-1.5">{row.department}</td>
                <td className={`border border-line px-2 py-1.5 ${row.email ? '' : 'text-tool'}`}>{row.email || '미배정'}</td>
                <td className="border border-line px-2 py-1.5">
                  <div className="flex flex-wrap justify-center gap-1">
                    {row.status === 'unassigned' ? (
                      <>
                        <button type="button" disabled={busy} className={cellBrandButton} onClick={() => setPanel({ kind: 'assign', employeeId: row.id, userId: null })}>가입자 배정</button>
                        <button type="button" disabled={busy} className={cellOrangeButton} onClick={() => setPanel({ kind: 'invite', employeeId: row.id })}>초대 메일 보내기</button>
                      </>
                    ) : null}
                    {row.status === 'assigned' ? (
                      <button
                        type="button"
                        disabled={busy}
                        className={cellUnassignedButton}
                        onClick={() => runAction(async () => {
                          await unassignEmployee(row.id)
                          return `${row.name} 직원의 배정을 취소했습니다.`
                        }).catch(() => {})}
                      >
                        배정 취소
                      </button>
                    ) : null}
                    {row.status === 'invite' ? (
                      <button
                        type="button"
                        disabled={busy}
                        className={cellButton}
                        onClick={() => runAction(async () => {
                          await cancelInvitation(row.email)
                          return `${row.email} 초대를 취소했습니다.`
                        }).catch(() => {})}
                      >
                        초대 취소
                      </button>
                    ) : null}
                  </div>
                </td>
                <td className="border border-line px-2 py-1.5 text-center">
                  <StatusText status={row.status} labels={EMPLOYEE_STATUS_LABEL} />
                </td>
              </tr>
            )) : null}
            {ready && view === 'member' ? memberVisible.map((row) => (
              <tr key={row.key} className="hover:bg-[#fafbfc]">
                <td className="border border-line px-2 py-1.5">{row.email}</td>
                <td className={`border border-line px-2 py-1.5 ${row.employeeName ? '' : 'text-tool'}`}>{row.employeeName || '미배정'}</td>
                <td className="border border-line px-2 py-1.5 text-center">
                  {row.status === 'unassigned-member' ? (
                    <button type="button" disabled={busy} className={cellBrandButton} onClick={() => setPanel({ kind: 'assign', employeeId: null, userId: row.userId })}>직원 배정</button>
                  ) : null}
                  {row.status === 'assigned' ? (
                    <button
                      type="button"
                      disabled={busy}
                      className={cellUnassignedButton}
                      onClick={() => {
                        if (!row.employeeId) return
                        runAction(async () => {
                          await unassignEmployee(row.employeeId)
                          return `${row.email} 배정을 취소했습니다.`
                        }).catch(() => {})
                      }}
                    >
                      배정 취소
                    </button>
                  ) : null}
                  {row.status === 'unassigned-invite' || row.status === 'invite-assigned' ? (
                    <span className="text-[11px] text-tool">초대 중</span>
                  ) : null}
                </td>
                <td className="border border-line px-2 py-1.5 text-center">
                  <StatusText status={row.status} labels={MEMBER_STATUS_LABEL} />
                </td>
                <td className="border border-line px-1 py-1.5 text-center">
                  <button
                    type="button"
                    aria-label="더보기"
                    aria-expanded={menu?.key === row.key}
                    onPointerDown={(event) => event.stopPropagation()}
                    onClick={(event) => openMenu(row.key, event)}
                    className="inline-flex size-6 items-center justify-center rounded text-sm text-tool hover:bg-label"
                  >
                    ⋮
                  </button>
                </td>
              </tr>
            )) : null}
          </tbody>
        </table>
      </div>

      {menu ? (
        <div
          className="fixed z-30 min-w-28 rounded border border-line bg-white py-1 shadow-sm"
          style={{ top: menu.top, right: menu.right }}
          onPointerDown={(event) => event.stopPropagation()}
        >
          {memberRows.filter((row) => row.key === menu.key).map((row) => (
            row.userId ? (
              <button
                key={row.key}
                type="button"
                disabled={busy}
                className="mx-1 my-0.5 block rounded border border-rose-300 bg-rose-50 px-3 py-1.5 text-left text-xs font-semibold text-rose-700 hover:bg-rose-100 disabled:opacity-50"
                onClick={() => runAction(async () => {
                  await removeMember({
                    userId: row.userId,
                    employeeId: row.status === 'assigned' ? row.employeeId : null,
                  })
                  refreshSession()
                  return `${row.email} 가입자를 제거했습니다.`
                }).catch(() => {})}
              >
                가입자 제거
              </button>
            ) : (
              <button
                key={row.key}
                type="button"
                disabled={busy}
                className="block w-full px-3 py-1.5 text-left text-xs text-ink hover:bg-label disabled:opacity-50"
                onClick={() => runAction(async () => {
                  await cancelInvitation(row.email)
                  return `${row.email} 초대를 취소했습니다.`
                }).catch(() => {})}
              >
                초대 취소
              </button>
            )
          ))}
        </div>
      ) : null}

      {panel ? (
        <div className="fixed inset-0 z-40 grid place-items-center bg-ink/30 px-4" onClick={() => setPanel(null)}>
          <div
            role="dialog"
            aria-modal="true"
            aria-labelledby="invite-panel-title"
            className="w-full max-w-md rounded border border-line bg-white p-4 shadow-sm"
            onClick={(event) => event.stopPropagation()}
          >
            <h2 id="invite-panel-title" className="mb-3 text-sm font-bold">
              {panel.kind === 'invite' ? '초대 메일 보내기' : '배정하기'}
            </h2>
            {panel.kind === 'invite' ? (
              <InvitePanel
                key={`invite-${panel.employeeId ?? 'none'}`}
                employees={employeeRows}
                employeeId={panel.employeeId}
                busy={busy}
                onClose={() => setPanel(null)}
                onSubmit={(form) => runAction(async () => {
                  await sendInvitation({ email: form.email, employeeId: form.employeeId })
                  return form.employeeName
                    ? `${form.employeeName} 직원으로 ${form.email}에 초대 메일을 보냈습니다.`
                    : `${form.email}에 미배정 초대 메일을 보냈습니다.`
                })}
              />
            ) : (
              <AssignPanel
                key={`assign-${panel.employeeId ?? 'none'}-${panel.userId ?? 'none'}`}
                employees={employeeRows}
                members={memberRows}
                employeeId={panel.employeeId}
                userId={panel.userId}
                busy={busy}
                onClose={() => setPanel(null)}
                onSubmit={(form) => runAction(async () => {
                  await assignEmployee({ employeeId: form.employee.id, userId: form.member.userId })
                  return `${form.member.email} 계정을 ${form.employee.name} 직원에 배정했습니다.`
                })}
              />
            )}
          </div>
        </div>
      ) : null}
    </div>
  )
}

export default InvitePage
