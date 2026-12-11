/**
 * 새 대화창의 조직도. 부서를 접고 펴며, 부서를 펼칠 때 그 부서 직원을 처음 한 번만 읽는다.
 * 직원 찾기(/hr/employees/directory)의 departmentId 는 그 부서 소속만 주므로, 하위 부서 직원은 하위 부서 아래에 나온다.
 */

import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { employeeErrorMessage, listAllEmployeeDirectory } from '../pages/approval/employeeApi'
import EmployeeRow from './EmployeeRow'
import { buildOrgTree } from './buildOrgTree'

const INDENT_PX = 14
const BASE_PX = 6

function OrgTree({ departments, meId, mode, selected, disabled, onPick }) {
  const roots = useMemo(() => buildOrgTree(departments), [departments])
  // 처음에는 최상위 부서만 펼쳐 구조를 바로 보여 준다. 부서 목록이 준비된 뒤에 이 컴포넌트가 만들어진다.
  const [expanded, setExpanded] = useState(() => new Set(roots.map((root) => root.id)))
  /** 부서 id → { status: 'loading' | 'ready' | 'error', list, message } */
  const [members, setMembers] = useState(() => new Map())
  const requested = useRef(new Set())

  const loadMembers = useCallback((departmentId) => {
    if (requested.current.has(departmentId)) return
    requested.current.add(departmentId)
    const put = (value) => setMembers((prev) => new Map(prev).set(departmentId, value))
    put({ status: 'loading', list: [] })
    listAllEmployeeDirectory({ departmentId })
      .then((list) => put({ status: 'ready', list }))
      .catch((error) => {
        requested.current.delete(departmentId) // 다시 펼치면 다시 시도한다.
        put({ status: 'error', list: [], message: employeeErrorMessage(error) })
      })
  }, [])

  // 펼쳐 둔 최상위 부서의 직원을 읽는다.
  useEffect(() => {
    roots.forEach((root) => loadMembers(root.id))
  }, [roots, loadMembers])

  function toggle(departmentId) {
    const opening = !expanded.has(departmentId)
    setExpanded((prev) => {
      const next = new Set(prev)
      if (opening) next.add(departmentId)
      else next.delete(departmentId)
      return next
    })
    if (opening) loadMembers(departmentId)
  }

  function renderNode(node, depth) {
    const open = expanded.has(node.id)
    const state = members.get(node.id)
    const people = (state?.list ?? []).filter((employee) => employee.id !== meId)
    const childIndent = BASE_PX + (depth + 1) * INDENT_PX

    return (
      <li key={node.id}>
        <button
          type="button"
          aria-expanded={open}
          onClick={() => toggle(node.id)}
          style={{ paddingLeft: BASE_PX + depth * INDENT_PX }}
          className="flex w-full items-center gap-1.5 rounded-md py-1.5 pr-1.5 text-left text-sm font-semibold text-ink hover:bg-label"
        >
          <span aria-hidden="true" className="w-3 shrink-0 text-[10px] text-tool">
            {open ? '▾' : '▸'}
          </span>
          <span className="truncate">{node.name}</span>
        </button>

        {open && (
          <ul className="grid gap-0.5">
            {state?.status === 'loading' && (
              <li role="status" style={{ paddingLeft: childIndent }} className="py-1.5 text-xs text-tool">
                불러오는 중…
              </li>
            )}
            {state?.status === 'error' && (
              <li role="alert" style={{ paddingLeft: childIndent }} className="py-1.5 text-xs text-rose-600">
                {state.message}
              </li>
            )}
            {people.map((employee) => (
              <li key={employee.id}>
                <EmployeeRow
                  employee={employee}
                  mode={mode}
                  checked={selected.has(employee.id)}
                  disabled={disabled}
                  onPick={onPick}
                  meta={employee.positionName}
                  indent={childIndent}
                />
              </li>
            ))}
            {state?.status === 'ready' && people.length === 0 && node.children.length === 0 && (
              <li style={{ paddingLeft: childIndent }} className="py-1.5 text-xs text-tool">
                직원이 없습니다.
              </li>
            )}
            {node.children.map((child) => renderNode(child, depth + 1))}
          </ul>
        )}
      </li>
    )
  }

  return <ul className="grid min-h-0 flex-1 content-start gap-0.5 overflow-y-auto">{roots.map((root) => renderNode(root, 0))}</ul>
}

export default OrgTree
