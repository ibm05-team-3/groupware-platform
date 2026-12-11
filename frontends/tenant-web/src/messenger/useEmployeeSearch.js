/**
 * 직원 검색 목록 (이름·사번). 입력을 잠깐 기다렸다가 hr-service 직원 찾기를 부르고, '더 보기'로 다음 쪽을 붙인다.
 * 결재선 선택, 새 대화와 같은 /hr/employees/directory 를 쓴다.
 */

import { useEffect, useState } from 'react'
import { employeeErrorMessage, listEmployeeDirectory } from '../pages/approval/employeeApi'

const SEARCH_DELAY_MS = 300

export function useEmployeeSearch({ pageSize = 30 } = {}) {
  const [keywordInput, setKeywordInput] = useState('')
  const [keyword, setKeyword] = useState('')
  const [rows, setRows] = useState([])
  const [page, setPage] = useState(0)
  const [totalPages, setTotalPages] = useState(0)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState('')

  useEffect(() => {
    const timer = setTimeout(() => setKeyword(keywordInput), SEARCH_DELAY_MS)
    return () => clearTimeout(timer)
  }, [keywordInput])

  useEffect(() => {
    const controller = new AbortController()
    setLoading(true)
    setError('')
    listEmployeeDirectory({ keyword, page: 0, size: pageSize }, controller.signal)
      .then((result) => {
        setRows(result.content ?? [])
        setPage(result.page ?? 0)
        setTotalPages(result.totalPages ?? 0)
        setLoading(false)
      })
      .catch((failure) => {
        if (controller.signal.aborted) return
        setRows([])
        setTotalPages(0)
        setError(employeeErrorMessage(failure))
        setLoading(false)
      })
    return () => controller.abort()
  }, [keyword, pageSize])

  async function loadMore() {
    setLoading(true)
    setError('')
    try {
      const result = await listEmployeeDirectory({ keyword, page: page + 1, size: pageSize })
      setRows((prev) => [...prev, ...(result.content ?? [])])
      setPage(result.page ?? page + 1)
      setTotalPages(result.totalPages ?? totalPages)
    } catch (failure) {
      setError(employeeErrorMessage(failure))
    } finally {
      setLoading(false)
    }
  }

  return { keywordInput, setKeywordInput, rows, loading, error, hasMore: page + 1 < totalPages, loadMore }
}
