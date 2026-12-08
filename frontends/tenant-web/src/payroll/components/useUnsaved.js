import { useEffect } from 'react'
import { useOutletContext } from 'react-router'

/** 편집 탭의 변경 상태를 급여 메뉴에 전달하고 선택·재조회 전 확인을 제공한다. */
export default function useUnsaved(dirty) {
  const setLayoutDirty = useOutletContext()
  useEffect(() => {
    setLayoutDirty(dirty)
    function beforeUnload(event) {
      event.preventDefault()
      event.returnValue = ''
    }
    if (dirty) window.addEventListener('beforeunload', beforeUnload)
    return () => {
      setLayoutDirty(false)
      window.removeEventListener('beforeunload', beforeUnload)
    }
  }, [dirty, setLayoutDirty])
  return () => !dirty || window.confirm('저장하지 않은 변경이 있어요. 이동할까요?')
}
