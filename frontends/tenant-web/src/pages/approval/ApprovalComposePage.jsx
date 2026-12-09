/**
 * 결재 작성 · 임시저장 수정 · 반려/회수 문서 재기안 화면.
 *
 * 지원 모드:
 * - 신규 작성: /approvals/new
 * - 임시저장 수정: /approvals/documents/:documentId/edit
 * - 반려·회수 문서 복사 재기안: /approvals/new?redraftOf=:originId
 *
 * @author 문경완
 */

import { useCallback, useEffect, useMemo, useState } from 'react'
import { useNavigate, useParams, useSearchParams } from 'react-router'
import {
  createDocument,
  deleteAttachment,
  getDocument,
  getForm,
  listForms,
  listLines,
  updateDocument,
  uploadAttachment,
} from './approvalApi'
import { formatFileSize, MAX_APPROVERS } from './approvalConstants'
import AiDraftAssistant from './AiDraftAssistant.jsx'
import { applyDraft } from './aiDraftApply.js'
import { countWeekdays, isHalfDayLeave } from './approvalDates.js'
import DatePickerInput from './DatePickerInput'
import NumberInput from './NumberInput'
import EmployeePickerModal from './EmployeePickerModal'

/** 시작일-종료일 쌍으로 묶어 달력에 기간 하이라이트와 최소일 제약을 적용할 필드 키 매핑 */
const DATE_RANGE_PAIRS = [
  { startKey: 'start_date', endKey: 'end_date' },
  { startKey: 'departure_date', endKey: 'return_date' },
]

function createEmptyItemRow(columns) {
  const row = {}
  for (const col of columns) {
    row[col.key] = col.type === 'NUMBER' ? 0 : ''
  }
  return row
}

function buildInitialFormData(fields, existingData = {}) {
  const next = {}
  for (const field of fields) {
    const existing = existingData[field.fieldKey]
    if (existing !== undefined && existing !== null) {
      next[field.fieldKey] = existing
      continue
    }
    if (field.fieldType === 'ITEM_LIST') {
      const columns = Array.isArray(field.optionsJson?.columns) ? field.optionsJson.columns : []
      next[field.fieldKey] = [createEmptyItemRow(columns)]
    } else if (field.fieldType === 'SELECT') {
      const options = Array.isArray(field.optionsJson) ? field.optionsJson : []
      next[field.fieldKey] = options[0] ?? ''
    } else {
      next[field.fieldKey] = ''
    }
  }
  return next
}

function formatParticipantLabel(name, departmentName, positionName) {
  const meta = [departmentName, positionName].filter(Boolean).join(' · ')
  return meta ? `${name} (${meta})` : name
}

function ApprovalComposePage() {
  const navigate = useNavigate()
  const { documentId: documentIdParam } = useParams()
  const [searchParams] = useSearchParams()

  const isEditMode = Boolean(documentIdParam)
  const initialDocumentId = documentIdParam ? Number(documentIdParam) : null
  const redraftOfIdParam = searchParams.get('redraftOf')
  const redraftOfId = !isEditMode && redraftOfIdParam ? Number(redraftOfIdParam) : null

  const [activeDocumentId, setActiveDocumentId] = useState(initialDocumentId)
  const [docVersion, setDocVersion] = useState(null)

  const [forms, setForms] = useState([])
  const [savedLines, setSavedLines] = useState([])
  const [selectedFormId, setSelectedFormId] = useState('')
  const [formDetail, setFormDetail] = useState(null)

  const [title, setTitle] = useState('')
  const [formData, setFormData] = useState({})
  const [selectedLineId, setSelectedLineId] = useState('')
  const [approvers, setApprovers] = useState([])
  const [references, setReferences] = useState([])

  /** 직원 선택 모달이 채우는 칸. null 이면 닫힘 ('approvers' | 'references') */
  const [pickerTarget, setPickerTarget] = useState(null)

  const [existingAttachments, setExistingAttachments] = useState([])
  const [removedAttachmentIds, setRemovedAttachmentIds] = useState([])
  const [pendingFiles, setPendingFiles] = useState([])

  const [loading, setLoading] = useState(true)
  const [loadingForm, setLoadingForm] = useState(false)
  const [submitting, setSubmitting] = useState(false)
  const [errorMessage, setErrorMessage] = useState('')

  useEffect(() => {
    document.title = isEditMode ? '임시저장 문서 수정 · 전자결재' : '새 결재 작성 · 전자결재'
  }, [isEditMode])

  const applySavedLine = useCallback((lineId, lineList) => {
    const target = lineList.find((item) => item.id === Number(lineId))
    if (!target) return
    setSelectedLineId(String(target.id))
    setApprovers(
        target.approvers.map((step) => ({
          employeeId: step.employeeId,
          label: formatParticipantLabel(step.employeeName, step.departmentName, step.positionName),
        }))
    )
    setReferences(
        target.references.map((step) => ({
          employeeId: step.employeeId,
          label: formatParticipantLabel(step.employeeName, step.departmentName, step.positionName),
        }))
    )
  }, [])

  const loadFormSchema = useCallback(async (formId, existingData, lineList, autoApplyDefaultLine) => {
    setLoadingForm(true)
    try {
      const detail = await getForm(formId)
      setFormDetail(detail)
      setFormData(buildInitialFormData(detail.fields, existingData))
      if (autoApplyDefaultLine && detail.defaultLineId) {
        applySavedLine(detail.defaultLineId, lineList)
      }
    } catch (error) {
      setErrorMessage(error.message)
    } finally {
      setLoadingForm(false)
    }
  }, [applySavedLine])

  useEffect(() => {
    let cancelled = false

    async function init() {
      setLoading(true)
      setErrorMessage('')
      try {
        const [activeForms, lineList] = await Promise.all([
          listForms('Y'),
          listLines('ALL').catch(() => []),
        ])
        if (cancelled) return

        setForms(activeForms)
        setSavedLines(lineList)

        if (isEditMode && initialDocumentId) {
          const doc = await getDocument(initialDocumentId)
          if (cancelled) return
          if (!doc.canEdit) {
            setErrorMessage('임시저장 상태의 문서만 수정할 수 있습니다.')
            setLoading(false)
            return
          }
          setActiveDocumentId(doc.id)
          setDocVersion(doc.version)
          setSelectedFormId(String(doc.formId))
          setTitle(doc.title)
          setApprovers(
              doc.approvers.map((a) => ({
                employeeId: a.employeeId,
                label: formatParticipantLabel(a.name, a.departmentName, a.positionName),
              }))
          )
          setReferences(
              doc.references.map((r) => ({
                employeeId: r.employeeId,
                label: formatParticipantLabel(r.name, r.departmentName, r.positionName),
              }))
          )
          setExistingAttachments(doc.attachments || [])
          await loadFormSchema(doc.formId, doc.formData || {}, lineList, false)
        } else if (redraftOfId) {
          const origin = await getDocument(redraftOfId)
          if (cancelled) return
          setSelectedFormId(String(origin.formId))
          setTitle(origin.title)
          setApprovers(
              origin.approvers.map((a) => ({
                employeeId: a.employeeId,
                label: formatParticipantLabel(a.name, a.departmentName, a.positionName),
              }))
          )
          setReferences(
              origin.references.map((r) => ({
                employeeId: r.employeeId,
                label: formatParticipantLabel(r.name, r.departmentName, r.positionName),
              }))
          )
          await loadFormSchema(origin.formId, origin.formData || {}, lineList, false)
        } else if (activeForms.length > 0) {
          const firstForm = activeForms[0]
          setSelectedFormId(String(firstForm.id))
          await loadFormSchema(firstForm.id, {}, lineList, true)
        }
      } catch (error) {
        if (!cancelled) setErrorMessage(error.message)
      } finally {
        if (!cancelled) setLoading(false)
      }
    }

    init()
    return () => {
      cancelled = true
    }
  }, [isEditMode, initialDocumentId, redraftOfId, loadFormSchema])

  const hasLeaveDaysAutoCalc = useMemo(() => {
    const keys = new Set((formDetail?.fields || []).map((f) => f.fieldKey))
    return keys.has('start_date') && keys.has('end_date') && keys.has('days')
  }, [formDetail])

  const hasTotalAmountField = useMemo(
      () => Boolean(formDetail?.fields?.some((f) => f.fieldKey === 'total_amount')),
      [formDetail]
  )

  async function handleChangeForm(nextFormId) {
    setSelectedFormId(nextFormId)
    setSelectedLineId('')
    setApprovers([])
    setReferences([])
    if (!nextFormId) {
      setFormDetail(null)
      setFormData({})
      return
    }
    await loadFormSchema(Number(nextFormId), {}, savedLines, true)
  }

  function handleFieldChange(fieldKey, value) {
    setFormData((prev) => {
      const next = { ...prev, [fieldKey]: value }

      if (hasLeaveDaysAutoCalc && fieldKey === 'leave_type') {
        if (isHalfDayLeave(value)) {
          next.days = 0.5
          if (next.start_date) {
            next.end_date = next.start_date
          }
        } else {
          const weekdays = countWeekdays(next.start_date, next.end_date)
          if (weekdays !== null) {
            next.days = weekdays
          }
        }
      }

      return next
    })
  }

  function handleDateFieldChange(fieldKey, nextDate, pair) {
    setFormData((prev) => {
      const next = { ...prev, [fieldKey]: nextDate }

      if (pair) {
        const currentEnd = next[pair.endKey] || ''

        if (pair.startKey === fieldKey && nextDate) {
          if (hasLeaveDaysAutoCalc && pair.startKey === 'start_date' && isHalfDayLeave(next.leave_type)) {
            next[pair.endKey] = nextDate
          } else if (currentEnd && nextDate > currentEnd) {
            next[pair.endKey] = nextDate
          }
        }
      }

      if (hasLeaveDaysAutoCalc && (fieldKey === 'start_date' || fieldKey === 'end_date')) {
        const startIso = next.start_date || ''
        const endIso = next.end_date || ''
        if (!startIso || !endIso) {
          next.days = ''
        } else if (isHalfDayLeave(next.leave_type) && startIso === endIso) {
          next.days = 0.5
        } else {
          const weekdays = countWeekdays(startIso, endIso)
          next.days = weekdays !== null ? weekdays : ''
        }
      }

      return next
    })
  }

  /** AI 초안 → 제목과 입력칸에 반영. AI가 돌려주지 않은 칸은 그대로 둔다. */
  function handleApplyDraft(draft) {
    if (!formDetail) return
    if (draft.title) setTitle(draft.title)
    setFormData((prev) => applyDraft(formDetail.fields, prev, draft))
  }

  function handleItemListChange(field, nextRows) {
    setFormData((prev) => {
      const updated = { ...prev, [field.fieldKey]: nextRows }
      const sumKey = field.optionsJson?.sum_key
      if (sumKey && hasTotalAmountField) {
        const sum = nextRows.reduce((acc, row) => acc + (Number(row[sumKey]) || 0), 0)
        updated.total_amount = sum
      }
      return updated
    })
  }

  /**
   * 직원 선택 모달에서 체크한 직원들을 결재자 또는 참조자로 한꺼번에 추가한다.
   * 이미 결재선에 있는 직원은 건너뛰고, 결재자가 MAX_APPROVERS 명을 넘게 되면 아무도 추가하지 않는다.
   */
  function handleAddEmployees(target, employees) {
    setErrorMessage('')
    const usedIds = new Set([...approvers, ...references].map((p) => p.employeeId))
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

    if (target === 'approvers') {
      if (approvers.length + items.length > MAX_APPROVERS) {
        setErrorMessage(`결재자는 최대 ${MAX_APPROVERS}명까지 지정할 수 있습니다.`)
        return
      }
      setApprovers((prev) => [...prev, ...items])
    } else {
      setReferences((prev) => [...prev, ...items])
    }
  }

  function moveApprover(index, delta) {
    setApprovers((prev) => {
      const targetIndex = index + delta
      if (targetIndex < 0 || targetIndex >= prev.length) return prev
      const copied = [...prev]
      const [moved] = copied.splice(index, 1)
      copied.splice(targetIndex, 0, moved)
      return copied
    })
  }

  function handleSelectFiles(event) {
    const picked = Array.from(event.target.files || [])
    if (picked.length > 0) {
      setPendingFiles((prev) => [...prev, ...picked])
    }
    event.target.value = ''
  }

  function normalizeFormData() {
    if (!formDetail) return {}
    const normalized = {}
    for (const field of formDetail.fields) {
      const raw = formData[field.fieldKey]
      if (field.fieldType === 'NUMBER') {
        normalized[field.fieldKey] = raw === '' || raw === null || raw === undefined ? null : Number(raw)
      } else if (field.fieldType === 'ITEM_LIST') {
        const columns = Array.isArray(field.optionsJson?.columns) ? field.optionsJson.columns : []
        const rows = Array.isArray(raw) ? raw : []
        normalized[field.fieldKey] = rows.map((row) => {
          const cleanRow = {}
          for (const col of columns) {
            cleanRow[col.key] = col.type === 'NUMBER' ? Number(row[col.key]) || 0 : (row[col.key] ?? '')
          }
          return cleanRow
        })
      } else {
        normalized[field.fieldKey] = raw ?? ''
      }
    }
    return normalized
  }

  async function handleSubmitAction(submit) {
    setErrorMessage('')

    if (!selectedFormId) {
      setErrorMessage('결재 양식을 선택해 주세요.')
      return
    }
    if (!title.trim()) {
      setErrorMessage('문서 제목을 입력해 주세요.')
      return
    }
    if (approvers.length > MAX_APPROVERS) {
      setErrorMessage(`결재자는 최대 ${MAX_APPROVERS}명까지 지정할 수 있습니다.`)
      return
    }
    if (submit && approvers.length === 0) {
      setErrorMessage('상신하려면 결재자를 최소 1명 이상 지정해야 합니다.')
      return
    }

    const basePayload = {
      formId: Number(selectedFormId),
      title: title.trim(),
      formData: normalizeFormData(),
      approverEmployeeIds: approvers.map((p) => p.employeeId),
      referenceEmployeeIds: references.map((p) => p.employeeId),
      redraftOfId: activeDocumentId === null ? redraftOfId : null,
      version: activeDocumentId !== null ? docVersion : null,
    }

    setSubmitting(true)
    try {
      let targetDocId = activeDocumentId
      let currentVersion = docVersion

      if (targetDocId === null) {
        if (submit && pendingFiles.length === 0) {
          const created = await createDocument({ ...basePayload, submit: true })
          navigate(`/approvals/documents/${created.id}`, { replace: true })
          return
        }

        const draft = await createDocument({ ...basePayload, submit: false })
        targetDocId = draft.id
        currentVersion = draft.version
        setActiveDocumentId(draft.id)
        setDocVersion(draft.version)
      }

      for (const attachmentId of removedAttachmentIds) {
        await deleteAttachment(targetDocId, attachmentId)
      }
      setRemovedAttachmentIds([])

      for (const file of pendingFiles) {
        const uploaded = await uploadAttachment(targetDocId, file)
        setExistingAttachments((prev) => [...prev, uploaded])
      }
      setPendingFiles([])

      if (isEditMode || submit || activeDocumentId !== null) {
        const saved = await updateDocument(targetDocId, {
          ...basePayload,
          version: currentVersion,
          submit,
        })
        navigate(`/approvals/documents/${saved.id}`, { replace: true })
        return
      }

      navigate(`/approvals/documents/${targetDocId}`, { replace: true })
    } catch (error) {
      setErrorMessage(error.message)
    } finally {
      setSubmitting(false)
    }
  }

  if (loading) {
    return <p className="py-16 text-center text-sm text-tool">결재 작성 화면을 준비하는 중입니다...</p>
  }

  return (
      <div className="grid gap-5">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <div>
            <h1 className="text-xl font-semibold text-ink">
              {isEditMode ? '임시저장 문서 수정' : redraftOfId ? '결재 문서 재기안' : '새 결재 작성'}
            </h1>
            <p className="mt-1 text-xs text-tool">
              양식을 고르고 입력 항목과 결재선을 지정해 임시저장 또는 상신합니다.
            </p>
          </div>
          <button
              type="button"
              onClick={() => navigate('/approvals/inbox')}
              className="rounded-lg border border-line bg-white px-3.5 py-2 text-xs font-semibold text-ink hover:bg-label"
          >
            결재함으로 돌아가기
          </button>
        </div>

        {errorMessage && (
            <div className="rounded-lg border border-rose-200 bg-rose-50 px-4 py-3 text-sm text-rose-700">
              {errorMessage}
            </div>
        )}

        <div className="grid gap-5 lg:grid-cols-[1fr_320px] lg:items-start">
          <div className="grid gap-5 rounded-lg border border-line bg-white p-5">
            <AiDraftAssistant
                formDetail={loadingForm ? null : formDetail}
                disabled={submitting}
                onApply={handleApplyDraft}
            />

            <label className="grid gap-1.5 text-xs font-semibold text-ink">
              결재 양식 *
              <select
                  value={selectedFormId}
                  disabled={isEditMode || activeDocumentId !== null}
                  onChange={(e) => handleChangeForm(e.target.value)}
                  className="rounded-lg border border-line bg-white px-3 py-2 text-sm font-normal outline-none focus:border-brand focus:ring-1 focus:ring-brand disabled:bg-label"
              >
                <option value="">양식을 선택하세요</option>
                {forms.map((form) => (
                    <option key={form.id} value={String(form.id)}>
                      {form.name} ({form.code})
                    </option>
                ))}
              </select>
            </label>

            <label className="grid gap-1.5 text-xs font-semibold text-ink">
              제목 *
              <input
                  type="text"
                  maxLength={200}
                  placeholder="결재 문서 제목을 입력하세요"
                  value={title}
                  onChange={(e) => setTitle(e.target.value)}
                  className="rounded-lg border border-line bg-white px-3 py-2 text-sm font-normal outline-none focus:border-brand focus:ring-1 focus:ring-brand"
              />
            </label>

            {loadingForm ? (
                <p className="py-6 text-center text-xs text-tool">양식 입력 필드를 불러오는 중입니다...</p>
            ) : formDetail ? (
                <div className="grid gap-4 border-t border-line pt-4">
                  {formDetail.fields.map((field) => {
                    const value = formData[field.fieldKey]

                    if (field.fieldType === 'ITEM_LIST') {
                      const columns = Array.isArray(field.optionsJson?.columns) ? field.optionsJson.columns : []
                      const rows = Array.isArray(value) ? value : []
                      const sumKey = field.optionsJson?.sum_key
                      const totalSum = sumKey
                          ? rows.reduce((acc, row) => acc + (Number(row[sumKey]) || 0), 0)
                          : null

                      return (
                          <div key={field.fieldKey} className="grid gap-2">
                            <div className="flex items-center justify-between">
                        <span className="text-xs font-semibold text-ink">
                          {field.fieldName} {field.required ? '*' : ''}
                        </span>
                              <button
                                  type="button"
                                  onClick={() => handleItemListChange(field, [...rows, createEmptyItemRow(columns)])}
                                  className="rounded border border-brand px-2.5 py-1 text-xs font-semibold text-brand hover:bg-brand/10"
                              >
                                + 행 추가
                              </button>
                            </div>

                            <div className="overflow-x-auto rounded-lg border border-line">
                              <table className="w-full border-collapse text-left text-xs">
                                <thead className="bg-label text-tool">
                                <tr>
                                  {columns.map((col) => (
                                      <th key={col.key} className="px-3 py-2 font-semibold">
                                        {col.label}
                                      </th>
                                  ))}
                                  <th className="w-14 px-2 py-2 text-center">삭제</th>
                                </tr>
                                </thead>
                                <tbody className="divide-y divide-line">
                                {rows.map((row, rowIndex) => (
                                    <tr key={rowIndex}>
                                      {columns.map((col) => (
                                          <td key={col.key} className="p-2">
                                            {col.type === 'NUMBER' ? (
                                                <NumberInput
                                                    value={row[col.key] ?? ''}
                                                    onChange={(nextValue) => {
                                                      const nextRows = rows.map((r, i) =>
                                                          i === rowIndex ? { ...r, [col.key]: nextValue } : r
                                                      )
                                                      handleItemListChange(field, nextRows)
                                                    }}
                                                    className="w-full rounded border border-line px-2 py-1.5 text-right text-sm outline-none focus:border-brand"
                                                />
                                            ) : (
                                                <input
                                                    type="text"
                                                    value={row[col.key] ?? ''}
                                                    onChange={(e) => {
                                                      const nextRows = rows.map((r, i) =>
                                                          i === rowIndex ? { ...r, [col.key]: e.target.value } : r
                                                      )
                                                      handleItemListChange(field, nextRows)
                                                    }}
                                                    className="w-full rounded border border-line px-2 py-1.5 text-sm outline-none focus:border-brand"
                                                />
                                            )}
                                          </td>
                                      ))}
                                      <td className="p-2 text-center">
                                        <button
                                            type="button"
                                            disabled={rows.length <= 1}
                                            onClick={() => {
                                              const nextRows = rows.filter((_, i) => i !== rowIndex)
                                              handleItemListChange(field, nextRows)
                                            }}
                                            className="text-xs font-medium text-rose-600 hover:underline disabled:opacity-40"
                                        >
                                          삭제
                                        </button>
                                      </td>
                                    </tr>
                                ))}
                                </tbody>
                              </table>
                            </div>

                            {totalSum !== null && (
                                <p className="text-right text-sm font-semibold text-ink">
                                  합계 {totalSum.toLocaleString()}원
                                </p>
                            )}
                          </div>
                      )
                    }

                    if (field.fieldType === 'SELECT') {
                      const options = Array.isArray(field.optionsJson) ? field.optionsJson : []
                      return (
                          <label key={field.fieldKey} className="grid gap-1.5 text-xs font-semibold text-ink">
                            {field.fieldName} {field.required ? '*' : ''}
                            <select
                                value={value ?? ''}
                                onChange={(e) => handleFieldChange(field.fieldKey, e.target.value)}
                                className="rounded-lg border border-line bg-white px-3 py-2 text-sm font-normal outline-none focus:border-brand focus:ring-1 focus:ring-brand"
                            >
                              <option value="">선택하세요</option>
                              {options.map((opt) => (
                                  <option key={String(opt)} value={String(opt)}>
                                    {String(opt)}
                                  </option>
                              ))}
                            </select>
                          </label>
                      )
                    }

                    if (field.fieldType === 'TEXTAREA') {
                      return (
                          <label key={field.fieldKey} className="grid gap-1.5 text-xs font-semibold text-ink">
                            {field.fieldName} {field.required ? '*' : ''}
                            <textarea
                                rows={4}
                                value={value ?? ''}
                                onChange={(e) => handleFieldChange(field.fieldKey, e.target.value)}
                                className="rounded-lg border border-line bg-white px-3 py-2 text-sm font-normal outline-none focus:border-brand focus:ring-1 focus:ring-brand"
                            />
                          </label>
                      )
                    }

                    if (field.fieldType === 'DATE') {
                      const pair = DATE_RANGE_PAIRS.find(
                          (p) => p.startKey === field.fieldKey || p.endKey === field.fieldKey
                      )
                      const rangeStart = pair ? (formData[pair.startKey] || '') : ''
                      const rangeEnd = pair ? (formData[pair.endKey] || '') : ''
                      const isEndField = Boolean(pair && pair.endKey === field.fieldKey)

                      return (
                          <div key={field.fieldKey} className="grid gap-1.5 text-xs font-semibold text-ink">
                      <span>
                        {field.fieldName} {field.required ? '*' : ''}
                      </span>
                            <DatePickerInput
                                value={value ?? ''}
                                minDate={isEndField ? rangeStart : ''}
                                rangeStart={rangeStart}
                                rangeEnd={rangeEnd}
                                placeholder={`${field.fieldName}을(를) 선택하세요`}
                                onChange={(nextDate) => handleDateFieldChange(field.fieldKey, nextDate, pair)}
                            />
                          </div>
                      )
                    }

                    const isNumberField = field.fieldType === 'NUMBER'
                    const showLeaveAutoHint = hasLeaveDaysAutoCalc && field.fieldKey === 'days'

                    return (
                        <label key={field.fieldKey} className="grid gap-1.5 text-xs font-semibold text-ink">
                    <span>
                      {field.fieldName} {field.required ? '*' : ''}
                      {showLeaveAutoHint && (
                          <span className="ml-1.5 font-normal text-tool">
                          (주말 제외 자동 계산 · 직접 수정 가능)
                        </span>
                      )}
                    </span>
                          {isNumberField ? (
                              <NumberInput
                                  value={value ?? ''}
                                  onChange={(nextValue) => handleFieldChange(field.fieldKey, nextValue)}
                                  className="rounded-lg border border-line bg-white px-3 py-2 text-sm font-normal outline-none focus:border-brand focus:ring-1 focus:ring-brand"
                              />
                          ) : (
                              <input
                                  type="text"
                                  value={value ?? ''}
                                  onChange={(e) => handleFieldChange(field.fieldKey, e.target.value)}
                                  className="rounded-lg border border-line bg-white px-3 py-2 text-sm font-normal outline-none focus:border-brand focus:ring-1 focus:ring-brand"
                              />
                          )}
                        </label>
                    )
                  })}
                </div>
            ) : null}

            <div className="grid gap-2 border-t border-line pt-4">
              <div className="flex items-center justify-between">
                <span className="text-xs font-semibold text-ink">첨부파일 (최대 20MB)</span>
                <label className="cursor-pointer rounded-lg border border-line bg-label px-3 py-1.5 text-xs font-semibold text-ink hover:bg-brand/10">
                  파일 첨부
                  <input type="file" multiple className="hidden" onChange={handleSelectFiles} />
                </label>
              </div>

              {existingAttachments.length === 0 && pendingFiles.length === 0 ? (
                  <p className="text-xs text-tool">첨부된 파일이 없습니다.</p>
              ) : (
                  <ul className="grid gap-1.5">
                    {existingAttachments.map((file) => (
                        <li
                            key={`saved-${file.id}`}
                            className="flex items-center justify-between rounded-md border border-line bg-label/40 px-3 py-1.5 text-xs"
                        >
                    <span className="truncate font-medium text-ink">
                      {file.fileName}
                      <span className="ml-2 text-tool">({formatFileSize(file.fileSize)})</span>
                    </span>
                          <button
                              type="button"
                              onClick={() => {
                                setExistingAttachments((prev) => prev.filter((item) => item.id !== file.id))
                                setRemovedAttachmentIds((prev) => [...prev, file.id])
                              }}
                              className="shrink-0 font-semibold text-rose-600 hover:underline"
                          >
                            삭제
                          </button>
                        </li>
                    ))}
                    {pendingFiles.map((file, idx) => (
                        <li
                            key={`pending-${file.name}-${idx}`}
                            className="flex items-center justify-between rounded-md border border-blue-200 bg-blue-50/40 px-3 py-1.5 text-xs"
                        >
                    <span className="truncate font-medium text-ink">
                      {file.name}
                      <span className="ml-2 text-tool">({formatFileSize(file.size)} · 새로 첨부)</span>
                    </span>
                          <button
                              type="button"
                              onClick={() => setPendingFiles((prev) => prev.filter((_, i) => i !== idx))}
                              className="shrink-0 font-semibold text-rose-600 hover:underline"
                          >
                            제거
                          </button>
                        </li>
                    ))}
                  </ul>
              )}
            </div>

            <div className="flex justify-end gap-2 border-t border-line pt-4">
              <button
                  type="button"
                  disabled={submitting}
                  onClick={() => handleSubmitAction(false)}
                  className="rounded-lg border border-line bg-white px-4 py-2 text-sm font-semibold text-ink hover:bg-label disabled:opacity-50"
              >
                {submitting ? '처리 중...' : '임시저장'}
              </button>
              <button
                  type="button"
                  disabled={submitting}
                  onClick={() => handleSubmitAction(true)}
                  className="rounded-lg bg-brand px-5 py-2 text-sm font-semibold text-white hover:bg-brand-dark disabled:opacity-50"
              >
                {submitting ? '처리 중...' : '상신'}
              </button>
            </div>
          </div>

          <aside className="grid gap-4 rounded-lg border border-line bg-white p-4">
            <h2 className="text-sm font-semibold text-ink">결재선</h2>

            <label className="grid gap-1 text-xs font-medium text-tool">
              저장된 결재선 불러오기
              <select
                  value={selectedLineId}
                  onChange={(e) => {
                    const value = e.target.value
                    setSelectedLineId(value)
                    if (value) applySavedLine(value, savedLines)
                  }}
                  className="rounded-lg border border-line bg-white px-2.5 py-2 text-sm text-ink outline-none focus:border-brand"
              >
                <option value="">직접 지정</option>
                {savedLines.map((line) => (
                    <option key={line.id} value={String(line.id)}>
                      {line.name} {line.common ? '(공용)' : '(개인)'}
                    </option>
                ))}
              </select>
            </label>

            <div className="grid gap-2">
              <p className="text-xs font-semibold text-ink">결재자 ({approvers.length}/{MAX_APPROVERS}) *</p>
              <button
                  type="button"
                  onClick={() => setPickerTarget('approvers')}
                  disabled={approvers.length >= MAX_APPROVERS}
                  className="w-full rounded-md border border-dashed border-brand px-2.5 py-1.5 text-xs font-semibold text-brand hover:bg-brand/10 disabled:cursor-not-allowed disabled:border-line disabled:text-tool disabled:hover:bg-transparent"
              >
                ＋ 결재자 추가
              </button>

              {approvers.length === 0 ? (
                  <p className="rounded-md bg-label py-3 text-center text-xs text-tool">
                    지정된 결재자가 없습니다.
                  </p>
              ) : (
                  <ol className="grid gap-1.5">
                    {approvers.map((item, idx) => (
                        <li
                            key={item.employeeId}
                            className="flex items-center justify-between gap-2 rounded-md border border-line bg-label/40 px-2.5 py-1.5 text-xs"
                        >
                    <span className="truncate font-medium text-ink">
                      <span className="mr-1.5 inline-flex h-4 w-4 items-center justify-center rounded-full bg-brand text-[10px] font-semibold text-white">
                        {idx + 1}
                      </span>
                      {item.label}
                    </span>
                          <div className="flex shrink-0 items-center gap-1">
                            <button
                                type="button"
                                disabled={idx === 0}
                                onClick={() => moveApprover(idx, -1)}
                                className="rounded border border-line bg-white px-1 text-[11px] disabled:opacity-40"
                            >
                              ↑
                            </button>
                            <button
                                type="button"
                                disabled={idx === approvers.length - 1}
                                onClick={() => moveApprover(idx, 1)}
                                className="rounded border border-line bg-white px-1 text-[11px] disabled:opacity-40"
                            >
                              ↓
                            </button>
                            <button
                                type="button"
                                onClick={() => setApprovers((prev) => prev.filter((p) => p.employeeId !== item.employeeId))}
                                className="px-1 text-[11px] font-semibold text-rose-600"
                            >
                              ×
                            </button>
                          </div>
                        </li>
                    ))}
                  </ol>
              )}
            </div>

            <div className="grid gap-2 border-t border-line pt-3">
              <p className="text-xs font-semibold text-ink">참조자 ({references.length})</p>
              <button
                  type="button"
                  onClick={() => setPickerTarget('references')}
                  className="w-full rounded-md border border-dashed border-line px-2.5 py-1.5 text-xs font-semibold text-ink hover:bg-label"
              >
                ＋ 참조자 추가
              </button>

              {references.length === 0 ? (
                  <p className="rounded-md bg-label py-3 text-center text-xs text-tool">
                    지정된 참조자가 없습니다.
                  </p>
              ) : (
                  <ul className="grid gap-1.5">
                    {references.map((item) => (
                        <li
                            key={item.employeeId}
                            className="flex items-center justify-between gap-2 rounded-md border border-line bg-label/40 px-2.5 py-1.5 text-xs"
                        >
                    <span className="truncate text-ink">
                      <span className="mr-1.5 rounded bg-slate-200 px-1 py-0.5 text-[10px] font-semibold text-slate-700">
                        참
                      </span>
                      {item.label}
                    </span>
                          <button
                              type="button"
                              onClick={() => setReferences((prev) => prev.filter((p) => p.employeeId !== item.employeeId))}
                              className="shrink-0 px-1 text-[11px] font-semibold text-rose-600"
                          >
                            ×
                          </button>
                        </li>
                    ))}
                  </ul>
              )}
            </div>
          </aside>
        </div>

        {pickerTarget && (
            <EmployeePickerModal
                target={pickerTarget}
                approvers={approvers}
                references={references}
                onAddMany={handleAddEmployees}
                onClose={() => setPickerTarget(null)}
            />
        )}
      </div>
  )
}

export default ApprovalComposePage