/**
 * 결재선 관리 화면.
 * 회사 공용 결재선과 개인 결재선을 생성·수정·삭제하며, 기존 상신 문서에는 영향을 주지 않는다.
 *
 * @author 문경완
 */

import { useCallback, useEffect, useState } from 'react'
import { createLine, deleteLine, listLines, updateLine } from './approvalApi'
import { formatDate, MAX_APPROVERS } from './approvalConstants'
import EmployeePickerModal from './EmployeePickerModal'
import { useApprovalPermissions } from './approvalPermissions'

function createEmptyEditor() {
  return {
    id: null,
    name: '',
    common: false,
    approvers: [],
    references: [],
  }
}

function formatStepLabel(step) {
  const details = [step.departmentName, step.positionName].filter(Boolean).join(' · ')
  return details ? `${step.employeeName} (${details})` : step.employeeName
}

function formatParticipantLabel(name, departmentName, positionName) {
  const meta = [departmentName, positionName].filter(Boolean).join(' · ')
  return meta ? `${name} (${meta})` : name
}

function ApprovalLineManagePage() {
  const { canCreateCommonLine, canUpdateCommonLine, canDeleteCommonLine } = useApprovalPermissions()
  const [lines, setLines] = useState([])
  const [loading, setLoading] = useState(true)
  const [editorOpen, setEditorOpen] = useState(false)
  const [editor, setEditor] = useState(createEmptyEditor)
  /** 직원 선택 모달이 채우는 칸. null 이면 닫힘 ('approvers' | 'references') */
  const [pickerTarget, setPickerTarget] = useState(null)
  const [saving, setSaving] = useState(false)
  const [errorMessage, setErrorMessage] = useState('')
  const [noticeMessage, setNoticeMessage] = useState('')

  useEffect(() => {
    document.title = '결재선 관리 · 전자결재'
  }, [])

  const loadLines = useCallback(async () => {
    setLoading(true)
    setErrorMessage('')
    try {
      const data = await listLines('ALL')
      setLines(data)
    } catch (error) {
      setErrorMessage(error.message)
    } finally {
      setLoading(false)
    }
  }, [])

  useEffect(() => {
    loadLines()
  }, [loadLines])

  function handleOpenCreate() {
    setErrorMessage('')
    setNoticeMessage('')
    setEditor(createEmptyEditor())
    setPickerTarget(null)
    setEditorOpen(true)
  }

  function handleOpenEdit(line) {
    setErrorMessage('')
    setNoticeMessage('')
    setEditor({
      id: line.id,
      name: line.name,
      common: Boolean(line.common),
      approvers: line.approvers.map((step) => ({
        employeeId: step.employeeId,
        label: formatStepLabel(step),
      })),
      references: line.references.map((step) => ({
        employeeId: step.employeeId,
        label: formatStepLabel(step),
      })),
    })
    setPickerTarget(null)
    setEditorOpen(true)
  }

  /**
   * 직원 선택 모달에서 체크한 직원들을 결재자 또는 참조자로 한꺼번에 추가한다.
   * 이미 결재선에 있는 직원은 건너뛰고, 결재자가 MAX_APPROVERS 명을 넘게 되면 아무도 추가하지 않는다.
   */
  function handleAddEmployees(targetField, employees) {
    setErrorMessage('')
    const usedIds = new Set([...editor.approvers, ...editor.references].map((p) => p.employeeId))
    const items = []
    for (const employee of employees) {
      if (usedIds.has(employee.id)) continue
      usedIds.add(employee.id)
      items.push({
        employeeId: employee.id,
        label: formatParticipantLabel(employee.name, employee.departmentName, employee.positionName),
      })
    }
    if (items.length === 0) return

    if (targetField === 'approvers' && editor.approvers.length + items.length > MAX_APPROVERS) {
      setErrorMessage(`결재자는 최대 ${MAX_APPROVERS}명까지 지정할 수 있습니다.`)
      return
    }
    setEditor((prev) => ({ ...prev, [targetField]: [...prev[targetField], ...items] }))
  }

  function moveApprover(index, delta) {
    setEditor((prev) => {
      const targetIndex = index + delta
      if (targetIndex < 0 || targetIndex >= prev.approvers.length) return prev
      const copied = [...prev.approvers]
      const [moved] = copied.splice(index, 1)
      copied.splice(targetIndex, 0, moved)
      return { ...prev, approvers: copied }
    })
  }

  function removeParticipant(targetField, employeeId) {
    setEditor((prev) => ({
      ...prev,
      [targetField]: prev[targetField].filter((p) => p.employeeId !== employeeId),
    }))
  }

  async function handleSave(event) {
    event.preventDefault()
    setErrorMessage('')
    setNoticeMessage('')

    if (editor.approvers.length === 0) {
      setErrorMessage('결재자는 최소 1명 이상 지정해야 합니다.')
      return
    }
    if (editor.approvers.length > MAX_APPROVERS) {
      setErrorMessage(`결재자는 최대 ${MAX_APPROVERS}명까지 지정할 수 있습니다.`)
      return
    }

    const payload = {
      name: editor.name.trim(),
      // 새 결재선은 권한이 없으면 체크 칸이 없으므로 항상 개인 결재선으로 보낸다. 수정은 원래 값을 그대로 둔다.
      common: editor.id === null ? canCreateCommonLine && editor.common : editor.common,
      approverEmployeeIds: editor.approvers.map((p) => p.employeeId),
      referenceEmployeeIds: editor.references.map((p) => p.employeeId),
    }

    setSaving(true)
    try {
      if (editor.id === null) {
        await createLine(payload)
        setNoticeMessage('새 결재선을 저장했습니다.')
      } else {
        await updateLine(editor.id, payload)
        setNoticeMessage('결재선을 수정했습니다.')
      }
      setEditorOpen(false)
      await loadLines()
    } catch (error) {
      setErrorMessage(error.message)
    } finally {
      setSaving(false)
    }
  }

  async function handleDelete(line) {
    if (!window.confirm(`"${line.name}" 결재선을 삭제할까요?`)) return
    setErrorMessage('')
    setNoticeMessage('')
    try {
      await deleteLine(line.id)
      setNoticeMessage('결재선을 삭제했습니다.')
      if (editor.id === line.id) {
        setEditorOpen(false)
      }
      await loadLines()
    } catch (error) {
      setErrorMessage(error.message)
    }
  }

  return (
      <div className="grid gap-5">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <div>
            <h1 className="text-xl font-semibold text-ink">결재선 관리</h1>
            <p className="mt-1 text-xs text-tool">자주 쓰는 결재선을 저장해 두고 결재 작성 시 불러옵니다.</p>
          </div>
          <button
              type="button"
              onClick={handleOpenCreate}
              className="rounded-lg bg-brand px-4 py-2 text-sm font-semibold text-white hover:bg-brand-dark"
          >
            + 새 결재선
          </button>
        </div>

        {errorMessage && (
            <div className="rounded-lg border border-rose-200 bg-rose-50 px-4 py-3 text-sm text-rose-700">
              {errorMessage}
            </div>
        )}
        {noticeMessage && (
            <div className="rounded-lg border border-emerald-200 bg-emerald-50 px-4 py-3 text-sm text-emerald-700">
              {noticeMessage}
            </div>
        )}

        {editorOpen && (
            <form onSubmit={handleSave} className="grid gap-4 rounded-lg border border-brand/40 bg-white p-5 shadow-xs">
              <div className="flex items-center justify-between border-b border-line pb-3">
                <h2 className="text-base font-semibold text-ink">
                  {editor.id === null ? '새 결재선 만들기' : '결재선 수정'}
                </h2>
                <button
                    type="button"
                    onClick={() => setEditorOpen(false)}
                    className="text-xs font-medium text-tool hover:text-ink"
                >
                  닫기
                </button>
              </div>

              <div className="flex flex-wrap items-end gap-4">
                <label className="grid flex-1 gap-1.5 text-xs font-semibold text-ink sm:min-w-64">
                  결재선 이름 *
                  <input
                      type="text"
                      required
                      maxLength={100}
                      placeholder="예: 휴가용 결재선"
                      value={editor.name}
                      onChange={(e) => setEditor((prev) => ({ ...prev, name: e.target.value }))}
                      className="rounded-lg border border-line bg-white px-3 py-2 text-sm font-normal outline-none focus:border-brand focus:ring-1 focus:ring-brand"
                  />
                </label>

                {editor.id === null && canCreateCommonLine && (
                    <label className="flex items-center gap-2 pb-2 text-sm font-medium text-ink">
                      <input
                          type="checkbox"
                          checked={editor.common}
                          onChange={(e) => setEditor((prev) => ({ ...prev, common: e.target.checked }))}
                          className="h-4 w-4 accent-brand disabled:opacity-50"
                      />
                      회사 공용 결재선 (관리자 전용)
                    </label>
                )}
              </div>

              <div className="grid gap-4 md:grid-cols-2">
                <div className="grid gap-2.5 rounded-lg border border-line bg-label/50 p-3">
                  <p className="text-xs font-semibold text-ink">결재자 (순차 진행) {editor.approvers.length}/{MAX_APPROVERS} *</p>
                  <button
                      type="button"
                      onClick={() => setPickerTarget('approvers')}
                      disabled={editor.approvers.length >= MAX_APPROVERS}
                      className="w-full rounded-md border border-dashed border-brand bg-white px-2.5 py-1.5 text-xs font-semibold text-brand hover:bg-brand/10 disabled:cursor-not-allowed disabled:border-line disabled:text-tool disabled:hover:bg-white"
                  >
                    ＋ 결재자 추가
                  </button>

                  {editor.approvers.length === 0 ? (
                      <p className="py-3 text-center text-xs text-tool">결재자를 1명 이상 추가해 주세요.</p>
                  ) : (
                      <ol className="grid gap-1.5">
                        {editor.approvers.map((item, idx) => (
                            <li
                                key={item.employeeId}
                                className="flex items-center justify-between gap-2 rounded-md border border-line bg-white px-3 py-1.5 text-sm"
                            >
                      <span className="truncate">
                        <span className="mr-2 inline-flex h-5 w-5 items-center justify-center rounded-full bg-brand text-[11px] font-semibold text-white">
                          {idx + 1}
                        </span>
                        {item.label}
                      </span>
                              <div className="flex shrink-0 items-center gap-1">
                                <button
                                    type="button"
                                    disabled={idx === 0}
                                    onClick={() => moveApprover(idx, -1)}
                                    className="rounded border border-line px-1.5 py-0.5 text-xs text-tool disabled:opacity-40"
                                >
                                  ↑
                                </button>
                                <button
                                    type="button"
                                    disabled={idx === editor.approvers.length - 1}
                                    onClick={() => moveApprover(idx, 1)}
                                    className="rounded border border-line px-1.5 py-0.5 text-xs text-tool disabled:opacity-40"
                                >
                                  ↓
                                </button>
                                <button
                                    type="button"
                                    onClick={() => removeParticipant('approvers', item.employeeId)}
                                    className="px-1.5 py-0.5 text-xs font-medium text-rose-600 hover:bg-rose-50"
                                >
                                  삭제
                                </button>
                              </div>
                            </li>
                        ))}
                      </ol>
                  )}
                </div>

                <div className="grid gap-2.5 rounded-lg border border-line bg-label/50 p-3">
                  <p className="text-xs font-semibold text-ink">참조자 (선택)</p>
                  <button
                      type="button"
                      onClick={() => setPickerTarget('references')}
                      className="w-full rounded-md border border-dashed border-line bg-white px-2.5 py-1.5 text-xs font-semibold text-ink hover:bg-label"
                  >
                    ＋ 참조자 추가
                  </button>

                  {editor.references.length === 0 ? (
                      <p className="py-3 text-center text-xs text-tool">지정된 참조자가 없습니다.</p>
                  ) : (
                      <ul className="grid gap-1.5">
                        {editor.references.map((item) => (
                            <li
                                key={item.employeeId}
                                className="flex items-center justify-between gap-2 rounded-md border border-line bg-white px-3 py-1.5 text-sm"
                            >
                      <span className="truncate">
                        <span className="mr-2 rounded bg-slate-100 px-1.5 py-0.5 text-[11px] font-medium text-slate-600">
                          참조
                        </span>
                        {item.label}
                      </span>
                              <button
                                  type="button"
                                  onClick={() => removeParticipant('references', item.employeeId)}
                                  className="shrink-0 px-1.5 py-0.5 text-xs font-medium text-rose-600 hover:bg-rose-50"
                              >
                                삭제
                              </button>
                            </li>
                        ))}
                      </ul>
                  )}
                </div>
              </div>

              <div className="flex justify-end gap-2 border-t border-line pt-3">
                <button
                    type="button"
                    disabled={saving}
                    onClick={() => setEditorOpen(false)}
                    className="rounded-lg border border-line bg-white px-4 py-2 text-sm font-medium text-ink hover:bg-label"
                >
                  취소
                </button>
                <button
                    type="submit"
                    disabled={saving}
                    className="rounded-lg bg-brand px-5 py-2 text-sm font-semibold text-white hover:bg-brand-dark disabled:opacity-50"
                >
                  {saving ? '저장 중...' : '저장'}
                </button>
              </div>
            </form>
        )}

        <div className="overflow-x-auto rounded-lg border border-line bg-white">
          <table className="w-full min-w-[640px] border-collapse text-left text-sm">
            <thead className="border-b border-line bg-label text-xs font-semibold text-tool">
            <tr>
              <th className="px-4 py-3">결재선 이름</th>
              <th className="px-4 py-3">결재 순서</th>
              <th className="px-4 py-3">참조</th>
              <th className="px-4 py-3">수정일</th>
              <th className="px-4 py-3 text-right">관리</th>
            </tr>
            </thead>
            <tbody className="divide-y divide-line">
            {loading ? (
                <tr>
                  <td colSpan={5} className="px-4 py-10 text-center text-xs text-tool">
                    결재선 목록을 불러오는 중입니다...
                  </td>
                </tr>
            ) : lines.length === 0 ? (
                <tr>
                  <td colSpan={5} className="px-4 py-10 text-center text-xs text-tool">
                    저장된 결재선이 없습니다. 우측 상단의 &quot;+ 새 결재선&quot; 버튼으로 등록해 보세요.
                  </td>
                </tr>
            ) : (
                lines.map((line) => (
                    <tr key={line.id} className="hover:bg-label/40">
                      <td className="px-4 py-3 font-semibold text-ink">
                        <div className="flex items-center gap-2">
                          <span>{line.name}</span>
                          <span
                              className={`rounded-full border px-2 py-0.5 text-[11px] font-medium ${
                                  line.common
                                      ? 'border-blue-200 bg-blue-50 text-brand'
                                      : 'border-slate-200 bg-slate-100 text-slate-600'
                              }`}
                          >
                        {line.common ? '공용' : '개인'}
                      </span>
                        </div>
                      </td>
                      <td className="px-4 py-3">
                        <div className="flex flex-wrap items-center gap-1.5">
                          {line.approvers.map((step, idx) => (
                              <span key={step.employeeId} className="inline-flex items-center gap-1.5">
                          {idx > 0 && <span className="text-xs text-tool">&gt;</span>}
                                <span className="rounded border border-line bg-label px-2 py-0.5 text-xs font-medium text-ink">
                            {step.employeeName}
                                  {step.positionName ? `(${step.positionName})` : ''}
                          </span>
                        </span>
                          ))}
                        </div>
                      </td>
                      <td className="px-4 py-3 text-xs text-tool">
                        {line.references.length > 0
                            ? line.references.map((ref) => ref.employeeName).join(', ')
                            : '-'}
                      </td>
                      <td className="px-4 py-3 text-xs text-tool">{formatDate(line.updatedAt)}</td>
                      <td className="px-4 py-3 text-right">
                        {/* 공용 결재선은 관리자만 고치거나 지운다. 권한이 없으면 버튼 자체를 두지 않는다. */}
                        {(!line.common || canUpdateCommonLine || canDeleteCommonLine) && (
                            <div className="inline-flex items-center gap-3 text-xs font-semibold">
                              {(!line.common || canUpdateCommonLine) && (
                              <button
                                  type="button"
                                  onClick={() => handleOpenEdit(line)}
                                  className="text-brand hover:underline"
                              >
                                수정
                              </button>
                              )}
                              {(!line.common || canDeleteCommonLine) && (
                              <button
                                  type="button"
                                  onClick={() => handleDelete(line)}
                                  className="text-rose-600 hover:underline"
                              >
                                삭제
                              </button>
                              )}
                            </div>
                        )}
                      </td>
                    </tr>
                ))
            )}
            </tbody>
          </table>
        </div>

        {editorOpen && pickerTarget && (
            <EmployeePickerModal
                target={pickerTarget}
                approvers={editor.approvers}
                references={editor.references}
                onAddMany={handleAddEmployees}
                onClose={() => setPickerTarget(null)}
            />
        )}
      </div>
  )
}

export default ApprovalLineManagePage