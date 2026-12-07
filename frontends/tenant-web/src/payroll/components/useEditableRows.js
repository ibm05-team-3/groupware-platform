import { useCallback, useRef, useState } from 'react'

/** 서버 원본과 입력을 비교해 C/U/D를 유지한다. 전송 순서로 필드 오류와 그리드 행을 연결한다. */
export default function useEditableRows() {
  const [rows, setRows] = useState([])
  const [errors, setErrors] = useState({})
  const nextKey = useRef(0)
  const reset = useCallback((values = []) => {
    setRows(values.map((value) => ({ ...value, key: String(value.id ?? value.elementId), original: value, rowStatus: '' })))
    setErrors({})
  }, [])
  function add(values) {
    const created = values.map((value) => ({ ...value, key: 'new-' + ++nextKey.current, rowStatus: 'C' }))
    setRows((current) => [...created, ...current])
  }
  function update(key, fields) {
    setRows((current) => current.map((row) => {
      if (row.key !== key || row.rowStatus === 'D') return row
      const next = { ...row, ...fields }
      if (row.original) next.rowStatus = Object.keys(row.original).some((field) => !Object.is(next[field], row.original[field])) ? 'U' : ''
      return next
    }))
    setErrors((current) => ({ ...current, [key]: [] }))
  }
  function toggleDelete(keys) {
    setRows((current) => current.flatMap((row) => {
      if (!keys.has(row.key)) return [row]
      if (row.rowStatus === 'C') return []
      if (row.rowStatus === 'D') return [{ ...row, rowStatus: row.previousStatus, previousStatus: undefined }]
      return [{ ...row, previousStatus: row.rowStatus, rowStatus: 'D' }]
    }))
  }
  function mapErrors(errors, submitted, resolve = (error) => error.rowIndex) {
    const mapped = {}
    for (const failure of errors ?? []) {
      const key = submitted[resolve(failure)]?.key
      if (key != null) (mapped[key] ??= []).push(failure.field.split('.').at(-1))
    }
    setErrors(mapped)
  }
  return { rows, changes: rows.filter((row) => row.rowStatus), errors, reset, add, update, toggleDelete, mapErrors }
}
