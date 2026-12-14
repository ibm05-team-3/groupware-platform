import type { ButtonHTMLAttributes, ReactNode } from 'react'
import { useLocation } from 'react-router'
import { toggleFavorite, useFavorites } from '../hooks/useFavorites'
import Icon from './Icon'
import { PAGE_HELP } from './pageHelp'

/** 제목 옆 아이콘: ☆ 즐겨찾기(왼쪽 메뉴 맨 위에 추가/해제) · ? 이 화면 도움말 */
function PageTitleIcons({ helpLines, favorite: showFavorite = true }: { helpLines?: string[]; favorite?: boolean }) {
  // 라우터는 대소문자·끝 / 를 가리지 않으므로 /HR/Jobs/ 로 열어도 메뉴 주소(/hr/jobs)로 맞춘다
  const path = useLocation().pathname.toLowerCase().replace(/\/+$/, '')
  const favorite = useFavorites().includes(path)
  const help = helpLines ?? PAGE_HELP[path]

  const iconButton = 'flex items-center rounded p-0.5 hover:bg-slate-100'
  return (
    <span className="no-print relative ml-2 flex items-center gap-1">
      {showFavorite && <button
        type="button"
        title={favorite ? '즐겨찾기 해제' : '즐겨찾기 추가'}
        aria-label={favorite ? '즐겨찾기 해제' : '즐겨찾기 추가'}
        aria-pressed={favorite}
        onClick={() => toggleFavorite(path)}
        className={`${iconButton} ${favorite ? 'text-amber-400 [&_path]:fill-current' : 'text-slate-300 hover:text-amber-400'}`}
      >
        <Icon name="star" size={18} />
      </button>}
      {/* 도움말: 아이콘에 마우스를 올리거나(키보드는 Tab 으로 포커스) 하면 설명창이 뜨고, 벗어나면 닫힌다 */}
      {help && (
        <span className="group relative flex">
          <button
            type="button"
            aria-label="도움말"
            aria-describedby="page-help"
            className={`${iconButton} text-slate-300 group-hover:text-brand group-focus-within:text-brand`}
          >
            <Icon name="help" size={18} />
          </button>
          {/* pt-2: 아이콘과 설명창 사이 틈을 지나갈 때도 닫히지 않게 */}
          <div className="absolute left-0 top-full z-50 hidden pt-2 group-hover:block group-focus-within:block">
            <div id="page-help" role="tooltip" className="w-[420px] rounded border border-line bg-white p-4 text-[13px] shadow-lg">
              <div className="mb-2 font-bold">도움말</div>
              <ul className="list-disc space-y-1 pl-5 text-ink/80">
                {help.map((line) => <li key={line}>{line}</li>)}
              </ul>
            </div>
          </div>
        </span>
      )}
    </span>
  )
}

/** 화면 제목줄: 제목 + 즐겨찾기/도움말 아이콘 + 경로(breadcrumb) + 오른쪽 아래 실행 버튼 */
export function PageHeader({
  title,
  path,
  children,
  help,
  meta,
  favorite = true,
  actionsClassName = '',
}: {
  title: string
  path: (string | ReactNode)[]
  children?: ReactNode
  /** 이 화면 도움말. 없으면 주소별 PAGE_HELP 를 쓴다. */
  help?: string[]
  meta?: ReactNode
  /** 급여처럼 즐겨찾기 메뉴가 없는 화면은 별을 두지 않는다. */
  favorite?: boolean
  actionsClassName?: string
}) {
  return (
    <div className="pt-4">
      <div className="flex items-center">
        <h1 className="text-[22px] font-extrabold tracking-tight">{title}</h1>
        <PageTitleIcons helpLines={help} favorite={favorite} />
        {meta ? <span className="ml-2 flex items-center gap-2">{meta}</span> : null}

        <div className="ml-auto flex items-center gap-1.5 text-xs text-ink/60">
          <Icon name="home" size={13} />
          {path.map((p, i) => (
            <span key={i} className="flex items-center gap-1.5">
              <Icon name="chevron" size={10} />
              <span className={i === path.length - 1 ? 'font-bold text-ink' : ''}>{p}</span>
            </span>
          ))}
        </div>
      </div>
      {children ? <div className={'no-print mt-2 flex justify-end gap-1 ' + actionsClassName}>{children}</div> : null}
    </div>
  )
}

/** 화면 위쪽 실행 버튼 (출력·저장·조회·초기화·확정처리 …) */
export function ActionButton({
  icon,
  children,
  small,
  type = 'button',
  ...props
}: {
  icon?: string
  /** 구역 제목줄에서 행추가·행삭제 버튼과 나란히 둘 때: 행추가(ToolButton)와 같은 크기 */
  small?: boolean
} & ButtonHTMLAttributes<HTMLButtonElement>) {
  const sizeClass = small ? 'h-6 px-2 text-[12px]' : 'h-7 px-2.5 text-[12.5px]'
  return (
    <button
      type={type}
      {...props}
      className={`flex ${sizeClass} shrink-0 items-center gap-1 whitespace-nowrap rounded-[3px] bg-brand font-semibold text-white hover:bg-brand-dark disabled:cursor-not-allowed disabled:bg-slate-300`}
    >
      {icon && <Icon name={icon} size={small ? 12 : 13} />}
      {children}
    </button>
  )
}

/** 그리드 위 작은 버튼 (행추가·행삭제·엑셀) */
export function ToolButton({
  icon,
  children,
  type = 'button',
  ...props
}: { icon?: string } & ButtonHTMLAttributes<HTMLButtonElement>) {
  return (
    <button
      type={type}
      {...props}
      className="tool-button flex h-6 shrink-0 items-center gap-1 whitespace-nowrap rounded-[3px] bg-tool px-2 text-[12px] text-white hover:bg-slate-600 disabled:cursor-not-allowed disabled:bg-slate-300"
    >
      {icon && <Icon name={icon} size={12} />}
      {children}
    </button>
  )
}

/** 조회조건 영역: 회색 라벨 칸 + 입력 칸이 한 줄로 */
export function SearchPanel({ children }: { children: ReactNode }) {
  return <div className="mt-1.5 flex flex-wrap border-y border-t-ink/70 border-b-line">{children}</div>
}

export function SearchField({ label, children, grow }: { label: string; children: ReactNode; grow?: boolean }) {
  return (
    <div className={`flex min-h-9 items-stretch ${grow ? 'flex-1' : ''}`}>
      <div className="flex w-32 shrink-0 items-center justify-center border-r border-line bg-label text-[12.5px] font-bold">
        {label}
      </div>
      <div className="flex flex-1 items-center gap-2 px-2 py-1">{children}</div>
    </div>
  )
}

/** 섹션 머리: "직급코드 목록 10건" + 오른쪽 버튼 */
export function SectionHeader({ title, count, note, children }: { title: string; count?: number | string; note?: ReactNode; children?: ReactNode }) {
  return (
    <div className="mt-4 mb-1.5 flex flex-wrap items-end">
      <h2 className="whitespace-nowrap text-[16px] font-extrabold">{title}</h2>
      {count !== undefined && (
        <span className="ml-2 whitespace-nowrap rounded-full bg-orange-50 px-2 py-0.5 text-[12px] font-bold text-orange-500">{count}건</span>
      )}
      {note}
      {children ? <div className="no-print ml-auto flex gap-1">{children}</div> : null}
    </div>
  )
}

export function RadioGroup<T extends string>({
  name,
  value,
  options,
  onChange,
  disabled,
}: {
  name: string
  value: T
  options: { value: T; label: string }[]
  onChange: (value: T) => void
  disabled?: boolean
}) {
  return (
    <div className="flex flex-wrap items-center gap-x-3 gap-y-0.5">
      {options.map((o) => (
        <label key={o.value} className="flex cursor-pointer items-center gap-1 whitespace-nowrap text-[12.5px]">
          <input
            type="radio"
            name={name}
            checked={value === o.value}
            disabled={disabled}
            onChange={() => onChange(o.value)}
            className="accent-check"
          />
          {o.label}
        </label>
      ))}
    </div>
  )
}

export const inputClass =
  'h-7 rounded-[3px] border border-line bg-white px-2 text-[12.5px] outline-none focus:border-brand disabled:bg-slate-100 disabled:text-ink/60'

/** 사용여부 라디오 (전체/사용/미사용) */
export const USE_YN_OPTIONS = [
  { value: 'ALL' as const, label: '전체' },
  { value: 'Y' as const, label: '사용' },
  { value: 'N' as const, label: '미사용' },
]
