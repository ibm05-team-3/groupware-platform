import { useEffect, useRef, useState } from 'react'
import AdminScreen from './AdminScreen.jsx'

const BACKEND_API_BASE_URL = import.meta.env.VITE_BACKEND_API_BASE_URL
const FAQ_URL = `${BACKEND_API_BASE_URL}/ai-service/platform/permission-faq`

const FILE_STATUSES = ['검색 가능', '올림', '파싱 중', '실패']

const STATUS_DETAILS = {
  '검색 가능': '파싱이 끝나 검색에 포함됩니다.',
  '올림': '올렸고 아직 파싱하지 않았습니다.',
  '파싱 중': '파싱이 진행 중입니다.',
  '실패': '파싱하지 못했습니다.',
}

/** 응답 JSON. 본문이 없거나 형식이 아니면 빈 객체다. */
async function readBody(response) {
  const text = await response.text()
  if (!text) return {}
  try {
    return JSON.parse(text)
  } catch {
    return {}
  }
}

/** 실패 본문을 화면에 적을 문장으로 바꾼다. */
function failureMessage(status, body, fallback) {
  if (status === 401 || status === 403 || body.code === 'ACCESS_DENIED') return '본사 권한이 없습니다.'
  if (body.code === 'NOT_MARKDOWN' || body.code === 'INVALID_MARKDOWN') return '마크다운 파일만 올릴 수 있습니다.'
  if (body.code === 'FILE_TOO_LARGE') return '파일이 너무 큽니다.'
  if (body.code === 'TOO_MANY_FILES') return '파일은 1개에서 20개까지 올릴 수 있습니다.'
  if (body.code === 'DUPLICATE_FILE') return '같은 이름의 파일이 두 번 들어 있습니다.'
  if (body.code === 'DOCUMENT_NOT_FOUND') return '파일을 찾지 못했습니다.'
  if (body.code === 'PARSE_NOT_ALLOWED') return '올린 파일만 파싱할 수 있습니다.'
  return body.detail || fallback
}

/** 받은 마크다운을 파일로 저장한다. */
function saveBlob(blob, fileName) {
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = fileName
  document.body.appendChild(link)
  link.click()
  link.remove()
  URL.revokeObjectURL(url)
}

/** 권한 FAQ 업로드. 목록·업로드·파싱·청크 조회는 본사 API를 호출한다. */
export function PermissionFaqUploadPage({ title, sections = [] }) {
  const [documents, setDocuments] = useState([])
  const [listBusy, setListBusy] = useState(true)
  const [pageMessage, setPageMessage] = useState('')
  const [actionBusy, setActionBusy] = useState(false)
  const [checkedIds, setCheckedIds] = useState([])
  const [fileNameDraft, setFileNameDraft] = useState('')
  const [statusDraft, setStatusDraft] = useState('')
  const [fileNameQuery, setFileNameQuery] = useState('')
  const [statusQuery, setStatusQuery] = useState('')
  const [adderOpen, setAdderOpen] = useState(false)
  const [dragging, setDragging] = useState(false)
  const [dropMessage, setDropMessage] = useState('')
  const [stagedFiles, setStagedFiles] = useState([])
  const [uploadedNames, setUploadedNames] = useState(null)
  const [uploadBusy, setUploadBusy] = useState(false)
  const [questionDraft, setQuestionDraft] = useState('')
  const [chunkHits, setChunkHits] = useState(null)
  const [chunkMessage, setChunkMessage] = useState('')
  const [chunkBusy, setChunkBusy] = useState(false)
  const addInputRef = useRef(null)
  const allCheckboxRef = useRef(null)
  const loadSeq = useRef(0)

  useEffect(() => {
    document.title = title
  }, [title])

  async function loadDocuments(fileName, status) {
    const seq = loadSeq.current + 1
    loadSeq.current = seq
    setListBusy(true)
    try {
      const params = new URLSearchParams()
      if (fileName !== '') params.set('fileName', fileName)
      if (status !== '') params.set('status', status)
      const query = params.toString()
      const response = await fetch(`${FAQ_URL}/documents${query ? `?${query}` : ''}`, {
        credentials: 'include',
      })
      const body = await readBody(response)
      if (seq !== loadSeq.current) return
      if (!response.ok) {
        setPageMessage(failureMessage(response.status, body, '목록을 불러오지 못했습니다.'))
        return
      }
      const items = Array.isArray(body.items) ? body.items : []
      setDocuments(items)
      setCheckedIds((current) => current.filter((id) => items.some((item) => item.id === id)))
      setPageMessage('')
    } catch {
      if (seq === loadSeq.current) setPageMessage('목록을 불러오지 못했습니다.')
    } finally {
      if (seq === loadSeq.current) setListBusy(false)
    }
  }

  useEffect(() => {
    loadDocuments('', '')
  }, [])

  const visibleDocuments = documents
  const visibleCheckedIds = visibleDocuments
    .filter((document) => checkedIds.includes(document.id))
    .map((document) => document.id)
  const checkedCount = visibleCheckedIds.length
  const allChecked = visibleDocuments.length > 0 && checkedCount === visibleDocuments.length
  const canParse = visibleDocuments.some((item) => visibleCheckedIds.includes(item.id) && item.status === '올림')

  useEffect(() => {
    if (allCheckboxRef.current) {
      allCheckboxRef.current.indeterminate = checkedCount > 0 && !allChecked
    }
  }, [allChecked, checkedCount])

  useEffect(() => {
    if (!adderOpen) return undefined
    function closeOnEscape(event) {
      if (event.key === 'Escape') setAdderOpen(false)
    }
    document.addEventListener('keydown', closeOnEscape)
    return () => document.removeEventListener('keydown', closeOnEscape)
  }, [adderOpen])

  function stageFiles(files) {
    const incoming = [...files].filter((file) => (
      file.name.toLowerCase().endsWith('.md') || file.type === 'text/markdown'
    ))
    if (incoming.length === 0) {
      setDropMessage('마크다운 파일만 올릴 수 있습니다.')
      return
    }
    setStagedFiles((current) => {
      const byName = new Map(current.map((file) => [file.name, file]))
      incoming.forEach((file) => byName.set(file.name, file))
      return [...byName.values()]
    })
    setDragging(false)
    setDropMessage('')
  }

  function addChosenFiles(event) {
    stageFiles(event.target.files ?? [])
    event.target.value = ''
  }

  async function uploadStaged() {
    if (stagedFiles.length === 0 || uploadBusy) return
    setUploadBusy(true)
    setDropMessage('')
    try {
      const body = new FormData()
      stagedFiles.forEach((file) => body.append('files', file))
      const response = await fetch(`${FAQ_URL}/documents`, {
        method: 'POST',
        credentials: 'include',
        body,
      })
      const result = await readBody(response)
      if (response.status === 201) {
        const names = Array.isArray(result.items) ? result.items.map((item) => item.fileName) : []
        setUploadedNames(names)
        setStagedFiles([])
        await loadDocuments(fileNameQuery, statusQuery)
        return
      }
      setDropMessage(failureMessage(response.status, result, '파일을 올리지 못했습니다.'))
    } catch {
      setDropMessage('파일을 올리지 못했습니다.')
    } finally {
      setUploadBusy(false)
    }
  }

  function searchDocuments(event) {
    event.preventDefault()
    const fileName = fileNameDraft.trim()
    setFileNameQuery(fileName)
    setStatusQuery(statusDraft)
    loadDocuments(fileName, statusDraft)
  }

  function resetSearch() {
    setFileNameDraft('')
    setStatusDraft('')
    setFileNameQuery('')
    setStatusQuery('')
    loadDocuments('', '')
  }

  function toggleAll() {
    const visibleIds = visibleDocuments.map((document) => document.id)
    setCheckedIds(allChecked
      ? checkedIds.filter((id) => !visibleIds.includes(id))
      : [...new Set([...checkedIds, ...visibleIds])])
  }

  function toggleOne(id) {
    setCheckedIds((current) => (
      current.includes(id) ? current.filter((item) => item !== id) : [...current, id]
    ))
  }

  async function deleteChecked() {
    if (visibleCheckedIds.length === 0 || actionBusy) return
    setActionBusy(true)
    setPageMessage('')
    try {
      const response = await fetch(`${FAQ_URL}/documents`, {
        method: 'DELETE',
        headers: { 'Content-Type': 'application/json' },
        credentials: 'include',
        body: JSON.stringify({ ids: visibleCheckedIds }),
      })
      if (response.status === 204) {
        setCheckedIds([])
        await loadDocuments(fileNameQuery, statusQuery)
        return
      }
      const body = await readBody(response)
      setPageMessage(failureMessage(response.status, body, '파일을 지우지 못했습니다.'))
    } catch {
      setPageMessage('파일을 지우지 못했습니다.')
    } finally {
      setActionBusy(false)
    }
  }

  async function parseChecked() {
    const ids = visibleDocuments
      .filter((item) => visibleCheckedIds.includes(item.id) && item.status === '올림')
      .map((item) => item.id)
    if (ids.length === 0 || actionBusy) return
    setActionBusy(true)
    setPageMessage('')
    try {
      const response = await fetch(`${FAQ_URL}/documents/parse`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        credentials: 'include',
        body: JSON.stringify({ ids }),
      })
      const body = await readBody(response)
      if (response.ok) {
        await loadDocuments(fileNameQuery, statusQuery)
        return
      }
      setPageMessage(failureMessage(response.status, body, '파싱하지 못했습니다.'))
    } catch {
      setPageMessage('파싱하지 못했습니다.')
    } finally {
      setActionBusy(false)
    }
  }

  async function downloadChecked() {
    const selected = visibleDocuments.filter((item) => visibleCheckedIds.includes(item.id))
    if (selected.length === 0 || actionBusy) return
    setActionBusy(true)
    setPageMessage('')
    try {
      for (const item of selected) {
        const response = await fetch(`${FAQ_URL}/documents/${item.id}/file`, {
          credentials: 'include',
        })
        if (!response.ok) {
          const body = await readBody(response)
          setPageMessage(failureMessage(response.status, body, '파일을 받지 못했습니다.'))
          return
        }
        saveBlob(await response.blob(), item.fileName)
      }
    } catch {
      setPageMessage('파일을 받지 못했습니다.')
    } finally {
      setActionBusy(false)
    }
  }

  async function searchChunks(event) {
    event.preventDefault()
    const question = questionDraft.trim()
    if (question === '' || chunkBusy) return
    setChunkBusy(true)
    setChunkMessage('')
    try {
      const response = await fetch(`${FAQ_URL}/chunks?question=${encodeURIComponent(question)}`, {
        credentials: 'include',
      })
      const body = await readBody(response)
      if (!response.ok) {
        setChunkHits(null)
        setChunkMessage(failureMessage(response.status, body, '청크를 조회하지 못했습니다.'))
        return
      }
      setChunkHits(Array.isArray(body.items) ? body.items : [])
    } catch {
      setChunkHits(null)
      setChunkMessage('청크를 조회하지 못했습니다.')
    } finally {
      setChunkBusy(false)
    }
  }

  return (
    <AdminScreen sections={sections}>
      <h1 className="text-base font-bold text-ink">{title}</h1>
      <p className="mt-2 max-w-3xl text-[13px] text-tool">
        모든 회사에 같이 쓰는 역할 설명입니다. 올린 파일은 파싱 뒤에만 검색됩니다.
      </p>
      {pageMessage !== '' && <p className="mt-2 text-[13px] text-ink">{pageMessage}</p>}

      <div className="mt-4">
        <div className="flex flex-wrap gap-2">
          <button
            type="submit"
            form="faq-filter"
            className="rounded-lg bg-brand px-3 py-1.5 text-[13px] font-semibold text-white hover:bg-brand-dark"
          >
            조회
          </button>
          <button
            type="button"
            onClick={resetSearch}
            className="rounded-lg border border-line bg-white px-3 py-1.5 text-[13px] font-semibold text-ink"
          >
            조회 초기화
          </button>
        </div>
        <form id="faq-filter" onSubmit={searchDocuments} className="mt-2 rounded-lg border border-line bg-white">
          <table className="w-full text-left text-[13px]">
            <tbody>
              <tr>
                <th className="w-16 bg-label px-3 py-2 font-medium text-ink">상태</th>
                <td className="px-3 py-2">
                  <div className="flex flex-wrap gap-x-3 gap-y-1">
                    <label className="flex items-center gap-1.5 text-ink">
                      <input
                        type="radio"
                        name="status"
                        className="accent-brand"
                        checked={statusDraft === ''}
                        onChange={() => setStatusDraft('')}
                      />
                      전체
                    </label>
                    {FILE_STATUSES.map((status) => (
                      <label key={status} className="flex items-center gap-1.5 text-ink">
                        <input
                          type="radio"
                          name="status"
                          className="accent-brand"
                          checked={statusDraft === status}
                          onChange={() => setStatusDraft(status)}
                        />
                        {status}
                      </label>
                    ))}
                  </div>
                </td>
                <th className="w-24 bg-label px-3 py-2 font-medium text-ink">파일명</th>
                <td className="px-3 py-2">
                  <input
                    id="faq-file-name"
                    name="fileName"
                    type="text"
                    value={fileNameDraft}
                    onChange={(event) => setFileNameDraft(event.target.value)}
                    placeholder="파일 이름"
                    className="w-full rounded border border-line bg-white px-2 py-1 text-[13px] font-normal text-ink outline-none focus:border-brand"
                  />
                </td>
              </tr>
            </tbody>
          </table>
        </form>
        <div className="mt-2 flex flex-wrap gap-2">
          <button
            type="button"
            onClick={() => {
              setDropMessage('')
              setDragging(false)
              setStagedFiles([])
              setUploadedNames(null)
              setAdderOpen(true)
            }}
            className="rounded-lg bg-brand px-3 py-1.5 text-[13px] font-semibold text-white hover:bg-brand-dark"
          >
            파일 추가
          </button>
          <button
            type="button"
            disabled={checkedCount === 0 || actionBusy}
            onClick={deleteChecked}
            className="rounded-lg border border-line bg-white px-3 py-1.5 text-[13px] font-semibold text-ink disabled:opacity-60"
          >
            파일 삭제
          </button>
          <button
            type="button"
            disabled={!canParse || actionBusy}
            onClick={parseChecked}
            className="rounded-lg border border-line bg-white px-3 py-1.5 text-[13px] font-semibold text-ink disabled:opacity-60"
          >
            파싱
          </button>
          <button
            type="button"
            disabled={checkedCount === 0 || actionBusy}
            onClick={downloadChecked}
            className="rounded-lg border border-line bg-white px-3 py-1.5 text-[13px] font-semibold text-ink disabled:opacity-60"
          >
            다운로드
          </button>
        </div>
        <div className="mt-2 rounded-lg border border-line bg-white">
          <table className="w-full text-left text-[13px]">
            <thead className="border-b border-line bg-label text-tool">
              <tr>
                <th className="w-10 px-3 py-2 font-medium">
                  <input
                    ref={allCheckboxRef}
                    type="checkbox"
                    className="accent-brand"
                    aria-label="전체 선택"
                    checked={allChecked}
                    disabled={visibleDocuments.length === 0}
                    onChange={toggleAll}
                  />
                </th>
                <th className="px-4 py-2 font-medium">파일</th>
                <th className="px-4 py-2 font-medium">버전</th>
                <th className="px-4 py-2 font-medium">상태</th>
                <th className="px-4 py-2 font-medium">상태 설명</th>
              </tr>
            </thead>
            <tbody>
              {visibleDocuments.length === 0 && (
                <tr>
                  <td colSpan={5} className="px-4 py-3 text-tool">
                    {listBusy
                      ? '목록을 불러오는 중입니다.'
                      : (fileNameQuery !== '' || statusQuery !== '' ? '조회된 파일이 없습니다.' : '올린 파일이 없습니다.')}
                  </td>
                </tr>
              )}
              {visibleDocuments.map((document) => (
                <tr key={document.id} className="border-b border-line last:border-b-0">
                  <td className="px-3 py-3">
                    <input
                      type="checkbox"
                      className="accent-brand"
                      aria-label={`${document.fileName} 선택`}
                      checked={checkedIds.includes(document.id)}
                      onChange={() => toggleOne(document.id)}
                    />
                  </td>
                  <td className="px-4 py-3">{document.fileName}</td>
                  <td className="px-4 py-3">{document.version}</td>
                  <td className="px-4 py-3">{document.status}</td>
                  <td className="px-4 py-3">{document.note || STATUS_DETAILS[document.status]}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
        <section className="mt-4">
          <h2 className="text-[13px] font-semibold text-ink">질문으로 보는 청크</h2>
          <p className="mt-1 text-[13px] text-tool">검색 가능한 파일에서 최대 3개까지 보여 줍니다.</p>
          <form className="mt-2 flex flex-wrap gap-2" onSubmit={searchChunks}>
            <input
              id="faq-chunk-question"
              type="text"
              aria-label="질문"
              value={questionDraft}
              onChange={(event) => setQuestionDraft(event.target.value)}
              placeholder="질문을 입력하세요"
              className="min-w-0 flex-1 rounded border border-line bg-white px-2 py-1.5 text-[13px] text-ink outline-none focus:border-brand"
            />
            <button
              type="submit"
              disabled={questionDraft.trim() === '' || chunkBusy}
              className="rounded-lg bg-brand px-3 py-1.5 text-[13px] font-semibold text-white hover:bg-brand-dark disabled:opacity-60"
            >
              조회
            </button>
          </form>
          {chunkMessage !== '' && <p className="mt-2 text-[13px] text-ink">{chunkMessage}</p>}
          {chunkHits && chunkHits.length === 0 && (
            <p className="mt-2 text-[13px] text-tool">나온 청크가 없습니다.</p>
          )}
          {chunkHits && chunkHits.length > 0 && (
            <ol className="mt-2 grid gap-2">
              {chunkHits.map((chunk, index) => (
                <li key={`${chunk.fileName}-${chunk.heading}-${index}`} className="rounded-lg border border-line bg-white p-3">
                  <p className="text-[13px] font-semibold text-ink">{chunk.fileName}</p>
                  <p className="mt-1 text-[13px] text-ink">{chunk.heading}</p>
                  <p className="mt-2 whitespace-pre-line text-[13px] text-tool">{chunk.text}</p>
                </li>
              ))}
            </ol>
          )}
        </section>
      </div>

      {adderOpen && (
        <div
          className="fixed inset-0 z-40 flex items-center justify-center bg-ink/40 px-4"
          onClick={() => setAdderOpen(false)}
        >
          <div
            role="dialog"
            aria-modal="true"
            aria-labelledby="faq-drop-title"
            className="grid w-full max-w-md gap-4 rounded-lg border border-line bg-white p-5"
            onClick={(event) => event.stopPropagation()}
          >
            <h2 id="faq-drop-title" className="text-base font-bold text-ink">
              {uploadedNames ? '업로드 완료' : '파일 추가'}
            </h2>
            {uploadedNames ? (
              <ul className="grid gap-1 text-[13px] text-ink">
                {uploadedNames.map((fileName) => (
                  <li key={fileName}>{fileName}</li>
                ))}
              </ul>
            ) : (
              <>
                <input
                  ref={addInputRef}
                  type="file"
                  accept=".md,text/markdown"
                  multiple
                  className="hidden"
                  onChange={addChosenFiles}
                />
                <button
                  type="button"
                  onClick={() => addInputRef.current?.click()}
                  onDragOver={(event) => {
                    event.preventDefault()
                    setDragging(true)
                  }}
                  onDragLeave={() => setDragging(false)}
                  onDrop={(event) => {
                    event.preventDefault()
                    stageFiles(event.dataTransfer.files)
                  }}
                  className={dragging
                    ? 'rounded-lg border-2 border-dashed border-brand bg-label px-4 py-10 text-[13px] font-semibold text-ink'
                    : 'rounded-lg border-2 border-dashed border-line bg-white px-4 py-10 text-[13px] font-semibold text-ink'}
                >
                  마크다운 파일을 여기에 놓으세요
                </button>
                {stagedFiles.length > 0 && (
                  <ul className="grid gap-1 text-[13px] text-ink">
                    {stagedFiles.map((file) => (
                      <li key={file.name}>{file.name}</li>
                    ))}
                  </ul>
                )}
                {dropMessage !== '' && <p className="text-[13px] text-ink">{dropMessage}</p>}
              </>
            )}
            <div className="flex justify-end gap-2">
              <button
                type="button"
                onClick={() => setAdderOpen(false)}
                className="rounded-lg border border-line bg-white px-3 py-1.5 text-[13px] font-semibold text-ink"
              >
                닫기
              </button>
              <button
                type="button"
                disabled={uploadedNames !== null || stagedFiles.length === 0 || uploadBusy}
                onClick={uploadStaged}
                className="rounded-lg bg-brand px-3 py-1.5 text-[13px] font-semibold text-white hover:bg-brand-dark disabled:opacity-60"
              >
                {uploadedNames ? '업로드 완료' : '업로드'}
              </button>
            </div>
          </div>
        </div>
      )}

    </AdminScreen>
  )
}
