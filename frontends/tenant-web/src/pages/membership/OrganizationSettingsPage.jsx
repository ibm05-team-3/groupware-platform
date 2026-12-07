import { useEffect } from 'react'

/**
 * 멤버쉽의 조직 설정.
 * 테넌트 기본 정보는 디자인 확인용 예시이다.
 *
 * @author 김정호
 * 작성일: 2026-12-07
 */

/** 저장하는 테넌트 기본 항목만 둔다. 상태는 이 화면에서 항상 사용 중이라 빼 둔다. */
const SAMPLE_TENANT = {
  name: '한빛물산',
  slug: 'hanbit',
  createdAt: '2026-03-02',
}

const FIELDS = [
  ['이름', SAMPLE_TENANT.name],
  ['주소 이름', SAMPLE_TENANT.slug],
  ['만든 날짜', SAMPLE_TENANT.createdAt],
]

const labelClass = 'flex items-center justify-center border-b border-r border-line bg-label px-2 py-1 text-center text-[12.5px] font-bold'
const valueClass = 'flex min-w-0 items-center border-b border-r border-line px-1.5 py-1'

function OrganizationSettingsPage() {
  useEffect(() => {
    document.title = '조직 설정'
  }, [])

  return (
    <div className="flex min-h-full flex-col bg-white text-ink">
      <div className="flex flex-wrap items-start justify-between gap-3 border-b border-line px-4 py-3">
        <h1 className="text-base font-bold">조직 설정</h1>
        <p className="text-[11px] text-tool">조직 &gt; 조직 설정</p>
      </div>

      <section className="px-4 pb-6">
        <h2 className="mb-1.5 mt-4 text-base font-extrabold">테넌트 기본 정보</h2>
        <p className="mb-1.5 text-[11px] text-tool">디자인 확인용 예시입니다.</p>
        <dl className="grid min-w-0 grid-cols-[5.5rem_1fr] border-t border-ink/70 xl:grid-cols-[7.5rem_1fr_7.5rem_1fr]">
          {FIELDS.map(([label, value], index) => (
            <div key={label} className="contents">
              <dt className={labelClass}>{label}</dt>
              <dd className={index === FIELDS.length - 1 && FIELDS.length % 2 === 1 ? `${valueClass} xl:col-span-3` : valueClass}>
                <input className="h-7 w-full min-w-0 rounded-[3px] border border-line bg-slate-100 px-2 text-[12.5px] text-ink/60" value={value} disabled readOnly />
              </dd>
            </div>
          ))}
        </dl>
      </section>
    </div>
  )
}

export default OrganizationSettingsPage
