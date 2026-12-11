/**
 * 새 대화 모달. 1:1 은 직원을 누르면 바로 열리고, 그룹은 여러 명을 고르고 이름을 정한다.
 * 검색어가 없으면 조직도(부서 트리)로 직원을 고르고, 검색어를 넣으면 이름·사번 검색 목록으로 바뀐다.
 * 직원 검색은 결재선 선택과 같은 hr-service 직원 찾기(/hr/employees/directory)를 쓴다.
 * 부서를 읽지 못하면 조직도 없이 검색 목록만 보여 준다.
 */

import { useEffect, useRef, useState } from 'react'
import { employeeErrorMessage, listEmployeeDirectory } from '../pages/approval/employeeApi'
import EmployeeRow from './EmployeeRow'
import { useMessenger } from './messengerContext'
import { messengerErrorMessage } from './messengerApi'
import OrgTree from './OrgTree'
import { useOrgTree } from './useOrgTree'

const PAGE_SIZE = 30
const SEARCH_DELAY_MS = 300
const MAX_NAME_LENGTH = 100

function NewRoomModal({ onClose, onCreated }) {
  const { me, createRoom } = useMessenger()
  const [mode, setMode] = useState('DIRECT')
  const [keywordInput, setKeywordInput] = useState('')
  const [keyword, setKeyword] = useState('')

  const [rows, setRows] = useState([])
  const [page, setPage] = useState(0)
  const [totalPages, setTotalPages] = useState(0)
  const [loading, setLoading] = useState(true)
  const [listError, setListError] = useState('')

  const [selected, setSelected] = useState(() => new Map())
  const [groupName, setGroupName] = useState('')
  const [creating, setCreating] = useState(false)
  const [createError, setCreateError] = useState('')

  const searchRef = useRef(null)

  const org = useOrgTree()
  const searching = keyword.trim() !== ''
  // 검색어가 없을 때는 조직도를 쓰므로 직원 목록을 따로 읽지 않는다. 부서를 못 읽으면(unavailable) 예전처럼 목록을 읽는다.
  const showTree = !searching && org.status === 'ready'
  const skipList = !searching && org.status !== 'unavailable'

  useEffect(() => {
    searchRef.current?.focus()
    function onKeyDown(event) {
      if (event.key === 'Escape') onClose()
    }
    window.addEventListener('keydown', onKeyDown)
    return () => window.removeEventListener('keydown', onKeyDown)
  }, [onClose])

  useEffect(() => {
    const timer = setTimeout(() => setKeyword(keywordInput), SEARCH_DELAY_MS)
    return () => clearTimeout(timer)
  }, [keywordInput])

  useEffect(() => {
    if (skipList) return undefined
    const controller = new AbortController()
    setLoading(true)
    setListError('')
    listEmployeeDirectory({ keyword, page: 0, size: PAGE_SIZE }, controller.signal)
      .then((result) => {
        setRows(result.content ?? [])
        setPage(result.page ?? 0)
        setTotalPages(result.totalPages ?? 0)
        setLoading(false)
      })
      .catch((error) => {
        if (controller.signal.aborted) return
        setRows([])
        setTotalPages(0)
        setListError(employeeErrorMessage(error))
        setLoading(false)
      })
    return () => controller.abort()
  }, [keyword, skipList])

  async function loadMore() {
    setLoading(true)
    setListError('')
    try {
      const result = await listEmployeeDirectory({ keyword, page: page + 1, size: PAGE_SIZE })
      setRows((prev) => [...prev, ...(result.content ?? [])])
      setPage(result.page ?? page + 1)
      setTotalPages(result.totalPages ?? totalPages)
    } catch (error) {
      setListError(employeeErrorMessage(error))
    } finally {
      setLoading(false)
    }
  }

  async function create(request) {
    setCreating(true)
    setCreateError('')
    try {
      const room = await createRoom(request)
      onCreated(room)
    } catch (error) {
      setCreateError(messengerErrorMessage(error, '대화방을 만들지 못했습니다.'))
      setCreating(false)
    }
  }

  function pick(employee) {
    if (creating) return
    if (mode === 'DIRECT') {
      create({ type: 'DIRECT', memberEmployeeIds: [employee.id] })
      return
    }
    const next = new Map(selected)
    if (next.has(employee.id)) next.delete(employee.id)
    else next.set(employee.id, employee)
    setSelected(next)
  }

  function submitGroup() {
    const name = groupName.trim()
    if (!name || selected.size === 0) return
    create({ type: 'GROUP', name, memberEmployeeIds: [...selected.keys()] })
  }

  function switchMode(next) {
    if (creating) return
    setMode(next)
    setCreateError('')
  }

  const candidates = rows.filter((employee) => employee.id !== me)
  const hasMore = page + 1 < totalPages
  const canCreateGroup = groupName.trim().length > 0 && selected.size > 0 && !creating

  return (
    <div
      className="fixed inset-0 z-50 grid place-items-center bg-ink/45 p-4"
      onMouseDown={(event) => {
        if (event.target === event.currentTarget) onClose()
      }}
    >
      <div
        role="dialog"
        aria-modal="true"
        aria-labelledby="new-room-title"
        className="flex h-[min(620px,88vh)] w-full max-w-[460px] flex-col overflow-hidden rounded-xl border border-line bg-white shadow-xl"
      >
        <header className="flex items-center justify-between border-b border-line px-4 py-3">
          <h2 id="new-room-title" className="text-sm font-semibold text-ink">
            새 대화
          </h2>
          <button
            type="button"
            aria-label="닫기"
            onClick={onClose}
            className="rounded border border-line px-1.5 text-xs text-tool hover:bg-label"
          >
            ✕
          </button>
        </header>

        <div className="flex min-h-0 flex-1 flex-col gap-2.5 px-4 py-3">
          <div className="flex shrink-0 gap-1 rounded-lg bg-label p-1" role="tablist" aria-label="대화 종류">
            {[
              ['DIRECT', '1:1 대화'],
              ['GROUP', '그룹 대화'],
            ].map(([value, label]) => (
              <button
                key={value}
                type="button"
                role="tab"
                aria-selected={mode === value}
                onClick={() => switchMode(value)}
                className={`flex-1 rounded-md py-1.5 text-xs font-semibold ${
                  mode === value ? 'bg-white text-brand shadow-sm' : 'text-tool hover:text-ink'
                }`}
              >
                {label}
              </button>
            ))}
          </div>

          {mode === 'GROUP' && (
            <input
              type="text"
              value={groupName}
              maxLength={MAX_NAME_LENGTH}
              onChange={(event) => setGroupName(event.target.value)}
              placeholder="그룹 이름"
              aria-label="그룹 이름"
              className="w-full shrink-0 rounded-lg border border-line px-2.5 py-2 text-sm outline-none focus:border-brand focus:ring-1 focus:ring-brand"
            />
          )}

          <input
            ref={searchRef}
            type="search"
            value={keywordInput}
            onChange={(event) => setKeywordInput(event.target.value)}
            placeholder="이름 · 사번 검색"
            aria-label="직원 검색"
            className="w-full shrink-0 rounded-lg border border-line px-2.5 py-2 text-sm outline-none focus:border-brand focus:ring-1 focus:ring-brand"
          />

          {mode === 'GROUP' && selected.size > 0 && (
            <ul className="flex max-h-16 shrink-0 flex-wrap gap-1.5 overflow-y-auto" aria-label="선택한 직원">
              {[...selected.values()].map((employee) => (
                <li key={employee.id}>
                  <button
                    type="button"
                    onClick={() => pick(employee)}
                    title="선택 해제"
                    className="rounded-full border border-brand bg-brand/10 px-2.5 py-0.5 text-xs font-semibold text-brand hover:bg-brand/20"
                  >
                    {employee.name} ✕
                  </button>
                </li>
              ))}
            </ul>
          )}

          {showTree ? (
            <OrgTree
              departments={org.departments}
              meId={me}
              mode={mode}
              selected={selected}
              disabled={creating}
              onPick={pick}
            />
          ) : (
            <ul className="grid min-h-0 flex-1 content-start gap-0.5 overflow-y-auto">
              {candidates.map((employee) => (
                <li key={employee.id}>
                  <EmployeeRow
                    employee={employee}
                    mode={mode}
                    checked={selected.has(employee.id)}
                    disabled={creating}
                    onPick={pick}
                    meta={[employee.departmentName, employee.positionName].filter(Boolean).join(' · ')}
                  />
                </li>
              ))}

              {!loading && !listError && candidates.length === 0 && (
                <li className="rounded-md bg-label py-3 text-center text-xs text-tool">검색 결과가 없습니다.</li>
              )}
              {loading && (
                <li role="status" className="py-3 text-center text-xs text-tool">
                  불러오는 중…
                </li>
              )}
              {hasMore && !loading && (
                <li>
                  <button
                    type="button"
                    onClick={loadMore}
                    className="w-full rounded-md border border-line py-1.5 text-xs font-semibold text-ink hover:bg-label"
                  >
                    더 보기
                  </button>
                </li>
              )}
            </ul>
          )}

          {(listError || createError) && (
            <p role="alert" className="shrink-0 text-xs text-rose-600">
              {createError || listError}
            </p>
          )}
        </div>

        <footer className="flex items-center justify-between gap-2 border-t border-line px-4 py-2.5 text-xs text-tool">
          {mode === 'DIRECT' ? (
            <span>대화할 직원을 누르면 바로 열립니다.</span>
          ) : (
            <>
              <span aria-live="polite">선택 {selected.size}명</span>
              <button
                type="button"
                disabled={!canCreateGroup}
                onClick={submitGroup}
                className="rounded-lg bg-brand px-4 py-1.5 text-xs font-semibold text-white hover:bg-brand-dark disabled:cursor-not-allowed disabled:bg-line disabled:text-tool"
              >
                {creating ? '만드는 중…' : '그룹 만들기'}
              </button>
            </>
          )}
        </footer>
      </div>
    </div>
  )
}

export default NewRoomModal
