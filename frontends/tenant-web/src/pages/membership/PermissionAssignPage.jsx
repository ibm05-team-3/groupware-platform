import { useEffect, useMemo, useState } from 'react'
import { useSessionPermissions } from '../../sessionPermissions'
import { grantTenantRole, loadRoleAssignments, revokeTenantRole } from './membershipApi.js'
import Icon from '../../hr/components/Icon'
import PageHeader, { headerButton } from './PageHeader.jsx'

/**
 * 멤버십 역할 배정.
 * 가입이 끝난 사람의 역할을 붙이고 뺀다.
 * 직원 역할은 직원 배정이 맞추므로 여기서 바꾸지 않는다.
 * 루트 가입자의 관리자 역할은 빼지 않는다.
 *
 * @author 조휘재
 * 작성일: 2026-12-07
 */

const ROOT_ADMIN = 'tenant_admin'
const MEMBER_ROLE = 'tenant_member'
const MISSING_USER_LINK = '직원 목록에 계정 연결 정보가 없어 직원 이름을 맞추지 못했습니다.'

/**
 * 이 화면에서 붙이고 빼는 역할.
 * 본사-관리자(platform_admin)와 초대수락계정(invited_member)은 여기 두지 않는다.
 * 직원(tenant_member)은 직원 배정과 초대 수락이 맞추므로 목록에 없고, 칩으로만 보여 준다.
 */
const ASSIGNABLE_ROLES = [
  { code: 'tenant_admin', label: '관리자' },
  { code: 'hr_drafter', label: '인사-초안' },
  { code: 'hr_approver', label: '인사-승인' },
  { code: 'payroll_drafter', label: '급여-초안' },
  { code: 'payroll_approver', label: '급여-승인' },
  { code: 'attendance_manager', label: '근태-관리' },
  { code: 'approval_manager', label: '결재-운영' },
  { code: 'approval_auditor', label: '결재-열람' },
]

const ROLES = [...ASSIGNABLE_ROLES, { code: MEMBER_ROLE, label: '직원' }]

function rowsFrom(members, employees) {
  const employeeByUserId = new Map()
  for (const employee of employees) {
    if (employee.userId) employeeByUserId.set(employee.userId, employee)
  }
  return members.map((member) => {
    const employee = employeeByUserId.get(member.userId) ?? null
    return {
      key: member.userId,
      userId: member.userId,
      email: member.email || member.userId,
      employeeName: employee?.name || '',
      root: member.root === true,
      createdAt: member.createdAt || '',
    }
  })
}

function RolePicker({ selected, root, disabled, open, onToggle, onOpenChange }) {
  const selectedRoles = ROLES.filter((role) => selected.includes(role.code))

  return (
    <div data-role-picker="" className="flex flex-wrap items-center gap-1">
      {selectedRoles.map((role) => {
        const locked = role.code === MEMBER_ROLE || (root && role.code === ROOT_ADMIN)
        return (
          <span key={role.code} className={`inline-flex h-6 max-w-full items-center rounded border border-brand/40 bg-brand/10 pl-1.5 text-[11px] font-medium text-brand ${locked ? 'pr-1.5' : ''}`}>
            <span className="truncate">{role.label}</span>
            {locked ? null : (
              <button
                type="button"
                aria-label={`${role.label} 삭제`}
                disabled={disabled}
                onClick={() => onToggle(role.code)}
                className="inline-grid size-5 place-items-center rounded text-[13px] leading-none hover:bg-brand/20 disabled:opacity-50"
              >
                ×
              </button>
            )}
          </span>
        )
      })}
      <div className="relative">
        <button
          type="button"
          aria-expanded={open}
          aria-haspopup="true"
          disabled={disabled}
          onClick={() => onOpenChange(!open)}
          className="inline-flex h-6 items-center gap-1 rounded border border-line bg-white px-1.5 text-[11px] font-medium text-ink hover:bg-label disabled:opacity-50"
        >
          역할 추가
          <span aria-hidden="true" className="text-[9px] text-tool">▼</span>
        </button>
        {open ? (
          <div className="absolute left-0 top-full z-30 mt-1 max-h-64 w-52 overflow-auto rounded border border-line bg-white py-1 text-left shadow-sm">
            {ASSIGNABLE_ROLES.map((role) => {
              const locked = root && role.code === ROOT_ADMIN && selected.includes(role.code)
              return (
                <label key={role.code} className="flex cursor-pointer items-center gap-2 px-2 py-1.5 text-[11px] text-ink hover:bg-label">
                  <input
                    type="checkbox"
                    checked={selected.includes(role.code)}
                    disabled={disabled || locked}
                    title={locked ? '테넌트를 만든 가입자의 관리자 역할은 뺄 수 없습니다.' : undefined}
                    onChange={() => onToggle(role.code)}
                    className="size-3.5 accent-brand disabled:opacity-50"
                  />
                  {role.label}
                </label>
              )
            })}
          </div>
        ) : null}
      </div>
    </div>
  )
}

/** 관리자, 승인, 초안, 직원, 없음. 번호가 작을수록 앞이다. */
function roleRank(codes) {
  if (codes.includes(ROOT_ADMIN)) return 0
  if (codes.some((code) => code.endsWith('_approver'))) return 1
  if (codes.some((code) => code.endsWith('_drafter'))) return 2
  if (codes.includes('tenant_member')) return 3
  return 4
}

function compareAdded(left, right, direction) {
  if (!left.createdAt || !right.createdAt) {
    if (left.createdAt === right.createdAt) return left.email.localeCompare(right.email, 'ko')
    return left.createdAt ? -1 : 1
  }
  if (left.createdAt !== right.createdAt) {
    const ascending = left.createdAt < right.createdAt ? -1 : 1
    return direction === 'desc' ? -ascending : ascending
  }
  const byEmail = left.email.localeCompare(right.email, 'ko')
  return direction === 'desc' ? -byEmail : byEmail
}

function compareRows(left, right, sort, direction, rolesByMember) {
  if (sort === 'employee') {
    const leftMissing = !left.employeeName
    const rightMissing = !right.employeeName
    if (leftMissing !== rightMissing) return leftMissing ? 1 : -1
    const byName = left.employeeName.localeCompare(right.employeeName, 'ko')
    if (byName !== 0) return direction === 'desc' ? -byName : byName
  }
  if (sort === 'role') {
    const byRole = roleRank(rolesByMember[left.userId] ?? []) - roleRank(rolesByMember[right.userId] ?? [])
    if (byRole !== 0) return direction === 'desc' ? -byRole : byRole
  }
  return compareAdded(left, right, direction)
}

function SortHeader({ label, active, direction, onSelect }) {
  const ariaSort = active ? (direction === 'desc' ? 'descending' : 'ascending') : 'none'
  return (
    <th className="border border-line px-2 py-1.5" aria-sort={ariaSort}>
      <button type="button" onClick={onSelect} className={`inline-flex items-center justify-center gap-1 ${active ? 'text-ink' : ''}`}>
        {label}
        {active ? (
          <span className="inline-flex flex-col text-[8px] leading-[8px]" aria-hidden="true">
            <span className={direction === 'asc' ? 'text-ink' : 'text-[#c5ccd6]'}>▲</span>
            <span className={direction === 'desc' ? 'text-ink' : 'text-[#c5ccd6]'}>▼</span>
          </span>
        ) : null}
      </button>
    </th>
  )
}

function matchesQuery(row, keyword) {
  if (!keyword) return true
  const needle = keyword.toLowerCase()
  return row.email.toLowerCase().includes(needle) || row.employeeName.toLowerCase().includes(needle)
}

function PermissionAssignPage() {
  const [openKey, setOpenKey] = useState(null)
  const [rows, setRows] = useState([])
  const [rolesByMember, setRolesByMember] = useState({})
  const [query, setQuery] = useState('')
  const [appliedQuery, setAppliedQuery] = useState('')
  const [phase, setPhase] = useState('loading')
  const [loadKey, setLoadKey] = useState(0)
  const [alert, setAlert] = useState(null)
  const [saving, setSaving] = useState(false)
  const [sort, setSort] = useState('added')
  const [direction, setDirection] = useState('asc')
  const { reload: reloadPermissions } = useSessionPermissions()

  useEffect(() => {
    document.title = '역할 배정'
  }, [])

  useEffect(() => {
    let ignore = false
    loadRoleAssignments().then((data) => {
      if (ignore) return
      setRows(rowsFrom(data.members, data.employees))
      setRolesByMember(Object.fromEntries(data.members.map((member) => [member.userId, member.roles])))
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
  }, [loadKey])

  useEffect(() => {
    if (!openKey) return undefined
    function onPointerDown(event) {
      if (event.target instanceof Element && event.target.closest('[data-role-picker]')) return
      setOpenKey(null)
    }
    function onKeyDown(event) {
      if (event.key === 'Escape') setOpenKey(null)
    }
    document.addEventListener('pointerdown', onPointerDown)
    document.addEventListener('keydown', onKeyDown)
    return () => {
      document.removeEventListener('pointerdown', onPointerDown)
      document.removeEventListener('keydown', onKeyDown)
    }
  }, [openKey])

  function selectSort(next) {
    if (sort === next) {
      setDirection((current) => current === 'asc' ? 'desc' : 'asc')
      return
    }
    setSort(next)
    setDirection('asc')
  }

  function onSearch(event) {
    event.preventDefault()
    setAppliedQuery(query.trim())
    setOpenKey(null)
  }

  function resetSearch() {
    setQuery('')
    setAppliedQuery('')
    setOpenKey(null)
  }

  function onQueryChange(event) {
    const next = event.target.value
    setQuery(next)
    if (!next.trim()) {
      setAppliedQuery('')
      setOpenKey(null)
    }
  }

  const visibleRows = useMemo(() => {
    return rows
      .filter((row) => matchesQuery(row, appliedQuery))
      .sort((left, right) => compareRows(left, right, sort, direction, rolesByMember))
  }, [rows, appliedQuery, sort, direction, rolesByMember])
  const ready = phase === 'ready'

  async function toggleRole(row, code) {
    const selected = rolesByMember[row.userId] ?? []
    const removing = selected.includes(code)
    if (saving || code === MEMBER_ROLE || (removing && row.root && code === ROOT_ADMIN)) return
    setSaving(true)
    setAlert(null)
    try {
      if (removing) await revokeTenantRole(row.userId, code)
      else await grantTenantRole(row.userId, code)
      await reloadPermissions()
      setRolesByMember((current) => {
        const currentRoles = current[row.userId] ?? []
        const next = removing
          ? currentRoles.filter((item) => item !== code)
          : [...currentRoles, code]
        return { ...current, [row.userId]: next }
      })
    } catch (error) {
      setAlert({ tone: 'bad', text: error instanceof Error ? error.message : '역할을 바꾸지 못했습니다.' })
    } finally {
      setSaving(false)
    }
  }

  return (
    <div className="flex min-h-full flex-col bg-white text-ink">
      <PageHeader title="역할 배정" path={['멤버십', '역할 배정']}>
        <button type="submit" form="role-assign-search" className={`${headerButton} gap-1`}>
          <Icon name="search" size={13} />
          조회
        </button>
        <button type="button" onClick={resetSearch} className={`${headerButton} gap-1`}>
          <Icon name="reset" size={13} />
          초기화
        </button>
      </PageHeader>

      {alert ? (
        <div className={`border-b py-2 text-xs ${alert.tone === 'ok' ? 'border-emerald-200 bg-emerald-50 text-emerald-800' : 'border-rose-200 bg-rose-50 text-rose-700'}`}>
          {alert.text}
        </div>
      ) : null}

      <form id="role-assign-search" onSubmit={onSearch} className="mt-1.5 flex min-h-9 flex-wrap border-y border-t-ink/70 border-b-line">
        <label htmlFor="role-member-search" className="flex w-32 shrink-0 items-center justify-center border-r border-line bg-label text-[12.5px] font-bold">검색</label>
        <div className="flex flex-1 flex-wrap items-center gap-2 px-2 py-1">
          <input
            id="role-member-search"
            type="search"
            value={query}
            onChange={onQueryChange}
            placeholder="가입자id 또는 직원 이름"
            className="h-7 w-64 max-w-full rounded border border-line bg-white px-2 text-xs text-ink outline-none focus:border-brand"
          />
        </div>
      </form>

      <div className="mt-4 mb-1.5 flex items-end">
        <h2 className="whitespace-nowrap text-[16px] font-extrabold">가입자 목록</h2>
        <span className="ml-2 whitespace-nowrap rounded-full bg-orange-50 px-2 py-0.5 text-[12px] font-bold text-orange-500">{ready ? visibleRows.length : 0}건</span>
        {phase === 'error' ? (
          <button type="button" className="ml-auto inline-flex h-7 items-center rounded border border-line bg-white px-2.5 text-xs font-medium text-ink hover:bg-label" onClick={() => { setAlert(null); setPhase('loading'); setLoadKey((value) => value + 1) }}>
            다시 불러오기
          </button>
        ) : null}
      </div>

      <div>
        <table className="w-full min-w-[760px] border-collapse text-xs">
          <thead>
            <tr className="bg-[#f3f5f9] text-center text-[11px] font-semibold text-tool">
              <SortHeader label="가입자id" active={sort === 'added'} direction={direction} onSelect={() => selectSort('added')} />
              <SortHeader label="직원" active={sort === 'employee'} direction={direction} onSelect={() => selectSort('employee')} />
              <SortHeader label="역할" active={sort === 'role'} direction={direction} onSelect={() => selectSort('role')} />
            </tr>
          </thead>
          <tbody>
            {phase === 'loading' ? (
              <tr>
                <td colSpan={3} className="border border-line px-2 py-8 text-center text-tool">
                  불러오는 중
                </td>
              </tr>
            ) : null}
            {phase !== 'loading' && visibleRows.length === 0 ? (
              <tr>
                <td colSpan={3} className="border border-line px-2 py-8 text-center text-tool">
                  표시할 항목이 없습니다.
                </td>
              </tr>
            ) : null}
            {ready ? visibleRows.map((row) => (
              <tr key={row.key} className={`hover:bg-[#fafbfc] ${openKey === row.key ? 'relative z-20' : ''}`}>
                <td className="border border-line px-2 py-1.5">{row.email}</td>
                <td className={`border border-line px-2 py-1.5 ${row.employeeName ? '' : 'text-tool'}`}>{row.employeeName || '미배정'}</td>
                <td className="border border-line px-2 py-1.5 text-left">
                  <RolePicker
                    selected={rolesByMember[row.userId] ?? []}
                    root={row.root}
                    disabled={saving}
                    open={openKey === row.key}
                    onToggle={(code) => toggleRole(row, code)}
                    onOpenChange={(next) => setOpenKey(next ? row.key : null)}
                  />
                </td>
              </tr>
            )) : null}
          </tbody>
        </table>
      </div>
    </div>
  )
}

export default PermissionAssignPage
