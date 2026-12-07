import { useEffect } from 'react'
import AdminScreen from './AdminScreen.jsx'

/** 없는 주소. 왼쪽 메뉴는 index.css 의 side-menu 를 쓴다. */
function ScreenPage({ title, sections = [] }) {
  useEffect(() => {
    document.title = title
  }, [title])

  return (
    <AdminScreen sections={sections}>
      <h1 className="text-base font-bold text-ink">{title}</h1>
      <section className="mt-4 flex min-h-64 items-center justify-center rounded-lg border border-dashed border-line bg-label px-4 py-16 text-center">
        <p className="text-[13px] text-tool">표시할 내용이 없습니다.</p>
      </section>
    </AdminScreen>
  )
}

export default ScreenPage
