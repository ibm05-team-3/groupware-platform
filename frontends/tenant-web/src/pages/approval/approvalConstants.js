/**
 * 전자결재 화면 공통 상수, 상태 배지 스타일 및 포맷 유틸리티.
 *
 * @author 문경완
 */

/** 양식 관리 화면에서 선택 가능한 입력 필드 유형 목록 */
export const FIELD_TYPE_OPTIONS = [
  { value: 'TEXT', label: '텍스트 (한 줄)' },
  { value: 'TEXTAREA', label: '텍스트 (여러 줄)' },
  { value: 'DATE', label: '날짜' },
  { value: 'NUMBER', label: '숫자' },
  { value: 'SELECT', label: '선택 (드롭다운)' },
  { value: 'ITEM_LIST', label: '내역 목록 (행 추가)' },
]

/** ITEM_LIST 유형 선택 시 기본으로 채워지는 컬럼 정의 */
export const DEFAULT_ITEM_LIST_OPTIONS = {
  columns: [
    { key: 'item_name', label: '항목', type: 'TEXT' },
    { key: 'amount', label: '금액(원)', type: 'NUMBER' },
  ],
  sum_key: 'amount',
}

/**
 * 결재선 하나에 지정할 수 있는 결재자 최대 인원.
 * approval-service 의 ApprovalDocumentUpsertRequest·ApprovalLineUpsertRequest @Size(max) 값과 같아야 한다.
 */
export const MAX_APPROVERS = 10

/** 결재 문서 상태별 라벨 및 배지 스타일 */
export const DOCUMENT_STATUS_META = {
  DRAFT: { label: '임시저장', badgeClass: 'bg-slate-100 text-slate-700 border-slate-200' },
  IN_PROGRESS: { label: '진행중', badgeClass: 'bg-blue-50 text-brand border-blue-200' },
  APPROVED: { label: '승인', badgeClass: 'bg-emerald-50 text-emerald-700 border-emerald-200' },
  REJECTED: { label: '반려', badgeClass: 'bg-rose-50 text-rose-700 border-rose-200' },
  WITHDRAWN: { label: '회수', badgeClass: 'bg-amber-50 text-amber-700 border-amber-200' },
}

/** 개별 결재자·참조자 상태별 라벨 및 배지 스타일 */
export const APPROVER_STATUS_META = {
  PENDING: { label: '대기', badgeClass: 'bg-slate-100 text-slate-600 border-slate-200' },
  CURRENT: { label: '내 차례', badgeClass: 'bg-blue-50 text-brand border-blue-200' },
  APPROVED: { label: '승인', badgeClass: 'bg-emerald-50 text-emerald-700 border-emerald-200' },
  REJECTED: { label: '반려', badgeClass: 'bg-rose-50 text-rose-700 border-rose-200' },
  SKIPPED: { label: '생략', badgeClass: 'bg-slate-100 text-slate-400 border-slate-200' },
}

/** ISO-8601 시각 문자열을 "YYYY-MM-DD" 형식으로 변환한다. */
export function formatDate(isoString) {
  if (!isoString) return '-'
  const date = new Date(isoString)
  if (Number.isNaN(date.getTime())) return '-'
  const y = date.getFullYear()
  const m = String(date.getMonth() + 1).padStart(2, '0')
  const d = String(date.getDate()).padStart(2, '0')
  return `${y}-${m}-${d}`
}

/** ISO-8601 시각 문자열을 "YYYY-MM-DD HH:mm" 형식으로 변환한다. */
export function formatDateTime(isoString) {
  if (!isoString) return '-'
  const date = new Date(isoString)
  if (Number.isNaN(date.getTime())) return '-'
  const hh = String(date.getHours()).padStart(2, '0')
  const mm = String(date.getMinutes()).padStart(2, '0')
  return `${formatDate(isoString)} ${hh}:${mm}`
}

/** 바이트 단위 파일 크기를 읽기 쉬운 문자열(B / KB / MB)로 변환한다. */
export function formatFileSize(bytes) {
  if (typeof bytes !== 'number' || Number.isNaN(bytes) || bytes < 0) return '0 B'
  if (bytes < 1024) return `${bytes} B`
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`
  return `${(bytes / (1024 * 1024)).toFixed(1)} MB`
}