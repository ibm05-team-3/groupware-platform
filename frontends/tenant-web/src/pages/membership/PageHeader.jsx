import Icon from '../../hr/components/Icon'

/**
 * 멤버쉽 화면 제목줄. 인사관리 화면 제목과 같은 크기·경로·오른쪽 버튼 배치.
 *
 * @author 조휘재
 * 작성일: 2026-12-08
 */
export const headerButton = 'flex h-7 shrink-0 items-center whitespace-nowrap rounded-[3px] bg-brand px-2.5 text-[12.5px] font-semibold text-white hover:bg-brand-dark disabled:cursor-not-allowed disabled:bg-slate-300'

export default function PageHeader({ title, path, children }) {
  return (
    <div className="pt-4">
      <div className="flex items-center">
        <h1 className="text-[22px] font-extrabold tracking-tight">{title}</h1>
        <div className="ml-auto flex items-center gap-1.5 text-xs text-ink/60">
          <Icon name="home" size={13} />
          {path.map((item, index) => (
            <span key={item} className="flex items-center gap-1.5">
              <Icon name="chevron" size={10} />
              <span className={index === path.length - 1 ? 'font-bold text-ink' : ''}>{item}</span>
            </span>
          ))}
        </div>
      </div>
      {children ? <div className="mt-2 flex justify-end gap-1">{children}</div> : null}
    </div>
  )
}
