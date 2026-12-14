import { useEffect } from 'react'

/** [알림] 작업 결과를 화면 흐름 밖에 띄운다. 후속 작업이 필요한 경우 닫기까지 유지한다. */
export default function Toast({ children, persistent = false, onClose }) {
  useEffect(() => {
    if (!children || persistent) return undefined
    const timer = window.setTimeout(onClose, 3000)
    return () => window.clearTimeout(timer)
  }, [children, persistent, onClose])

  if (!children) return null
  return <div className="no-print fixed top-20 right-5 z-40 flex max-w-[min(30rem,calc(100vw-2.5rem))] items-start gap-4 rounded border border-line bg-white p-3 shadow-lg">
    <div role="status" className="space-y-1">{children}</div>
    {persistent && <button type="button" className="shrink-0 font-medium text-brand" onClick={onClose}>닫기</button>}
  </div>
}
