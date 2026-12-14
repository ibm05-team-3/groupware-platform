/** [마스터-디테일] 목록과 선택 상세를 회사 화면 안에 배치한다. */
export default function MasterDetail({ master, children, wideMaster = false, balanced = false }) {
  return <div className={'grid min-h-0 items-start gap-3 ' + (wideMaster
    ? 'xl:grid-cols-[minmax(0,3fr)_minmax(22rem,1fr)]' : balanced
      ? 'xl:grid-cols-[minmax(0,55fr)_minmax(22rem,45fr)]' : 'xl:grid-cols-[minmax(0,2fr)_minmax(0,3fr)]')}>
    <div className="flex min-h-0 min-w-0 flex-col gap-2">{master}</div>
    <section aria-label="선택 상세" className="min-h-0 min-w-0 space-y-3 border border-line bg-white p-4">{children}</section>
  </div>
}
