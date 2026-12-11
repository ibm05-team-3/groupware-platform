/**
 * 결재함 화면.
 *
 * 기능:
 * - 결재 대기함(기본값) · 기안함 · 완료함 · 참조함 · 전체 문서(관리자) 탭 전환
 * - 상단 탭에 실시간 문서 건수 배지 표시
 * - 문서번호 · 양식 · 제목 · 기안자 · 기안일 · 진행 단계 · 상태 목록 및 페이지네이션
 *
 * @author 문경완
 */

import { useEffect, useState } from 'react'
import { Link, useNavigate, useSearchParams } from 'react-router'
import { getBoxCounts, listDocuments } from './approvalApi'
import {
  APPROVER_STATUS_META,
  DOCUMENT_STATUS_META,
  formatDate,
} from './approvalConstants'
import { useApprovalPermissions } from './approvalPermissions'

/** 결재함 탭 정의 */
const BOX_TABS = [
  { key: 'DRAFT', label: '기안함', countKey: 'draft' },
  { key: 'PENDING', label: '결재 대기함', countKey: 'pending' },
  { key: 'COMPLETED', label: '완료함', countKey: 'completed' },
  { key: 'REFERENCE', label: '참조함', countKey: 'reference' },
  { key: 'ALL', label: '전체 문서', countKey: null },
]

const VALID_BOXES = new Set(BOX_TABS.map((tab) => tab.key))
/** 관리자 권한이 있어야 보이는 탭 */
const ADMIN_ONLY_BOX = 'ALL'
const PAGE_SIZE = 20

/** 목록 우측 '상태' 배지를 현재 탭 문맥에 맞게 결정한다. */
function resolveStatusBadge(box, doc) {
  // 결재 대기함·완료함에서는 문서 전체 상태보다 '내 결재 상태(내 차례/승인/반려)'를 우선 표시한다.
  if ((box === 'PENDING' || box === 'COMPLETED') && doc.myApproverStatus) {
    return APPROVER_STATUS_META[doc.myApproverStatus] || DOCUMENT_STATUS_META[doc.status]
  }
  return DOCUMENT_STATUS_META[doc.status] || {
    label: doc.status,
    badgeClass: 'bg-slate-100 text-slate-600 border-slate-200',
  }
}

function ApprovalInboxPage() {
  const navigate = useNavigate()
  const [searchParams, setSearchParams] = useSearchParams()

  const { ready: permissionsReady, canReadAllDocuments } = useApprovalPermissions()

  const rawBox = (searchParams.get('box') || 'PENDING').toUpperCase()
  // 권한이 없으면 주소에 box=ALL 을 직접 넣어도 결재 대기함으로 돌려보낸다.
  const activeBox =
    VALID_BOXES.has(rawBox) && (rawBox !== ADMIN_ONLY_BOX || canReadAllDocuments) ? rawBox : 'PENDING'
  // box=ALL 로 바로 들어오면 권한을 읽을 때까지 목록을 부르지 않는다. 부르면 관리자에게 대기함이 먼저 비친다.
  const waitingForPermissions = rawBox === ADMIN_ONLY_BOX && !permissionsReady
  const visibleTabs = BOX_TABS.filter((tab) => tab.key !== ADMIN_ONLY_BOX || canReadAllDocuments)
  const pageParam = Number(searchParams.get('page') || '0')
  const currentPage = Number.isInteger(pageParam) && pageParam >= 0 ? pageParam : 0

  const [counts, setCounts] = useState({ draft: 0, pending: 0, completed: 0, reference: 0 })
  const [pageData, setPageData] = useState({
    content: [],
    page: 0,
    size: PAGE_SIZE,
    totalElements: 0,
    totalPages: 0,
    first: true,
    last: true,
  })
  const [loading, setLoading] = useState(true)
  const [errorMessage, setErrorMessage] = useState('')

  useEffect(() => {
    document.title = '결재함 · 전자결재'
  }, [])

  /** 탭별 문서 건수와 현재 탭의 문서 목록을 조회한다. */
  useEffect(() => {
    if (waitingForPermissions) return undefined
    const controller = new AbortController()

    async function load() {
      setLoading(true)
      setErrorMessage('')
      try {
        const [countRes, listRes] = await Promise.all([
          getBoxCounts(controller.signal).catch(() => null),
          listDocuments({ box: activeBox, page: currentPage, size: PAGE_SIZE }, controller.signal),
        ])
        if (countRes) {
          setCounts(countRes)
        }
        setPageData(listRes)
      } catch (error) {
        if (error instanceof DOMException && error.name === 'AbortError') return
        setErrorMessage(error.message)
        setPageData((prev) => ({ ...prev, content: [], totalElements: 0, totalPages: 0 }))
      } finally {
        setLoading(false)
      }
    }

    load()
    return () => controller.abort()
  }, [activeBox, currentPage, waitingForPermissions])

  /** 탭 전환 시 페이지를 0으로 초기화한다. */
  function handleSelectBox(boxKey) {
    setSearchParams({ box: boxKey, page: '0' })
  }

  /** 페이지 이동 */
  function handleChangePage(nextPage) {
    setSearchParams({ box: activeBox, page: String(nextPage) })
  }

  return (
    <div className="grid gap-5">
      {/* 상단 헤더 */}
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="text-xl font-semibold text-ink">결재함</h1>
          <p className="mt-1 text-xs text-tool">내가 기안했거나 결재·참조할 문서를 확인합니다.</p>
        </div>
        <Link
          to="/approvals/new"
          className="rounded-lg bg-brand px-4 py-2 text-sm font-semibold text-white no-underline hover:bg-brand-dark"
        >
          + 새 결재 작성
        </Link>
      </div>

      {/* 결재함 탭 바 */}
      <div className="flex flex-wrap items-center gap-1 border-b border-line">
        {visibleTabs.map((tab) => {
          const isActive = activeBox === tab.key
          const countValue = tab.countKey ? counts[tab.countKey] : null
          return (
            <button
              key={tab.key}
              type="button"
              onClick={() => handleSelectBox(tab.key)}
              className={`inline-flex items-center gap-1.5 border-b-2 px-3.5 py-2.5 text-sm font-semibold transition-colors ${
                isActive
                  ? 'border-brand text-brand'
                  : 'border-transparent text-tool hover:text-ink'
              }`}
            >
              <span>{tab.label}</span>
              {countValue !== null && (
                <span
                  className={`rounded-full px-1.5 py-0.5 text-[11px] leading-none ${
                    tab.key === 'PENDING' && countValue > 0
                      ? 'bg-brand text-white'
                      : 'bg-label text-tool'
                  }`}
                >
                  {countValue}
                </span>
              )}
            </button>
          )
        })}
      </div>

      {/* 에러 배너 */}
      {errorMessage && (
        <div className="rounded-lg border border-rose-200 bg-rose-50 px-4 py-3 text-sm text-rose-700">
          {errorMessage}
        </div>
      )}

      {/* 결재 문서 테이블 */}
      <div className="overflow-x-auto rounded-lg border border-line bg-white">
        <table className="w-full min-w-[720px] border-collapse text-left text-sm">
          <thead className="border-b border-line bg-label text-xs font-semibold text-tool">
            <tr>
              <th className="px-4 py-3">문서번호</th>
              <th className="px-4 py-3">양식</th>
              <th className="px-4 py-3">제목</th>
              <th className="px-4 py-3">기안자</th>
              <th className="px-4 py-3">기안일</th>
              <th className="px-4 py-3">진행</th>
              <th className="px-4 py-3 text-center">상태</th>
            </tr>
          </thead>
          <tbody className="divide-y divide-line">
            {loading ? (
              <tr>
                <td colSpan={7} className="px-4 py-12 text-center text-xs text-tool">
                  결재 문서 목록을 불러오는 중입니다...
                </td>
              </tr>
            ) : pageData.content.length === 0 ? (
              <tr>
                <td colSpan={7} className="px-4 py-12 text-center text-xs text-tool">
                  표시할 결재 문서가 없습니다.
                </td>
              </tr>
            ) : (
              pageData.content.map((doc) => {
                const badge = resolveStatusBadge(activeBox, doc)
                const progressText = doc.totalSteps > 0
                  ? `${doc.currentStep} / ${doc.totalSteps} 단계`
                  : '-'
                return (
                  <tr
                    key={doc.id}
                    onClick={() => navigate(`/approvals/documents/${doc.id}`)}
                    className="cursor-pointer hover:bg-label/50"
                  >
                    <td className="px-4 py-3 font-mono text-xs text-tool">
                      {doc.docNo || '임시저장'}
                    </td>
                    <td className="px-4 py-3 text-xs font-medium text-ink">{doc.formName}</td>
                    <td className="px-4 py-3 font-semibold text-ink">
                      <span className="hover:text-brand hover:underline">{doc.title}</span>
                    </td>
                    <td className="px-4 py-3 text-xs text-ink">
                      {doc.drafterName}
                      {doc.drafterDepartmentName ? (
                        <span className="ml-1 text-tool">({doc.drafterDepartmentName})</span>
                      ) : null}
                    </td>
                    <td className="px-4 py-3 text-xs text-tool">
                      {formatDate(doc.submittedAt || doc.createdAt)}
                    </td>
                    <td className="px-4 py-3 text-xs text-tool">{progressText}</td>
                    <td className="px-4 py-3 text-center">
                      <span
                        className={`inline-block rounded-full border px-2.5 py-0.5 text-[11px] font-semibold ${badge.badgeClass}`}
                      >
                        {badge.label}
                      </span>
                    </td>
                  </tr>
                )
              })
            )}
          </tbody>
        </table>
      </div>

      {/* 하단 총 건수 및 페이지네이션 */}
      <div className="flex items-center justify-between text-xs text-tool">
        <span>총 {pageData.totalElements}건</span>
        {pageData.totalPages > 1 && (
          <div className="flex items-center gap-2">
            <button
              type="button"
              disabled={pageData.first}
              onClick={() => handleChangePage(pageData.page - 1)}
              className="rounded border border-line bg-white px-3 py-1 font-medium text-ink hover:bg-label disabled:opacity-40"
            >
              이전
            </button>
            <span>
              {pageData.page + 1} / {pageData.totalPages}
            </span>
            <button
              type="button"
              disabled={pageData.last}
              onClick={() => handleChangePage(pageData.page + 1)}
              className="rounded border border-line bg-white px-3 py-1 font-medium text-ink hover:bg-label disabled:opacity-40"
            >
              다음
            </button>
          </div>
        )}
      </div>
    </div>
  )
}

export default ApprovalInboxPage