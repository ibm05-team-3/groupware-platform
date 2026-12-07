/** [마스터-디테일] 목록과 선택 상세를 회사 화면 안에 배치한다. */
export default function MasterDetail({ master, children, wideMaster = false }) {
  return <div className={'grid items-start gap-3 ' + (wideMaster
    ? 'xl:grid-cols-[minmax(0,3fr)_minmax(19rem,1fr)]' : 'xl:grid-cols-[minmax(0,2fr)_minmax(0,3fr)]')}>
    <div className="min-w-0 space-y-2">{master}</div>
    <section aria-label="선택 상세" className="min-w-0 space-y-3 border border-line bg-white p-4">{children}</section>
  </div>
}
