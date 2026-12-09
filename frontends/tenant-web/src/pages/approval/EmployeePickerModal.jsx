/**
 * 결재자·참조자 직원 선택 모달.
 * hr-service 직원 찾기(/hr/employees/directory)로 이름·부서·직위를 검색해 체크박스로 여러 명을 고르고,
 * '선택한 직원 추가'로 한꺼번에 등록한다. 참조자는 부서를 고른 상태에서 '현재 부서 전체 선택'으로 그 부서 직원을
 * 모두 체크할 수 있고, 한 번 더 누르면 해제된다.
 * 결재자는 순서가 있는 지정이라 체크박스 대신 고른 순서대로 번호(1, 2, 3...)가 붙고, 전체 선택 버튼은 없다.
 * 이미 결재선에 있는 직원은 "추가됨"으로 막고, 결재자는 MAX_APPROVERS 명까지만 고를 수 있다.
 * 체크한 직원은 검색어·부서를 바꿔도 유지되며, 추가한 뒤에도 모달은 열려 있어 이어서 고를 수 있다.
 *
 * @author 문경완
 */

import { useEffect, useRef, useState } from 'react'
import { MAX_APPROVERS } from './approvalConstants'
import { employeeErrorMessage, listAllEmployeeDirectory, listDepartments, listEmployeeDirectory } from './employeeApi'
import { toggleCandidates } from './employeeSelection'

const PAGE_SIZE = 30
const SEARCH_DELAY_MS = 300

const TARGET_META = {
    approvers: { title: '결재자 선택' },
    references: { title: '참조자 선택' },
}

/**
 * @param {object} props
 * @param {'approvers'|'references'} props.target 지금 채우는 칸
 * @param {Array<{employeeId:number}>} props.approvers 현재 결재자
 * @param {Array<{employeeId:number}>} props.references 현재 참조자
 * @param {(target:string, employees:object[]) => void} props.onAddMany 체크한 직원들을 한꺼번에 추가한다
 * @param {() => void} props.onClose 모달을 닫는다
 */
function EmployeePickerModal({ target, approvers, references, onAddMany, onClose }) {
    const [keywordInput, setKeywordInput] = useState('')
    const [keyword, setKeyword] = useState('')
    const [departmentId, setDepartmentId] = useState(null)
    const [departments, setDepartments] = useState([])

    const [rows, setRows] = useState([])
    const [page, setPage] = useState(0)
    const [totalPages, setTotalPages] = useState(0)
    const [loading, setLoading] = useState(true)
    const [errorMessage, setErrorMessage] = useState('')

    /* 체크한 직원 (id → 직원). 검색어·부서를 바꿔도 유지한다. */
    const [selected, setSelected] = useState(() => new Map())
    const [selectingAll, setSelectingAll] = useState(false)

    const searchRef = useRef(null)
    const selectAllRef = useRef(null)

    const usedIds = new Set([...approvers, ...references].map((p) => p.employeeId))

    /* 결재자는 상한까지 남은 자리만큼만 체크할 수 있다. 참조자는 제한이 없다. */
    const isApproverTarget = target === 'approvers'
    const remaining = isApproverTarget ? Math.max(MAX_APPROVERS - approvers.length, 0) : Number.POSITIVE_INFINITY
    const selectionFull = selected.size >= remaining

    /* 열릴 때 검색칸에 포커스를 두고, Esc 로 닫는다. */
    useEffect(() => {
        searchRef.current?.focus()
        function handleKeyDown(event) {
            if (event.key === 'Escape') onClose()
        }
        window.addEventListener('keydown', handleKeyDown)
        return () => window.removeEventListener('keydown', handleKeyDown)
    }, [onClose])

    /* 닫힐 때 진행 중인 '부서 전체 선택' 조회를 멈춘다. */
    useEffect(() => () => selectAllRef.current?.abort(), [])

    /* 부서 칩. 실패해도 검색은 쓸 수 있으니 칩만 비운다. */
    useEffect(() => {
        const controller = new AbortController()
        listDepartments(controller.signal)
            .then((list) => {
                if (Array.isArray(list)) {
                    setDepartments([...list].sort((a, b) => (a.sortOrder ?? 0) - (b.sortOrder ?? 0)))
                }
            })
            .catch(() => {})
        return () => controller.abort()
    }, [])

    /* 입력이 멈추면 검색어를 확정한다. */
    useEffect(() => {
        const timer = setTimeout(() => setKeyword(keywordInput), SEARCH_DELAY_MS)
        return () => clearTimeout(timer)
    }, [keywordInput])

    /* 검색어·부서가 바뀌면 첫 쪽부터 다시 읽는다. 조건이 달라졌으니 진행 중인 '부서 전체 선택'도 멈춘다. */
    useEffect(() => {
        selectAllRef.current?.abort()
        setSelectingAll(false)

        const controller = new AbortController()
        setLoading(true)
        setErrorMessage('')
        listEmployeeDirectory({ keyword, departmentId, page: 0, size: PAGE_SIZE }, controller.signal)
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
                setErrorMessage(employeeErrorMessage(error))
                setLoading(false)
            })
        return () => controller.abort()
    }, [keyword, departmentId])

    async function handleLoadMore() {
        setLoading(true)
        setErrorMessage('')
        try {
            const result = await listEmployeeDirectory({ keyword, departmentId, page: page + 1, size: PAGE_SIZE })
            setRows((prev) => [...prev, ...(result.content ?? [])])
            setPage(result.page ?? page + 1)
            setTotalPages(result.totalPages ?? totalPages)
        } catch (error) {
            setErrorMessage(employeeErrorMessage(error))
        } finally {
            setLoading(false)
        }
    }

    /** 직원 한 명의 체크를 켜고 끈다. 결재자 상한에 닿으면 더 체크하지 않는다. */
    function handleToggle(employee) {
        const next = new Map(selected)
        if (next.has(employee.id)) {
            next.delete(employee.id)
        } else {
            if (next.size >= remaining) return
            next.set(employee.id, employee)
        }
        setSelected(next)
    }

    /**
     * 지금 고른 부서(검색어가 있으면 그 결과)의 직원을 모든 쪽에서 읽어 체크를 한꺼번에 켜고 끈다.
     * 이미 모두 체크돼 있으면 해제하고, 이미 결재선에 있는 직원은 대상에서 뺀다. 참조자 칸에서만 쓴다(결재자 칸엔 버튼이 없다).
     */
    async function handleSelectDepartment() {
        if (isApproverTarget || departmentId === null) return

        selectAllRef.current?.abort()
        const controller = new AbortController()
        selectAllRef.current = controller
        setSelectingAll(true)
        setErrorMessage('')

        try {
            const all = await listAllEmployeeDirectory({ keyword, departmentId }, controller.signal)
            if (controller.signal.aborted) return
            setSelected(toggleCandidates(all, selected, usedIds))
        } catch (error) {
            if (controller.signal.aborted) return
            setErrorMessage(employeeErrorMessage(error))
        } finally {
            if (!controller.signal.aborted) setSelectingAll(false)
        }
    }

    /** 체크한 직원을 부모에게 넘겨 한꺼번에 등록하고, 체크를 비운다. */
    function handleAddSelected() {
        if (selected.size === 0) return
        onAddMany(target, [...selected.values()])
        setSelected(new Map())
    }

    /* 결재자는 고른 순서가 곧 결재 순번이다. 이미 있는 결재자 뒤에 이어 붙으니 현재 인원만큼 더해 보여 준다. */
    const orderById = new Map([...selected.keys()].map((id, index) => [id, approvers.length + index + 1]))

    const hasMore = page + 1 < totalPages
    const selectionSummary = isApproverTarget
        ? `선택 ${selected.size}명 · 남은 자리 ${remaining - selected.size}명`
        : `선택 ${selected.size}명`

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
                aria-labelledby="employee-picker-title"
                className="flex h-[min(640px,88vh)] w-full max-w-[540px] flex-col overflow-hidden rounded-xl border border-line bg-white shadow-xl"
            >
                <header className="flex items-center justify-between border-b border-line px-4 py-3">
                    <h2 id="employee-picker-title" className="text-sm font-semibold text-ink">
                        {TARGET_META[target]?.title ?? '직원 선택'}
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
                    <input
                        ref={searchRef}
                        type="search"
                        value={keywordInput}
                        onChange={(event) => setKeywordInput(event.target.value)}
                        placeholder="이름 · 사번 검색"
                        className="w-full shrink-0 rounded-lg border border-line px-2.5 py-2 text-sm outline-none focus:border-brand focus:ring-1 focus:ring-brand"
                    />

                    {departments.length > 0 && (
                        <div className="flex max-h-20 shrink-0 flex-wrap gap-1.5 overflow-y-auto" role="group" aria-label="부서 필터">
                            <DepartmentChip active={departmentId === null} onClick={() => setDepartmentId(null)}>
                                전체
                            </DepartmentChip>
                            {departments.map((department) => (
                                <DepartmentChip
                                    key={department.id}
                                    active={departmentId === department.id}
                                    onClick={() => setDepartmentId(department.id)}
                                >
                                    {department.name}
                                </DepartmentChip>
                            ))}
                        </div>
                    )}

                    <div className="flex shrink-0 items-center justify-between gap-2">
                        {isApproverTarget ? (
                            <span className="text-xs text-tool">선택한 순서대로 결재 순번이 정해집니다.</span>
                        ) : (
                            <button
                                type="button"
                                disabled={departmentId === null || selectingAll}
                                title={departmentId === null ? '부서를 먼저 선택해 주세요.' : undefined}
                                onClick={handleSelectDepartment}
                                className="rounded-md border border-line px-2.5 py-1 text-xs font-semibold text-ink hover:bg-label disabled:cursor-not-allowed disabled:text-tool disabled:hover:bg-transparent"
                            >
                                {selectingAll ? '불러오는 중...' : '현재 부서 전체 선택'}
                            </button>
                        )}
                        <button
                            type="button"
                            disabled={selected.size === 0 || selectingAll}
                            onClick={() => setSelected(new Map())}
                            className="text-xs text-tool underline-offset-2 hover:underline disabled:cursor-not-allowed disabled:no-underline disabled:opacity-50"
                        >
                            선택 해제
                        </button>
                    </div>

                    <ul className="grid min-h-0 flex-1 content-start gap-0.5 overflow-y-auto">
                        {rows.map((employee) => {
                            const added = usedIds.has(employee.id)
                            const checked = selected.has(employee.id)
                            const disabled = added || selectingAll || (!checked && selectionFull)
                            const meta = [employee.departmentName, employee.positionName].filter(Boolean).join(' · ')
                            return (
                                <li key={employee.id}>
                                    <label
                                        className={`flex items-center gap-2.5 rounded-md px-1.5 py-1.5 ${
                                            disabled ? 'cursor-not-allowed' : 'cursor-pointer hover:bg-label'
                                        }`}
                                    >
                                        {isApproverTarget ? (
                                            <>
                                                <input
                                                    type="checkbox"
                                                    checked={checked}
                                                    disabled={disabled}
                                                    onChange={() => handleToggle(employee)}
                                                    className="peer sr-only"
                                                />
                                                <span
                                                    aria-hidden="true"
                                                    className={`grid h-5 w-5 shrink-0 place-items-center rounded-full border text-[11px] font-semibold peer-focus-visible:ring-2 peer-focus-visible:ring-brand ${
                                                        checked
                                                            ? 'border-brand bg-brand text-white'
                                                            : `border-line bg-white ${disabled ? 'opacity-50' : ''}`
                                                    }`}
                                                >
                                                    {checked ? orderById.get(employee.id) : ''}
                                                </span>
                                                {checked && <span className="sr-only">{orderById.get(employee.id)}번째 결재자</span>}
                                            </>
                                        ) : (
                                            <input
                                                type="checkbox"
                                                checked={checked}
                                                disabled={disabled}
                                                onChange={() => handleToggle(employee)}
                                                className="h-4 w-4 shrink-0 accent-brand"
                                            />
                                        )}
                                        <span className="grid h-7 w-7 shrink-0 place-items-center rounded-full bg-brand/10 text-xs font-semibold text-brand">
                                            {employee.name?.[0] ?? '?'}
                                        </span>
                                        <span className="min-w-0 flex-1">
                                            <span className="block truncate text-sm font-semibold text-ink">
                                                {employee.name}
                                                {employee.empNo && (
                                                    <span className="ml-1.5 text-[11px] font-normal text-tool">{employee.empNo}</span>
                                                )}
                                            </span>
                                            <span className="block truncate text-[11px] text-tool">{meta || '소속 없음'}</span>
                                        </span>
                                        {added && <span className="shrink-0 text-xs text-tool">추가됨</span>}
                                    </label>
                                </li>
                            )
                        })}

                        {!loading && !errorMessage && rows.length === 0 && (
                            <li className="rounded-md bg-label py-3 text-center text-xs text-tool">검색 결과가 없습니다.</li>
                        )}
                        {loading && (
                            <li role="status" className="py-3 text-center text-xs text-tool">불러오는 중...</li>
                        )}
                        {hasMore && !loading && (
                            <li>
                                <button
                                    type="button"
                                    onClick={handleLoadMore}
                                    className="w-full rounded-md border border-line py-1.5 text-xs font-semibold text-ink hover:bg-label"
                                >
                                    더 보기
                                </button>
                            </li>
                        )}
                    </ul>

                    <div className="flex shrink-0 items-center justify-between gap-2">
                        <span className="text-xs text-tool" aria-live="polite">
                            {selectionSummary}
                        </span>
                        <button
                            type="button"
                            disabled={selected.size === 0 || selectingAll}
                            onClick={handleAddSelected}
                            className="rounded-md border border-brand px-3 py-1.5 text-xs font-semibold text-brand hover:bg-brand/10 disabled:cursor-not-allowed disabled:border-line disabled:bg-transparent disabled:font-normal disabled:text-tool"
                        >
                            선택한 직원 추가{selected.size > 0 ? ` (${selected.size})` : ''}
                        </button>
                    </div>

                    {errorMessage && (
                        <p role="alert" className="shrink-0 text-xs text-rose-600">
                            {errorMessage}
                        </p>
                    )}
                </div>

                <footer className="flex items-center justify-between border-t border-line px-4 py-2.5 text-xs text-tool">
                    <span>
                        결재 {approvers.length}/{MAX_APPROVERS}명 · 참조 {references.length}명
                    </span>
                    <button
                        type="button"
                        onClick={onClose}
                        className="rounded-lg bg-brand px-4 py-1.5 text-xs font-semibold text-white hover:bg-brand-dark"
                    >
                        완료
                    </button>
                </footer>
            </div>
        </div>
    )
}

function DepartmentChip({ active, onClick, children }) {
    return (
        <button
            type="button"
            aria-pressed={active}
            onClick={onClick}
            className={`rounded-full border px-2.5 py-0.5 text-xs ${
                active
                    ? 'border-brand bg-brand/10 font-semibold text-brand'
                    : 'border-line bg-white text-tool hover:bg-label'
            }`}
        >
            {children}
        </button>
    )
}

export default EmployeePickerModal
