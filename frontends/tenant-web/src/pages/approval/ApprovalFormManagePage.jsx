/**
 * 결재 양식 관리 화면.
 * 활성 양식이 미사용 양식보다 항상 위에 표시되며, 동적 입력 필드를 추가·수정·정렬할 수 있다.
 *
 * @author 문경완
 */

import { useCallback, useEffect, useState } from 'react'
import { Navigate } from 'react-router'
import {
  changeFormStatus,
  createForm,
  getForm,
  importFormTemplates,
  listFormTemplates,
  listForms,
  listLines,
  updateForm,
} from './approvalApi'
import { DEFAULT_ITEM_LIST_OPTIONS, FIELD_TYPE_OPTIONS } from './approvalConstants'
import { useApprovalPermissions } from './approvalPermissions'

/** 활성(active=true) 양식을 위로, 미사용 양식을 아래로 보내고 같은 상태에서는 id 오름차순으로 정렬한다. */
function sortFormsActiveFirst(list) {
  return [...list].sort((a, b) => {
    if (a.active !== b.active) return a.active ? -1 : 1
    return a.id - b.id
  })
}

/** 새 입력 필드 기본 행 생성 */
function createEmptyField(index) {
  return {
    localKey: `new-${Date.now()}-${index}-${Math.random().toString(36).slice(2, 7)}`,
    fieldKey: '',
    fieldName: '',
    fieldType: 'TEXT',
    optionsText: '',
    required: true,
  }
}

/** 서버에서 내려온 입력 필드 정의를 편집용 폼 상태로 변환한다. */
function toEditableField(field, index) {
  let optionsText = ''
  if (field.fieldType === 'SELECT' && Array.isArray(field.optionsJson)) {
    optionsText = field.optionsJson.join(', ')
  } else if (field.fieldType === 'ITEM_LIST' && field.optionsJson) {
    optionsText = JSON.stringify(field.optionsJson, null, 2)
  }

  return {
    localKey: `field-${field.fieldKey || index}`,
    fieldKey: field.fieldKey || '',
    fieldName: field.fieldName || '',
    fieldType: field.fieldType || 'TEXT',
    optionsText,
    required: Boolean(field.required),
  }
}

/** 신규 양식 작성 초기 상태 */
function createEmptyFormState() {
  return {
    id: null,
    code: '',
    name: '',
    defaultLineId: '',
    active: true,
    version: null,
    fields: [createEmptyField(0)],
  }
}

function ApprovalFormManageContent() {
  const [forms, setForms] = useState([])
  const [commonLines, setCommonLines] = useState([])
  const [selectedId, setSelectedId] = useState(null)
  const [formState, setFormState] = useState(createEmptyFormState)
  const [loadingList, setLoadingList] = useState(true)
  const [loadingDetail, setLoadingDetail] = useState(false)
  const [saving, setSaving] = useState(false)
  const [errorMessage, setErrorMessage] = useState('')
  const [noticeMessage, setNoticeMessage] = useState('')

  /** 기본 양식 불러오기 창 상태 */
  const [templateOpen, setTemplateOpen] = useState(false)
  const [templates, setTemplates] = useState([])
  const [templatesLoading, setTemplatesLoading] = useState(false)
  const [templateError, setTemplateError] = useState('')
  const [pickedCodes, setPickedCodes] = useState([])
  const [importing, setImporting] = useState(false)

  useEffect(() => {
    document.title = '양식 관리 · 전자결재'
  }, [])

  const loadFormDetail = useCallback(async (formId) => {
    setLoadingDetail(true)
    setErrorMessage('')
    try {
      const detail = await getForm(formId)
      setSelectedId(detail.id)
      setFormState({
        id: detail.id,
        code: detail.code,
        name: detail.name,
        defaultLineId: detail.defaultLineId ? String(detail.defaultLineId) : '',
        active: Boolean(detail.active),
        version: detail.version,
        fields: detail.fields.length > 0
            ? detail.fields.map(toEditableField)
            : [createEmptyField(0)],
      })
    } catch (error) {
      setErrorMessage(error.message)
    } finally {
      setLoadingDetail(false)
    }
  }, [])

  const loadInitialData = useCallback(async (focusFormId = null) => {
    setLoadingList(true)
    setErrorMessage('')
    try {
      const [formList, lineList] = await Promise.all([
        listForms(),
        listLines('COMMON').catch(() => []),
      ])
      const sortedForms = sortFormsActiveFirst(formList)
      setForms(sortedForms)
      setCommonLines(lineList)

      const targetId = focusFormId ?? (sortedForms.length > 0 ? sortedForms[0].id : null)
      if (targetId !== null) {
        await loadFormDetail(targetId)
      } else {
        setSelectedId(null)
        setFormState(createEmptyFormState())
      }
    } catch (error) {
      setErrorMessage(error.message)
    } finally {
      setLoadingList(false)
    }
  }, [loadFormDetail])

  useEffect(() => {
    loadInitialData()
  }, [loadInitialData])

  function handleStartNew() {
    setSelectedId(null)
    setErrorMessage('')
    setNoticeMessage('')
    setFormState(createEmptyFormState())
  }

  /** 기본 양식 목록을 열어 둔다. 아무것도 미리 고르지 않는다. */
  async function handleOpenTemplates() {
    setTemplateOpen(true)
    setTemplateError('')
    setPickedCodes([])
    setTemplatesLoading(true)
    try {
      setTemplates(await listFormTemplates())
    } catch (error) {
      setTemplates([])
      setTemplateError(error.message)
    } finally {
      setTemplatesLoading(false)
    }
  }

  function handleCloseTemplates() {
    if (importing) return
    setTemplateOpen(false)
  }

  function togglePickedCode(code) {
    setPickedCodes((prev) => (prev.includes(code) ? prev.filter((item) => item !== code) : [...prev, code]))
  }

  /** 고른 기본 양식만 만들고 목록을 다시 읽는다. */
  async function handleImportTemplates() {
    if (pickedCodes.length === 0) return
    setTemplateError('')
    setImporting(true)
    try {
      const result = await importFormTemplates(pickedCodes)
      const created = result?.createdCodes ?? []
      const skipped = result?.skippedCodes ?? []
      setTemplateOpen(false)
      setErrorMessage('')
      setNoticeMessage(
          skipped.length > 0
              ? `기본 양식 ${created.length}개를 불러왔습니다. 이미 있는 ${skipped.join(', ')}은(는) 건너뛰었습니다.`
              : `기본 양식 ${created.length}개를 불러왔습니다.`,
      )
      await loadInitialData()
    } catch (error) {
      setTemplateError(error.message)
    } finally {
      setImporting(false)
    }
  }

  function updateFieldRow(localKey, patch) {
    setFormState((prev) => ({
      ...prev,
      fields: prev.fields.map((row) => {
        if (row.localKey !== localKey) return row
        const next = { ...row, ...patch }
        if (patch.fieldType === 'ITEM_LIST' && !row.optionsText.trim()) {
          next.optionsText = JSON.stringify(DEFAULT_ITEM_LIST_OPTIONS, null, 2)
        }
        if (patch.fieldType && patch.fieldType !== 'SELECT' && patch.fieldType !== 'ITEM_LIST') {
          next.optionsText = ''
        }
        return next
      }),
    }))
  }

  function moveFieldRow(index, delta) {
    setFormState((prev) => {
      const targetIndex = index + delta
      if (targetIndex < 0 || targetIndex >= prev.fields.length) return prev
      const copied = [...prev.fields]
      const [moved] = copied.splice(index, 1)
      copied.splice(targetIndex, 0, moved)
      return { ...prev, fields: copied }
    })
  }

  function removeFieldRow(localKey) {
    setFormState((prev) => ({
      ...prev,
      fields: prev.fields.filter((row) => row.localKey !== localKey),
    }))
  }

  function addFieldRow() {
    setFormState((prev) => ({
      ...prev,
      fields: [...prev.fields, createEmptyField(prev.fields.length)],
    }))
  }

  function buildPayload() {
    if (formState.fields.length === 0) {
      throw new Error('입력 필드는 최소 1개 이상 등록해야 합니다.')
    }

    const fields = formState.fields.map((row, index) => {
      let optionsJson = null
      if (row.fieldType === 'SELECT') {
        const items = row.optionsText
            .split(',')
            .map((item) => item.trim())
            .filter(Boolean)
        if (items.length === 0) {
          throw new Error(`선택(SELECT) 유형 필드 "${row.fieldName || row.fieldKey}"의 선택지를 쉼표로 입력해 주세요.`)
        }
        optionsJson = items
      } else if (row.fieldType === 'ITEM_LIST') {
        try {
          optionsJson = JSON.parse(row.optionsText)
        } catch {
          throw new Error(`내역 목록(ITEM_LIST) 필드 "${row.fieldName || row.fieldKey}"의 JSON 형식이 올바르지 않습니다.`)
        }
      }

      return {
        fieldKey: row.fieldKey.trim(),
        fieldName: row.fieldName.trim(),
        fieldType: row.fieldType,
        optionsJson,
        required: Boolean(row.required),
        sortOrder: index + 1,
      }
    })

    return {
      code: formState.code.trim().toUpperCase(),
      name: formState.name.trim(),
      defaultLineId: formState.defaultLineId ? Number(formState.defaultLineId) : null,
      version: formState.id !== null ? formState.version : null,
      fields,
    }
  }

  async function handleSave(event) {
    event.preventDefault()
    setErrorMessage('')
    setNoticeMessage('')

    let payload
    try {
      payload = buildPayload()
    } catch (validationError) {
      setErrorMessage(validationError.message)
      return
    }

    setSaving(true)
    try {
      const saved = formState.id === null
          ? await createForm(payload)
          : await updateForm(formState.id, payload)

      setNoticeMessage(formState.id === null ? '새 결재 양식을 등록했습니다.' : '결재 양식을 저장했습니다.')
      await loadInitialData(saved.id)
    } catch (error) {
      setErrorMessage(error.message)
    } finally {
      setSaving(false)
    }
  }

  async function handleToggleActive() {
    if (formState.id === null) return
    setErrorMessage('')
    setNoticeMessage('')
    setSaving(true)
    try {
      const updated = await changeFormStatus(formState.id, !formState.active)
      setFormState((prev) => ({ ...prev, active: updated.active, version: updated.version }))
      setForms((prev) =>
          sortFormsActiveFirst(
              prev.map((item) => (item.id === updated.id ? { ...item, active: updated.active } : item))
          )
      )
      setNoticeMessage(updated.active ? '양식을 사용중 상태로 변경했습니다.' : '양식을 미사용 상태로 변경했습니다.')
    } catch (error) {
      setErrorMessage(error.message)
    } finally {
      setSaving(false)
    }
  }

  return (
      <div className="grid gap-5">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <div>
            <h1 className="text-xl font-semibold text-ink">양식 관리</h1>
            <p className="mt-1 text-xs text-tool">결재 양식과 동적 입력 필드를 관리합니다.</p>
          </div>
          <button
              type="button"
              onClick={handleStartNew}
              className="rounded-lg bg-brand px-4 py-2 text-sm font-semibold text-white hover:bg-brand-dark"
          >
            + 새 양식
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

        <div className="grid gap-5 lg:grid-cols-[280px_1fr]">
          {/* 좌측 양식 목록 */}
          <div className="rounded-lg border border-line bg-white p-4">
            <h2 className="mb-3 text-sm font-semibold text-ink">양식 목록 ({forms.length})</h2>
            {loadingList ? (
                <p className="py-8 text-center text-xs text-tool">양식 목록을 불러오는 중입니다...</p>
            ) : forms.length === 0 ? (
                <div className="grid justify-items-center gap-3 py-8 text-center">
                  <p className="text-xs text-tool">등록된 양식이 없습니다.</p>
                  <button
                      type="button"
                      onClick={handleOpenTemplates}
                      className="rounded-lg border border-brand px-3 py-1.5 text-xs font-semibold text-brand hover:bg-brand/10"
                  >
                    기본 양식 불러오기
                  </button>
                </div>
            ) : (
                <ul className="grid gap-2">
                  {forms.map((item) => {
                    const isSelected = selectedId === item.id
                    return (
                        <li key={item.id}>
                          <button
                              type="button"
                              onClick={() => {
                                setNoticeMessage('')
                                loadFormDetail(item.id)
                              }}
                              className={`flex w-full items-center justify-between gap-2 rounded-lg border px-3 py-2.5 text-left transition-colors ${
                                  isSelected
                                      ? 'border-brand bg-blue-50/60'
                                      : 'border-line bg-white hover:bg-label'
                              }`}
                          >
                            <div className="min-w-0">
                              <p className="truncate text-sm font-semibold text-ink">{item.name}</p>
                              <p className="mt-0.5 text-xs text-tool">
                                {item.code} · 필드 {item.fieldCount}개
                              </p>
                            </div>
                            <span
                                className={`shrink-0 rounded-full border px-2 py-0.5 text-[11px] font-medium ${
                                    item.active
                                        ? 'border-emerald-200 bg-emerald-50 text-emerald-700'
                                        : 'border-slate-200 bg-slate-100 text-slate-500'
                                }`}
                            >
                        {item.active ? '사용중' : '미사용'}
                      </span>
                          </button>
                        </li>
                    )
                  })}
                </ul>
            )}
          </div>

          {/* 우측 양식 편집기 */}
          <form onSubmit={handleSave} className="min-w-0 rounded-lg border border-line bg-white p-5">
            <div className="mb-4 flex items-center justify-between border-b border-line pb-3">
              <h2 className="text-base font-semibold text-ink">
                {formState.id === null ? '새 양식 만들기' : '양식 수정'}
              </h2>
              {formState.id !== null ? (
                  <span className="text-xs text-tool">버전 v{formState.version ?? 0}</span>
              ) : (
                  <button
                      type="button"
                      onClick={handleOpenTemplates}
                      className="rounded-lg border border-brand px-3 py-1.5 text-xs font-semibold text-brand hover:bg-brand/10"
                  >
                    기본 양식 불러오기
                  </button>
              )}
            </div>

            {loadingDetail ? (
                <p className="py-12 text-center text-sm text-tool">양식 상세를 불러오는 중입니다...</p>
            ) : (
                <div className="grid gap-5">
                  <div className="grid gap-4 sm:grid-cols-2">
                    <label className="grid min-w-0 gap-1.5 text-xs font-semibold text-ink">
                      양식명 *
                      <input
                          type="text"
                          required
                          maxLength={100}
                          placeholder="예: 휴가 신청서"
                          value={formState.name}
                          onChange={(e) => setFormState((prev) => ({ ...prev, name: e.target.value }))}
                          className="w-full min-w-0 rounded-lg border border-line bg-white px-3 py-2 text-sm font-normal outline-none focus:border-brand focus:ring-1 focus:ring-brand"
                      />
                    </label>

                    <label className="grid min-w-0 gap-1.5 text-xs font-semibold text-ink">
                      양식 코드 (문서번호 앞자리) *
                      <input
                          type="text"
                          required
                          maxLength={20}
                          placeholder="예: VAC, EXP, TRP"
                          value={formState.code}
                          readOnly={formState.id !== null}
                          title={formState.id !== null ? '양식 코드는 생성 후 변경할 수 없습니다.' : undefined}
                          onChange={(e) => setFormState((prev) => ({ ...prev, code: e.target.value.toUpperCase() }))}
                          className="w-full min-w-0 rounded-lg border border-line bg-white px-3 py-2 text-sm font-normal uppercase outline-none read-only:cursor-not-allowed read-only:bg-label read-only:text-tool focus:border-brand focus:ring-1 focus:ring-brand"
                      />
                    </label>
                  </div>

                  <label className="grid gap-1.5 text-xs font-semibold text-ink sm:max-w-sm">
                    기본 결재선 (공용 결재선)
                    <select
                        value={formState.defaultLineId}
                        onChange={(e) => setFormState((prev) => ({ ...prev, defaultLineId: e.target.value }))}
                        className="w-full rounded-lg border border-line bg-white px-3 py-2 text-sm font-normal outline-none focus:border-brand focus:ring-1 focus:ring-brand"
                    >
                      <option value="">지정 안 함</option>
                      {commonLines.map((line) => (
                          <option key={line.id} value={String(line.id)}>
                            {line.name}
                          </option>
                      ))}
                    </select>
                  </label>

                  <div className="grid gap-3">
                    <div className="flex items-center justify-between">
                      <h3 className="text-sm font-semibold text-ink">입력 필드 ({formState.fields.length})</h3>
                      <button
                          type="button"
                          onClick={addFieldRow}
                          className="rounded-lg border border-brand px-3 py-1 text-xs font-semibold text-brand hover:bg-brand/10"
                      >
                        + 필드 추가
                      </button>
                    </div>

                    <div className="grid gap-3">
                      {formState.fields.map((row, index) => (
                          <div
                              key={row.localKey}
                              className="grid gap-3 rounded-lg border border-line bg-label/50 p-3.5"
                          >
                            <div className="flex flex-wrap items-center justify-between gap-2 border-b border-line/70 pb-2">
                              <div className="flex items-center gap-3">
                          <span className="inline-flex items-center rounded-md bg-white px-2 py-0.5 text-[11px] font-semibold text-tool ring-1 ring-line">
                            필드 #{index + 1}
                          </span>
                                <label className="inline-flex cursor-pointer items-center gap-1.5 whitespace-nowrap text-xs font-medium text-ink">
                                  <input
                                      type="checkbox"
                                      checked={row.required}
                                      onChange={(e) => updateFieldRow(row.localKey, { required: e.target.checked })}
                                      className="h-4 w-4 shrink-0 accent-brand"
                                  />
                                  <span>필수 입력</span>
                                </label>
                              </div>

                              <div className="flex shrink-0 items-center gap-1.5 whitespace-nowrap">
                                <button
                                    type="button"
                                    disabled={index === 0}
                                    onClick={() => moveFieldRow(index, -1)}
                                    title="위로 이동"
                                    className="rounded border border-line bg-white px-2 py-1 text-xs text-tool hover:bg-label disabled:opacity-40"
                                >
                                  ↑
                                </button>
                                <button
                                    type="button"
                                    disabled={index === formState.fields.length - 1}
                                    onClick={() => moveFieldRow(index, 1)}
                                    title="아래로 이동"
                                    className="rounded border border-line bg-white px-2 py-1 text-xs text-tool hover:bg-label disabled:opacity-40"
                                >
                                  ↓
                                </button>
                                <button
                                    type="button"
                                    disabled={formState.fields.length <= 1}
                                    onClick={() => removeFieldRow(row.localKey)}
                                    className="rounded border border-rose-200 bg-white px-2.5 py-1 text-xs font-medium whitespace-nowrap text-rose-600 hover:bg-rose-50 disabled:opacity-40"
                                >
                                  삭제
                                </button>
                              </div>
                            </div>

                            <div className="grid gap-3 sm:grid-cols-3">
                              <label className="grid min-w-0 gap-1 text-xs font-medium text-tool">
                                필드명 (화면 라벨) *
                                <input
                                    type="text"
                                    required
                                    maxLength={100}
                                    placeholder="예: 휴가 유형"
                                    value={row.fieldName}
                                    onChange={(e) => updateFieldRow(row.localKey, { fieldName: e.target.value })}
                                    className="w-full min-w-0 rounded-md border border-line bg-white px-2.5 py-2 text-sm text-ink outline-none focus:border-brand"
                                />
                              </label>

                              <label className="grid min-w-0 gap-1 text-xs font-medium text-tool">
                                필드 키 (영문/밑줄) *
                                <input
                                    type="text"
                                    required
                                    maxLength={50}
                                    placeholder="예: leave_type"
                                    value={row.fieldKey}
                                    onChange={(e) => updateFieldRow(row.localKey, { fieldKey: e.target.value })}
                                    className="w-full min-w-0 rounded-md border border-line bg-white px-2.5 py-2 font-mono text-xs text-ink outline-none focus:border-brand"
                                />
                              </label>

                              <label className="grid min-w-0 gap-1 text-xs font-medium text-tool">
                                유형 *
                                <select
                                    value={row.fieldType}
                                    onChange={(e) => updateFieldRow(row.localKey, { fieldType: e.target.value })}
                                    className="w-full min-w-0 rounded-md border border-line bg-white px-2.5 py-2 text-sm text-ink outline-none focus:border-brand"
                                >
                                  {FIELD_TYPE_OPTIONS.map((opt) => (
                                      <option key={opt.value} value={opt.value}>
                                        {opt.label}
                                      </option>
                                  ))}
                                </select>
                              </label>
                            </div>

                            {row.fieldType === 'SELECT' && (
                                <label className="grid min-w-0 gap-1 text-xs font-medium text-tool">
                                  선택지 목록 (쉼표로 구분) *
                                  <input
                                      type="text"
                                      required
                                      placeholder="예: 연차, 오전 반차, 오후 반차, 병가"
                                      value={row.optionsText}
                                      onChange={(e) => updateFieldRow(row.localKey, { optionsText: e.target.value })}
                                      className="w-full min-w-0 rounded-md border border-line bg-white px-2.5 py-2 text-sm text-ink outline-none focus:border-brand"
                                  />
                                </label>
                            )}

                            {row.fieldType === 'ITEM_LIST' && (
                                <label className="grid min-w-0 gap-1 text-xs font-medium text-tool">
                                  내역 목록 컬럼 정의 (JSON) *
                                  <textarea
                                      rows={4}
                                      required
                                      value={row.optionsText}
                                      onChange={(e) => updateFieldRow(row.localKey, { optionsText: e.target.value })}
                                      className="w-full min-w-0 rounded-md border border-line bg-white px-2.5 py-2 font-mono text-xs text-ink outline-none focus:border-brand"
                                  />
                                </label>
                            )}
                          </div>
                      ))}
                    </div>
                  </div>

                  <div className="flex flex-wrap items-center justify-between gap-3 border-t border-line pt-4">
                    <div>
                      {formState.id !== null && (
                          <button
                              type="button"
                              disabled={saving}
                              onClick={handleToggleActive}
                              className={`rounded-lg border px-3 py-1.5 text-xs font-semibold disabled:opacity-50 ${
                                  formState.active
                                      ? 'border-rose-200 bg-rose-50 text-rose-700 hover:bg-rose-100'
                                      : 'border-emerald-200 bg-emerald-50 text-emerald-700 hover:bg-emerald-100'
                              }`}
                          >
                            {formState.active ? '비활성화(미사용)로 전환' : '활성화(사용중)로 전환'}
                          </button>
                      )}
                    </div>

                    <div className="flex items-center gap-2">
                      <button
                          type="button"
                          disabled={saving}
                          onClick={() => {
                            if (selectedId !== null) {
                              loadFormDetail(selectedId)
                            } else {
                              setFormState(createEmptyFormState())
                            }
                          }}
                          className="rounded-lg border border-line bg-white px-4 py-2 text-sm font-medium text-ink hover:bg-label disabled:opacity-50"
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
                  </div>
                </div>
            )}
          </form>
        </div>

        {templateOpen && (
            <div
                className="fixed inset-0 z-30 flex items-center justify-center bg-black/40 p-4"
                onClick={handleCloseTemplates}
            >
              <div
                  role="dialog"
                  aria-modal="true"
                  aria-labelledby="form-template-title"
                  onClick={(event) => event.stopPropagation()}
                  className="grid max-h-[85vh] w-full max-w-lg gap-4 overflow-y-auto rounded-lg bg-white p-5 shadow-lg"
              >
                <div>
                  <h2 id="form-template-title" className="text-base font-semibold text-ink">기본 양식 불러오기</h2>
                  <p className="mt-1 text-xs text-tool">
                    필요한 양식만 골라 주세요. 고른 양식만 우리 회사 양식으로 등록되고, 불러온 뒤에는 자유롭게 고칠 수 있습니다.
                  </p>
                </div>

                {templateError && (
                    <div className="rounded-lg border border-rose-200 bg-rose-50 px-3 py-2 text-xs text-rose-700">
                      {templateError}
                    </div>
                )}

                {templatesLoading ? (
                    <p className="py-8 text-center text-xs text-tool">기본 양식을 불러오는 중입니다...</p>
                ) : templates.length === 0 ? (
                    <p className="py-8 text-center text-xs text-tool">불러올 수 있는 기본 양식이 없습니다.</p>
                ) : (
                    <ul className="grid gap-2">
                      {templates.map((template) => {
                        const checked = pickedCodes.includes(template.code)
                        return (
                            <li key={template.code}>
                              <label
                                  className={`flex items-start gap-3 rounded-lg border px-3 py-2.5 ${
                                      template.alreadyAdded
                                          ? 'cursor-not-allowed border-line bg-label/60 text-tool'
                                          : checked
                                              ? 'cursor-pointer border-brand bg-blue-50/60'
                                              : 'cursor-pointer border-line bg-white hover:bg-label'
                                  }`}
                              >
                                <input
                                    type="checkbox"
                                    checked={checked}
                                    disabled={template.alreadyAdded || importing}
                                    onChange={() => togglePickedCode(template.code)}
                                    className="mt-0.5 h-4 w-4 accent-brand"
                                />
                                <span className="min-w-0">
                                  <span className="block text-sm font-semibold text-ink">
                                    {template.name}
                                    <span className="ml-2 text-xs font-normal text-tool">{template.code}</span>
                                    {template.alreadyAdded && (
                                        <span className="ml-2 rounded-full border border-slate-200 bg-slate-100 px-2 py-0.5 text-[11px] font-medium text-slate-500">
                                          이미 등록됨
                                        </span>
                                    )}
                                  </span>
                                  <span className="mt-0.5 block text-xs text-tool">
                                    필드 {template.fieldCount}개 · {template.fieldNames.join(', ')}
                                  </span>
                                </span>
                              </label>
                            </li>
                        )
                      })}
                    </ul>
                )}

                <div className="flex items-center justify-end gap-2 border-t border-line pt-3">
                  <button
                      type="button"
                      disabled={importing}
                      onClick={handleCloseTemplates}
                      className="rounded-lg border border-line bg-white px-4 py-2 text-sm font-medium text-ink hover:bg-label disabled:opacity-50"
                  >
                    닫기
                  </button>
                  <button
                      type="button"
                      disabled={pickedCodes.length === 0 || importing}
                      onClick={handleImportTemplates}
                      className="rounded-lg bg-brand px-5 py-2 text-sm font-semibold text-white hover:bg-brand-dark disabled:opacity-50"
                  >
                    {importing ? '불러오는 중...' : `선택한 ${pickedCodes.length}개 불러오기`}
                  </button>
                </div>
              </div>
            </div>
        )}
      </div>
  )
}

/**
 * 양식 관리는 관리자만 쓴다. 메뉴를 숨겨도 주소로 들어올 수 있어서 화면 자체도 막는다.
 * 권한이 없으면 목록을 부르지도 않고 결재함으로 돌려보낸다.
 */
function ApprovalFormManagePage() {
  const { ready, canManageForms } = useApprovalPermissions()
  if (!ready) return null
  if (!canManageForms) return <Navigate to="/approvals/inbox" replace />
  return <ApprovalFormManageContent />
}

export default ApprovalFormManagePage