/**
 * 결재 문서 상세 화면.
 * 문서 본문, 첨부파일 다운로드, 결재선 진행 상태 및 권한별 액션(승인·반려·회수·수정·재기안)을 제공한다.
 *
 * @author 문경완
 */

import { useCallback, useEffect, useState } from 'react'
import { Link, useNavigate, useParams } from 'react-router'
import {
  approveDocument,
  deleteDocument,
  downloadAttachment,
  getDocument,
  getForm,
  rejectDocument,
  withdrawDocument,
} from './approvalApi'
import {
  APPROVER_STATUS_META,
  DOCUMENT_STATUS_META,
  formatDateTime,
  formatFileSize,
} from './approvalConstants'

function FieldValueView({ field, value }) {
  if (value === null || value === undefined || value === '') {
    return <span className="text-tool">-</span>
  }

  if (Array.isArray(value)) {
    const columns = Array.isArray(field?.optionsJson?.columns) ? field.optionsJson.columns : []
    if (columns.length > 0) {
      return (
          <div className="overflow-x-auto rounded-md border border-line">
            <table className="w-full border-collapse text-left text-xs">
              <thead className="bg-label text-tool">
              <tr>
                {columns.map((col) => (
                    <th key={col.key} className="px-3 py-2 font-semibold">
                      {col.label}
                    </th>
                ))}
              </tr>
              </thead>
              <tbody className="divide-y divide-line">
              {value.map((row, idx) => (
                  <tr key={idx}>
                    {columns.map((col) => (
                        <td key={col.key} className="px-3 py-2 text-ink">
                          {col.type === 'NUMBER'
                              ? Number(row[col.key] || 0).toLocaleString()
                              : String(row[col.key] ?? '-')}
                        </td>
                    ))}
                  </tr>
              ))}
              </tbody>
            </table>
          </div>
      )
    }
    return <span className="text-ink">{value.join(', ')}</span>
  }

  if (field?.fieldType === 'NUMBER' && typeof value === 'number') {
    return <span className="font-medium text-ink">{value.toLocaleString()}</span>
  }

  return <span className="whitespace-pre-wrap text-ink">{String(value)}</span>
}

function ApprovalDocumentDetailPage() {
  const navigate = useNavigate()
  const { documentId } = useParams()

  const [doc, setDoc] = useState(null)
  const [formFields, setFormFields] = useState([])
  const [comment, setComment] = useState('')
  const [loading, setLoading] = useState(true)
  const [processing, setProcessing] = useState(false)
  const [errorMessage, setErrorMessage] = useState('')
  const [noticeMessage, setNoticeMessage] = useState('')

  const loadDocument = useCallback(async () => {
    setLoading(true)
    setErrorMessage('')
    try {
      const detail = await getDocument(documentId)
      setDoc(detail)
      document.title = `${detail.title} · 전자결재`

      const form = await getForm(detail.formId).catch(() => null)
      setFormFields(form?.fields || [])
    } catch (error) {
      setErrorMessage(error.message)
      setDoc(null)
    } finally {
      setLoading(false)
    }
  }, [documentId])

  useEffect(() => {
    loadDocument()
  }, [loadDocument])

  async function handleApprove() {
    setErrorMessage('')
    setNoticeMessage('')
    setProcessing(true)
    try {
      const updated = await approveDocument(doc.id, comment)
      setDoc(updated)
      setComment('')
      setNoticeMessage('결재를 승인했습니다.')
    } catch (error) {
      setErrorMessage(error.message)
    } finally {
      setProcessing(false)
    }
  }

  async function handleReject() {
    if (!comment.trim()) {
      setErrorMessage('반려 시 사유를 반드시 입력해 주세요.')
      return
    }
    setErrorMessage('')
    setNoticeMessage('')
    setProcessing(true)
    try {
      const updated = await rejectDocument(doc.id, comment.trim())
      setDoc(updated)
      setComment('')
      setNoticeMessage('결재를 반려했습니다.')
    } catch (error) {
      setErrorMessage(error.message)
    } finally {
      setProcessing(false)
    }
  }

  async function handleWithdraw() {
    if (!window.confirm('이 결재 문서를 회수할까요? 회수된 문서는 종결 처리되며, "복사해서 다시 기안"으로 새 문서를 작성할 수 있습니다.')) {
      return
    }
    setErrorMessage('')
    setNoticeMessage('')
    setProcessing(true)
    try {
      const updated = await withdrawDocument(doc.id)
      setDoc(updated)
      setNoticeMessage('결재 문서를 회수했습니다. 다시 올리려면 상단의 "복사해서 다시 기안"을 이용해 주세요.')
    } catch (error) {
      setErrorMessage(error.message)
    } finally {
      setProcessing(false)
    }
  }

  async function handleDelete() {
    if (!window.confirm('임시저장된 문서를 완전히 삭제할까요?')) return
    setErrorMessage('')
    setProcessing(true)
    try {
      await deleteDocument(doc.id)
      navigate('/approvals/inbox?box=DRAFT', { replace: true })
    } catch (error) {
      setErrorMessage(error.message)
      setProcessing(false)
    }
  }

  async function handleDownload(file) {
    setErrorMessage('')
    try {
      await downloadAttachment(doc.id, file.id, file.fileName)
    } catch (error) {
      setErrorMessage(error.message)
    }
  }

  if (loading) {
    return <p className="py-16 text-center text-sm text-tool">결재 문서를 불러오는 중입니다...</p>
  }

  if (!doc) {
    return (
        <div className="grid gap-4 rounded-lg border border-line bg-white p-6">
          <p className="text-sm text-rose-700">{errorMessage || '결재 문서를 찾을 수 없습니다.'}</p>
          <div>
            <Link
                to="/approvals/inbox"
                className="rounded-lg border border-line bg-white px-4 py-2 text-xs font-semibold text-ink no-underline hover:bg-label"
            >
              결재함으로 돌아가기
            </Link>
          </div>
        </div>
    )
  }

  const statusMeta = DOCUMENT_STATUS_META[doc.status] || {
    label: doc.status,
    badgeClass: 'bg-slate-100 text-slate-600 border-slate-200',
  }

  const fieldByKey = new Map(formFields.map((f) => [f.fieldKey, f]))
  const orderedKeys = [
    ...formFields.map((f) => f.fieldKey),
    ...Object.keys(doc.formData || {}).filter((key) => !fieldByKey.has(key)),
  ]

  return (
      <div className="grid gap-5">
        <div className="flex flex-wrap items-start justify-between gap-3">
          <div>
            <div className="flex flex-wrap items-center gap-2 text-xs text-tool">
              <span className="font-mono">{doc.docNo || '임시저장'}</span>
              <span>·</span>
              <span>{doc.formName}</span>
              <span className={`rounded-full border px-2.5 py-0.5 text-[11px] font-semibold ${statusMeta.badgeClass}`}>
              {statusMeta.label}
            </span>
            </div>
            <h1 className="mt-1.5 text-xl font-semibold text-ink">{doc.title}</h1>
          </div>

          <div className="flex flex-wrap items-center gap-2">
            {doc.canEdit && (
                <Link
                    to={`/approvals/documents/${doc.id}/edit`}
                    className="rounded-lg bg-brand px-3.5 py-2 text-xs font-semibold text-white no-underline hover:bg-brand-dark"
                >
                  수정 / 상신
                </Link>
            )}
            {doc.canWithdraw && (
                <button
                    type="button"
                    disabled={processing}
                    onClick={handleWithdraw}
                    className="rounded-lg border border-amber-300 bg-amber-50 px-3.5 py-2 text-xs font-semibold text-amber-800 hover:bg-amber-100 disabled:opacity-50"
                >
                  기안 회수
                </button>
            )}
            {doc.canRedraft && (
                <Link
                    to={`/approvals/new?redraftOf=${doc.id}`}
                    className="rounded-lg bg-brand px-3.5 py-2 text-xs font-semibold text-white no-underline hover:bg-brand-dark"
                >
                  복사해서 다시 기안
                </Link>
            )}
            {doc.canDelete && (
                <button
                    type="button"
                    disabled={processing}
                    onClick={handleDelete}
                    className="rounded-lg border border-rose-200 bg-rose-50 px-3.5 py-2 text-xs font-semibold text-rose-700 hover:bg-rose-100 disabled:opacity-50"
                >
                  삭제
                </button>
            )}
            <Link
                to="/approvals/inbox"
                className="rounded-lg border border-line bg-white px-3.5 py-2 text-xs font-semibold text-ink no-underline hover:bg-label"
            >
              목록
            </Link>
          </div>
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

        <div className="grid gap-5 lg:grid-cols-[1fr_340px] lg:items-start">
          {/* 좌측: 문서 내용 + 첨부파일 */}
          <div className="grid gap-4 rounded-lg border border-line bg-white p-5">
            <h2 className="border-b border-line pb-2.5 text-sm font-semibold text-ink">문서 내용</h2>

            <dl className="grid gap-3 text-sm">
              <div className="grid gap-1 sm:grid-cols-[130px_1fr]">
                <dt className="text-xs font-semibold text-tool">기안자</dt>
                <dd className="text-ink">
                  {doc.drafterName}
                  {doc.drafterDepartmentName || doc.drafterPositionName ? (
                      <span className="ml-1.5 text-xs text-tool">
                    ({[doc.drafterDepartmentName, doc.drafterPositionName].filter(Boolean).join(' · ')})
                  </span>
                  ) : null}
                </dd>
              </div>

              <div className="grid gap-1 sm:grid-cols-[130px_1fr]">
                <dt className="text-xs font-semibold text-tool">기안일시</dt>
                <dd className="text-ink">{formatDateTime(doc.submittedAt || doc.createdAt)}</dd>
              </div>

              {doc.completedAt && (
                  <div className="grid gap-1 sm:grid-cols-[130px_1fr]">
                    <dt className="text-xs font-semibold text-tool">종결일시</dt>
                    <dd className="text-ink">{formatDateTime(doc.completedAt)}</dd>
                  </div>
              )}

              {orderedKeys.map((key) => {
                const field = fieldByKey.get(key)
                const label = field ? field.fieldName : key
                return (
                    <div
                        key={key}
                        className="grid gap-1 border-t border-line/60 pt-3 sm:grid-cols-[130px_1fr]"
                    >
                      <dt className="text-xs font-semibold text-tool">{label}</dt>
                      <dd>
                        <FieldValueView field={field} value={doc.formData?.[key]} />
                      </dd>
                    </div>
                )
              })}

              <div className="grid gap-1 border-t border-line/60 pt-3 sm:grid-cols-[130px_1fr]">
                <dt className="text-xs font-semibold text-tool">첨부파일</dt>
                <dd>
                  {doc.attachments.length === 0 ? (
                      <span className="text-xs text-tool">없음</span>
                  ) : (
                      <ul className="grid gap-1.5">
                        {doc.attachments.map((file) => (
                            <li key={file.id}>
                              <button
                                  type="button"
                                  onClick={() => handleDownload(file)}
                                  className="inline-flex items-center gap-1.5 text-xs font-semibold text-brand hover:underline"
                              >
                                <span>{file.fileName}</span>
                                <span className="font-normal text-tool">({formatFileSize(file.fileSize)})</span>
                              </button>
                            </li>
                        ))}
                      </ul>
                  )}
                </dd>
              </div>
            </dl>
          </div>

          {/* 우측: 결재선 진행 상태 + 결재 의견·승인/반려 카드 */}
          <aside className="grid gap-4">
            <div className="grid gap-3 rounded-lg border border-line bg-white p-4">
              <h2 className="border-b border-line pb-2.5 text-sm font-semibold text-ink">결재선</h2>

              <ol className="grid gap-2.5">
                {doc.approvers.map((step) => {
                  const badge = APPROVER_STATUS_META[step.status] || {
                    label: step.status,
                    badgeClass: 'bg-slate-100 text-slate-600 border-slate-200',
                  }
                  return (
                      <li
                          key={step.id}
                          className={`grid gap-1 rounded-lg border p-3 ${
                              step.status === 'CURRENT'
                                  ? 'border-brand bg-blue-50/40'
                                  : 'border-line bg-white'
                          }`}
                      >
                        <div className="flex items-center justify-between gap-2">
                          <div className="flex items-center gap-2">
                        <span className="inline-flex h-5 w-5 items-center justify-center rounded-full bg-label text-[11px] font-semibold text-ink">
                          {step.stepOrder}
                        </span>
                            <span className="text-sm font-semibold text-ink">{step.name}</span>
                            {step.positionName && (
                                <span className="text-xs text-tool">{step.positionName}</span>
                            )}
                          </div>
                          <span className={`rounded-full border px-2 py-0.5 text-[11px] font-semibold ${badge.badgeClass}`}>
                        {badge.label}
                      </span>
                        </div>
                        {step.departmentName && (
                            <p className="pl-7 text-[11px] text-tool">{step.departmentName}</p>
                        )}
                        {step.actedAt && (
                            <p className="pl-7 text-[11px] text-tool">{formatDateTime(step.actedAt)}</p>
                        )}
                        {step.comment && (
                            <p className="mt-1 rounded bg-label px-2.5 py-1.5 text-xs text-ink">
                              {step.comment}
                            </p>
                        )}
                      </li>
                  )
                })}
              </ol>

              {doc.references.length > 0 && (
                  <div className="grid gap-2 border-t border-line pt-3">
                    <p className="text-xs font-semibold text-tool">참조</p>
                    <ul className="grid gap-1.5">
                      {doc.references.map((ref) => (
                          <li
                              key={ref.id}
                              className="flex items-center justify-between rounded-md bg-label/50 px-3 py-2 text-xs"
                          >
                      <span className="font-medium text-ink">
                        {ref.name}
                        {ref.departmentName ? (
                            <span className="ml-1 text-tool">({ref.departmentName})</span>
                        ) : null}
                      </span>
                            <span className="rounded bg-slate-200 px-1.5 py-0.5 text-[10px] font-semibold text-slate-600">
                        참조
                      </span>
                          </li>
                      ))}
                    </ul>
                  </div>
              )}
            </div>

            {(doc.canApprove || doc.canReject) && (
                <div className="grid gap-3 rounded-lg border border-brand/40 bg-white p-4">
                  <h2 className="text-sm font-semibold text-ink">결재 의견</h2>
                  <textarea
                      rows={4}
                      maxLength={1000}
                      placeholder="승인 의견(선택) 또는 반려 사유(필수)를 입력하세요"
                      value={comment}
                      onChange={(e) => setComment(e.target.value)}
                      className="rounded-lg border border-line bg-white px-3 py-2 text-sm outline-none focus:border-brand focus:ring-1 focus:ring-brand"
                  />
                  <div className="flex justify-end gap-2">
                    {doc.canReject && (
                        <button
                            type="button"
                            disabled={processing}
                            onClick={handleReject}
                            className="rounded-lg border border-rose-300 bg-white px-4 py-2 text-sm font-semibold text-rose-600 hover:bg-rose-50 disabled:opacity-50"
                        >
                          반려
                        </button>
                    )}
                    {doc.canApprove && (
                        <button
                            type="button"
                            disabled={processing}
                            onClick={handleApprove}
                            className="rounded-lg bg-brand px-5 py-2 text-sm font-semibold text-white hover:bg-brand-dark disabled:opacity-50"
                        >
                          승인
                        </button>
                    )}
                  </div>
                </div>
            )}
          </aside>
        </div>
      </div>
  )
}

export default ApprovalDocumentDetailPage